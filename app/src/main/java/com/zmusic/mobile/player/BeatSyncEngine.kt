package com.zmusic.mobile.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Latency-compensated, anti-aliased dual-band onset & tempo-tracking beat engine.
 *
 * Eliminates the two root causes of off-beat visuals:
 * 1. Severe aliasing / saturation from sparse 36-sample RMS taps.
 * 2. Audio pipeline buffering latency (150-250 ms between TeeAudioProcessor and speaker/BT output).
 *
 * Each detected 10.6 ms hop is timestamped at `nowMs + outputLatencyMs` in a 128-slot ring buffer,
 * and UI frames sample the timeline at `SystemClock.elapsedRealtime()` so visuals land on the beat.
 * Pure Kotlin + java.nio (zero Android dependencies, zero per-buffer allocations, zero `!!`).
 */
class BeatSyncEngine {

    private var sampleRateHz: Int = 48_000
    private var channelCount: Int = 2
    private var isFloatPcm: Boolean = false
    private var frameStride: Int = 2
    private var effRate: Float = 24_000f

    private var dcAlpha: Float = 0.9927f
    private var kickAlpha: Float = 0.0366f
    private var midAlpha: Float = 0.365f

    private var hopEffFrames: Int = 256
    private var hopMs: Double = 10.6667

    // Persistent filter state across PCM buffer boundaries
    private var dcPrevIn: Float = 0f
    private var dcPrevOut: Float = 0f
    private var kickLp1: Float = 0f
    private var kickLp2: Float = 0f
    private var midLp: Float = 0f

    // Current hop accumulators
    private var kickSumSq: Double = 0.0
    private var midSumSq: Double = 0.0
    private var hopCount: Int = 0

    // Spectral-flux onset detection state
    private var prevKickE: Float = 0f
    private var prevMidE: Float = 0f
    private var kickSlowAvg: Float = 0.04f
    private var prevFlux: Float = 0f
    private var prev2Flux: Float = 0f

    private val fluxHistory = FloatArray(FLUX_WINDOW)
    private var fluxHead: Int = 0
    private var fluxCount: Int = 0

    // Beat envelope & adaptive tempo grid fallback
    private var envelope: Float = 0f
    private var lastBeatMs: Long = Long.MIN_VALUE / 4
    private var beatPeriodMs: Float = 500f
    private var tempoConfidence: Int = 0
    private var lastPublishedVal: Float = 0f

    // Time-stamped output timeline ring (played back at speaker time)
    private val dspLock = Any()
    private val timelineLock = Any()
    private val timelineMs = LongArray(TIMELINE_CAP)
    private val timelineVal = FloatArray(TIMELINE_CAP)
    private var timelineHead: Int = 0
    private var timelineCount: Int = 0

    init {
        configure(48_000, 2, isFloat = false)
    }

    fun configure(sampleRateHz: Int, channelCount: Int, isFloat: Boolean) = synchronized(dspLock) {
        this.sampleRateHz = sampleRateHz.coerceIn(8_000, 192_000)
        this.channelCount = channelCount.coerceIn(1, 8)
        this.isFloatPcm = isFloat
        this.frameStride = if (this.sampleRateHz >= 44_100) 2 else 1
        this.effRate = this.sampleRateHz.toFloat() / this.frameStride.toFloat()

        val twoPi = (2.0 * PI)
        this.dcAlpha = (1.0 / (1.0 + (twoPi * 28.0 / effRate))).toFloat().coerceIn(0.90f, 0.999f)
        this.kickAlpha = computeLpAlpha(145.0, effRate.toDouble())
        this.midAlpha = computeLpAlpha(2200.0, effRate.toDouble())

        this.hopEffFrames = (effRate / 94f).toInt().coerceIn(96, 1024)
        this.hopMs = (hopEffFrames.toDouble() * 1000.0) / effRate.toDouble()
        reset()
    }

    fun reset() = synchronized(dspLock) {
        dcPrevIn = 0f
        dcPrevOut = 0f
        kickLp1 = 0f
        kickLp2 = 0f
        midLp = 0f
        kickSumSq = 0.0
        midSumSq = 0.0
        hopCount = 0
        prevKickE = 0f
        prevMidE = 0f
        kickSlowAvg = 0.04f
        prevFlux = 0f
        prev2Flux = 0f
        fluxHistory.fill(0f)
        fluxHead = 0
        fluxCount = 0
        envelope = 0f
        lastBeatMs = Long.MIN_VALUE / 4
        beatPeriodMs = 500f
        tempoConfidence = 0
        lastPublishedVal = 0f
        synchronized(timelineLock) {
            timelineMs.fill(0L)
            timelineVal.fill(0f)
            timelineHead = 0
            timelineCount = 0
        }
    }

    fun processPcmBuffer(
        buffer: ByteBuffer,
        isFloat: Boolean,
        nowMs: Long,
        outputLatencyMs: Long
    ): Float = synchronized(dspLock) {
        val rem = buffer.remaining()
        val bytesPerSample = if (isFloat) 4 else 2
        val ch = channelCount
        val bytesPerFrame = bytesPerSample * ch
        if (rem < bytesPerFrame || bytesPerFrame <= 0) return@synchronized lastPublishedVal

        buffer.order(ByteOrder.nativeOrder())
        val basePos = buffer.position()
        val totalFrames = rem / bytesPerFrame
        val stride = frameStride
        val safeLatency = outputLatencyMs.coerceIn(0L, 600L)
        val mixScale = if (ch >= 2) 0.5f else 1.0f

        var hopsEmitted = 0
        var frameIdx = 0
        while (frameIdx < totalFrames) {
            val fOff = basePos + frameIdx * bytesPerFrame
            val mono = if (ch >= 2) {
                val sL = readNormalizedSample(buffer, fOff, isFloat)
                val sR = readNormalizedSample(buffer, fOff + bytesPerSample, isFloat)
                if (sL.isFinite() && sR.isFinite()) (sL + sR) * mixScale else 0f
            } else {
                val s = readNormalizedSample(buffer, fOff, isFloat)
                if (s.isFinite()) s else 0f
            }

            // DC blocker -> 2-pole kick low-pass (~145 Hz) + mid-punch band (~145-2200 Hz)
            val clamped = mono.coerceIn(-1f, 1f)
            val dcOut = dcAlpha * (dcPrevOut + clamped - dcPrevIn)
            dcPrevIn = clamped
            dcPrevOut = if (dcOut.isFinite()) dcOut else 0f

            kickLp1 += kickAlpha * (dcPrevOut - kickLp1)
            kickLp2 += kickAlpha * (kickLp1 - kickLp2)
            midLp += midAlpha * (dcPrevOut - midLp)

            val kickSample = kickLp2
            val midSample = midLp - kickLp2
            kickSumSq += (kickSample * kickSample).toDouble()
            midSumSq += (midSample * midSample).toDouble()
            hopCount++

            if (hopCount >= hopEffFrames) {
                val hopPlayMs = nowMs + safeLatency + (hopsEmitted.toDouble() * hopMs).toLong()
                commitHop(hopPlayMs)
                hopsEmitted++
            }
            frameIdx += stride
        }
        lastPublishedVal
    }

    private fun readNormalizedSample(buffer: ByteBuffer, byteOffset: Int, isFloat: Boolean): Float {
        return if (isFloat) {
            buffer.getFloat(byteOffset)
        } else {
            buffer.getShort(byteOffset).toFloat() / 32768f
        }
    }

    private fun commitHop(playTimeMs: Long) {
        val n = hopCount
        if (n <= 0) return
        val kickE = sqrt(kickSumSq / n.toDouble()).toFloat()
        val midE = sqrt(midSumSq / n.toDouble()).toFloat()
        kickSumSq = 0.0
        midSumSq = 0.0
        hopCount = 0

        if (!kickE.isFinite() || !midE.isFinite()) return

        // Half-wave rectified dual-band spectral flux
        val kickFlux = max(0f, kickE - prevKickE)
        val midFlux = max(0f, midE - prevMidE)
        val kickAboveSlow = max(0f, kickE - kickSlowAvg)
        val flux = kickFlux * 1.25f + midFlux * 0.40f + kickAboveSlow * 0.45f

        prevKickE = kickE
        prevMidE = midE
        kickSlowAvg = kickSlowAvg * 0.965f + kickE * 0.035f

        // Rolling flux mean & MAD over ~0.68 s window
        fluxHistory[fluxHead] = flux
        fluxHead = (fluxHead + 1) % FLUX_WINDOW
        if (fluxCount < FLUX_WINDOW) fluxCount++

        var sum = 0f
        for (i in 0 until fluxCount) {
            sum += fluxHistory[i]
        }
        val meanFlux = sum / fluxCount.toFloat()

        var absDevSum = 0f
        for (i in 0 until fluxCount) {
            absDevSum += abs(fluxHistory[i] - meanFlux)
        }
        val madFlux = absDevSum / fluxCount.toFloat()
        val threshold = max(0.012f, meanFlux + 1.32f * madFlux)

        // Exponential envelope decay between hits (~135 ms time constant)
        val decay = exp(-hopMs / 135.0).toFloat()
        envelope *= decay

        val elapsedSinceBeat = playTimeMs - lastBeatMs
        val isRefractoryClear = elapsedSinceBeat >= REFRACTORY_MS
        val isLocalPeak = prevFlux >= prev2Flux && prevFlux > flux && prevFlux > threshold
        val isStrongJump = flux > threshold * 1.45f

        var triggered = false
        if (isRefractoryClear && (isLocalPeak || isStrongJump)) {
            val peakFlux = if (isLocalPeak) prevFlux else flux
            val intensity = (((peakFlux - threshold) / (madFlux * 2.0f + 0.018f)) * 0.55f + 0.52f)
                .coerceIn(0.50f, 1.0f)
            if (intensity > envelope) envelope = intensity
            triggered = true

            // Fold inter-onset interval into 60-200 BPM (300-1000 ms) to track steady tempo
            val rawIoi = playTimeMs - lastBeatMs
            if (rawIoi in 240L..1600L) {
                var folded = rawIoi.toFloat()
                while (folded < 300f) folded *= 2f
                while (folded > 1000f) folded *= 0.5f
                if (abs(folded - beatPeriodMs) <= beatPeriodMs * 0.22f || tempoConfidence < 2) {
                    beatPeriodMs = beatPeriodMs * 0.78f + folded * 0.22f
                    tempoConfidence = (tempoConfidence + 1).coerceAtMost(8)
                } else {
                    tempoConfidence = (tempoConfidence - 1).coerceAtLeast(0)
                }
            }
            lastBeatMs = playTimeMs
        } else if (
            tempoConfidence >= 3 &&
            elapsedSinceBeat >= (beatPeriodMs * 0.98f).toLong() &&
            (kickE + midE) > 0.025f
        ) {
            // Grid-assisted gentle pulse through brief weak bars (never fires in silence)
            if (0.62f > envelope) envelope = 0.62f
            lastBeatMs = playTimeMs
            triggered = true
        }

        prev2Flux = prevFlux
        prevFlux = flux

        val floor = if (!triggered) (kickAboveSlow * 1.4f).coerceIn(0f, 0.14f) else 0f
        val outVal = max(envelope, floor).coerceIn(0f, 1f)
        lastPublishedVal = outVal
        pushTimelinePoint(playTimeMs, outVal)
    }

    fun injectSyntheticBeat(level: Float, nowMs: Long) {
        val v = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        lastPublishedVal = v
        pushTimelinePoint(nowMs, v)
    }

    private fun pushTimelinePoint(timeMs: Long, value: Float) {
        synchronized(timelineLock) {
            timelineMs[timelineHead] = timeMs
            timelineVal[timelineHead] = value
            timelineHead = (timelineHead + 1) % TIMELINE_CAP
            if (timelineCount < TIMELINE_CAP) timelineCount++
        }
    }

    fun sampleAt(nowMs: Long): Float {
        synchronized(timelineLock) {
            val cnt = timelineCount
            if (cnt == 0) return 0f

            val newestIdx = (timelineHead - 1 + TIMELINE_CAP) % TIMELINE_CAP
            val newestMs = timelineMs[newestIdx]
            val newestVal = timelineVal[newestIdx]

            if (nowMs >= newestMs) {
                val delta = nowMs - newestMs
                if (delta > 280L) return 0f
                val decayed = (newestVal * exp(-delta.toDouble() / 135.0)).toFloat()
                return if (decayed.isFinite()) decayed.coerceIn(0f, 1f) else 0f
            }

            val oldestIdx = (timelineHead - cnt + TIMELINE_CAP) % TIMELINE_CAP
            if (nowMs < timelineMs[oldestIdx]) return 0f

            // Walk backward from newest to find bracketing pair t0 <= nowMs <= t1
            var prevIdx = newestIdx
            var i = 1
            while (i < cnt) {
                val curIdx = (timelineHead - 1 - i + TIMELINE_CAP) % TIMELINE_CAP
                val t0 = timelineMs[curIdx]
                val t1 = timelineMs[prevIdx]
                if (nowMs in t0..t1) {
                    val span = (t1 - t0).toFloat()
                    val v0 = timelineVal[curIdx]
                    val v1 = timelineVal[prevIdx]
                    val out = if (span <= 0.5f) v1 else v0 + (v1 - v0) * ((nowMs - t0).toFloat() / span)
                    return if (out.isFinite()) out.coerceIn(0f, 1f) else 0f
                }
                prevIdx = curIdx
                i++
            }
            return 0f
        }
    }

    companion object {
        private const val FLUX_WINDOW = 64
        private const val TIMELINE_CAP = 128
        private const val REFRACTORY_MS = 175L

        @Volatile
        var active: BeatSyncEngine? = null

        fun sampleActive(nowMs: Long, fallback: Float = 0f): Float {
            return active?.sampleAt(nowMs) ?: fallback
        }

        private fun computeLpAlpha(cutoffHz: Double, sampleRateHz: Double): Float {
            val dt = 1.0 / sampleRateHz
            val rc = 1.0 / (2.0 * PI * cutoffHz)
            return (dt / (rc + dt)).toFloat().coerceIn(0.005f, 0.95f)
        }
    }
}
