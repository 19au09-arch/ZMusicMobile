package com.zmusic.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.zmusic.mobile.network.DpiBypass
import com.zmusic.mobile.player.LocalDeviceMusicManager
import com.zmusic.mobile.player.ZAudioController
import com.zmusic.mobile.player.ZPlaybackService
import com.zmusic.mobile.ui.ZMusicApp

class MainActivity : ComponentActivity() {
    private lateinit var audioController: ZAudioController
    private var lastHandledBackupUri: String = ""

    private val startupPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (::audioController.isInitialized) {
            audioController.onLocalAudioPermissionMaybeChanged()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        installCrashRecorder()
        com.zmusic.mobile.perf.DevicePerf.init(applicationContext)
        DpiBypass.init(applicationContext)

        // Переиспользуем живой контроллер из фонового сервиса — музыка не прерывается при возврате из шторки!
        audioController = ZPlaybackService.activeController ?: ZAudioController(applicationContext).also {
            ZPlaybackService.activeController = it
            it.checkForGitHubUpdate(silent = true)
        }

        // Один раз запрашиваем уведомления (Android 13+) и доступ к локальному аудио для автосбора треков
        val toRequest = ArrayList<String>(2)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                toRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val audioPerm = LocalDeviceMusicManager.requiredAudioPermission()
        if (!LocalDeviceMusicManager.hasAudioReadPermission(this)) {
            val prefs = getSharedPreferences("zmusic_prefs", MODE_PRIVATE)
            if (!prefs.getBoolean("asked_local_audio_perm_v1", false)) {
                prefs.edit().putBoolean("asked_local_audio_perm_v1", true).apply()
                toRequest.add(audioPerm)
            }
        }
        if (toRequest.isNotEmpty()) {
            startupPermissionsLauncher.launch(toRequest.toTypedArray())
        }

        setContent {
            ZMusicApp(ctrl = audioController)
        }
        handleIncomingBackupIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (::audioController.isInitialized) {
            audioController.onAppResumedForLocalMusic()
            audioController.onAppResumedForPendingUpdate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingBackupIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        if (::audioController.isInitialized) {
            audioController.flushVaultOnBackground()
        }
    }

    private fun handleIncomingBackupIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val uriStr = uri.toString()
        if (uriStr.isBlank() || uriStr == lastHandledBackupUri) return
        lastHandledBackupUri = uriStr
        audioController.runAfterHydration {
            audioController.restoreBackupFromUri(uri)
        }
    }

    private fun installCrashRecorder() {
        if (crashHookInstalled) return
        crashHookInstalled = true
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        val appCtx = applicationContext
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val f = java.io.File(appCtx.filesDir, "last_crash.txt")
                val safeTrace = redactCrashTrace(throwable.stackTraceToString())
                f.writeText("${java.util.Date()} [${thread.name}]\n$safeTrace")
            } catch (_: Throwable) {}
            prev?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        @Volatile
        private var crashHookInstalled = false

        internal fun redactCrashTrace(raw: String): String {
            return raw
                .take(3500)
                .replace(Regex("(?i)(oauth|bearer)\\s+[A-Za-z0-9._~+/-]+=*"), "$1 [REDACTED]")
                .replace(Regex("(?i)(access_token|oauth_token)=[^&\\s]+"), "$1=[REDACTED]")
                .replace(Regex("""bot\d{5,15}:[A-Za-z0-9_-]{20,}"""), "bot[REDACTED]")
        }
    }
}
