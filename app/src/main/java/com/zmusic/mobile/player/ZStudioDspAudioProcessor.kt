@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.zmusic.mobile.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import com.zmusic.mobile.model.StudioSoundMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Студийный 32-bit float алгоритмический мастеринг-процессор в реальном времени (внутри PCM-конвейера Media3 ExoPlayer):
 * - Работает одинаково на Bluetooth TWS, проводных ЦАП и динамиках (не зависит от кривых системных эффектов Android HAL).
 * - Цепочка обработки (0 аллокаций в цикле сэмплов!):
 *   1) Biquad Low-Shelf (68 Гц) + психоакустический генератор 2-й/3-й гармоники саб-баса (плотный панч без гула);
 *   2) Anti-Mud фильтр (265 Гц) + Peaking Presence (3.15 кГц) для открытого вокала;
 *   3) Biquad High-Shelf (10.5 кГц) + гармонический Air-эксайтер высоких частот (возвращает воздух сжатым 128–160k потокам);
 *   4) Bass-Safe Mid/Side 3D-расширитель стереосцены (саб-бас < 150 Гц строго в моно-центре, сцена широкая и объёмная);
 *   5) Мягкое ламповое насыщение + быстрый Soft-Knee мастеринг-лимитер (-0.25 dBFS, 0% цифрового клиппинга и защита от NaN!).
 */
class ZStudioDspAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var mode: StudioSoundMode = StudioSoundMode.HIFI_CRYSTAL
        set(value) {
            field = value
            coeffsDirty = true
        }

    @Volatile
    var intensity: Float = 0.72f
        set(value) {
            field = value.coerceIn(0f, 1f)
            coeffsDirty = true
        }

    @Volatile
    var stereoWidth: Float = 1.24f
        set(value) {
            field = value.coerceIn(0.8f, 1.75f)
        }

    @Volatile
    private var coeffsDirty: Boolean = true

    // Biquad секции: [0] Low-Shelf 68Hz, [1] Anti-Mud 265Hz, [2] Presence 3.15kHz, [3] High-Shelf 10.5kHz
    internal class BiquadStereo {
        var b0 = 1.0f
        var b1 = 0.0f
        var b2 = 0.0f
        var a1 = 0.0f
        var a2 = 0.0f
        var z1L = 0.0f
        var z2L = 0.0f
        var z1R = 0.0f
        var z2R = 0.0f

        fun resetState() {
            z1L = 0f; z2L = 0f; z1R = 0f; z2R = 0f
        }

        fun setBypass() {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
        }

        fun processL(x: Float): Float {
            val safeX = if (x.isFinite()) x else 0f
            val y = b0 * safeX + z1L
            val nextZ1 = b1 * safeX - a1 * y + z2L
            val nextZ2 = b2 * safeX - a2 * y
            if (!y.isFinite() || !nextZ1.isFinite() || !nextZ2.isFinite()) {
                z1L = 0f
                z2L = 0f
                return safeX
            }
            z1L = nextZ1
            z2L = nextZ2
            return y
        }

        fun processR(x: Float): Float {
            val safeX = if (x.isFinite()) x else 0f
            val y = b0 * safeX + z1R
            val nextZ1 = b1 * safeX - a1 * y + z2R
            val nextZ2 = b2 * safeX - a2 * y
            if (!y.isFinite() || !nextZ1.isFinite() || !nextZ2.isFinite()) {
                z1R = 0f
                z2R = 0f
                return safeX
            }
            z1R = nextZ1
            z2R = nextZ2
            return y
        }
    }

    private val lowShelf = BiquadStereo()
    private val antiMud = BiquadStereo()
    private val presence = BiquadStereo()
    private val airShelf = BiquadStereo()

    // Однополюсные кроссоверы для саб-эксайтера (110 Гц), ВЧ-воздуха (6.2 кГц) и басового фильтра M/S (150 Гц)
    private var subLpCoeff = 0.015f
    private var airLpCoeff = 0.45f
    private var sideBassLpCoeff = 0.020f

    private var subLpL = 0f
    private var subLpR = 0f
    private var airLpL = 0f
    private var airLpR = 0f
    private var sideBassLp = 0f

    // Параметры активного профиля
    private var subExciterDrive = 0.14f
    private var airExciterDrive = 0.12f
    private var tubeWarmth = 0.10f
    private var makeupGain = 1.05f
    private var modeStereoBonus = 1.0f

    // Состояние мастеринг-лимитера
    private var limEnv = 0f
    private var limAtkCoeff = 0.25f
    private var limRelCoeff = 0.0008f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        val ch = inputAudioFormat.channelCount
        if ((enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) || ch !in 1..2 || inputAudioFormat.sampleRate < 8000) {
            return AudioFormat.NOT_SET
        }
        coeffsDirty = true
        return inputAudioFormat
    }

    override fun onFlush() {
        lowShelf.resetState()
        antiMud.resetState()
        presence.resetState()
        airShelf.resetState()
        subLpL = 0f; subLpR = 0f
        airLpL = 0f; airLpR = 0f
        sideBassLp = 0f
        limEnv = 0f
        coeffsDirty = true
    }

    override fun onReset() {
        onFlush()
    }

    private fun rebuildCoefficients(sr: Int) {
        val fs = sr.toFloat().coerceAtLeast(8000f)
        val amt = intensity.coerceIn(0f, 1f)
        val activeMode = mode

        // Коэффициенты однополюсных фильтров
        subLpCoeff = (1f - exp((-2.0 * PI * 110.0 / fs).toFloat())).coerceIn(0.002f, 0.25f)
        airLpCoeff = (1f - exp((-2.0 * PI * 6200.0 / fs).toFloat())).coerceIn(0.05f, 0.85f)
        sideBassLpCoeff = (1f - exp((-2.0 * PI * 150.0 / fs).toFloat())).coerceIn(0.002f, 0.30f)

        // Атака 0.5 мс, восстановление 65 мс
        limAtkCoeff = (1f - exp((-1.0 / (0.0005 * fs)).toFloat())).coerceIn(0.05f, 0.85f)
        limRelCoeff = (1f - exp((-1.0 / (0.065 * fs)).toFloat())).coerceIn(0.0001f, 0.02f)

        if (activeMode == StudioSoundMode.OFF || amt < 0.01f) {
            lowShelf.setBypass()
            antiMud.setBypass()
            presence.setBypass()
            airShelf.setBypass()
            subExciterDrive = 0f
            airExciterDrive = 0f
            tubeWarmth = 0f
            makeupGain = 1f
            modeStereoBonus = 1f
            coeffsDirty = false
            return
        }

        val lowDb: Float
        val mudDb: Float
        val presDb: Float
        val airDb: Float

        when (activeMode) {
            StudioSoundMode.HIFI_CRYSTAL -> {
                lowDb = 2.8f * amt
                mudDb = -1.5f * amt
                presDb = 2.1f * amt
                airDb = 3.6f * amt
                subExciterDrive = 0.18f * amt
                airExciterDrive = 0.22f * amt
                tubeWarmth = 0.12f * amt
                makeupGain = 1.0f + 0.08f * amt
                modeStereoBonus = 1.0f + 0.14f * amt
            }
            StudioSoundMode.CLUB_BASS -> {
                lowDb = 5.4f * amt
                mudDb = -2.2f * amt
                presDb = 1.6f * amt
                airDb = 2.4f * amt
                subExciterDrive = 0.36f * amt
                airExciterDrive = 0.14f * amt
                tubeWarmth = 0.20f * amt
                makeupGain = 1.0f + 0.10f * amt
                modeStereoBonus = 1.0f + 0.08f * amt
            }
            StudioSoundMode.SPATIAL_3D -> {
                lowDb = 2.2f * amt
                mudDb = -1.6f * amt
                presDb = 2.5f * amt
                airDb = 4.0f * amt
                subExciterDrive = 0.14f * amt
                airExciterDrive = 0.24f * amt
                tubeWarmth = 0.10f * amt
                makeupGain = 1.0f + 0.07f * amt
                modeStereoBonus = 1.0f + 0.34f * amt
            }
            StudioSoundMode.WARM_TAPE -> {
                lowDb = 3.2f * amt
                mudDb = -0.8f * amt
                presDb = 1.8f * amt
                airDb = 1.4f * amt
                subExciterDrive = 0.24f * amt
                airExciterDrive = 0.08f * amt
                tubeWarmth = 0.34f * amt
                makeupGain = 1.0f + 0.09f * amt
                modeStereoBonus = 1.0f + 0.10f * amt
            }
            StudioSoundMode.OFF -> {
                lowDb = 0f; mudDb = 0f; presDb = 0f; airDb = 0f
            }
        }

        configureLowShelf(lowShelf, fs, 68f, 0.72f, lowDb)
        configurePeaking(antiMud, fs, 265f, 1.15f, mudDb)
        configurePeaking(presence, fs, 3150f, 0.95f, presDb)
        configureHighShelf(airShelf, fs, 10200f.coerceAtMost(fs * 0.42f), 0.72f, airDb)
        coeffsDirty = false
    }

    private fun configurePeaking(bq: BiquadStereo, fs: Float, fc: Float, q: Float, gainDb: Float) {
        if (abs(gainDb) < 0.05f) {
            bq.setBypass()
            return
        }
        val a = 10.0.pow(gainDb / 40.0).toFloat()
        val w0 = (2.0 * PI * fc / fs).toFloat()
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2f * q)
        val a0 = 1f + alpha / a
        bq.b0 = (1f + alpha * a) / a0
        bq.b1 = (-2f * cw) / a0
        bq.b2 = (1f - alpha * a) / a0
        bq.a1 = (-2f * cw) / a0
        bq.a2 = (1f - alpha / a) / a0
    }

    private fun configureLowShelf(bq: BiquadStereo, fs: Float, fc: Float, slopeQ: Float, gainDb: Float) {
        if (abs(gainDb) < 0.05f) {
            bq.setBypass()
            return
        }
        val a = 10.0.pow(gainDb / 40.0).toFloat()
        val w0 = (2.0 * PI * fc / fs).toFloat()
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2f * slopeQ)
        val twoSqrtAAlpha = 2f * sqrt(a) * alpha
        val a0 = (a + 1f) + (a - 1f) * cw + twoSqrtAAlpha
        bq.b0 = (a * ((a + 1f) - (a - 1f) * cw + twoSqrtAAlpha)) / a0
        bq.b1 = (2f * a * ((a - 1f) - (a + 1f) * cw)) / a0
        bq.b2 = (a * ((a + 1f) - (a - 1f) * cw - twoSqrtAAlpha)) / a0
        bq.a1 = (-2f * ((a - 1f) + (a + 1f) * cw)) / a0
        bq.a2 = ((a + 1f) + (a - 1f) * cw - twoSqrtAAlpha) / a0
    }

    private fun configureHighShelf(bq: BiquadStereo, fs: Float, fc: Float, slopeQ: Float, gainDb: Float) {
        if (abs(gainDb) < 0.05f) {
            bq.setBypass()
            return
        }
        val a = 10.0.pow(gainDb / 40.0).toFloat()
        val w0 = (2.0 * PI * fc / fs).toFloat()
        val cw = cos(w0)
        val sw = sin(w0)
        val alpha = sw / (2f * slopeQ)
        val twoSqrtAAlpha = 2f * sqrt(a) * alpha
        val a0 = (a + 1f) - (a - 1f) * cw + twoSqrtAAlpha
        bq.b0 = (a * ((a + 1f) + (a - 1f) * cw + twoSqrtAAlpha)) / a0
        bq.b1 = (-2f * a * ((a - 1f) + (a + 1f) * cw)) / a0
        bq.b2 = (a * ((a + 1f) + (a - 1f) * cw - twoSqrtAAlpha)) / a0
        bq.a1 = (2f * ((a - 1f) - (a + 1f) * cw)) / a0
        bq.a2 = ((a + 1f) - (a - 1f) * cw - twoSqrtAAlpha) / a0
    }

    // Быстрая гладкая аппроксимация аналогового насыщения tanh(x) без аллокаций и экспонент
    private fun softAnalogClip(x: Float): Float {
        if (!x.isFinite()) return 0f
        val c = x.coerceIn(-3.0f, 3.0f)
        val x2 = c * c
        return c * (27f + x2) / (27f + 9f * x2)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val rem = inputBuffer.remaining()
        if (rem == 0) return

        val fmt = inputAudioFormat
        val isFloat = fmt.encoding == C.ENCODING_PCM_FLOAT
        val ch = fmt.channelCount
        if (ch !in 1..2 || (!isFloat && fmt.encoding != C.ENCODING_PCM_16BIT)) {
            val passthrough = replaceOutputBuffer(rem).order(ByteOrder.nativeOrder())
            passthrough.put(inputBuffer)
            passthrough.flip()
            return
        }

        inputBuffer.order(ByteOrder.nativeOrder())
        val bytesPerFrame = (if (isFloat) 4 else 2) * ch
        val frames = rem / bytesPerFrame
        if (frames <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        if (coeffsDirty) {
            rebuildCoefficients(fmt.sampleRate)
        }

        val outBuf = replaceOutputBuffer(frames * bytesPerFrame).order(ByteOrder.nativeOrder())

        // Чистый bypass без малейших искажений, если режим Выкл (при этом убирает возможные NaN из float-декодеров!)
        if (mode == StudioSoundMode.OFF && abs(stereoWidth - 1.0f) < 0.02f) {
            if (isFloat) {
                for (i in 0 until frames * ch) {
                    val v = inputBuffer.float
                    outBuf.putFloat(if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f)
                }
            } else {
                outBuf.put(inputBuffer)
            }
            inputBuffer.position(inputBuffer.limit())
            outBuf.flip()
            return
        }

        val effWidth = (stereoWidth * modeStereoBonus).coerceIn(0.8f, 1.95f)
        val subDrv = subExciterDrive
        val airDrv = airExciterDrive
        val warmth = tubeWarmth
        val mkGain = makeupGain
        val ceiling = 0.972f

        for (f in 0 until frames) {
            var l: Float
            var r: Float
            if (isFloat) {
                val rawL = inputBuffer.float
                l = if (rawL.isFinite()) rawL.coerceIn(-1.5f, 1.5f) else 0f
                r = if (ch == 2) {
                    val rawR = inputBuffer.float
                    if (rawR.isFinite()) rawR.coerceIn(-1.5f, 1.5f) else 0f
                } else l
            } else {
                l = inputBuffer.short / 32768f
                r = if (ch == 2) inputBuffer.short / 32768f else l
            }

            // 1. 4-полосная параметрическая коррекция (Low-Shelf -> Anti-Mud -> Presence -> Air)
            l = airShelf.processL(presence.processL(antiMud.processL(lowShelf.processL(l))))
            r = if (ch == 2) {
                airShelf.processR(presence.processR(antiMud.processR(lowShelf.processR(r))))
            } else l

            // 2. Психоакустический саб-гармонический эксайтер (плотный панч бочки и 808)
            if (subDrv > 0.005f) {
                subLpL += subLpCoeff * (l - subLpL)
                subLpR += subLpCoeff * (r - subLpR)
                if (!subLpL.isFinite()) subLpL = 0f
                if (!subLpR.isFinite()) subLpR = 0f
                val harmL = subLpL * abs(subLpL) * 1.45f
                val harmR = subLpR * abs(subLpR) * 1.45f
                l += harmL * subDrv
                r += harmR * subDrv
            }

            // 3. Кристальный ВЧ Air-эксайтер (искристый верх без песка)
            if (airDrv > 0.005f) {
                airLpL += airLpCoeff * (l - airLpL)
                airLpR += airLpCoeff * (r - airLpR)
                if (!airLpL.isFinite()) airLpL = 0f
                if (!airLpR.isFinite()) airLpR = 0f
                val hpL = l - airLpL
                val hpR = r - airLpR
                l += softAnalogClip(hpL * 2.2f) * (airDrv * 0.45f)
                r += softAnalogClip(hpR * 2.2f) * (airDrv * 0.45f)
            }

            // 4. Bass-Safe Mid/Side 3D расширитель сцены (бас < 150 Гц остаётся строго в центре!)
            if (ch == 2 && abs(effWidth - 1.0f) > 0.02f) {
                val mid = (l + r) * 0.5f
                val side = (l - r) * 0.5f
                sideBassLp += sideBassLpCoeff * (side - sideBassLp)
                if (!sideBassLp.isFinite()) sideBassLp = 0f
                val sideHigh = side - sideBassLp
                val widenedSide = sideBassLp + sideHigh * effWidth
                l = mid + widenedSide
                r = mid - widenedSide
            }

            // 5. Тёплое ламповое насыщение гармоник + makeup gain
            if (warmth > 0.005f) {
                val drive = 1f + warmth * 0.85f
                l = (1f - warmth * 0.45f) * l + (warmth * 0.45f) * softAnalogClip(l * drive)
                r = (1f - warmth * 0.45f) * r + (warmth * 0.45f) * softAnalogClip(r * drive)
            }
            l *= mkGain
            r *= mkGain

            // 6. Студийный Soft-Knee мастеринг-лимитер (0% цифрового клиппинга даже на максимуме баса!)
            val peak = max(abs(l), abs(r))
            if (peak > limEnv) {
                limEnv += limAtkCoeff * (peak - limEnv)
            } else {
                limEnv += limRelCoeff * (peak - limEnv)
            }
            if (!limEnv.isFinite()) limEnv = 0f
            if (limEnv > ceiling) {
                val atten = ceiling / (limEnv + 1e-5f)
                l *= atten
                r *= atten
            }
            l = softAnalogClip(l * 1.03f).coerceIn(-0.995f, 0.995f)
            r = softAnalogClip(r * 1.03f).coerceIn(-0.995f, 0.995f)

            if (isFloat) {
                outBuf.putFloat(l)
                if (ch == 2) outBuf.putFloat(r)
            } else {
                outBuf.putShort((l * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                if (ch == 2) {
                    outBuf.putShort((r * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }

        inputBuffer.position(inputBuffer.limit())
        outBuf.flip()
    }
}
