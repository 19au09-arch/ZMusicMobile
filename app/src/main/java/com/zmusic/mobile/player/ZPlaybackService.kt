package com.zmusic.mobile.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.service.media.MediaBrowserService
import android.view.KeyEvent
import com.zmusic.mobile.MainActivity
import com.zmusic.mobile.widget.ZMusicWidgetProvider
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Системный MediaBrowserService:
 * - Неубиваемое управление треком (Назад / Пауза / Вперёд / Дизлайк / Лайк / Seek) при заходе в TikTok и YouTube;
 * - Полноценный Foreground-баннер пакетного скачивания с прогресс-баром, скоростью, Паузой и Отменой;
 * - Поддержка Android Auto и системного MediaResumeListener без сторонних библиотек.
 */
class ZPlaybackService : MediaBrowserService() {

    private var mediaSession: MediaSession? = null
    private val serviceExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + serviceExceptionHandler)
    private var syncJob: Job? = null
    private var deepIdleStopJob: Job? = null
    private var hydrationRetryScheduled = false
    @Volatile
    private var isInForeground: Boolean = false
    @Volatile
    private var currentFgsTypes: Int = 0
    private var lastArtTrackId: String = ""
    private var lastArtSrcId: Int = 0
    private var cachedSmallArt: Bitmap? = null

    private fun ensureController(): ZAudioController {
        return activeController ?: ZAudioController(applicationContext).also {
            activeController = it
        }
    }

    private fun buildOpenAppPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun extractKeyEvent(intent: Intent?): KeyEvent? {
        if (intent == null) return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun activeFgsTypes(isDownloading: Boolean): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isDownloading) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
        } else 0
    }

    private fun promoteForeground(notifId: Int, notif: Notification, isDownloading: Boolean): Boolean {
        return try {
            val fgsTypes = activeFgsTypes(isDownloading)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(notifId, notif, fgsTypes)
            } else {
                startForeground(notifId, notif)
            }
            isInForeground = true
            currentFgsTypes = fgsTypes
            true
        } catch (_: Throwable) {
            isInForeground = false
            currentFgsTypes = 0
            false
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        val session = MediaSession(this, "ZMusicSession").apply {
            setSessionActivity(buildOpenAppPendingIntent())
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        ctrl.resume()
                        scheduleSync(immediate = true)
                    }
                }

                override fun onPause() {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        ctrl.pause()
                        scheduleSync(immediate = true)
                    }
                }

                override fun onSkipToNext() {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        ctrl.playNext()
                        scheduleSync(immediate = true)
                    }
                }

                override fun onSkipToPrevious() {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        ctrl.playPrev()
                        scheduleSync(immediate = true)
                    }
                }

                override fun onSeekTo(pos: Long) {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        if (ctrl.durationMs > 1000L) {
                            ctrl.seekToFraction(pos.toFloat() / ctrl.durationMs.toFloat())
                        }
                        scheduleSync(immediate = true)
                    }
                }

                override fun onCustomAction(action: String, extras: Bundle?) {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        when (action) {
                            ACTION_LIKE -> ctrl.toggleLikeCurrent()
                            ACTION_DISLIKE -> ctrl.currentTrack?.let { ctrl.dislikeTrack(it) }
                        }
                        scheduleSync(immediate = true)
                    }
                }

                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (mediaId.isNullOrBlank()) return
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        AutoMediaBrowseTree.playFromMediaId(ctrl, mediaId, extras)
                        scheduleSync(immediate = true)
                    }
                }

                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    val ctrl = ensureController()
                    ctrl.runAfterHydration {
                        AutoMediaBrowseTree.playFromSearch(ctrl, query.orEmpty())
                        scheduleSync(immediate = true)
                    }
                }

                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val ev = extractKeyEvent(mediaButtonIntent)
                    if (ev != null && ev.action == KeyEvent.ACTION_DOWN) {
                        val ctrl = ensureController()
                        when (ev.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                ctrl.runAfterHydration { ctrl.resume(); scheduleSync(immediate = true) }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                ctrl.runAfterHydration { ctrl.pause(); scheduleSync(immediate = true) }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                                ctrl.runAfterHydration { ctrl.togglePlayPause(); scheduleSync(immediate = true) }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                ctrl.runAfterHydration { ctrl.playNext(); scheduleSync(immediate = true) }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                ctrl.runAfterHydration { ctrl.playPrev(); scheduleSync(immediate = true) }
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            })
            isActive = true
        }
        mediaSession = session
        sessionToken = session.sessionToken
        instance = this
        scheduleSync(immediate = true)
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot {
        val extras = Bundle().apply {
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
        }
        return BrowserRoot(AutoMediaBrowseTree.ROOT_ID, extras)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<MediaBrowser.MediaItem>>
    ) {
        result.detach()
        val ctrl = ensureController()
        ctrl.runAfterHydration {
            try {
                result.sendResult(AutoMediaBrowseTree.loadChildren(ctrl, parentId))
            } catch (_: Throwable) {
                try { result.sendResult(mutableListOf()) } catch (_: Throwable) {}
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null && activeController == null) {
            stopForegroundSafely()
            stopSelf()
            return START_NOT_STICKY
        }

        val action = intent?.action
        val fromFgs = intent?.getBooleanExtra(EXTRA_FROM_FGS, false) == true

        if (fromFgs) {
            val downloading = activeController?.isBatchDownloading == true
            if (downloading && action == ACTION_DOWNLOAD_SYNC) {
                startDownloadForegroundImmediately()
            } else {
                startForegroundImmediately()
            }
        }

        when (action) {
            Intent.ACTION_MEDIA_BUTTON -> {
                val ev = extractKeyEvent(intent)
                if (ev != null) {
                    mediaSession?.controller?.dispatchMediaButtonEvent(ev)
                }
            }
            ACTION_TOGGLE -> {
                val ctrl = ensureController()
                ctrl.runAfterHydration {
                    ctrl.togglePlayPause()
                    scheduleSync(immediate = true)
                }
            }
            ACTION_NEXT -> {
                val ctrl = ensureController()
                ctrl.runAfterHydration {
                    ctrl.playNext()
                    scheduleSync(immediate = true)
                }
            }
            ACTION_PREV -> {
                val ctrl = ensureController()
                ctrl.runAfterHydration {
                    ctrl.playPrev()
                    scheduleSync(immediate = true)
                }
            }
            ACTION_LIKE -> {
                val ctrl = ensureController()
                ctrl.runAfterHydration {
                    ctrl.toggleLikeCurrent()
                    scheduleSync(immediate = true)
                }
            }
            ACTION_DISLIKE -> {
                val ctrl = ensureController()
                ctrl.runAfterHydration {
                    ctrl.currentTrack?.let { ctrl.dislikeTrack(it) }
                    scheduleSync(immediate = true)
                }
            }
            ACTION_DL_PAUSE_RESUME -> {
                activeController?.togglePauseBatchDownload()
                syncDownloadNotification()
            }
            ACTION_DL_CANCEL -> {
                activeController?.cancelBatchDownload()
                syncDownloadNotification()
            }
            ACTION_DOWNLOAD_SYNC -> {
                syncDownloadNotification()
            }
            ACTION_DISMISS_NOTIF -> {
                val ctrl = activeController
                if (ctrl?.isPlaying != true && ctrl?.isBatchDownloading != true) {
                    stopForegroundSafely()
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            ACTION_STOP -> {
                activeController?.pause(instant = true)
                if (activeController?.isBatchDownloading != true) {
                    stopForegroundSafely()
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }

        scheduleSync(immediate = true)
        return START_STICKY
    }

    private fun startForegroundImmediately() {
        val session = mediaSession
        val ctrl = activeController
        val tr = ctrl?.currentTrack
        val notif = buildMediaNotification(
            title = tr?.title ?: "ZMusic",
            artist = tr?.artist ?: "Восстановление сессии...",
            isPlaying = ctrl?.isPlaying == true,
            isLiked = tr?.liked == true,
            cover = cachedSmallArt,
            token = session?.sessionToken
        )
        if (!promoteForeground(NOTIF_ID, notif, ctrl?.isBatchDownloading == true)) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            try { nm?.notify(NOTIF_ID, notif) } catch (_: Throwable) {}
        }
    }

    private fun startDownloadForegroundImmediately() {
        val ctrl = activeController
        val notif = if (ctrl != null) {
            buildDownloadNotification(ctrl)
        } else {
            buildMediaNotification(
                title = "ZMusic",
                artist = "Загрузка треков...",
                isPlaying = false,
                isLiked = false,
                cover = cachedSmallArt,
                token = mediaSession?.sessionToken
            )
        }
        val notifId = if (ctrl != null) NOTIF_DOWNLOAD_ID else NOTIF_ID
        if (!promoteForeground(notifId, notif, isDownloading = (ctrl != null))) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            try { nm?.notify(notifId, notif) } catch (_: Throwable) {}
        }
    }

    private fun buildPlaybackActions(): Long =
        PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or
            PlaybackState.ACTION_PLAY_FROM_SEARCH

    fun scheduleSync(immediate: Boolean = false) {
        syncJob?.cancel()
        syncJob = serviceScope.launch {
            if (!immediate) delay(160L)
            val ctrl = activeController ?: return@launch
            val session = mediaSession ?: return@launch
            val tr = try { ctrl.currentTrack } catch (_: Throwable) { null }

            if (tr == null) {
                val emptyState = PlaybackState.Builder()
                    .setActions(buildPlaybackActions())
                    .setState(PlaybackState.STATE_PAUSED, 0L, 0f)
                    .build()
                try {
                    if (!session.isActive) session.isActive = true
                    session.setPlaybackState(emptyState)
                } catch (_: Throwable) {}
                if (!hydrationRetryScheduled) {
                    hydrationRetryScheduled = true
                    ctrl.runAfterHydration {
                        hydrationRetryScheduled = false
                        scheduleSync(immediate = true)
                    }
                }
                if (ctrl.isBatchDownloading) syncDownloadNotification()
                return@launch
            }

            val isPlaying = ctrl.isPlaying
            val pos = ctrl.positionMsFlow.value
            val dur = ctrl.durationMs
            val speed = ctrl.playbackSpeed
            val sourceTitle = ctrl.activeSourceTitle
            val isDownloading = ctrl.isBatchDownloading
            val rawBmp = ctrl.currentCoverBitmapForNotif
            val rawSrcId = rawBmp?.takeIf { !it.isRecycled }?.let { System.identityHashCode(it) } ?: 0

            if (tr.id != lastArtTrackId || rawSrcId != lastArtSrcId || (cachedSmallArt == null && rawBmp != null)) {
                cachedSmallArt = rawBmp?.let { src ->
                    withContext(Dispatchers.Default) {
                        try {
                            if (!src.isRecycled && (src.width > 320 || src.height > 320)) {
                                Bitmap.createScaledBitmap(src, 320, 320, true)
                            } else if (!src.isRecycled) src else null
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }
                if (cachedSmallArt != null || rawBmp == null) {
                    lastArtTrackId = tr.id
                    lastArtSrcId = rawSrcId
                }
            }

            val isLiked = tr.liked
            val likeIcon = if (isLiked) com.zmusic.mobile.R.drawable.ic_notif_like_on else com.zmusic.mobile.R.drawable.ic_notif_like_off
            val likeLabel = if (isLiked) "Убрать лайк" else "Нравится"

            val pbState = PlaybackState.Builder()
                .setActions(buildPlaybackActions())
                .setState(
                    if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    pos,
                    if (isPlaying) speed else 0f
                )
                .addCustomAction(
                    PlaybackState.CustomAction.Builder(
                        ACTION_DISLIKE,
                        "Не нравится",
                        com.zmusic.mobile.R.drawable.ic_notif_dislike
                    ).build()
                )
                .addCustomAction(
                    PlaybackState.CustomAction.Builder(
                        ACTION_LIKE,
                        likeLabel,
                        likeIcon
                    ).build()
                )
                .build()

            val meta = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, tr.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, tr.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, sourceTitle)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
                .apply {
                    cachedSmallArt?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
                }
                .build()

            val notif = buildMediaNotification(
                title = tr.title,
                artist = tr.artist,
                isPlaying = isPlaying,
                isLiked = isLiked,
                cover = cachedSmallArt,
                token = session.sessionToken
            )

            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            try {
                if (!session.isActive) session.isActive = true
                session.setPlaybackState(pbState)
                session.setMetadata(meta)

                // Не дёргаем startForeground повторно, если сервис уже в нужном FGS-типе:
                // на Android 14/15 это предотвращает лишние ForegroundServiceStartNotAllowedException.
                val neededFgsTypes = activeFgsTypes(isDownloading)
                if (!isInForeground || currentFgsTypes != neededFgsTypes) {
                    if (!promoteForeground(NOTIF_ID, notif, isDownloading)) {
                        try { nm?.notify(NOTIF_ID, notif) } catch (_: Throwable) {}
                    } else if (!isPlaying) {
                        try { nm?.notify(NOTIF_ID, notif) } catch (_: Throwable) {}
                    }
                } else {
                    try { nm?.notify(NOTIF_ID, notif) } catch (_: Throwable) {}
                }

                if (isPlaying || isDownloading || ctrl.isPausedByTransientAudioFocus) {
                    deepIdleStopJob?.cancel()
                    deepIdleStopJob = null
                } else if (deepIdleStopJob?.isActive != true) {
                    // Безопасный таймаут глубокого простоя (2 часа), чтобы не держать сервис вечно ночью.
                    deepIdleStopJob = serviceScope.launch {
                        delay(DEEP_IDLE_TIMEOUT_MS)
                        val c = activeController
                        if (c?.isPlaying != true && c?.isBatchDownloading != true && c?.isPausedByTransientAudioFocus != true) {
                            try { stopForeground(STOP_FOREGROUND_DETACH) } catch (_: Throwable) {}
                            isInForeground = false
                        }
                    }
                }

                ZMusicWidgetProvider.updateAllWidgets(
                    this@ZPlaybackService,
                    ctrl.currentCoverBitmapForNotif?.takeIf { !it.isRecycled } ?: cachedSmallArt
                )
            } catch (_: Throwable) {
                try { nm?.notify(NOTIF_ID, notif) } catch (_: Throwable) {}
            }
            if (isDownloading) {
                syncDownloadNotification()
            }
        }
    }

    fun syncDownloadNotification() {
        val ctrl = activeController ?: return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (!ctrl.isBatchDownloading) {
            try { nm.cancel(NOTIF_DOWNLOAD_ID) } catch (_: Throwable) {}
            return
        }
        val notif = buildDownloadNotification(ctrl)
        if (!isInForeground) {
            if (!promoteForeground(NOTIF_DOWNLOAD_ID, notif, isDownloading = true)) {
                try { nm.notify(NOTIF_DOWNLOAD_ID, notif) } catch (_: Throwable) {}
            }
        } else {
            // Обновляем foreground-тип с dataSync, если параллельно идёт воспроизведение
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ctrl.currentTrack == null) {
                promoteForeground(NOTIF_DOWNLOAD_ID, notif, isDownloading = true)
            }
            try { nm.notify(NOTIF_DOWNLOAD_ID, notif) } catch (_: Throwable) {}
        }
    }

    private fun buildDownloadNotification(ctrl: ZAudioController): Notification {
        val total = ctrl.batchDownloadTotal.coerceAtLeast(1)
        val done = ctrl.batchDownloadDone.coerceIn(0, total)
        val paused = ctrl.batchDownloadPaused
        val label = ctrl.batchDownloadLabel.ifBlank { "подборка" }
        val speed = ctrl.batchDownloadSpeedText
        val curTitle = ctrl.batchDownloadCurrentTitle

        val title = if (paused) {
            "Загрузка на паузе ($done/$total)"
        } else {
            "Скачивание $label ($done/$total)"
        }
        val bodyParts = ArrayList<String>(3)
        if (curTitle.isNotBlank()) bodyParts.add(curTitle)
        if (speed.isNotBlank() && !paused) bodyParts.add(speed)
        if (ctrl.batchDownloadFailedCount > 0) bodyParts.add("ошибок: ${ctrl.batchDownloadFailedCount}")
        val body = bodyParts.joinToString(" • ").ifBlank { "Подготовка..." }

        val pauseRes = if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        val pauseLbl = if (paused) "Продолжить" else "Пауза"

        return Notification.Builder(this, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(body)
            .setProgress(total, done, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(buildOpenAppPendingIntent())
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, pauseRes),
                    pauseLbl,
                    serviceAction(this, 11, ACTION_DL_PAUSE_RESUME)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "Отмена",
                    serviceAction(this, 12, ACTION_DL_CANCEL)
                ).build()
            )
            .build()
    }

    @Suppress("DEPRECATION")
    private fun buildMediaNotification(
        title: String,
        artist: String,
        isPlaying: Boolean,
        cover: Bitmap?,
        token: MediaSession.Token?,
        isLiked: Boolean = false
    ): Notification = buildMediaNotificationStatic(
        context = this,
        title = title,
        artist = artist,
        isPlaying = isPlaying,
        cover = cover,
        token = token,
        isLiked = isLiked
    )

    private fun ensureChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Воспроизведение музыки",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Управление плеером ZMusic на экране блокировки и поверх приложений"
                    setShowBadge(false)
                }
            )
        }
        if (nm.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    "Загрузка треков",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Прогресс фонового скачивания офлайн-треков"
                    setShowBadge(false)
                }
            )
        }
    }

    private fun stopForegroundSafely() {
        deepIdleStopJob?.cancel()
        deepIdleStopJob = null
        isInForeground = false
        currentFgsTypes = 0
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (fgsType and ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) != 0
        ) {
            val ctrl = activeController
            if (ctrl?.isPlaying == true) {
                val notif = buildMediaNotification(
                    title = ctrl.currentTrack?.title ?: "ZMusic",
                    artist = ctrl.currentTrack?.artist ?: "",
                    isPlaying = true,
                    isLiked = ctrl.currentTrack?.liked == true,
                    cover = cachedSmallArt,
                    token = mediaSession?.sessionToken
                )
                if (!promoteForeground(NOTIF_ID, notif, isDownloading = false)) {
                    try { stopForeground(STOP_FOREGROUND_DETACH) } catch (_: Throwable) {}
                    isInForeground = false
                    currentFgsTypes = 0
                }
                return
            }
        }
        try { stopForeground(STOP_FOREGROUND_DETACH) } catch (_: Throwable) {}
        isInForeground = false
        currentFgsTypes = 0
        try { stopSelf(startId) } catch (_: Throwable) {}
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val ctrl = activeController
        if (ctrl?.isPlaying != true && ctrl?.isBatchDownloading != true) {
            stopForegroundSafely()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        deepIdleStopJob?.cancel()
        isInForeground = false
        currentFgsTypes = 0
        serviceScope.cancel()
        try {
            mediaSession?.isActive = false
            mediaSession?.release()
        } catch (_: Exception) {}
        mediaSession = null
        if (activeController?.isPlaying != true) {
            try { com.zmusic.mobile.network.DpiBypass.stopNativeProcesses() } catch (_: Throwable) {}
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    companion object {
        private const val CHANNEL_ID = "zmusic_playback_channel"
        private const val DOWNLOAD_CHANNEL_ID = "zmusic_download_channel"
        private const val NOTIF_ID = 4041
        private const val NOTIF_DOWNLOAD_ID = 4042
        private const val DEEP_IDLE_TIMEOUT_MS = 2L * 60L * 60L * 1000L

        const val ACTION_TOGGLE = "com.zmusic.mobile.ACTION_TOGGLE"
        const val ACTION_NEXT = "com.zmusic.mobile.ACTION_NEXT"
        const val ACTION_PREV = "com.zmusic.mobile.ACTION_PREV"
        const val ACTION_LIKE = "com.zmusic.mobile.ACTION_LIKE"
        const val ACTION_DISLIKE = "com.zmusic.mobile.ACTION_DISLIKE"
        const val ACTION_STOP = "com.zmusic.mobile.ACTION_STOP"
        const val ACTION_DISMISS_NOTIF = "com.zmusic.mobile.ACTION_DISMISS_NOTIF"
        const val ACTION_DOWNLOAD_SYNC = "com.zmusic.mobile.ACTION_DOWNLOAD_SYNC"
        const val ACTION_DL_PAUSE_RESUME = "com.zmusic.mobile.ACTION_DL_PAUSE_RESUME"
        const val ACTION_DL_CANCEL = "com.zmusic.mobile.ACTION_DL_CANCEL"
        const val EXTRA_FROM_FGS = "com.zmusic.mobile.EXTRA_FROM_FGS"

        var activeController: ZAudioController? = null
        private var instance: ZPlaybackService? = null

        private fun serviceActionBackground(context: Context, code: Int, action: String): PendingIntent =
            PendingIntent.getService(
                context,
                code,
                Intent(context, ZPlaybackService::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        private fun serviceAction(context: Context, code: Int, action: String): PendingIntent =
            PendingIntent.getForegroundService(
                context,
                code,
                Intent(context, ZPlaybackService::class.java)
                    .setAction(action)
                    .putExtra(EXTRA_FROM_FGS, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        @Suppress("DEPRECATION")
        private fun buildMediaNotificationStatic(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean,
            cover: Bitmap?,
            token: MediaSession.Token?,
            isLiked: Boolean
        ): Notification {
            val openAppIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val style = Notification.MediaStyle().apply {
                if (token != null) setMediaSession(token)
                setShowActionsInCompactView(1, 2, 3)
            }

            val likeIcon = if (isLiked) com.zmusic.mobile.R.drawable.ic_notif_like_on else com.zmusic.mobile.R.drawable.ic_notif_like_off
            val likeLabel = if (isLiked) "Убрать лайк" else "Нравится"
            val safeCover = cover?.takeIf { !it.isRecycled }

            fun iconAction(resId: Int, label: String, intent: PendingIntent): Notification.Action =
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(context, resId),
                    label,
                    intent
                ).build()

            return Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(artist)
                .setLargeIcon(safeCover)
                .setContentIntent(openAppIntent)
                .setDeleteIntent(serviceActionBackground(context, 9, ACTION_DISMISS_NOTIF))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(isPlaying)
                .setOnlyAlertOnce(true)
                .setStyle(style)
                .addAction(iconAction(com.zmusic.mobile.R.drawable.ic_notif_dislike, "Не нравится", serviceAction(context, 4, ACTION_DISLIKE)))
                .addAction(iconAction(android.R.drawable.ic_media_previous, "Назад", serviceAction(context, 1, ACTION_PREV)))
                .addAction(
                    iconAction(
                        if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                        if (isPlaying) "Пауза" else "Играть",
                        serviceAction(context, 2, ACTION_TOGGLE)
                    )
                )
                .addAction(iconAction(android.R.drawable.ic_media_next, "Вперёд", serviceAction(context, 3, ACTION_NEXT)))
                .addAction(iconAction(likeIcon, likeLabel, serviceAction(context, 5, ACTION_LIKE)))
                .build()
        }

        fun notifyStateChanged(context: Context, isPlaying: Boolean, immediate: Boolean = false) {
            val inst = instance
            if (inst != null) {
                inst.scheduleSync(immediate = immediate)
            } else {
                ZMusicWidgetProvider.updateAllWidgets(context)
                if (isPlaying || activeController?.currentTrack != null) {
                    try {
                        context.startForegroundService(
                            Intent(context, ZPlaybackService::class.java).putExtra(EXTRA_FROM_FGS, true)
                        )
                    } catch (_: Throwable) {
                        try {
                            context.startService(Intent(context, ZPlaybackService::class.java))
                        } catch (_: Throwable) {
                            postEmergencyPlaybackNotification(context)
                        }
                    }
                }
            }
        }

        fun notifyDownloadStateChanged(context: Context) {
            val ctrl = activeController ?: return
            val inst = instance
            if (inst != null) {
                inst.syncDownloadNotification()
                return
            }
            if (ctrl.isBatchDownloading) {
                try {
                    context.startForegroundService(
                        Intent(context, ZPlaybackService::class.java)
                            .setAction(ACTION_DOWNLOAD_SYNC)
                            .putExtra(EXTRA_FROM_FGS, true)
                    )
                } catch (_: Throwable) {}
            } else {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                try { nm?.cancel(NOTIF_DOWNLOAD_ID) } catch (_: Throwable) {}
            }
        }

        private fun postEmergencyPlaybackNotification(context: Context) {
            try {
                val appCtx = context.applicationContext
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, "Воспроизведение музыки", NotificationManager.IMPORTANCE_LOW).apply {
                            setShowBadge(false)
                        }
                    )
                }
                val ctrl = activeController
                val tr = ctrl?.currentTrack ?: return
                val notif = buildMediaNotificationStatic(
                    context = appCtx,
                    title = tr.title,
                    artist = tr.artist,
                    isPlaying = ctrl.isPlaying,
                    cover = ctrl.currentCoverBitmapForNotif,
                    token = null,
                    isLiked = tr.liked
                )
                nm.notify(NOTIF_ID, notif)
            } catch (_: Throwable) {}
        }
    }
}
