package com.zmusic.mobile.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.StreamQuality
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.network.MusicSourceRouter
import com.zmusic.mobile.network.YandexMusicApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * ИИ-распознаватель синхронизированного LRC-текста v4 напрямую из аудиопотока трека:
 * 1) Авто-компенсация темпа для Slowed / Ultra Slowed / Sped Up / Nightcore треков, чтобы ASR слышал естественный голос;
 * 2) Студийная изоляция вокала (Center-channel Mid/Side gating + 2nd-order Biquad HPF 185 Гц + Anti-Mud + LPF 4600 Гц + Presence EQ +4.8 дБ @ 2200 Гц);
 * 3) Поддержка локальных файлов (`content://` / `file://`), офлайн-кэша и стримов без подмены поиском текста в сети;
 * 4) Сегментация по долинам энергии, плавная подача PCM в SpeechRecognizer (1600Б/24мс, ~2x realtime) и автоматический липкий fallback на on-device ASR.
 */
object AudioLyricsGenerator {

    private val cyrillicCheck = Regex("[а-яА-ЯёЁ]")
    private val ukrainianCheck = Regex("[іїєґІЇЄҐ]")
    private val latinCheck = Regex("[a-zA-Z]")
    private val lrcTimestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:([.:])(\d{1,3}))?]""")
    private val clauseBreakWords = setOf("и", "но", "а", "что", "или", "где", "когда", "and", "but", "when", "that", "or", "if", "so")
    private val hallucinationPhrases = listOf(
        "субтитры создавал",
        "редактор субтитров",
        "спасибо за просмотр",
        "продолжение следует",
        "подписывайтесь на канал",
        "субтитры сделал",
        "dimatorzok",
        "amara.org",
        "[музыка]",
        "музыка",
        "applause",
        "аплодисменты",
        "subscribe",
        "thanks for watching"
    )

    private class DecodedVocalPair(
        val vocalPcm: ShortArray,
        val monoMidPcm: ShortArray
    )

    private class BiquadFilter(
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
            fun highPass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f): BiquadFilter {
                val w0 = (2.0 * PI * freqHz / sampleRate)
                val cosW = cos(w0)
                val sinW = sin(w0)
                val alpha = sinW / (2.0 * q)
                val a0 = 1.0 + alpha
                val b0 = ((1.0 + cosW) * 0.5) / a0
                val b1 = -(1.0 + cosW) / a0
                val b2 = ((1.0 + cosW) * 0.5) / a0
                val a1 = (-2.0 * cosW) / a0
                val a2 = (1.0 - alpha) / a0
                return BiquadFilter(b0.toFloat(), b1.toFloat(), b2.toFloat(), a1.toFloat(), a2.toFloat())
            }

            fun lowPass(sampleRate: Float, freqHz: Float, q: Float = 0.7071f): BiquadFilter {
                val w0 = (2.0 * PI * freqHz / sampleRate)
                val cosW = cos(w0)
                val sinW = sin(w0)
                val alpha = sinW / (2.0 * q)
                val a0 = 1.0 + alpha
                val b0 = ((1.0 - cosW) * 0.5) / a0
                val b1 = (1.0 - cosW) / a0
                val b2 = ((1.0 - cosW) * 0.5) / a0
                val a1 = (-2.0 * cosW) / a0
                val a2 = (1.0 - alpha) / a0
                return BiquadFilter(b0.toFloat(), b1.toFloat(), b2.toFloat(), a1.toFloat(), a2.toFloat())
            }

            fun peakingEq(sampleRate: Float, freqHz: Float, gainDb: Float, q: Float = 1.0f): BiquadFilter {
                val aAmp = Math.pow(10.0, gainDb / 40.0)
                val w0 = (2.0 * PI * freqHz / sampleRate)
                val cosW = cos(w0)
                val sinW = sin(w0)
                val alpha = sinW / (2.0 * q)
                val a0 = 1.0 + alpha / aAmp
                val b0 = (1.0 + alpha * aAmp) / a0
                val b1 = (-2.0 * cosW) / a0
                val b2 = (1.0 - alpha * aAmp) / a0
                val a1 = (-2.0 * cosW) / a0
                val a2 = (1.0 - alpha / aAmp) / a0
                return BiquadFilter(b0.toFloat(), b1.toFloat(), b2.toFloat(), a1.toFloat(), a2.toFloat())
            }
        }
    }

    private fun cacheDirV4(context: Context): File =
        File(context.filesDir, "generated_lyrics_v4").apply { if (!exists()) mkdirs() }

    private fun safeTrackFileName(trackId: String): String =
        trackId.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(96) + ".lrc"

    private fun cacheFileFor(context: Context, trackId: String): File =
        File(cacheDirV4(context), safeTrackFileName(trackId))

    fun readCachedGeneratedLyrics(context: Context, trackId: String): String? {
        val f = File(cacheDirV4(context), safeTrackFileName(trackId))
        if (f.exists() && f.length() >= 16L) {
            val txt = try { f.readText(Charsets.UTF_8).trim() } catch (_: Throwable) { "" }
            if (txt.length > 15) return txt
        }
        return null
    }

    fun detectDefaultLangTag(track: TrackItem): String {
        val combined = "${track.artist} ${track.title}"
        return when {
            ukrainianCheck.containsMatchIn(combined) -> "uk-UA"
            cyrillicCheck.containsMatchIn(combined) -> "ru-RU"
            else -> "en-US"
        }
    }

    internal fun rescaleLrcByTempoFactor(lrc: String, tempoFactor: Double): String {
        if (!tempoFactor.isFinite() || tempoFactor <= 0.25 || tempoFactor >= 4.0) return lrc
        if (abs(tempoFactor - 1.0) <= 0.02) return lrc
        return lrc.lines().joinToString("\n") { line ->
            lrcTimestampRegex.replace(line) { m ->
                val min = m.groupValues[1].toIntOrNull() ?: 0
                val sec = m.groupValues[2].toIntOrNull() ?: 0
                val fracRaw = m.groupValues[4]
                val fracSec = when (fracRaw.length) {
                    0 -> 0.0
                    1 -> (fracRaw.toIntOrNull() ?: 0) / 10.0
                    2 -> (fracRaw.toIntOrNull() ?: 0) / 100.0
                    else -> (fracRaw.take(3).toIntOrNull() ?: 0) / 1000.0
                }
                val totalSec = (min * 60.0 + sec + fracSec) * tempoFactor
                "[${formatLrcTime(totalSec)}]"
            }
        }
    }

    internal fun collapseRepeatedWords(text: String): String {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= 2) return words.joinToString(" ")
        val out = ArrayList<String>(words.size)
        var lastNorm = ""
        var runCount = 0
        for (w in words) {
            val norm = w.lowercase(Locale.ROOT).trim(',', '.', '!', '?', ';', ':')
            if (norm.isNotEmpty() && norm == lastNorm) {
                runCount++
                if (runCount <= 2) {
                    out.add(w)
                }
            } else {
                lastNorm = norm
                runCount = 1
                out.add(w)
            }
        }
        return out.joinToString(" ")
    }

    internal fun scoreAsrCandidate(text: String, langTag: String): Double {
        val cleaned = text.trim()
        if (cleaned.length < 2 || isHallucination(cleaned)) return -1000.0
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        val uniqueWords = words.map { it.lowercase(Locale.ROOT).trim(',', '.', '!', '?') }.filter { it.isNotEmpty() }.toSet()
        var letters = 0
        var scriptMatches = 0
        val expectCyrillic = langTag.startsWith("ru", ignoreCase = true) || langTag.startsWith("uk", ignoreCase = true)
        for (ch in cleaned) {
            if (ch.isLetter()) {
                letters++
                val s = ch.toString()
                val isCyr = cyrillicCheck.matches(s) || ukrainianCheck.matches(s)
                if ((expectCyrillic && isCyr) || (!expectCyrillic && latinCheck.matches(s))) {
                    scriptMatches++
                }
            }
        }
        val alphaRatio = letters.toDouble() / cleaned.length.coerceAtLeast(1).toDouble()
        val scriptRatio = if (letters > 0) scriptMatches.toDouble() / letters.toDouble() else 0.0
        return uniqueWords.size * 2.5 + words.size * 0.6 + alphaRatio * 3.0 + scriptRatio * 5.0
    }

    internal fun splitLongPhraseTimed(
        cleaned: String,
        startSec: Double,
        endSec: Double
    ): List<Pair<Double, String>> {
        val words = cleaned.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        if (words.size <= 8) return listOf(startSec to words.joinToString(" "))

        val chunks = ArrayList<List<String>>()
        var pos = 0
        while (pos < words.size) {
            val rem = words.size - pos
            if (rem <= 8) {
                chunks.add(words.subList(pos, words.size))
                break
            }
            var splitIdx = pos + 6
            // Ищем естественную границу фразы (запятая или союз) в окне 5..7 слов
            for (k in (pos + 4)..minOf(pos + 7, words.lastIndex)) {
                val prevEndsComma = k > pos && words[k - 1].let { it.endsWith(",") || it.endsWith(";") || it.endsWith("—") || it.endsWith("!") || it.endsWith("?") }
                val wordLow = words[k].lowercase(Locale.ROOT).trim(',', '.', '!', '?')
                if (prevEndsComma || wordLow in clauseBreakWords) {
                    splitIdx = k
                    break
                }
            }
            if (splitIdx <= pos + 1) splitIdx = minOf(pos + 6, words.size)
            chunks.add(words.subList(pos, splitIdx))
            pos = splitIdx
        }

        val totalWords = words.size.toDouble()
        val durSec = (endSec - startSec).coerceAtLeast(1.5)
        var consumed = 0
        return chunks.map { chunk ->
            val ts = startSec + durSec * (consumed.toDouble() / totalWords)
            consumed += chunk.size
            ts to chunk.joinToString(" ")
        }
    }

    private fun detectTempoCompensationFactor(title: String): Double {
        val low = title.lowercase(Locale.ROOT)
        return when {
            low.contains("ultra slow") || low.contains("super slow") || low.contains("extreme slow") ||
                low.contains("very slow") || low.contains("mega slow") ||
                low.contains("ультра слоу") || low.contains("супер слоу") -> 1.38
            low.contains("slowed") || Regex("""\bslow\b""").containsMatchIn(low) ||
                low.contains("слоу") || low.contains("daycore") -> 1.19
            low.contains("sped up") || low.contains("speed up") || low.contains("nightcore") ||
                low.contains("ускорен") || low.contains("спидап") -> 0.83
            else -> 1.0
        }
    }

    private fun isHallucination(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        return hallucinationPhrases.any { low.contains(it) }
    }

    suspend fun generateSyncedLyricsFromAudio(
        context: Context,
        track: TrackItem,
        offlineFile: File?,
        yandexToken: String,
        langTag: String,
        onProgress: (status: String, partialLrc: String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val tempoComp = detectTempoCompensationFactor(track.title)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@withContext Result.failure(
                UnsupportedOperationException("Прямое ИИ-распознавание из аудиопотока требует Android 13+")
            )
        }
        val (cloudAvailable, onDeviceAvailable) = withContext(Dispatchers.Main) {
            val cloud = try { SpeechRecognizer.isRecognitionAvailable(context) } catch (_: Throwable) { false }
            val onDev = try { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) } catch (_: Throwable) { false }
            cloud to onDev
        }
        if (!cloudAvailable && !onDeviceAvailable) {
            return@withContext Result.failure(
                IllegalStateException("Сервис распознавания речи (Speech Services) недоступен на устройстве")
            )
        }
        var preferOnDevice = !cloudAvailable && onDeviceAvailable

        val tempAudioFile = File(context.cacheDir, "ai_lrc_src_${System.currentTimeMillis()}.audio")
        try {
            val localUri = if (track.source == MusicSource.LOCAL && track.sourceMeta.isNotBlank()) {
                track.sourceMeta
            } else ""
            val sourceFile: File? = when {
                localUri.isNotBlank() -> {
                    onProgress("Читаем локальный аудиофайл...", "")
                    null
                }
                offlineFile != null && offlineFile.exists() && offlineFile.length() > 24 * 1024L -> {
                    onProgress("Читаем сохранённый аудиофайл...", "")
                    offlineFile
                }
                else -> {
                    onProgress("Загружаем аудиопоток для анализа вокала...", "")
                    val url = MusicSourceRouter.resolveStreamUrlWithFallback(
                        track = track,
                        quality = StreamQuality.BALANCED_192,
                        yandexToken = yandexToken,
                        prewarm = false
                    ) ?: return@withContext Result.failure(IllegalStateException("Не удалось получить аудиопоток трека"))

                    if (!downloadAudioForAnalysis(url, tempAudioFile)) {
                        return@withContext Result.failure(IllegalStateException("Не удалось загрузить аудиоданные для анализа"))
                    }
                    tempAudioFile
                }
            }

            if (!coroutineContext.isActive) return@withContext Result.failure(IllegalStateException("Отменено"))
            val tempoNote = when {
                tempoComp > 1.05 -> " (компенсация замедления ×${String.format(Locale.US, "%.2f", tempoComp)})"
                tempoComp < 0.95 -> " (компенсация ускорения ×${String.format(Locale.US, "%.2f", tempoComp)})"
                else -> ""
            }
            onProgress("Изолируем вокал и фильтруем бас$tempoNote...", "")

            val decoded = decodeToVocalEnhanced16kMonoPcm(
                context = context,
                file = sourceFile,
                localUri = localUri,
                maxDurationSec = 260,
                tempoComp = tempoComp
            )
            val vocalPcm = decoded.vocalPcm
            val monoMidPcm = decoded.monoMidPcm
            val sampleRate = 16_000
            if (vocalPcm.size < sampleRate * 3) {
                return@withContext Result.failure(IllegalStateException("Не удалось декодировать аудиодорожку"))
            }

            // Сегментация по долинам энергии (не режем слова посередине фразы!)
            val totalSamples = vocalPcm.size
            val minWinSamples = (sampleRate * 6.5).toInt()
            val maxWinSamples = (sampleRate * 11.5).toInt()
            val valleyBlock = (sampleRate * 0.20).toInt()
            val altLangTag = if (langTag.startsWith("ru", ignoreCase = true)) "en-US" else "ru-RU"
            val isMashup = YandexMusicApi.isMashupTrack(track.title, track.artist)
            val looksBilingual = latinCheck.containsMatchIn(track.title) && cyrillicCheck.containsMatchIn(track.artist) ||
                cyrillicCheck.containsMatchIn(track.title) && latinCheck.containsMatchIn(track.artist)

            val recognizedLines = ArrayList<String>()
            var lastRawPhrase = ""
            val overlapSamples = sampleRate * 1
            var offsetSamples = 0
            var estimatedWindows = maxOf(1, (totalSamples / (sampleRate * 8)))
            var winIdx = 0

            while (offsetSamples < totalSamples && coroutineContext.isActive) {
                val remaining = totalSamples - offsetSamples
                if (remaining < sampleRate * 2) break

                val endSamples = if (remaining <= maxWinSamples) {
                    totalSamples
                } else {
                    findLowestEnergyValley(
                        pcm = vocalPcm,
                        searchStart = offsetSamples + minWinSamples,
                        searchEnd = minOf(totalSamples - sampleRate, offsetSamples + maxWinSamples),
                        blockLen = valleyBlock
                    )
                }
                val len = (endSamples - offsetSamples).coerceAtLeast(1)
                winIdx++
                if (winIdx > estimatedWindows) estimatedWindows = winIdx

                val startRealSec = (offsetSamples.toDouble() / sampleRate.toDouble()) * tempoComp
                val endRealSec = (endSamples.toDouble() / sampleRate.toDouble()) * tempoComp
                val rms = computeRms(vocalPcm, offsetSamples, len)
                val midRms = computeRms(monoMidPcm, offsetSamples, len)

                // Пропускаем тихие интро/аутро и чистые бас-дропы без устойчивого вокала
                if (rms >= 280.0 || midRms >= 420.0) {
                    val pct = ((winIdx * 100) / estimatedWindows).coerceIn(5, 98)
                    onProgress(
                        "Распознаём вокал ($pct% • ${formatLrcTime(startRealSec)})...",
                        recognizedLines.joinToString("\n")
                    )

                    val primaryChunk = prepareNormalizedPaddedChunk(vocalPcm, offsetSamples, len, sampleRate)
                    var (rawText, usedOnDev) = recognizePcmChunkOnMain(
                        context = context,
                        pcmBytes = primaryChunk,
                        sampleRate = sampleRate,
                        langTag = langTag,
                        useOnDevice = preferOnDevice,
                        canFallbackOnDevice = onDeviceAvailable
                    )
                    if (usedOnDev) preferOnDevice = true

                    // 1 умный fallback-повтор для сильных вокальных окон (широкий mono mid-канал и при необходимости второй язык)
                    if (rawText.isBlank() && (rms >= 550.0 || midRms >= 680.0) && coroutineContext.isActive) {
                        val fallbackChunk = prepareNormalizedPaddedChunk(monoMidPcm, offsetSamples, len, sampleRate)
                        val fbRes = recognizePcmChunkOnMain(
                            context = context,
                            pcmBytes = fallbackChunk,
                            sampleRate = sampleRate,
                            langTag = langTag,
                            useOnDevice = preferOnDevice,
                            canFallbackOnDevice = onDeviceAvailable
                        )
                        rawText = fbRes.first
                        if (fbRes.second) preferOnDevice = true
                        if (rawText.isBlank() && (looksBilingual || isMashup || recognizedLines.isEmpty()) && coroutineContext.isActive) {
                            val altRes = recognizePcmChunkOnMain(
                                context = context,
                                pcmBytes = fallbackChunk,
                                sampleRate = sampleRate,
                                langTag = altLangTag,
                                useOnDevice = preferOnDevice,
                                canFallbackOnDevice = onDeviceAvailable
                            )
                            rawText = altRes.first
                            if (altRes.second) preferOnDevice = true
                        }
                    }

                    val rawCleaned = cleanRecognizedPhrase(rawText)
                    val cleaned = if (rawCleaned.isNotBlank() && lastRawPhrase.isNotBlank()) {
                        deduplicateOverlapWords(lastRawPhrase, rawCleaned)
                    } else rawCleaned

                    if (cleaned.length >= 2) {
                        lastRawPhrase = rawCleaned
                        val timedParts = splitLongPhraseTimed(cleaned, startRealSec, endRealSec)
                        for ((ts, textPart) in timedParts) {
                            recognizedLines.add("[${formatLrcTime(ts)}] $textPart")
                        }
                        onProgress(
                            "Распознаём вокал ($pct%)...",
                            recognizedLines.joinToString("\n")
                        )
                    }
                }
                if (endSamples >= totalSamples) break
                offsetSamples = (endSamples - overlapSamples).coerceAtLeast(offsetSamples + sampleRate * 4)
            }

            if (recognizedLines.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Разборчивый вокал не обнаружен (возможно, плотный бит или инструментал)")
                )
            }

            val finalLrc = recognizedLines.joinToString("\n")
            try {
                cacheFileFor(context, track.id).writeText(finalLrc, Charsets.UTF_8)
            } catch (e: CancellationException) { throw e } catch (_: Throwable) {}

            Result.success(finalLrc)
        } catch (e: CancellationException) { throw e } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            try {
                if (tempAudioFile.exists()) tempAudioFile.delete()
            } catch (e: CancellationException) { throw e } catch (_: Throwable) {}
        }
    }

    private fun cleanRecognizedPhrase(raw: String): String {
        val trimmed = collapseRepeatedWords(raw.trim().replace(Regex("\\s{2,}"), " "))
        if (trimmed.length < 2 || isHallucination(trimmed)) return ""
        return trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

    /**
     * Удаляет дублирующиеся пограничные слова (до 4 слов) между перекрывающимися 1-секундными окнами.
     */
    private fun deduplicateOverlapWords(prevLine: String, nextLine: String): String {
        val prevWords = prevLine.split(Regex("\\s+")).filter { it.isNotBlank() }
        val nextWords = nextLine.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (prevWords.isEmpty() || nextWords.isEmpty()) return nextLine
        val maxCheck = minOf(4, prevWords.size, nextWords.size)
        for (k in maxCheck downTo 1) {
            var match = true
            for (j in 0 until k) {
                val p = prevWords[prevWords.size - k + j].lowercase(Locale.ROOT).trim(',', '.', '!', '?')
                val n = nextWords[j].lowercase(Locale.ROOT).trim(',', '.', '!', '?')
                if (p != n) {
                    match = false
                    break
                }
            }
            if (match) {
                val rest = nextWords.drop(k).joinToString(" ").trim()
                return rest.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            }
        }
        return nextLine
    }

    private fun findLowestEnergyValley(
        pcm: ShortArray,
        searchStart: Int,
        searchEnd: Int,
        blockLen: Int
    ): Int {
        if (searchEnd <= searchStart + blockLen) return searchEnd.coerceIn(0, pcm.size)
        var bestPos = (searchStart + searchEnd) / 2
        var bestRms = Double.MAX_VALUE
        var pos = searchStart
        val step = (blockLen / 2).coerceAtLeast(160)
        while (pos + blockLen <= searchEnd) {
            val r = computeRms(pcm, pos, blockLen)
            if (r < bestRms) {
                bestRms = r
                bestPos = pos + blockLen / 2
            }
            pos += step
        }
        return bestPos.coerceIn(searchStart, searchEnd)
    }

    /**
     * Per-window AGC (нормализация RMS ~4200 + soft tanh limiter) + паддинг тишиной (350мс в начале, 650мс в конце),
     * чтобы системный VAD SpeechRecognizer идеально фиксировал начало и конец фразы!
     */
    private fun prepareNormalizedPaddedChunk(
        pcm: ShortArray,
        offset: Int,
        length: Int,
        sampleRate: Int
    ): ByteArray {
        val rms = computeRms(pcm, offset, length).coerceAtLeast(1.0)
        val gain = (4200.0 / rms).coerceIn(0.45, 7.5)
        val leadPadSamples = (sampleRate * 0.35).toInt()
        val trailPadSamples = (sampleRate * 0.65).toInt()
        val totalOutSamples = leadPadSamples + length + trailPadSamples
        val bb = ByteBuffer.allocate(totalOutSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
        val shortView = bb.asShortBuffer()

        // Ведущая тишина
        shortView.position(leadPadSamples)
        for (i in 0 until length) {
            val rawScaled = (pcm[offset + i].toDouble() * gain) / 29_500.0
            val limited = (tanh(rawScaled) * 29_500.0).toInt().coerceIn(-32000, 32000)
            shortView.put(limited.toShort())
        }
        return bb.array()
    }

    internal fun downloadAudioForAnalysis(url: String, outFile: File): Boolean {
        return try {
            val isM3u8 = url.lowercase().contains(".m3u8") || url.lowercase().contains("playlist.m3u8")
            if (isM3u8) {
                val (code, m3u8) = BypassChunkedDataSource.fetchGzipText(url, MusicSourceRouter.WEB_UA)
                if (code !in 200..299 || m3u8.isBlank()) return false
                val baseUri = try { java.net.URI(url) } catch (_: Exception) { null }
                val segUrls = m3u8.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.startsWith("#") }
                    .map { seg ->
                        if (seg.startsWith("http")) seg else baseUri?.resolve(seg)?.toString().orEmpty()
                    }
                    .filter { it.startsWith("http") }
                    .take(72)
                    .toList()
                if (segUrls.isEmpty()) return false

                FileOutputStream(outFile).use { fos ->
                    var totalBytes = 0L
                    for (seg in segUrls) {
                        if (totalBytes > 9_500_000L) break
                        val bytes = fetchRawUrlBytes(seg, maxBytes = 512 * 1024)
                        if (bytes != null && bytes.isNotEmpty()) {
                            fos.write(bytes)
                            totalBytes += bytes.size
                        }
                    }
                }
                outFile.exists() && outFile.length() > 32 * 1024L
            } else {
                val bytes = fetchRawUrlBytes(url, maxBytes = 8_500_000)
                if (bytes != null && bytes.size > 32 * 1024) {
                    outFile.writeBytes(bytes)
                    true
                } else false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun fetchRawUrlBytes(url: String, maxBytes: Int): ByteArray? {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MusicSourceRouter.WEB_UA)
                .header("Range", "bytes=0-${maxBytes - 1}")
                .get()
                .build()
            YandexMusicApi.okHttpClient.newCall(req).execute().use { resp ->
                if (resp.code in 200..299) {
                    val inp = resp.body?.byteStream()
                    if (inp != null) {
                        val bos = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (total < maxBytes) {
                            val n = inp.read(buf, 0, minOf(buf.size, maxBytes - total))
                            if (n <= 0) break
                            bos.write(buf, 0, n)
                            total += n
                        }
                        if (bos.size() > 12 * 1024) return bos.toByteArray()
                    }
                }
            }
        } catch (_: Throwable) {}

        return try {
            val bos = ByteArrayOutputStream()
            var pos = 0L
            val step = 13_800L
            while (pos < maxBytes && pos < 3_800_000L) {
                val chunk = BypassChunkedDataSource.fetchSingleRangeChunk(url, MusicSourceRouter.WEB_UA, pos, pos + step - 1L)
                if (chunk.bytes.isEmpty()) break
                bos.write(chunk.bytes)
                pos += chunk.bytes.size
                if (chunk.totalLength in 1..pos) break
            }
            bos.toByteArray().takeIf { it.size > 12 * 1024 }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Аппаратное декодирование + студийная цепочка выделения вокала (два выхода: центр-изолированный `vocalPcm`
     * и чистый `monoMidPcm` для запасной попытки на широком стерео-вокале).
     */
    private fun decodeToVocalEnhanced16kMonoPcm(
        context: Context,
        file: File?,
        localUri: String,
        maxDurationSec: Int,
        tempoComp: Double
    ): DecodedVocalPair {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val targetRate = 16_000
        val maxTargetSamples = targetRate * maxDurationSec
        val outVocal = ShortArray(maxTargetSamples)
        val outMid = ShortArray(maxTargetSamples)
        var outCount = 0

        try {
            if (localUri.isNotBlank()) {
                extractor.setDataSource(context, Uri.parse(localUri), null)
            } else if (file != null && file.exists()) {
                extractor.setDataSource(file.absolutePath)
            } else {
                return DecodedVocalPair(ShortArray(0), ShortArray(0))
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
            if (audioTrackIdx < 0 || format == null) return DecodedVocalPair(ShortArray(0), ShortArray(0))
            extractor.selectTrack(audioTrackIdx)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return DecodedVocalPair(ShortArray(0), ShortArray(0))
            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var tryAgainAfterEos = 0
            var resamplePhase = 0.0

            // Две независимые студийные Biquad-цепочки v3 на 16 кГц (HPF 185 Гц -> Anti-Mud -2.5 дБ @ 320 Гц -> LPF 4600 Гц -> Presence +4.8 дБ @ 2200 Гц)
            val vHp = BiquadFilter.highPass(targetRate.toFloat(), 185f, 0.7071f)
            val vMud = BiquadFilter.peakingEq(targetRate.toFloat(), 320f, -2.5f, 1.1f)
            val vLp = BiquadFilter.lowPass(targetRate.toFloat(), 4600f, 0.7071f)
            val vEq = BiquadFilter.peakingEq(targetRate.toFloat(), 2200f, 4.8f, 0.95f)

            val mHp = BiquadFilter.highPass(targetRate.toFloat(), 185f, 0.7071f)
            val mMud = BiquadFilter.peakingEq(targetRate.toFloat(), 320f, -2.5f, 1.1f)
            val mLp = BiquadFilter.lowPass(targetRate.toFloat(), 4600f, 0.7071f)
            val mEq = BiquadFilter.peakingEq(targetRate.toFloat(), 2200f, 4.8f, 0.95f)

            var envMid = 120f
            var envSide = 60f

            while (!outputDone && outCount < maxTargetSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 8_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val shortBuf = outBuf.asShortBuffer()
                            val frames = shortBuf.remaining() / srcChannels
                            // Масштабируем шаг ресэмплинга на tempoComp (ускоряем slowed и замедляем sped up для ASR!)
                            val step = (srcRate.toDouble() / targetRate.toDouble()) * tempoComp

                            var fIdx = 0
                            while (fIdx < frames && outCount < maxTargetSamples) {
                                val basePos = fIdx * srcChannels
                                val mid: Float
                                val side: Float
                                if (srcChannels >= 2) {
                                    val l = shortBuf.get(basePos).toFloat()
                                    val r = shortBuf.get(basePos + 1).toFloat()
                                    mid = (l + r) * 0.5f
                                    side = (l - r) * 0.5f
                                } else {
                                    mid = shortBuf.get(basePos).toFloat()
                                    side = 0f
                                }
                                resamplePhase += 1.0
                                if (resamplePhase >= step) {
                                    resamplePhase -= step

                                    // 1) Центр-изолированный вокал (подавляет широкие синты/тарелки/реверб)
                                    val absM = kotlin.math.abs(mid)
                                    val absS = kotlin.math.abs(side)
                                    envMid = envMid * 0.96f + absM * 0.04f
                                    envSide = envSide * 0.96f + absS * 0.04f
                                    val centerGain = (envMid / (envMid + envSide * 1.20f + 1e-3f)).coerceIn(0.20f, 1.0f)
                                    val vocalFiltered = vEq.process(vLp.process(vMud.process(vHp.process(mid * centerGain)))) * 1.35f
                                    // Soft-knee tanh клиппер перкуссионных пиков (гасит резкие удары бочки и снэйра до ASR)
                                    val vocalSoft = (tanh(vocalFiltered / 18_500.0) * 18_500.0).toFloat()
                                    outVocal[outCount] = vocalSoft.coerceIn(-32000f, 32000f).toInt().toShort()

                                    // 2) Запасной чистый band-pass моно-микс (если вокал разнесён по стерео)
                                    val midFiltered = mEq.process(mLp.process(mMud.process(mHp.process(mid)))) * 1.25f
                                    val midSoft = (tanh(midFiltered / 18_500.0) * 18_500.0).toFloat()
                                    outMid[outCount] = midSoft.coerceIn(-32000f, 32000f).toInt().toShort()
                                    outCount++
                                }
                                fIdx++
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        tryAgainAfterEos = 0
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone) {
                            tryAgainAfterEos++
                            if (tryAgainAfterEos >= 12) outputDone = true
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }

        val finalVocal = if (outCount == outVocal.size) outVocal else outVocal.copyOf(outCount)
        val finalMid = if (outCount == outMid.size) outMid else outMid.copyOf(outCount)
        return DecodedVocalPair(finalVocal, finalMid)
    }

    private fun pickBestCandidate(candidates: List<String>?, fallbackPartial: String, langTag: String): String {
        val list = candidates.orEmpty()
            .map { collapseRepeatedWords(it.trim()) }
            .filter { it.isNotBlank() && !isHallucination(it) }
        val chosen = list.maxByOrNull { scoreAsrCandidate(it, langTag) }
        return chosen ?: collapseRepeatedWords(fallbackPartial.trim()).takeUnless { isHallucination(it) }.orEmpty()
    }

    private suspend fun recognizePcmChunkOnMain(
        context: Context,
        pcmBytes: ByteArray,
        sampleRate: Int,
        langTag: String,
        useOnDevice: Boolean = false,
        canFallbackOnDevice: Boolean = true
    ): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "" to false
        val pipe = try { ParcelFileDescriptor.createPipe() } catch (_: Throwable) { return "" to false }
        val readFd = pipe[0]
        val writeFd = pipe[1]
        val deferred = CompletableDeferred<String>()

        // Плавная подача пакетами 1600Б (~50мс аудио) каждые 24мс (~2x realtime): не переполняет буферы Android 13–15 ASR!
        val writerThread = Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { out ->
                    var off = 0
                    val block = 1600
                    while (off < pcmBytes.size && !deferred.isCompleted && !Thread.currentThread().isInterrupted) {
                        val n = minOf(block, pcmBytes.size - off)
                        out.write(pcmBytes, off, n)
                        off += n
                        try { Thread.sleep(24L) } catch (_: InterruptedException) { break }
                    }
                    out.flush()
                }
            } catch (_: Throwable) {
                try { writeFd.close() } catch (_: Throwable) {}
            }
        }
        writerThread.isDaemon = true
        writerThread.start()

        var recognizer: SpeechRecognizer? = null
        try {
            withContext(Dispatchers.Main) {
                val sr = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context.applicationContext)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                }
                recognizer = sr
                var latestPartial = ""
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}

                    override fun onPartialResults(partialResults: Bundle?) {
                        val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty().trim()
                        if (p.isNotBlank() && !isHallucination(p)) latestPartial = p
                    }

                    override fun onResults(results: Bundle?) {
                        val best = pickBestCandidate(
                            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION),
                            latestPartial,
                            langTag
                        )
                        if (!deferred.isCompleted) deferred.complete(best)
                    }

                    override fun onError(error: Int) {
                        val safePartial = latestPartial.takeUnless { isHallucination(it) }.orEmpty()
                        if (!deferred.isCompleted) deferred.complete(safePartial)
                    }
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
                }
                sr.startListening(intent)
            }

            val result = withTimeoutOrNull(9_500L) { deferred.await() }.orEmpty()
            if (result.isBlank() && !useOnDevice && canFallbackOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val fb = recognizePcmChunkOnMain(
                    context = context,
                    pcmBytes = pcmBytes,
                    sampleRate = sampleRate,
                    langTag = langTag,
                    useOnDevice = true,
                    canFallbackOnDevice = false
                )
                return if (fb.first.isNotBlank()) fb.first to true else "" to false
            }
            return result to useOnDevice
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return "" to false
        } finally {
            writerThread.interrupt()
            try { readFd.close() } catch (_: Throwable) {}
            withContext(NonCancellable + Dispatchers.Main) {
                try { recognizer?.cancel() } catch (_: Throwable) {}
                try { recognizer?.destroy() } catch (_: Throwable) {}
            }
        }
    }

    private fun computeRms(samples: ShortArray, offset: Int, length: Int): Double {
        if (length <= 0) return 0.0
        var sumSq = 0.0
        val step = 4
        var count = 0
        var i = offset
        val end = minOf(samples.size, offset + length)
        while (i < end) {
            val v = samples[i].toDouble()
            sumSq += v * v
            count++
            i += step
        }
        return if (count > 0) sqrt(sumSq / count) else 0.0
    }

    private fun formatLrcTime(sec: Double): String {
        val safe = sec.coerceAtLeast(0.0)
        val m = (safe / 60.0).toInt()
        val rem = safe - m * 60.0
        val s = rem.toInt()
        val cs = ((rem - s) * 100.0).roundToInt().coerceIn(0, 99)
        return String.format(Locale.US, "%02d:%02d.%02d", m, s, cs)
    }
}
