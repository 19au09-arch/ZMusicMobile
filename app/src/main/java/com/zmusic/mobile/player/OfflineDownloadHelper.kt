package com.zmusic.mobile.player

import com.zmusic.mobile.model.StreamQuality
import java.io.File
import java.util.Locale

/**
 * Чистые утилиты офлайн-загрузки:
 * - Детект HTML/XML/JSON страниц ошибок вместо аудиофайла (чтобы не сохранять «битый MP3»);
 * - Валидация скачанного аудиофайла;
 * - Очистка осиротевших `*.part` файлов;
 * - Форматирование скорости загрузки и цепочка fallback-качества.
 */
internal object OfflineDownloadHelper {
    const val MIN_VALID_AUDIO_BYTES = 16L * 1024L

    private val errorPrefixes = listOf(
        "<!doctype",
        "<html",
        "<head",
        "<body",
        "<?xml",
        "{\"error\"",
        "{\"message\"",
        "{\"detail\""
    )

    fun isLikelyHtmlOrErrorPayload(headBytes: ByteArray, length: Int = headBytes.size): Boolean {
        val safeLen = length.coerceIn(0, headBytes.size)
        if (safeLen == 0) return false
        var start = 0
        // Пропускаем UTF-8 BOM (EF BB BF)
        if (safeLen >= 3 &&
            headBytes[0] == 0xEF.toByte() &&
            headBytes[1] == 0xBB.toByte() &&
            headBytes[2] == 0xBF.toByte()
        ) {
            start = 3
        }
        while (start < safeLen) {
            val b = headBytes[start].toInt() and 0xFF
            if (b == 0x20 || b == 0x09 || b == 0x0A || b == 0x0D) {
                start++
            } else {
                break
            }
        }
        if (start >= safeLen) return false
        val previewLen = (safeLen - start).coerceAtMost(48)
        val prefix = String(headBytes, start, previewLen, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
        return errorPrefixes.any { prefix.startsWith(it) }
    }

    fun isValidDownloadedAudioFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() <= MIN_VALID_AUDIO_BYTES) return false
        return try {
            val buf = ByteArray(96)
            val read = file.inputStream().use { inp -> inp.read(buf) }
            if (read <= 0) return false
            !isLikelyHtmlOrErrorPayload(buf, read)
        } catch (_: Throwable) {
            false
        }
    }

    fun cleanupOrphanPartFiles(offlineDir: File): Int {
        if (!offlineDir.exists() || !offlineDir.isDirectory) return 0
        val files = try { offlineDir.listFiles() } catch (_: Throwable) { null } ?: return 0
        var removed = 0
        for (f in files) {
            if (f.isFile && f.name.endsWith(".part", ignoreCase = true)) {
                if (try { f.delete() } catch (_: Throwable) { false }) {
                    removed++
                }
            }
        }
        return removed
    }

    fun formatTransferSpeed(bytesPerSec: Double): String {
        if (!bytesPerSec.isFinite() || bytesPerSec <= 1.0) return ""
        val kbPerSec = bytesPerSec / 1024.0
        return if (kbPerSec >= 1024.0) {
            String.format(Locale.US, "%.1f МБ/с", kbPerSec / 1024.0)
        } else {
            String.format(Locale.US, "%.0f КБ/с", kbPerSec.coerceAtLeast(1.0))
        }
    }

    fun computeDownloadQualityFallbackOrder(preferred: StreamQuality): List<StreamQuality> {
        return when (preferred) {
            StreamQuality.HIGH_320 -> listOf(
                StreamQuality.HIGH_320,
                StreamQuality.BALANCED_192,
                StreamQuality.ECONOMY_128
            )
            StreamQuality.BALANCED_192 -> listOf(
                StreamQuality.BALANCED_192,
                StreamQuality.ECONOMY_128,
                StreamQuality.HIGH_320
            )
            StreamQuality.ECONOMY_128 -> listOf(
                StreamQuality.ECONOMY_128,
                StreamQuality.BALANCED_192
            )
        }
    }
}
