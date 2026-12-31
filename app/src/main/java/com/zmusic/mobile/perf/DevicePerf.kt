package com.zmusic.mobile.perf

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Определение класса устройства + «Облегчённый режим 60 FPS» для старых/слабых телефонов.
 *
 * Слабым считается устройство, если выполняется хотя бы одно:
 *  - Android сам пометил его как low-RAM (isLowRamDevice);
 *  - ОЗУ < 3.5 ГБ;
 *  - heap-лимит приложения (memoryClass) <= 192 МБ;
 *  - <= 4 ядер CPU;
 *  - Android 8.x / 9 (API 26–28).
 *
 * В облегчённом режиме сохраняются честные 60 FPS за счёт батчинга Canvas,
 * предвычисленных таблиц тригонометрии, уменьшенных текстур без лишнего overdraw,
 * обложек 480px и компактного буфера ExoPlayer.
 */
object DevicePerf {
    private const val PREFS = "zmusic_mobile_prefs"
    private const val KEY_LITE = "lite_mode_enabled"

    @Volatile
    private var initialized = false

    var isLowEndDevice: Boolean = false
        private set

    var totalRamMb: Long = 0L
        private set

    var cpuCores: Int = Runtime.getRuntime().availableProcessors()
        private set

    var memoryClassMb: Int = 256
        private set

    /** Compose-состояние: UI сразу перерисовывается при переключении. */
    var liteMode by mutableStateOf(false)
        private set

    @Volatile
    var liteModeFast: Boolean = false
        private set

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val lowRamFlag = try { am?.isLowRamDevice == true } catch (_: Exception) { false }
            try {
                val mi = ActivityManager.MemoryInfo()
                am?.getMemoryInfo(mi)
                totalRamMb = mi.totalMem / (1024L * 1024L)
            } catch (_: Exception) {}
            memoryClassMb = try { am?.memoryClass ?: 256 } catch (_: Exception) { 256 }
            cpuCores = Runtime.getRuntime().availableProcessors()

            isLowEndDevice = lowRamFlag ||
                (totalRamMb in 1..3500) ||
                memoryClassMb <= 192 ||
                cpuCores <= 4 ||
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

            val sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val enabled = if (sp.contains(KEY_LITE)) sp.getBoolean(KEY_LITE, false) else isLowEndDevice
            liteMode = enabled
            liteModeFast = enabled
            initialized = true
        }
    }

    fun setLiteMode(context: Context, enabled: Boolean) {
        liteMode = enabled
        liteModeFast = enabled
        try {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_LITE, enabled).apply()
        } catch (_: Exception) {}
    }

    /** Макс. сторона декодируемой обложки. */
    fun coverMaxDim(): Int = if (liteModeFast) 480 else 768

    /** Множитель размера предрендеренных текстур тем. */
    fun textureScale(): Float = if (liteModeFast) 0.64f else 1f

    /**
     * Интервал кадров для фоновых сцен:
     * - На экранах 60–90 Гц ВСЕГДА 0L (каждый VSync = честные 60 FPS без пропусков фазы!);
     * - На экранах 120/144 Гц в облегчённом режиме — 13.5 мс (ровно каждый 2-й VSync = стабильные 60 FPS),
     *   а в обычном режиме — полные 120/144 FPS.
     */
    fun frameIntervalNanos(displayRefreshHz: Float = 60f): Long {
        if (!liteModeFast) return 0L
        return if (displayRefreshHz >= 110f) 13_500_000L else 0L
    }

    fun deviceSummary(): String {
        val ram = if (totalRamMb > 0) String.format(java.util.Locale.US, "%.1f ГБ ОЗУ", totalRamMb / 1024f) else "ОЗУ ?"
        val tier = if (isLowEndDevice) "слабое устройство" else "мощное устройство"
        return "$ram • $cpuCores ядер • Android ${Build.VERSION.RELEASE} • $tier"
    }
}
