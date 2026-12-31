package com.zmusic.mobile.player

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.zmusic.mobile.model.LyricLine
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.StreamQuality
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.network.MusicSourceRouter
import com.zmusic.mobile.network.YandexMusicApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Автоматическое выравнивание текста песен (LRC и plain-text) напрямую по реальному аудиопотоку трека:
 * 1) Потоковое декодирование через MediaExtractor/MediaCodec в лёгкую огибающую 10 Гц (0 больших PCM-массивов);
 * 2) Подавление жёстких kick/bass-транзиентов (Hardstyle / Phonk) и широких стерео-синтов (Mid/Side focus);
 * 3) Совместный монотонным ДП-поиск реального темпа вокала (α), длины вступления и инструментальных пауз/дропов;
 * 4) Автоматическая вставка маркеров «♪» во время длинных проигрышей и дропов без вокала.
 */
object AudioWaveformLyricsAligner {

    const val WAVEFORM_ALIGNED_TAG = "[re:zmusic-waveform-v3]"
    const val RESCALED_LRC_TAG = "[re:zmusic-rescaled]"
    const val EXACT_LRC_TAG = "[re:zmusic-exact-lrc]"
    const val PLAIN_AUTOSYNC_TAG = "[re:zmusic-plain-autosync]"

    internal fun isLyricsStatusText(text: String): Boolean {
        if (text.isBlank()) return true
        val low = text.lowercase(Locale.ROOT)
        return low.contains("загрузка текста") ||
            low.contains("выберите трек") ||
            low.contains("недоступен") ||
            low.contains("не найден") ||
            low.contains("мэшап:") ||
            low.contains("нет в базе") ||
            low.contains("ии-текст") ||
            low.contains("не удалось") ||
            low.contains("не обнаружен") ||
            low.contains("требует android") ||
            low.contains("speech services") ||
            low.trim() == "отменено"
    }

    internal class AudioVocalProfile(
        val vocalProb: FloatArray,
        val frameSec: Float,
        val durationSec: Float,
        val dynamicContrast: Float
    )

    private class SimpleBiquad(
        private val b0: Float,
        private val b1: Float,
        private val b2: Float,
        private val a1: Float,
        private val a2: Float
    ) {
        private var z1 = 0f
        private var z2 = 0f

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        companion object {
            fun highPass(sr: Float, freqHz: Float, q: Float = 0.7071f): SimpleBiquad {
                val w0 = 2.0 * PI * freqHz / sr
                val cs = cos(w0)
                val sn = sin(w0)
                val alpha = sn / (2.0 * q)
                val a0 = 1.0 + alpha
                return SimpleBiquad(
                    b0 = (((1.0 + cs) * 0.5) / a0).toFloat(),
                    b1 = (-(1.0 + cs) / a0).toFloat(),
                    b2 = (((1.0 + cs) * 0.5) / a0).toFloat(),
                    a1 = ((-2.0 * cs) / a0).toFloat(),
                    a2 = ((1.0 - alpha) / a0).toFloat()
                )
            }

            fun lowPass(sr: Float, freqHz: Float, q: Float = 0.7071f): SimpleBiquad {
                val w0 = 2.0 * PI * freqHz / sr
                val cs = cos(w0)
                val sn = sin(w0)
                val alpha = sn / (2.0 * q)
                val a0 = 1.0 + alpha
                return SimpleBiquad(
                    b0 = (((1.0 - cs) * 0.5) / a0).toFloat(),
                    b1 = ((1.0 - cs) / a0).toFloat(),
                    b2 = (((1.0 - cs) * 0.5) / a0).toFloat(),
                    a1 = ((-2.0 * cs) / a0).toFloat(),
                    a2 = ((1.0 - alpha) / a0).toFloat()
                )
            }

            fun peakingEq(sr: Float, freqHz: Float, gainDb: Float, q: Float = 1.0f): SimpleBiquad {
                val aAmp = Math.pow(10.0, gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sr
                val cs = cos(w0)
                val sn = sin(w0)
                val alpha = sn / (2.0 * q)
                val a0 = 1.0 + alpha / aAmp
                return SimpleBiquad(
                    b0 = ((1.0 + alpha * aAmp) / a0).toFloat(),
                    b1 = ((-2.0 * cs) / a0).toFloat(),
                    b2 = ((1.0 - alpha * aAmp) / a0).toFloat(),
                    a1 = ((-2.0 * cs) / a0).toFloat(),
                    a2 = ((1.0 - alpha / aAmp) / a0).toFloat()
                )
            }
        }
    }

    private class Stanza(
        val firstVocalIdx: Int,
        val lastVocalIdx: Int,
        val origStartSec: Float,
        val origSpanSec: Float,
        val origGapBeforeSec: Float
    )

    private class VocalIsland(
        val startSec: Float,
        val endSec: Float
    ) {
        val durationSec: Float get() = (endSec - startSec).coerceAtLeast(0.1f)
    }

    fun shouldAutoAlign(track: TrackItem, rawLyrics: String): Boolean {
        if (track.isDemo || isLyricsStatusText(rawLyrics)) return false
        if (rawLyrics.contains(WAVEFORM_ALIGNED_TAG, ignoreCase = true)) return false
        if (YandexMusicApi.isMashupTrack(track.title, track.artist)) return false
        if (rawLyrics.contains(PLAIN_AUTOSYNC_TAG, ignoreCase = true) ||
            rawLyrics.contains(RESCALED_LRC_TAG, ignoreCase = true) ||
            rawLyrics.contains(EXACT_LRC_TAG, ignoreCase = true)
        ) {
            return true
        }
        val profile = YandexMusicApi.detectLyricsTempoProfile(track.title, track.artist)
        if (profile.kind != YandexMusicApi.LyricsTempoKind.NORMAL || profile.hasClubIntro) return true
        if (track.source != MusicSource.YANDEX) return true
        return false
    }

    /**
     * Чистая DSP-функция построения нормализованной вероятности вокала [0..1] на сетке 10 Гц:
     * 1) 3-tap медианный фильтр гасит короткие удары бочки (Hardstyle/Phonk kick spikes);
     * 2) Подавление кадров с доминирующим басом/сабом;
     * 3) Mid/Side фильтрация гасит широкие стерео-синты и реверб-хвосты;
     * 4) 5-tap сглаживание и адаптивная перцентильная нормализация p18..p88.
     */
    internal fun buildNormalizedVocalCurve(
        midVocalRms: FloatArray,
        sideVocalRms: FloatArray,
        bassRms: FloatArray,
        hasStereoSide: Boolean,
        frameSec: Float = 0.10f
    ): AudioVocalProfile {
        val n = minOf(midVocalRms.size, sideVocalRms.size, bassRms.size)
        if (n < 5) {
            return AudioVocalProfile(FloatArray(0), frameSec, 0f, 0f)
        }
        val raw = FloatArray(n)
        for (i in 0 until n) {
            val a = midVocalRms[max(0, i - 1)]
            val b = midVocalRms[i]
            val c = midVocalRms[min(n - 1, i + 1)]
            val midMed = median3(a, b, c)

            val bass = bassRms[i]
            val bassGate = if (bass > midMed * 1.65f) {
                (midMed / (bass * 0.85f + 1e-3f)).coerceIn(0.12f, 1.0f)
            } else {
                1.0f
            }

            val centerWeight = if (hasStereoSide) {
                (midMed / (midMed + 1.15f * sideVocalRms[i] + 1e-3f)).coerceIn(0.22f, 1.0f)
            } else {
                1.0f
            }

            raw[i] = midMed * bassGate * centerWeight
        }

        val smoothed = FloatArray(n)
        for (i in 0 until n) {
            val lo = max(0, i - 2)
            val hi = min(n - 1, i + 2)
            var sum = 0f
            for (k in lo..hi) sum += raw[k]
            smoothed[i] = sum / (hi - lo + 1)
        }

        val sorted = smoothed.copyOf()
        sorted.sort()
        val p05 = sorted[((n - 1) * 0.05f).toInt().coerceIn(0, n - 1)]
        val p88 = sorted[((n - 1) * 0.88f).toInt().coerceIn(0, n - 1)]
        // Ограничиваем шумовой пол долей от p88, чтобы тихий первый куплет в плотных треках не обнулялся как «вступление»
        val noiseFloor = min(p05, p88 * 0.10f)
        val contrast = if (p88 > 1e-4f) ((p88 - noiseFloor) / (p88 + 1e-3f)).coerceIn(0f, 1f) else 0f
        val span = (p88 - noiseFloor).coerceAtLeast(1e-3f)

        val prob = FloatArray(n)
        for (i in 0 until n) {
            prob[i] = ((smoothed[i] - noiseFloor) / span).coerceIn(0f, 1f)
        }
        return AudioVocalProfile(
            vocalProb = prob,
            frameSec = frameSec,
            durationSec = n * frameSec,
            dynamicContrast = contrast
        )
    }

    private fun median3(a: Float, b: Float, c: Float): Float {
        return max(min(a, b), min(max(a, b), c))
    }

    private fun buildPrefixSum(arr: FloatArray): DoubleArray {
        val pref = DoubleArray(arr.size + 1)
        var acc = 0.0
        for (i in arr.indices) {
            acc += arr[i]
            pref[i + 1] = acc
        }
        return pref
    }

    private fun meanInterval(pref: DoubleArray, frameSec: Float, startSec: Float, endSec: Float): Float {
        val n = pref.size - 1
        if (n <= 0 || endSec <= startSec) return 0f
        val i0 = (startSec / frameSec).toInt().coerceIn(0, n - 1)
        val i1 = ((endSec / frameSec).toInt() + 1).coerceIn(i0 + 1, n)
        return ((pref[i1] - pref[i0]) / (i1 - i0)).toFloat()
    }

    private fun onsetStrength(pref: DoubleArray, frameSec: Float, startSec: Float): Float {
        val before = meanInterval(pref, frameSec, max(0f, startSec - 0.5f), max(0.05f, startSec - 0.05f))
        val after = meanInterval(pref, frameSec, startSec, startSec + 0.6f)
        return (after - before).coerceIn(-1f, 1f)
    }

    private data class LineEvalResult(
        val score: Float,
        val hit: Float
    )

    private fun evaluateLineAlignment(
        candidateLines: List<LyricLine>,
        pref: DoubleArray,
        frameSec: Float,
        durationSec: Float
    ): LineEvalResult {
        val vocal = candidateLines.filter { !it.isInstrumental && it.text.isNotBlank() && it.timeSec in 0f..(durationSec - 0.5f) }
        if (vocal.isEmpty()) return LineEvalResult(Float.NEGATIVE_INFINITY, 0f)

        var totalW = 0f
        var hitSum = 0f
        var silencePenalty = 0f
        var onsetSum = 0f
        var onsetCount = 0
        for (i in vocal.indices) {
            val s = vocal[i].timeSec
            val prev = if (i > 0) vocal[i - 1].timeSec else -99f
            val next = if (i + 1 < vocal.size) vocal[i + 1].timeSec else s + 2.8f
            val span = (next - s).coerceIn(1.2f, 3.8f)
            val e = min(durationSec, s + span)
            val w = (e - s).coerceAtLeast(0.5f)
            val v = meanInterval(pref, frameSec, s, e)
            totalW += w
            hitSum += v * w
            if (v < 0.25f) {
                silencePenalty += (0.25f - v) * w
            }
            if (i == 0 || (s - prev) >= 3.2f) {
                onsetSum += onsetStrength(pref, frameSec, s)
                onsetCount++
            }
        }
        val meanHit = hitSum / totalW.coerceAtLeast(1f)
        val meanLeak = silencePenalty / totalW.coerceAtLeast(1f)
        val meanOnset = if (onsetCount > 0) onsetSum / onsetCount else 0f

        // Небольшой штраф, если первая строка поставлена поверх чистого вступления или после уже идущего вокала
        val firstS = vocal.first().timeSec
        val introPenalty = if (firstS >= 1.5f) {
            val preVocal = meanInterval(pref, frameSec, 0f, firstS)
            max(0f, preVocal - 0.28f) * min(firstS, 15f) * 0.03f
        } else 0f

        val score = meanHit - 0.65f * meanLeak + 0.14f * meanOnset - introPenalty
        return LineEvalResult(score, meanHit)
    }

    private fun buildShiftedLines(
        origLines: List<LyricLine>,
        shiftSec: Float,
        trackDur: Float
    ): List<LyricLine> {
        val out = ArrayList<LyricLine>(origLines.size)
        for (line in origLines) {
            if (line.timeSec < 0f) continue
            val t = line.timeSec + shiftSec
            if (t in 0f..(trackDur - 0.3f)) {
                out.add(LyricLine(timeSec = t, text = line.text, isInstrumental = line.isInstrumental))
            }
        }
        return out
    }

    private fun buildAffineLines(
        vocal: List<LyricLine>,
        t0: Float,
        alpha: Float,
        s0: Float,
        trackDur: Float
    ): List<LyricLine> {
        val out = ArrayList<LyricLine>(vocal.size + 4)
        var lastT = -1f
        var lastEstEnd = -1f
        for (i in vocal.indices) {
            val t = s0 + (vocal[i].timeSec - t0) * alpha
            if (t < 0f) continue
            if (t > trackDur - 0.35f) break
            if (lastT >= 0f && (t - lastEstEnd) >= 5.0f) {
                out.add(
                    LyricLine(
                        timeSec = (lastEstEnd + 0.5f).coerceAtMost(t - 0.8f),
                        text = "♪",
                        isInstrumental = true
                    )
                )
            }
            out.add(LyricLine(timeSec = t, text = vocal[i].text, isInstrumental = false))
            lastT = t
            val nextRawGap = if (i + 1 < vocal.size) (vocal[i + 1].timeSec - vocal[i].timeSec) * alpha else 2.8f
            val estDur = nextRawGap.coerceIn(1.2f, 4.2f)
            lastEstEnd = t + estDur
        }
        return out
    }

    private fun runRigidShiftOnly(
        lines: List<LyricLine>,
        pref: DoubleArray,
        frameSec: Float,
        trackDur: Float
    ): List<LyricLine>? {
        val origEval = evaluateLineAlignment(lines, pref, frameSec, trackDur)
        val origFitCount = lines.count { !it.isInstrumental && it.timeSec in 0f..(trackDur - 0.5f) }
        if (origFitCount < 3) return null

        var bestShift = 0f
        var bestEval = origEval
        var s = -10.0f
        while (s <= 10.001f) {
            if (abs(s) >= 0.45f) {
                val cand = buildShiftedLines(lines, s, trackDur)
                val fitCount = cand.count { !it.isInstrumental }
                if (fitCount >= max(3, (origFitCount * 0.75f).toInt())) {
                    val ev = evaluateLineAlignment(cand, pref, frameSec, trackDur)
                    if (ev.score > bestEval.score) {
                        bestEval = ev
                        bestShift = s
                    }
                }
            }
            s += 0.20f
        }
        if (abs(bestShift) < 0.45f) return null

        // Точная доводка сдвига шагом 0.05с
        val lo = (bestShift - 0.25f).coerceAtLeast(-10.0f)
        val hi = (bestShift + 0.25f).coerceAtMost(10.0f)
        var rShift = lo
        var refinedShift = bestShift
        var refinedEval = bestEval
        while (rShift <= hi + 0.001f) {
            val cand = buildShiftedLines(lines, rShift, trackDur)
            val fitCount = cand.count { !it.isInstrumental }
            if (fitCount >= max(3, (origFitCount * 0.75f).toInt())) {
                val ev = evaluateLineAlignment(cand, pref, frameSec, trackDur)
                if (ev.score > refinedEval.score) {
                    refinedEval = ev
                    refinedShift = rShift
                }
            }
            rShift += 0.05f
        }

        if (abs(refinedShift) >= 0.45f &&
            refinedEval.score >= origEval.score + 0.08f &&
            refinedEval.hit >= origEval.hit + 0.06f
        ) {
            return buildShiftedLines(lines, refinedShift, trackDur).sortedBy { it.timeSec }
        }
        return null
    }

    private fun runRigidAffineSearch(
        vocal: List<LyricLine>,
        pref: DoubleArray,
        frameSec: Float,
        trackDur: Float,
        minAlpha: Float,
        maxAlpha: Float,
        priorAlpha: Float
    ): Pair<List<LyricLine>, LineEvalResult>? {
        if (vocal.size < 4) return null
        val t0 = vocal.first().timeSec
        val maxS0 = min(45f, trackDur * 0.40f)
        var bestAlpha = priorAlpha.coerceIn(minAlpha, maxAlpha)
        var bestS0 = (t0 * bestAlpha).coerceIn(0f, maxS0)
        var bestObj = Float.NEGATIVE_INFINITY
        var bestLines = emptyList<LyricLine>()
        var bestEval = LineEvalResult(Float.NEGATIVE_INFINITY, 0f)

        var alpha = minAlpha
        while (alpha <= maxAlpha + 0.001f) {
            val priorPenalty = 0.045f * abs(ln((alpha / priorAlpha).coerceIn(0.25f, 4.0f)))
            var s0 = 0f
            while (s0 <= maxS0 + 0.001f) {
                val cand = buildAffineLines(vocal, t0, alpha, s0, trackDur)
                val vCount = cand.count { !it.isInstrumental }
                if (vCount >= 4) {
                    val ev = evaluateLineAlignment(cand, pref, frameSec, trackDur)
                    val covRatio = vCount.toFloat() / vocal.size.toFloat()
                    val obj = ev.score - priorPenalty + covRatio * 0.06f
                    if (obj > bestObj) {
                        bestObj = obj
                        bestAlpha = alpha
                        bestS0 = s0
                        bestLines = cand
                        bestEval = ev
                    }
                }
                s0 += 0.30f
            }
            alpha += 0.02f
        }
        if (bestLines.isEmpty()) return null

        // Точная доводка (alpha ± 0.02 шагом 0.005, s0 ± 0.30 шагом 0.05)
        val aLo = (bestAlpha - 0.02f).coerceAtLeast(minAlpha)
        val aHi = (bestAlpha + 0.02f).coerceAtMost(maxAlpha)
        val sLo = (bestS0 - 0.30f).coerceAtLeast(0f)
        val sHi = (bestS0 + 0.30f).coerceAtMost(maxS0)
        var rAlpha = aLo
        while (rAlpha <= aHi + 0.0001f) {
            val priorPenalty = 0.045f * abs(ln((rAlpha / priorAlpha).coerceIn(0.25f, 4.0f)))
            var rS0 = sLo
            while (rS0 <= sHi + 0.001f) {
                val cand = buildAffineLines(vocal, t0, rAlpha, rS0, trackDur)
                val vCount = cand.count { !it.isInstrumental }
                if (vCount >= 4) {
                    val ev = evaluateLineAlignment(cand, pref, frameSec, trackDur)
                    val covRatio = vCount.toFloat() / vocal.size.toFloat()
                    val obj = ev.score - priorPenalty + covRatio * 0.06f
                    if (obj > bestObj) {
                        bestObj = obj
                        bestLines = cand
                        bestEval = ev
                    }
                }
                rS0 += 0.05f
            }
            rAlpha += 0.005f
        }

        return if (bestLines.isNotEmpty()) bestLines.sortedBy { it.timeSec } to bestEval else null
    }

    /**
     * Выравнивание LRC по реальной огибающей вокала:
     * - Обычные треки: ТОЛЬКО жёсткий сдвиг ±10с (никогда не растягивает темп и не режет куплеты).
     * - Модифицированные/клубные/alreadyRescaled: сначала глобальное аффинное выравнивание (сохраняет ритм),
     *   затем эластичный ДП по реальным строфам (только при реальных дропах/паузах), и выбор лучшего с порогом качества.
     */
    internal fun alignSyncedLyricsToProfile(
        lines: List<LyricLine>,
        profile: AudioVocalProfile,
        tempoProfile: YandexMusicApi.LyricsTempoProfile,
        alreadyRescaled: Boolean = false
    ): List<LyricLine>? {
        val nFrames = profile.vocalProb.size
        if (nFrames < 200 || profile.durationSec < 20f || profile.dynamicContrast < 0.22f) return null

        val vocalIndices = ArrayList<Int>(lines.size)
        for (i in lines.indices) {
            if (!lines[i].isInstrumental && lines[i].text.isNotBlank() && lines[i].timeSec >= 0f) {
                vocalIndices.add(i)
            }
        }
        if (vocalIndices.size < 4) return null

        val pref = buildPrefixSum(profile.vocalProb)
        val trackDur = profile.durationSec
        val isModified = tempoProfile.kind != YandexMusicApi.LyricsTempoKind.NORMAL || tempoProfile.hasClubIntro

        // Путь 1: обычный трек без модификации темпа — ТОЛЬКО жёсткий сдвиг ±10с
        if (!isModified && !alreadyRescaled) {
            return runRigidShiftOnly(lines, pref, profile.frameSec, trackDur)
        }

        // Путь 2: ремиксы, slowed/ultra-slow/sped-up, клубные интро или уже отмасштабированный LRC
        val vocal = vocalIndices.map { lines[it] }
        val priorAlpha = if (alreadyRescaled) {
            1.0f
        } else {
            (1.0 / tempoProfile.kind.defaultSpeedRatio).toFloat().coerceIn(0.68f, 1.96f)
        }
        val minAlpha = if (alreadyRescaled) 0.78f else 0.68f
        val maxAlpha = if (alreadyRescaled) 1.28f else 1.96f

        val origEval = evaluateLineAlignment(lines, pref, profile.frameSec, trackDur)
        val affineResult = runRigidAffineSearch(vocal, pref, profile.frameSec, trackDur, minAlpha, maxAlpha, priorAlpha)

        val estDur = FloatArray(vocal.size) { i ->
            val nextGap = if (i + 1 < vocal.size) vocal[i + 1].timeSec - vocal[i].timeSec else 99f
            if (nextGap in 0.4f..4.5f) {
                nextGap.coerceIn(1.2f, 4.4f)
            } else {
                (1.3f + vocal[i].text.length * 0.052f).coerceIn(1.6f, 4.2f)
            }
        }

        // Режем ТОЛЬКО по настоящим инструментальным маркерам и паузам (без искусственного деления по 8–10 строк!)
        val stanzas = ArrayList<Stanza>()
        var sStart = 0
        for (i in 1 until vocal.size) {
            val prevOrigIdx = vocalIndices[i - 1]
            val curOrigIdx = vocalIndices[i]
            val hadInstrumentalBetween = (prevOrigIdx + 1 until curOrigIdx).any { lines[it].isInstrumental }
            val lineGap = vocal[i].timeSec - vocal[i - 1].timeSec
            val splitThreshold = max(3.6f, estDur[i - 1] * 1.85f)
            if (hadInstrumentalBetween || lineGap >= splitThreshold) {
                val lastIdx = i - 1
                val startSec = vocal[sStart].timeSec
                val spanSec = ((vocal[lastIdx].timeSec - startSec) + estDur[lastIdx]).coerceAtLeast(1.8f)
                val gapBefore = if (stanzas.isEmpty()) {
                    startSec
                } else {
                    val prev = stanzas.last()
                    val prevEnd = vocal[prev.lastVocalIdx].timeSec + estDur[prev.lastVocalIdx]
                    (startSec - prevEnd).coerceAtLeast(0.4f)
                }
                stanzas.add(Stanza(sStart, lastIdx, startSec, spanSec, gapBefore))
                sStart = i
            }
        }
        run {
            val lastIdx = vocal.lastIndex
            val startSec = vocal[sStart].timeSec
            val spanSec = ((vocal[lastIdx].timeSec - startSec) + estDur[lastIdx]).coerceAtLeast(1.8f)
            val gapBefore = if (stanzas.isEmpty()) {
                startSec
            } else {
                val prev = stanzas.last()
                val prevEnd = vocal[prev.lastVocalIdx].timeSec + estDur[prev.lastVocalIdx]
                (startSec - prevEnd).coerceAtLeast(0.4f)
            }
            stanzas.add(Stanza(sStart, lastIdx, startSec, spanSec, gapBefore))
        }

        val dpResult: Pair<List<LyricLine>, LineEvalResult>? = if (stanzas.size >= 2) {
            runStanzaElasticDp(
                vocal = vocal,
                stanzas = stanzas,
                pref = pref,
                profile = profile,
                tempoProfile = tempoProfile,
                minAlpha = minAlpha,
                maxAlpha = maxAlpha,
                priorAlpha = priorAlpha,
                alreadyRescaled = alreadyRescaled
            )
        } else null

        val chosen: Pair<List<LyricLine>, LineEvalResult>? = when {
            dpResult != null && affineResult != null -> {
                if (dpResult.second.score >= affineResult.second.score + 0.055f) dpResult else affineResult
            }
            dpResult != null -> dpResult
            else -> affineResult
        }

        val best = chosen ?: return null
        return if (alreadyRescaled) {
            if (best.second.score >= origEval.score + 0.04f && best.second.hit >= origEval.hit + 0.03f) {
                best.first
            } else null
        } else {
            if (best.second.score >= origEval.score + 0.02f || (origEval.hit < 0.35f && best.second.hit > origEval.hit + 0.05f)) {
                best.first
            } else null
        }
    }

    private fun runStanzaElasticDp(
        vocal: List<LyricLine>,
        stanzas: List<Stanza>,
        pref: DoubleArray,
        profile: AudioVocalProfile,
        tempoProfile: YandexMusicApi.LyricsTempoProfile,
        minAlpha: Float,
        maxAlpha: Float,
        priorAlpha: Float,
        alreadyRescaled: Boolean
    ): Pair<List<LyricLine>, LineEvalResult>? {
        val gridStep = 0.30f
        val maxGrid = ((profile.durationSec / gridStep).toInt()).coerceAtLeast(2)
        val trackDur = profile.durationSec
        val mTotal = stanzas.size

        var bestObjective = Float.NEGATIVE_INFINITY
        var bestAlpha = priorAlpha
        var bestStarts = FloatArray(0)
        var bestCount = 0

        val stepAlpha = 0.04f
        val numAlphas = (((maxAlpha - minAlpha) / stepAlpha).roundToInt()).coerceAtLeast(1)

        for (aIdx in 0..numAlphas) {
            val alpha = minAlpha + aIdx * stepAlpha
            val durs = FloatArray(mTotal) { (stanzas[it].origSpanSec * alpha).coerceAtLeast(1.2f) }
            val expGaps = FloatArray(mTotal) { stanzas[it].origGapBeforeSec * alpha }

            var fitCount = 0
            var minAccum = 0f
            for (m in 0 until mTotal) {
                val needGap = if (m == 0) 0f else max(0.15f, expGaps[m] * 0.30f)
                if (minAccum + needGap + durs[m] <= trackDur - 0.8f) {
                    minAccum += needGap + durs[m]
                    fitCount++
                } else {
                    break
                }
            }
            if (fitCount < 1) continue

            val suffixMin = FloatArray(fitCount + 1)
            for (m in fitCount - 1 downTo 0) {
                val gapMin = if (m == fitCount - 1) 0f else max(0.15f, expGaps[m + 1] * 0.30f)
                suffixMin[m] = durs[m] + gapMin + suffixMin[m + 1]
            }

            val dp = Array(fitCount) { FloatArray(maxGrid) { Float.NEGATIVE_INFINITY } }
            val back = Array(fitCount) { IntArray(maxGrid) { -1 } }

            val d0 = durs[0]
            val maxS0 = min(60f, (trackDur - suffixMin[0]).coerceAtLeast(0f))
            val maxG0 = ((maxS0 / gridStep).toInt()).coerceIn(0, maxGrid - 1)
            val expIntro = stanzas[0].origStartSec * alpha
            val introPenaltyWeight = if (alreadyRescaled || (tempoProfile.kind == YandexMusicApi.LyricsTempoKind.NORMAL && !tempoProfile.hasClubIntro)) {
                0.18f
            } else {
                0.025f
            }
            for (g in 0..maxG0) {
                val s0 = g * gridStep
                val vMean = meanInterval(pref, profile.frameSec, s0, s0 + d0)
                val introVocal = if (s0 >= 0.6f) meanInterval(pref, profile.frameSec, 0f, s0) else 0f
                val introBalance = if (s0 >= 0.6f) (0.30f - introVocal) * min(s0, 24f) else 0f
                val onset = onsetStrength(pref, profile.frameSec, s0)
                val introAnchorPenalty = abs(s0 - expIntro) * introPenaltyWeight
                dp[0][g] = vMean * d0 + 0.55f * introBalance + onset * 1.8f - introAnchorPenalty
            }

            for (m in 1 until fitCount) {
                val dPrev = durs[m - 1]
                val dCur = durs[m]
                val expGap = expGaps[m]
                val minGap = max(0.15f, expGap * 0.30f)
                val maxGap = max(expGap * 2.4f, expGap + 48f)
                val remAfterCur = suffixMin[m] - dCur

                val maxGCur = (((trackDur - dCur - remAfterCur).coerceAtLeast(0f) / gridStep).toInt())
                    .coerceIn(0, maxGrid - 1)

                for (gCur in 0..maxGCur) {
                    val sCur = gCur * gridStep
                    val minPrevS = max(0f, sCur - dPrev - maxGap)
                    val maxPrevS = sCur - dPrev - minGap
                    if (maxPrevS < 0f) continue

                    val gPrevLo = ((minPrevS / gridStep).toInt()).coerceIn(0, maxGrid - 1)
                    val gPrevHi = ((maxPrevS / gridStep).toInt()).coerceIn(gPrevLo, maxGrid - 1)

                    var bestVal = Float.NEGATIVE_INFINITY
                    var bestPrev = -1
                    for (gPrev in gPrevLo..gPrevHi) {
                        val prevScore = dp[m - 1][gPrev]
                        if (prevScore <= -1e8f) continue
                        val ePrev = gPrev * gridStep + dPrev
                        val actGap = sCur - ePrev
                        val gapVocal = meanInterval(pref, profile.frameSec, ePrev, sCur)
                        val pauseBonus = if (actGap >= 2.0f) {
                            (0.26f - gapVocal) * min(actGap, 24f) * 0.34f
                        } else 0f
                        val gapElasticPenalty = abs(actGap - expGap) * (0.065f + 0.26f * gapVocal)
                        val cand = prevScore + pauseBonus - gapElasticPenalty
                        if (cand > bestVal) {
                            bestVal = cand
                            bestPrev = gPrev
                        }
                    }

                    if (bestPrev >= 0) {
                        val vCur = meanInterval(pref, profile.frameSec, sCur, sCur + dCur)
                        val onset = onsetStrength(pref, profile.frameSec, sCur)
                        dp[m][gCur] = bestVal + vCur * dCur + onset * 0.9f
                        back[m][gCur] = bestPrev
                    }
                }
            }

            for (k in fitCount downTo 1) {
                var bestEndG = -1
                var bestEndScore = Float.NEGATIVE_INFINITY
                for (g in 0 until maxGrid) {
                    if (dp[k - 1][g] > bestEndScore) {
                        bestEndScore = dp[k - 1][g]
                        bestEndG = g
                    }
                }
                if (bestEndG < 0 || bestEndScore <= -1e8f) continue

                val starts = FloatArray(k)
                var curG = bestEndG
                var valid = true
                for (m in k - 1 downTo 0) {
                    starts[m] = curG * gridStep
                    if (m > 0) {
                        val prevG = back[m][curG]
                        if (prevG < 0) {
                            valid = false
                            break
                        }
                        curG = prevG
                    }
                }
                if (!valid) continue

                val tailMean = meanInterval(pref, profile.frameSec, starts[k - 1], starts[k - 1] + durs[k - 1])
                if (k > 1 && tailMean < 0.26f) continue

                var totalVocalDur = 0f
                var vocalHitSum = 0f
                var leakSum = 0f
                var boundaryContrastSum = 0f
                var strongCoverage = 0
                for (m in 0 until k) {
                    val sM = starts[m]
                    val dM = durs[m]
                    val eM = sM + dM
                    val vMean = meanInterval(pref, profile.frameSec, sM, eM)
                    totalVocalDur += dM
                    vocalHitSum += vMean * dM
                    if (vMean >= 0.42f) {
                        strongCoverage++
                    }
                    val prevBound = if (m > 0) starts[m - 1] + durs[m - 1] else max(0f, sM - 6.0f)
                    val nextBound = if (m + 1 < k) starts[m + 1] else min(trackDur, eM + 6.0f)
                    val preStart = max(prevBound, sM - min(6.0f, dM * 0.65f))
                    val postEnd = min(nextBound, eM + min(8.0f, dM * 0.85f))
                    if (sM > preStart + 0.35f) {
                        val preV = meanInterval(pref, profile.frameSec, preStart, sM)
                        leakSum += preV * ((sM - preStart) / dM)
                        boundaryContrastSum += (vMean - preV)
                    }
                    if (postEnd > eM + 0.35f) {
                        val postV = meanInterval(pref, profile.frameSec, eM, postEnd)
                        leakSum += postV * ((postEnd - eM) / dM)
                        boundaryContrastSum += (vMean - postV)
                    }
                }
                val meanVocalWeighted = vocalHitSum / totalVocalDur.coerceAtLeast(1f)
                val meanLeak = leakSum / k
                val meanContrast = boundaryContrastSum / (k * 2f)
                val priorPenalty = 0.065f * abs(ln((alpha / priorAlpha).coerceIn(0.25f, 4.0f)))
                val coverageBonus = strongCoverage * 0.025f
                val obj = meanVocalWeighted - 0.55f * meanLeak + 0.16f * meanContrast - priorPenalty + coverageBonus

                if (obj > bestObjective) {
                    bestObjective = obj
                    bestAlpha = alpha
                    bestStarts = starts
                    bestCount = k
                }
                break
            }
        }

        if (bestCount == 0 || bestStarts.isEmpty()) return null

        val refinedStarts = bestStarts.copyOf()
        for (m in 0 until bestCount) {
            val d = (stanzas[m].origSpanSec * bestAlpha).coerceAtLeast(1.2f)
            val lo = max(
                if (m == 0) 0f else refinedStarts[m - 1] + (stanzas[m - 1].origSpanSec * bestAlpha) + 0.15f,
                bestStarts[m] - 0.40f
            )
            val hi = min(
                if (m + 1 < bestCount) bestStarts[m + 1] - d - 0.15f else trackDur - d,
                bestStarts[m] + 0.40f
            )
            if (hi <= lo) continue
            var bestLocalS = refinedStarts[m].coerceIn(lo, hi)
            var bestLocalVal = Float.NEGATIVE_INFINITY
            var cand = lo
            while (cand <= hi + 0.001f) {
                val sc = meanInterval(pref, profile.frameSec, cand, cand + d) +
                    onsetStrength(pref, profile.frameSec, cand) * 0.22f
                if (sc > bestLocalVal) {
                    bestLocalVal = sc
                    bestLocalS = cand
                }
                cand += 0.10f
            }
            refinedStarts[m] = bestLocalS
        }

        val aligned = ArrayList<LyricLine>(vocal.size + bestCount)
        for (m in 0 until bestCount) {
            val st = stanzas[m]
            val stStart = refinedStarts[m]
            for (vIdx in st.firstVocalIdx..st.lastVocalIdx) {
                val line = vocal[vIdx]
                val t = (stStart + (line.timeSec - st.origStartSec) * bestAlpha)
                    .coerceIn(0f, (trackDur - 0.3f).coerceAtLeast(0f))
                aligned.add(LyricLine(timeSec = t, text = line.text, isInstrumental = false))
            }
            if (m + 1 < bestCount) {
                val stEnd = stStart + st.origSpanSec * bestAlpha
                val gapToNext = refinedStarts[m + 1] - stEnd
                if (gapToNext >= 4.8f) {
                    aligned.add(
                        LyricLine(
                            timeSec = (stEnd + 0.5f).coerceAtMost(refinedStarts[m + 1] - 0.8f),
                            text = "♪",
                            isInstrumental = true
                        )
                    )
                }
            }
        }

        if (aligned.count { !it.isInstrumental } < 3) return null
        val sorted = aligned.sortedBy { it.timeSec }
        return sorted to evaluateLineAlignment(sorted, pref, profile.frameSec, trackDur)
    }

    /**
     * Выравнивание обычного текста без таймкодов по реальным вокальным «островам» трека
     * с пропуском вступления, инструментальных дропов и автоматической вставкой «♪».
     */
    internal fun alignPlainTextToProfile(
        plainText: String,
        profile: AudioVocalProfile
    ): List<LyricLine>? {
        val n = profile.vocalProb.size
        if (n < 150 || profile.durationSec < 20f || profile.dynamicContrast < 0.20f) return null

        val rawLines = plainText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("[") && it != "♪" && it != "♫" }
        if (rawLines.size < 4) return null

        val enterThresh = 0.25f
        val bridgeFrames = (1.5f / profile.frameSec).roundToInt().coerceAtLeast(1)
        val minIslandFrames = (1.6f / profile.frameSec).roundToInt().coerceAtLeast(2)

        val active = BooleanArray(n) { profile.vocalProb[it] >= enterThresh }
        // Склеиваем короткие паузы (вдохи < 1.5с) внутри одного куплета
        var i = 0
        while (i < n) {
            if (!active[i]) {
                val gapStart = i
                while (i < n && !active[i]) i++
                val gapLen = i - gapStart
                if (gapStart > 0 && i < n && gapLen < bridgeFrames) {
                    for (k in gapStart until i) active[k] = true
                }
            } else {
                i++
            }
        }

        val islands = ArrayList<VocalIsland>()
        i = 0
        while (i < n) {
            if (active[i]) {
                val start = i
                while (i < n && active[i]) i++
                if (i - start >= minIslandFrames) {
                    islands.add(VocalIsland(start * profile.frameSec, i * profile.frameSec))
                }
            } else {
                i++
            }
        }
        if (islands.isEmpty()) return null

        val totalIslandDur = islands.sumOf { it.durationSec.toDouble() }.toFloat().coerceAtLeast(1f)
        val maxUsableLines = (totalIslandDur / 2.2f).toInt().coerceIn(4, rawLines.size)
        val usedLines = rawLines.take(maxUsableLines)
        val weights = FloatArray(usedLines.size) { idx ->
            (usedLines[idx].length.coerceIn(6, 72) / 22f).coerceIn(0.55f, 2.2f)
        }
        val totalWeight = weights.sum().coerceAtLeast(1f)

        val out = ArrayList<LyricLine>(usedLines.size + islands.size)
        var lineCursor = 0
        var consumedWeight = 0f

        for (islandIdx in islands.indices) {
            if (lineCursor >= usedLines.size) break
            val isl = islands[islandIdx]
            if (islandIdx > 0) {
                val prevEnd = islands[islandIdx - 1].endSec
                if (isl.startSec - prevEnd >= 4.5f) {
                    out.add(LyricLine(timeSec = prevEnd + 0.5f, text = "♪", isInstrumental = true))
                }
            }

            val targetCumWeight = if (islandIdx == islands.lastIndex) {
                totalWeight
            } else {
                val share = (isl.durationSec / totalIslandDur) * totalWeight
                consumedWeight + share
            }

            val islandStartCursor = lineCursor
            var islandW = 0f
            while (lineCursor < usedLines.size) {
                val nextW = weights[lineCursor]
                val keepHere = islandIdx == islands.lastIndex ||
                    lineCursor == islandStartCursor ||
                    (consumedWeight + islandW + nextW * 0.5f <= targetCumWeight)
                if (!keepHere) break
                islandW += nextW
                lineCursor++
            }
            consumedWeight += islandW

            var tCursor = isl.startSec
            val secPerW = isl.durationSec / islandW.coerceAtLeast(0.5f)
            for (li in islandStartCursor until lineCursor) {
                out.add(LyricLine(timeSec = tCursor.coerceIn(0f, profile.durationSec - 0.3f), text = usedLines[li]))
                tCursor += weights[li] * secPerW
            }
        }

        return if (out.count { !it.isInstrumental } >= 3) out.sortedBy { it.timeSec } else null
    }

    internal fun formatAlignedLrc(lines: List<LyricLine>): String {
        val sb = StringBuilder()
        sb.append(WAVEFORM_ALIGNED_TAG).append('\n')
        for (line in lines) {
            val safeSec = line.timeSec.coerceAtLeast(0f)
            val mins = (safeSec / 60f).toInt()
            val rem = safeSec - mins * 60f
            val secs = rem.toInt()
            val cs = ((rem - secs) * 100f).roundToInt().coerceIn(0, 99)
            sb.append("[%02d:%02d.%02d] %s\n".format(Locale.US, mins, secs, cs, line.text))
        }
        return sb.toString().trim()
    }

    suspend fun autoAlignTrackLyrics(
        context: Context,
        track: TrackItem,
        rawLyrics: String,
        parsedSnapshot: List<LyricLine>,
        wasOriginallySynced: Boolean,
        offlineFile: File?,
        yandexToken: String
    ): String? = withContext(Dispatchers.IO) {
        if (!shouldAutoAlign(track, rawLyrics)) return@withContext null

        var tempAudioFile: File? = null
        try {
            val profileRaw: AudioVocalProfile? = when {
                track.source == MusicSource.LOCAL && track.sourceMeta.isNotBlank() -> {
                    extractTrackVocalProfile(context, localUri = track.sourceMeta, audioFile = null)
                }
                offlineFile != null && offlineFile.exists() && offlineFile.length() > 24 * 1024L -> {
                    extractTrackVocalProfile(context, localUri = "", audioFile = offlineFile)
                }
                else -> {
                    val streamUrl = MusicSourceRouter.resolveStreamUrlWithFallback(
                        track = track,
                        quality = StreamQuality.ECONOMY_128,
                        yandexToken = yandexToken,
                        prewarm = false
                    ) ?: return@withContext null
                    val tmp = File(context.cacheDir, "wf_align_${System.currentTimeMillis()}.audio")
                    tempAudioFile = tmp
                    if (!AudioLyricsGenerator.downloadAudioForAnalysis(streamUrl, tmp)) {
                        return@withContext null
                    }
                    extractTrackVocalProfile(context, localUri = "", audioFile = tmp)
                }
            }
            val profile = profileRaw ?: return@withContext null

            val tempoProfile = YandexMusicApi.detectLyricsTempoProfile(track.title, track.artist)
            val alreadyRescaled = rawLyrics.contains(RESCALED_LRC_TAG, ignoreCase = true) ||
                rawLyrics.contains(EXACT_LRC_TAG, ignoreCase = true)
            val alignedLines = if (wasOriginallySynced && parsedSnapshot.size >= 4) {
                alignSyncedLyricsToProfile(parsedSnapshot, profile, tempoProfile, alreadyRescaled = alreadyRescaled)
            } else {
                val cleanPlain = rawLyrics
                    .replace(Regex("""\[[^\]]*]"""), "")
                    .lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                alignPlainTextToProfile(cleanPlain, profile)
            } ?: return@withContext null

            formatAlignedLrc(alignedLines)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } finally {
            try {
                tempAudioFile?.let { if (it.exists()) it.delete() }
            } catch (_: Throwable) {}
        }
    }

    private suspend fun extractTrackVocalProfile(
        context: Context,
        localUri: String,
        audioFile: File?,
        maxAnalyzeSec: Int = 340
    ): AudioVocalProfile? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val targetRate = 8_000
        val samplesPerFrame = 800 // 0.10s per frame
        val maxFrames = maxAnalyzeSec * 10
        val midVocalRms = FloatArray(maxFrames)
        val sideVocalRms = FloatArray(maxFrames)
        val bassRms = FloatArray(maxFrames)

        try {
            if (localUri.isNotBlank()) {
                extractor.setDataSource(context, Uri.parse(localUri), null)
            } else if (audioFile != null && audioFile.exists()) {
                extractor.setDataSource(audioFile.absolutePath)
            } else {
                return null
            }

            var audioTrackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(audioTrackIdx)

            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            } else 44_100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 2

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bassLp = SimpleBiquad.lowPass(targetRate.toFloat(), 170f)
            val vMidHp = SimpleBiquad.highPass(targetRate.toFloat(), 310f)
            val vMidLp = SimpleBiquad.lowPass(targetRate.toFloat(), 3100f)
            val vMidEq = SimpleBiquad.peakingEq(targetRate.toFloat(), 1850f, 4.5f, 1.0f)
            val vSideHp = SimpleBiquad.highPass(targetRate.toFloat(), 310f)
            val vSideLp = SimpleBiquad.lowPass(targetRate.toFloat(), 3100f)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var resamplePhase = 0.0
            var frameCount = 0
            var frameSampleAcc = 0
            var sumSqMid = 0.0
            var sumSqSide = 0.0
            var sumSqBass = 0.0
            var sawStereoSide = false

            while (!outputDone && frameCount < maxFrames) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sz = extractor.readSampleData(inBuf, 0)
                            if (sz < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 8_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = codec.outputFormat
                        if (nf.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                        }
                        if (nf.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val sb = outBuf.asShortBuffer()
                            val frames = sb.remaining() / srcChannels
                            val step = srcRate.toDouble() / targetRate.toDouble()
                            var fIdx = 0
                            while (fIdx < frames && frameCount < maxFrames) {
                                val base = fIdx * srcChannels
                                val mid: Float
                                val side: Float
                                if (srcChannels >= 2) {
                                    val l = sb.get(base).toFloat()
                                    val r = sb.get(base + 1).toFloat()
                                    mid = (l + r) * 0.5f
                                    side = (l - r) * 0.5f
                                    if (abs(side) > 40f) sawStereoSide = true
                                } else {
                                    mid = sb.get(base).toFloat()
                                    side = 0f
                                }
                                resamplePhase += 1.0
                                if (resamplePhase >= step) {
                                    resamplePhase -= step
                                    val bVal = bassLp.process(mid)
                                    val vm = vMidEq.process(vMidLp.process(vMidHp.process(mid)))
                                    val vs = vSideLp.process(vSideHp.process(side))
                                    sumSqBass += (bVal * bVal).toDouble()
                                    sumSqMid += (vm * vm).toDouble()
                                    sumSqSide += (vs * vs).toDouble()
                                    frameSampleAcc++
                                    if (frameSampleAcc >= samplesPerFrame) {
                                        val inv = 1.0 / frameSampleAcc
                                        midVocalRms[frameCount] = sqrt(sumSqMid * inv).toFloat()
                                        sideVocalRms[frameCount] = sqrt(sumSqSide * inv).toFloat()
                                        bassRms[frameCount] = sqrt(sumSqBass * inv).toFloat()
                                        frameCount++
                                        frameSampleAcc = 0
                                        sumSqBass = 0.0
                                        sumSqMid = 0.0
                                        sumSqSide = 0.0
                                    }
                                }
                                fIdx++
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone) outputDone = true
                    }
                }
            }

            if (frameCount < 100) return null
            return buildNormalizedVocalCurve(
                midVocalRms = midVocalRms.copyOf(frameCount),
                sideVocalRms = sideVocalRms.copyOf(frameCount),
                bassRms = bassRms.copyOf(frameCount),
                hasStereoSide = sawStereoSide,
                frameSec = 0.10f
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }
}
