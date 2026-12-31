package com.zmusic.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zmusic.mobile.perf.DevicePerf
import com.zmusic.mobile.player.ZAudioController
import kotlin.math.roundToInt

/**
 * Modular graphics helpers powering audio-reactive Liquid Glass caustics and 144 Hz shaders.
 */
internal object ZGraphicsPipeline {

    /**
     * Smooth asymmetrical attack/release envelope filter over raw PCM beat pulse.
     */
    class VisualBeatEnvelope {
        var value: Float = 0f
            private set

        fun step(rawBeat: Float, dtSec: Float = 1f / 60f): Float {
            val target = rawBeat.coerceIn(0f, 1.5f)
            val safeDt = dtSec.coerceIn(0.001f, 0.1f)
            // Frame-rate independent attack (snappy rise right on beat) / release (clean decay)
            val baseRate = if (target > value) 0.68f else 0.14f
            val alpha = (1f - Math.pow((1f - baseRate).toDouble(), (safeDt * 60f).toDouble())).toFloat().coerceIn(0.02f, 0.92f)
            value += (target - value) * alpha
            if (value < 0.004f && target == 0f) value = 0f
            return value
        }

        fun reset() {
            value = 0f
        }
    }

    /**
     * Quantizes beat energy for RenderEffect caching so idle/quiet moments cause zero shader churn.
     */
    fun quantizeForGlassCache(beat: Float): Float {
        if (!beat.isFinite() || beat < 0.04f) return 0f
        val clamped = beat.coerceIn(0f, 1f)
        return (clamped * 12f).roundToInt() / 12f
    }
}

val LocalLiquidGlassBeat = compositionLocalOf<State<Float>?> { null }

@Composable
fun rememberSmoothedVisualBeatState(
    ctrl: ZAudioController,
    enabled: Boolean = true
): State<Float> {
    val beatState = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val active = enabled && ctrl.isPlaying && ctrl.bpmPulseEnabled && !DevicePerf.liteMode

    LaunchedEffect(active, lifecycleOwner) {
        if (!active) {
            beatState.floatValue = 0f
            return@LaunchedEffect
        }
        val env = ZGraphicsPipeline.VisualBeatEnvelope()
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNs = 0L
            var lastQuantized = -1f
            while (true) {
                withFrameNanos { ns ->
                    val dtSec = if (lastNs == 0L) 1f / 60f else (ns - lastNs) / 1_000_000_000f
                    lastNs = ns
                    val raw = com.zmusic.mobile.player.BeatSyncEngine.sampleActive(
                        nowMs = android.os.SystemClock.elapsedRealtime(),
                        fallback = ctrl.bpmPulseFlow.value
                    )
                    val smoothed = env.step(raw, dtSec)
                    val q = ZGraphicsPipeline.quantizeForGlassCache(smoothed)
                    if (q != lastQuantized) {
                        lastQuantized = q
                        beatState.floatValue = q
                    }
                }
            }
        }
    }

    return beatState
}
