package com.zmusic.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class BeatSyncEngineTest {

    private fun synthPcm16Buffer(
        sampleRate: Int,
        startSample: Long,
        frames: Int,
        sampleFn: (Double) -> Double
    ): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val t = (startSample + i).toDouble() / sampleRate.toDouble()
            val v = (sampleFn(t).coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
            buf.putShort(v)
            buf.putShort(v)
        }
        buf.flip()
        return buf
    }

    @Test
    fun detectBeats_128BpmKickOverSubBassDrone_peaksOnBeatAndDecaysBetween() {
        val sr = 48_000
        val engine = BeatSyncEngine()
        engine.configure(sr, 2, isFloat = false)

        val beatPeriodSec = 60.0 / 128.0 // 0.46875 s
        val chunkFrames = 1024
        val chunkMs = chunkFrames * 1000.0 / sr
        val totalChunks = 140 // ~3 s

        var startSample = 0L
        val baseNowMs = 1_000L
        for (c in 0 until totalChunks) {
            val nowMs = baseNowMs + (c * chunkMs).toLong()
            val buf = synthPcm16Buffer(sr, startSample, chunkFrames) { t ->
                val phaseInBeat = t % beatPeriodSec
                val kick = 0.72 * exp(-phaseInBeat / 0.055) * sin(2.0 * PI * 68.0 * phaseInBeat)
                val drone = 0.22 * sin(2.0 * PI * 45.0 * t)
                kick + drone
            }
            engine.processPcmBuffer(buf, isFloat = false, nowMs = nowMs, outputLatencyMs = 0L)
            startSample += chunkFrames
        }

        // Check beat #4 and beat #5 (after adaptive threshold warms up)
        val beat4Ms = baseNowMs + (4 * beatPeriodSec * 1000.0).toLong()
        val mid45Ms = baseNowMs + (4.68 * beatPeriodSec * 1000.0).toLong()
        var maxNearBeat = 0f
        var dt = -20L
        while (dt <= 45L) {
            val v = engine.sampleAt(beat4Ms + dt)
            if (v > maxNearBeat) maxNearBeat = v
            dt += 5L
        }
        val betweenBeatsVal = engine.sampleAt(mid45Ms)

        assertTrue("Expected crisp beat spike >= 0.50f, got $maxNearBeat", maxNearBeat >= 0.50f)
        assertTrue("Expected clean decay between beats <= 0.35f, got $betweenBeatsVal", betweenBeatsVal <= 0.35f)
    }

    @Test
    fun latencyCompensation_defersKickPeakToSpeakerTime() {
        val sr = 48_000
        val latencyMs = 160L
        val engine = BeatSyncEngine()
        engine.configure(sr, 2, isFloat = false)

        val chunkFrames = 1024
        val chunkMs = chunkFrames * 1000.0 / sr
        val baseNowMs = 1_000L
        var startSample = 0L

        // Feed ~1.1 s of silence + one crisp kick at t = 1.0 s (nowMs = 2000)
        for (c in 0 until 60) {
            val nowMs = baseNowMs + (c * chunkMs).toLong()
            val buf = synthPcm16Buffer(sr, startSample, chunkFrames) { t ->
                val dtKick = t - 1.0
                if (dtKick >= 0.0 && dtKick < 0.14) {
                    0.85 * exp(-dtKick / 0.045) * sin(2.0 * PI * 72.0 * dtKick)
                } else 0.0
            }
            engine.processPcmBuffer(buf, isFloat = false, nowMs = nowMs, outputLatencyMs = latencyMs)
            startSample += chunkFrames
        }

        val decodeKickMs = baseNowMs + 1_000L
        val earlyVal = engine.sampleAt(decodeKickMs + 30L)
        var maxDelayed = 0f
        var off = -15L
        while (off <= 50L) {
            val v = engine.sampleAt(decodeKickMs + latencyMs + off)
            if (v > maxDelayed) maxDelayed = v
            off += 5L
        }

        assertTrue("Visual should stay quiet before speaker latency elapses, got $earlyVal", earlyVal < 0.15f)
        assertTrue("Visual should peak at speaker-compensated time, got $maxDelayed", maxDelayed >= 0.50f)
    }

    @Test
    fun silenceAndHighHiss_produceNoFalseBeats() {
        val sr = 48_000
        val engine = BeatSyncEngine()
        engine.configure(sr, 2, isFloat = false)

        val chunkFrames = 1024
        val chunkMs = chunkFrames * 1000.0 / sr
        var startSample = 0L
        var maxVal = 0f
        for (c in 0 until 90) {
            val nowMs = 500L + (c * chunkMs).toLong()
            val buf = synthPcm16Buffer(sr, startSample, chunkFrames) { t ->
                if (c < 45) 0.0 else 0.18 * sin(2.0 * PI * 9500.0 * t)
            }
            val v = engine.processPcmBuffer(buf, isFloat = false, nowMs = nowMs, outputLatencyMs = 0L)
            if (v > maxVal) maxVal = v
            startSample += chunkFrames
        }
        assertTrue("Expected silence & 9.5 kHz hiss to stay < 0.15f, got $maxVal", maxVal < 0.15f)
    }

    @Test
    fun floatPcmAndReset_areFiniteAndClearOutputImmediately() {
        val sr = 48_000
        val engine = BeatSyncEngine()
        engine.configure(sr, 2, isFloat = true)

        val frames = 2048
        val buf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val sample = if (i % 17 == 0) Float.NaN else (0.75 * sin(2.0 * PI * 75.0 * i / sr)).toFloat()
            buf.putFloat(sample)
            buf.putFloat(sample)
        }
        buf.flip()

        val v = engine.processPcmBuffer(buf, isFloat = true, nowMs = 1_000L, outputLatencyMs = 0L)
        assertTrue("Output must be finite and clamped, got $v", v.isFinite() && v in 0f..1f)

        engine.reset()
        assertEquals(0f, engine.sampleAt(1_000L), 0.0001f)
    }
}
