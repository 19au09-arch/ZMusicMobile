package com.zmusic.mobile.player

import android.content.Context
import com.zmusic.mobile.network.YandexMusicApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale

/**
 * Контекстный переводчик текстов песен на русский язык:
 * - Дедупликация повторяющихся строк (припевов/хуков) для скорости и целостности смысла;
 * - Батчевый перевод с маркерами ⟪N⟫ (сохраняет контекст соседних строк и точное 1:1 выравнивание);
 * - Автоматический fallback на построчный Google GTX и MyMemory при несовпадении разбиения;
 * - Дисковый кэш с отпечатком содержимого (при перегенерации ИИ-текста кэш сам обновляется).
 */
object LyricsTranslator {

    private val cyrillicRegex = Regex("[а-яА-ЯёЁ]")
    private val ukrainianOnlyRegex = Regex("[іїєґІЇЄҐ]")
    private val letterRegex = Regex("\\p{L}")
    private val markerStripRegex = Regex("""(?:⟪|<<|\[\[)\s*\d+\s*(?:⟫|>>|\]\])\s*""")
    private val markerLineRegex = Regex("""^\s*(?:⟪|<<|\[\[)\s*(\d+)\s*(?:⟫|>>|\]\])\s*(.*)$""")
    private val multiSpaceRegex = Regex("""\s{2,}""")

    private const val BATCH_SIZE = 14

    private fun cacheDir(context: Context): File =
        File(context.filesDir, "translated_lyrics_v1").apply { if (!exists()) mkdirs() }

    private fun cacheFileFor(context: Context, trackId: String): File {
        val safe = trackId.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(96)
        return File(cacheDir(context), "$safe.json")
    }

    internal fun computeLinesFingerprint(lines: List<String>): String {
        var h1 = 1125899906842597L
        for (line in lines) {
            val t = line.trim()
            for (ch in t) {
                h1 = h1 * 31L + ch.code.toLong()
            }
            h1 = h1 * 31L + 10L
        }
        return "${lines.size}_${java.lang.Long.toUnsignedString(h1, 16)}"
    }

    internal fun needsRussianTranslation(lines: List<String>): Boolean {
        var totalLetters = 0
        var nonRussianLetters = 0
        var hasUkSpecific = false
        for (raw in lines) {
            val t = raw.trim()
            if (t.isEmpty() || t == "♪") continue
            if (ukrainianOnlyRegex.containsMatchIn(t)) {
                hasUkSpecific = true
            }
            for (ch in t) {
                if (ch.isLetter()) {
                    totalLetters++
                    val s = ch.toString()
                    if (!cyrillicRegex.matches(s)) {
                        nonRussianLetters++
                    }
                }
            }
        }
        if (totalLetters == 0) return false
        return hasUkSpecific || (nonRussianLetters.toDouble() / totalLetters.toDouble()) >= 0.20
    }

    /**
     * Выделяет уникальные непустые строки, содержащие буквы (припевы переводятся один раз).
     * В массиве индексов `-1` означает строку без текста (например `♪` или пустую).
     */
    internal fun extractUniqueTranslatableLines(lines: List<String>): Pair<List<String>, IntArray> {
        val unique = ArrayList<String>()
        val lookup = HashMap<String, Int>()
        val map = IntArray(lines.size) { -1 }

        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() || !letterRegex.containsMatchIn(trimmed)) {
                map[i] = -1
                continue
            }
            val key = trimmed.lowercase(Locale.ROOT)
            val existing = lookup[key]
            if (existing != null) {
                map[i] = existing
            } else {
                val newIdx = unique.size
                unique.add(trimmed)
                lookup[key] = newIdx
                map[i] = newIdx
            }
        }
        return unique to map
    }

    internal fun cleanTranslatedLyricLine(raw: String): String {
        return raw
            .replace(markerStripRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
    }

    /**
     * Чисто-Kotlin парсер ответа Google Translate `client=gtx` (`[[["перевод","ориг",...],...]]`).
     * Не зависит от `org.json`, поэтому гарантированно работает в локальных JVM юнит-тестах.
     */
    internal fun parseGoogleGtxResponse(json: String): String {
        val trimmed = json.trim()
        if (!trimmed.startsWith("[")) return ""
        val sb = StringBuilder()
        var i = 0
        val n = trimmed.length

        // Пропускаем открывающую '[' внешнего массива
        i++
        while (i < n && trimmed[i].isWhitespace()) i++
        if (i >= n || trimmed[i] != '[') return ""
        i++ // вход во второй уровень (массив сегментов)

        while (i < n) {
            while (i < n && (trimmed[i].isWhitespace() || trimmed[i] == ',')) i++
            if (i >= n || trimmed[i] == ']') break
            if (trimmed[i] != '[') {
                i = skipJsonValue(trimmed, i)
                continue
            }
            i++ // вход в сегмент ["translated", "original", ...]
            while (i < n && trimmed[i].isWhitespace()) i++
            if (i < n && trimmed[i] == '"') {
                val (piece, nextIdx) = readJsonString(trimmed, i)
                sb.append(piece)
                i = nextIdx
            }
            // Пропускаем оставшиеся поля до закрывающей ']' сегмента
            var depth = 1
            while (i < n && depth > 0) {
                when (trimmed[i]) {
                    '"' -> i = readJsonString(trimmed, i).second
                    '[' -> { depth++; i++ }
                    ']' -> { depth--; i++ }
                    else -> i++
                }
            }
        }
        return sb.toString()
    }

    private fun skipJsonValue(s: String, start: Int): Int {
        var i = start
        val n = s.length
        if (i >= n) return n
        return when (s[i]) {
            '"' -> readJsonString(s, i).second
            '[', '{' -> {
                var depth = 0
                while (i < n) {
                    when (s[i]) {
                        '"' -> i = readJsonString(s, i).second
                        '[', '{' -> { depth++; i++ }
                        ']', '}' -> {
                            depth--
                            i++
                            if (depth <= 0) return i
                        }
                        else -> i++
                    }
                }
                i
            }
            else -> {
                while (i < n && s[i] != ',' && s[i] != ']' && s[i] != '}' && !s[i].isWhitespace()) i++
                i
            }
        }
    }

    private fun readJsonString(s: String, quoteIdx: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = quoteIdx + 1
        val n = s.length
        while (i < n) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < n) {
                val esc = s[i + 1]
                when (esc) {
                    '"' -> { sb.append('"'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    'f' -> { sb.append('\u000C'); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < n) {
                            val hex = s.substring(i + 2, i + 6)
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                            } else {
                                sb.append(esc); i += 2
                            }
                        } else {
                            sb.append(esc); i += 2
                        }
                    }
                    else -> { sb.append(esc); i += 2 }
                }
            } else if (ch == '"') {
                return sb.toString() to (i + 1)
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString() to n
    }

    private fun readCache(context: Context, trackId: String, fingerprint: String, expectedSize: Int): List<String>? {
        val f = cacheFileFor(context, trackId)
        if (!f.exists() || f.length() < 10L) return null
        return try {
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            if (obj.optString("fp") != fingerprint) return null
            val arr = obj.optJSONArray("lines") ?: return null
            if (arr.length() != expectedSize) return null
            List(expectedSize) { idx -> arr.optString(idx, "") }
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeCache(context: Context, trackId: String, fingerprint: String, translated: List<String>) {
        try {
            val arr = JSONArray()
            translated.forEach { arr.put(it) }
            val obj = JSONObject()
                .put("fp", fingerprint)
                .put("lines", arr)
            cacheFileFor(context, trackId).writeText(obj.toString(), Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    private fun requestGtx(query: String): String {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ru&dt=t&q=$enc"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Android 14; Mobile) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36")
            .get()
            .build()
        return YandexMusicApi.okHttpClient.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) return@use ""
            val body = resp.body?.string().orEmpty()
            parseGoogleGtxResponse(body)
        }
    }

    private fun requestMyMemory(line: String): String {
        return try {
            val enc = URLEncoder.encode(line, "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$enc&langpair=en|ru"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "ZMusicMobile/4.4")
                .get()
                .build()
            YandexMusicApi.okHttpClient.newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) return@use ""
                val root = JSONObject(resp.body?.string().orEmpty())
                val tr = root.optJSONObject("responseData")?.optString("translatedText").orEmpty()
                if (tr.contains("MYMEMORY WARNING", ignoreCase = true)) "" else tr
            }
        } catch (_: Throwable) {
            ""
        }
    }

    private fun translateBatch(batch: List<String>): List<String> {
        val markedPayload = batch.mapIndexed { idx, line -> "⟪$idx⟫ $line" }.joinToString("\n")
        val gtxOut = try {
            requestGtx(markedPayload)
        } catch (_: Throwable) {
            ""
        }
        val parsed = MutableList(batch.size) { "" }
        if (gtxOut.isNotBlank()) {
            val outLines = gtxOut.lines()
            var matched = 0
            for (rawLine in outLines) {
                val m = markerLineRegex.matchEntire(rawLine)
                if (m != null) {
                    val idx = m.groupValues[1].toIntOrNull()
                    if (idx != null && idx in parsed.indices) {
                        val cleaned = cleanTranslatedLyricLine(m.groupValues[2])
                        if (cleaned.isNotBlank()) {
                            parsed[idx] = cleaned
                            matched++
                        }
                    }
                }
            }
            if (matched < batch.size && outLines.size == batch.size) {
                for (i in batch.indices) {
                    if (parsed[i].isBlank()) {
                        parsed[i] = cleanTranslatedLyricLine(outLines[i])
                    }
                }
            }
        }

        // Построчный fallback (Google GTX -> MyMemory) для строк, где маркеры разъехались
        for (i in batch.indices) {
            if (parsed[i].isBlank()) {
                val singleGtx = try {
                    cleanTranslatedLyricLine(requestGtx(batch[i]))
                } catch (_: Throwable) {
                    ""
                }
                parsed[i] = singleGtx.ifBlank {
                    cleanTranslatedLyricLine(requestMyMemory(batch[i]))
                }
            }
        }
        return parsed
    }

    suspend fun translateLyricsToRussian(
        context: Context,
        trackId: String,
        lines: List<String>
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (lines.isEmpty()) return@withContext Result.success(emptyList())
        val fingerprint = computeLinesFingerprint(lines)
        readCache(context, trackId, fingerprint, lines.size)?.let {
            return@withContext Result.success(it)
        }

        if (!needsRussianTranslation(lines)) {
            return@withContext Result.success(lines.map { "" })
        }

        try {
            val (uniqueLines, indexMap) = extractUniqueTranslatableLines(lines)
            if (uniqueLines.isEmpty()) {
                return@withContext Result.success(lines.map { "" })
            }

            val translatedUnique = ArrayList<String>(uniqueLines.size)
            var offset = 0
            while (offset < uniqueLines.size) {
                val end = minOf(uniqueLines.size, offset + BATCH_SIZE)
                val chunk = uniqueLines.subList(offset, end)
                translatedUnique.addAll(translateBatch(chunk))
                offset = end
            }

            val hasAnyTranslation = translatedUnique.any { it.isNotBlank() }
            if (!hasAnyTranslation) {
                return@withContext Result.failure(IllegalStateException("Сервис перевода сейчас недоступен"))
            }

            val mapped = List(lines.size) { i ->
                val uIdx = indexMap[i]
                if (uIdx < 0) "" else {
                    val tr = translatedUnique.getOrNull(uIdx).orEmpty()
                    if (tr.equals(lines[i].trim(), ignoreCase = true)) "" else tr
                }
            }
            writeCache(context, trackId, fingerprint, mapped)
            Result.success(mapped)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
