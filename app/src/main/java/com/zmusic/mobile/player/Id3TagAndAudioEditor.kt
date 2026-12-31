package com.zmusic.mobile.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.zmusic.mobile.model.TrackItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin ID3v2.3 / ID3v2.4 reader & writer + lossless MPEG audio frame trimmer.
 * Zero external dependencies, zero `!!`.
 */
object Id3TagAndAudioEditor {

    data class ParsedId3Tags(
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val lyrics: String = "",
        val coverBytes: ByteArray? = null,
        val coverMime: String = "image/jpeg"
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ParsedId3Tags) return false
            if (title != other.title || artist != other.artist || album != other.album ||
                lyrics != other.lyrics || coverMime != other.coverMime
            ) return false
            return coverBytes.contentEquals(other.coverBytes)
        }

        override fun hashCode(): Int {
            var res = title.hashCode()
            res = 31 * res + artist.hashCode()
            res = 31 * res + album.hashCode()
            res = 31 * res + lyrics.hashCode()
            res = 31 * res + coverMime.hashCode()
            res = 31 * res + (coverBytes?.contentHashCode() ?: 0)
            return res
        }
    }

    private fun readSynchsafeInt(bytes: ByteArray, offset: Int): Int {
        if (offset + 3 >= bytes.size) return 0
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun readBigEndianInt(bytes: ByteArray, offset: Int): Int {
        if (offset + 3 >= bytes.size) return 0
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun writeSynchsafeInt(out: ByteArrayOutputStream, value: Int) {
        val v = value.coerceAtLeast(0)
        out.write((v ushr 21) and 0x7F)
        out.write((v ushr 14) and 0x7F)
        out.write((v ushr 7) and 0x7F)
        out.write(v and 0x7F)
    }

    private fun writeBigEndianInt(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    fun skipId3v2Offset(bytes: ByteArray): Int {
        if (bytes.size < 10) return 0
        if (bytes[0] != 'I'.code.toByte() ||
            bytes[1] != 'D'.code.toByte() ||
            bytes[2] != '3'.code.toByte()
        ) return 0
        val major = bytes[3].toInt() and 0xFF
        if (major !in 2..4) return 0
        val flags = bytes[5].toInt() and 0xFF
        val tagBodySize = readSynchsafeInt(bytes, 6)
        val footerSize = if ((flags and 0x10) != 0) 10 else 0
        return (10 + tagBodySize + footerSize).coerceIn(0, bytes.size)
    }

    fun stripTrailingId3v1EndOffset(bytes: ByteArray, minStart: Int): Int {
        if (bytes.size - minStart < 128) return bytes.size
        val off = bytes.size - 128
        return if (bytes[off] == 'T'.code.toByte() &&
            bytes[off + 1] == 'A'.code.toByte() &&
            bytes[off + 2] == 'G'.code.toByte()
        ) off else bytes.size
    }

    private fun decodeTextPayload(bytes: ByteArray, start: Int, length: Int, encoding: Int): String {
        if (length <= 0 || start < 0 || start >= bytes.size) return ""
        val end = min(bytes.size, start + length)
        val slice = bytes.copyOfRange(start, end)
        val raw = when (encoding) {
            1 -> {
                if (slice.size >= 2 && slice[0] == 0xFF.toByte() && slice[1] == 0xFE.toByte()) {
                    String(slice, 2, slice.size - 2, Charsets.UTF_16LE)
                } else if (slice.size >= 2 && slice[0] == 0xFE.toByte() && slice[1] == 0xFF.toByte()) {
                    String(slice, 2, slice.size - 2, Charsets.UTF_16BE)
                } else {
                    String(slice, Charsets.UTF_16)
                }
            }
            2 -> String(slice, Charsets.UTF_16BE)
            3 -> String(slice, Charsets.UTF_8)
            else -> {
                val hasCyrillicHighBytes = slice.any { (it.toInt() and 0xFF) >= 0xC0 }
                val charset = if (hasCyrillicHighBytes) {
                    try { Charset.forName("windows-1251") } catch (_: Throwable) { Charsets.ISO_8859_1 }
                } else {
                    Charsets.ISO_8859_1
                }
                String(slice, charset)
            }
        }
        return raw.trimEnd('\u0000').trim()
    }

    private fun findNullTerminator(bytes: ByteArray, from: Int, to: Int, wide: Boolean): Int {
        var i = from
        if (wide) {
            while (i + 1 < to) {
                if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) return i
                i += 2
            }
        } else {
            while (i < to) {
                if (bytes[i] == 0.toByte()) return i
                i++
            }
        }
        return -1
    }

    /**
     * Reads only the ID3v2 header & tag body from disk without loading the full audio file.
     */
    fun readId3v2Tags(file: File): ParsedId3Tags? {
        if (!file.exists() || !file.isFile || file.length() < 10L) return null
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(10)
                if (fis.read(header) != 10) return null
                if (header[0] != 'I'.code.toByte() ||
                    header[1] != 'D'.code.toByte() ||
                    header[2] != '3'.code.toByte()
                ) return null
                val bodySize = readSynchsafeInt(header, 6)
                // Guard against absurd/corrupted header sizes (max 12 MB tag)
                if (bodySize <= 0 || bodySize > 12 * 1024 * 1024) return null
                val full = ByteArray(10 + bodySize)
                System.arraycopy(header, 0, full, 0, 10)
                var readTotal = 0
                while (readTotal < bodySize) {
                    val n = fis.read(full, 10 + readTotal, bodySize - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                readId3v2Tags(full)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun readId3v2Tags(bytes: ByteArray): ParsedId3Tags? {
        if (bytes.size < 10) return null
        if (bytes[0] != 'I'.code.toByte() ||
            bytes[1] != 'D'.code.toByte() ||
            bytes[2] != '3'.code.toByte()
        ) return null
        val major = bytes[3].toInt() and 0xFF
        if (major !in 3..4) return null
        val flags = bytes[5].toInt() and 0xFF
        val tagSize = readSynchsafeInt(bytes, 6)
        val tagEnd = min(bytes.size, 10 + tagSize)
        var pos = 10

        // Skip extended header if present
        if ((flags and 0x40) != 0 && pos + 4 <= tagEnd) {
            val extSize = if (major == 4) readSynchsafeInt(bytes, pos) else readBigEndianInt(bytes, pos)
            pos += if (major == 4) extSize.coerceAtLeast(6) else (4 + extSize.coerceAtLeast(0))
        }

        var title = ""
        var artist = ""
        var album = ""
        var lyrics = ""
        var coverBytes: ByteArray? = null
        var coverMime = "image/jpeg"

        while (pos + 10 <= tagEnd) {
            if (bytes[pos] == 0.toByte()) break
            val frameId = String(bytes, pos, 4, Charsets.ISO_8859_1)
            if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break
            val frameSize = if (major == 4) readSynchsafeInt(bytes, pos + 4) else readBigEndianInt(bytes, pos + 4)
            if (frameSize <= 0) break
            val contentStart = pos + 10
            val contentEnd = contentStart + frameSize
            if (contentEnd > tagEnd) break

            val encoding = bytes[contentStart].toInt() and 0xFF
            when (frameId) {
                "TIT2" -> if (title.isBlank()) title = decodeTextPayload(bytes, contentStart + 1, frameSize - 1, encoding)
                "TPE1" -> if (artist.isBlank()) artist = decodeTextPayload(bytes, contentStart + 1, frameSize - 1, encoding)
                "TALB" -> if (album.isBlank()) album = decodeTextPayload(bytes, contentStart + 1, frameSize - 1, encoding)
                "USLT" -> {
                    if (lyrics.isBlank() && frameSize > 5) {
                        val isWide = encoding == 1 || encoding == 2
                        val descStart = contentStart + 4 // 1 enc + 3 lang
                        val term = findNullTerminator(bytes, descStart, contentEnd, isWide)
                        val textStart = if (term >= 0) term + if (isWide) 2 else 1 else descStart
                        lyrics = decodeTextPayload(bytes, textStart, contentEnd - textStart, encoding)
                    }
                }
                "APIC" -> {
                    if (coverBytes == null && frameSize > 4) {
                        val mimeStart = contentStart + 1
                        val mimeEnd = findNullTerminator(bytes, mimeStart, contentEnd, wide = false)
                        if (mimeEnd >= mimeStart && mimeEnd + 2 < contentEnd) {
                            val mime = String(bytes, mimeStart, mimeEnd - mimeStart, Charsets.ISO_8859_1)
                                .ifBlank { "image/jpeg" }
                            val descStart = mimeEnd + 2 // skip null + pictureType
                            val isWide = encoding == 1 || encoding == 2
                            val descEnd = findNullTerminator(bytes, descStart, contentEnd, isWide)
                            val imgStart = if (descEnd >= 0) descEnd + if (isWide) 2 else 1 else descStart
                            if (imgStart < contentEnd) {
                                coverMime = mime
                                coverBytes = bytes.copyOfRange(imgStart, contentEnd)
                            }
                        }
                    }
                }
            }
            pos = contentEnd
        }

        if (title.isEmpty() && artist.isEmpty() && album.isEmpty() && lyrics.isEmpty() && coverBytes == null) {
            return null
        }
        return ParsedId3Tags(title, artist, album, lyrics, coverBytes, coverMime)
    }

    private fun writeFrame(out: ByteArrayOutputStream, frameId: String, payload: ByteArray) {
        out.write(frameId.toByteArray(Charsets.ISO_8859_1), 0, 4)
        writeBigEndianInt(out, payload.size)
        out.write(0) // flag 1
        out.write(0) // flag 2
        out.write(payload)
    }

    private fun encodeUtf16LeBomFramePayload(text: String): ByteArray {
        val body = text.toByteArray(Charsets.UTF_16LE)
        val out = ByteArrayOutputStream(3 + body.size)
        out.write(0x01) // UTF-16 with BOM
        out.write(0xFF)
        out.write(0xFE)
        out.write(body)
        return out.toByteArray()
    }

    fun buildId3v23Tag(
        title: String,
        artist: String,
        album: String,
        lyrics: String = "",
        coverBytes: ByteArray? = null,
        coverMime: String = "image/jpeg"
    ): ByteArray {
        val frames = ByteArrayOutputStream()
        if (title.isNotBlank()) writeFrame(frames, "TIT2", encodeUtf16LeBomFramePayload(title.trim()))
        if (artist.isNotBlank()) writeFrame(frames, "TPE1", encodeUtf16LeBomFramePayload(artist.trim()))
        if (album.isNotBlank()) writeFrame(frames, "TALB", encodeUtf16LeBomFramePayload(album.trim()))
        if (lyrics.isNotBlank()) {
            val lyrBody = lyrics.toByteArray(Charsets.UTF_16LE)
            val uslt = ByteArrayOutputStream(11 + lyrBody.size)
            uslt.write(0x01) // UTF-16 with BOM
            uslt.write("rus".toByteArray(Charsets.ISO_8859_1), 0, 3)
            uslt.write(0xFF)
            uslt.write(0xFE)
            uslt.write(0x00)
            uslt.write(0x00) // empty descriptor terminator (UTF-16)
            uslt.write(0xFF)
            uslt.write(0xFE)
            uslt.write(lyrBody)
            writeFrame(frames, "USLT", uslt.toByteArray())
        }
        if (coverBytes != null && coverBytes.isNotEmpty()) {
            val safeMime = coverMime.ifBlank { "image/jpeg" }.toByteArray(Charsets.ISO_8859_1)
            val apic = ByteArrayOutputStream(safeMime.size + 4 + coverBytes.size)
            apic.write(0x00) // ISO-8859-1 for mime/description
            apic.write(safeMime)
            apic.write(0x00) // null terminator after mime
            apic.write(0x03) // Front cover
            apic.write(0x00) // empty description
            apic.write(coverBytes)
            writeFrame(frames, "APIC", apic.toByteArray())
        }
        val frameBytes = frames.toByteArray()
        val tag = ByteArrayOutputStream(10 + frameBytes.size)
        tag.write('I'.code)
        tag.write('D'.code)
        tag.write('3'.code)
        tag.write(3) // ID3v2.3
        tag.write(0)
        tag.write(0) // flags
        writeSynchsafeInt(tag, frameBytes.size)
        tag.write(frameBytes)
        return tag.toByteArray()
    }

    internal fun isNonMpegContainerHeader(bytes: ByteArray, offset: Int = 0, limit: Int = bytes.size): Boolean {
        val safeEnd = min(bytes.size, limit)
        if (offset < 0 || offset >= safeEnd) return false
        val avail = safeEnd - offset
        if (avail >= 8) {
            val box = String(bytes, offset + 4, 4, Charsets.ISO_8859_1)
            if (box == "ftyp" || box == "styp" || box == "moov" || box == "moof" ||
                box == "mdat" || box == "free" || box == "skip"
            ) {
                return true
            }
        }
        if (avail >= 4) {
            if (bytes[offset] == 0x1A.toByte() &&
                bytes[offset + 1] == 0x45.toByte() &&
                bytes[offset + 2] == 0xDF.toByte() &&
                bytes[offset + 3] == 0xA3.toByte()
            ) {
                return true
            }
            val magic = String(bytes, offset, 4, Charsets.ISO_8859_1)
            if (magic == "OggS" || magic == "fLaC" || magic == "RIFF") {
                return true
            }
        }
        return false
    }

    /**
     * Repairs an offline file that previously had an ID3v2 tag mistakenly prepended
     * to a non-MPEG container (MP4/M4A/fMP4/WebM/Ogg/FLAC/WAV), restoring byte-0 magic.
     * Returns true only when the file was corrupted and successfully repaired.
     */
    fun healCorruptedNonMpegOfflineFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 24L) return false
        val tmp = File(file.parentFile ?: return false, "${file.name}.healtmp")
        return try {
            val header = ByteArray(10)
            val headerRead = FileInputStream(file).use { fis -> fis.read(header) }
            if (headerRead < 10) return false
            if (header[0] != 'I'.code.toByte() ||
                header[1] != 'D'.code.toByte() ||
                header[2] != '3'.code.toByte()
            ) return false
            val major = header[3].toInt() and 0xFF
            if (major !in 2..4) return false
            val flags = header[5].toInt() and 0xFF
            val bodySize = readSynchsafeInt(header, 6)
            val audioStart = 10L + bodySize.toLong() + (if ((flags and 0x10) != 0) 10L else 0L)
            if (audioStart <= 10L || audioStart + 12L >= file.length()) return false

            val magic12 = ByteArray(12)
            val magicRead = java.io.RandomAccessFile(file, "r").use { raf ->
                raf.seek(audioStart)
                raf.read(magic12)
            }
            if (magicRead <= 0 || !isNonMpegContainerHeader(magic12, 0, magicRead)) {
                return false
            }

            java.io.RandomAccessFile(file, "r").use { raf ->
                raf.seek(audioStart)
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = raf.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            if (tmp.length() <= 0L) {
                try { tmp.delete() } catch (_: Throwable) {}
                return false
            }
            if (!tmp.renameTo(file)) {
                tmp.inputStream().use { inp ->
                    FileOutputStream(file).use { out ->
                        inp.copyTo(out)
                    }
                }
                try { tmp.delete() } catch (_: Throwable) {}
            }
            true
        } catch (_: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            false
        }
    }

    fun writeId3v23ToMp3Bytes(
        rawMp3Bytes: ByteArray,
        title: String,
        artist: String,
        album: String,
        lyrics: String = "",
        coverBytes: ByteArray? = null,
        coverMime: String = "image/jpeg"
    ): ByteArray {
        val audioStart = skipId3v2Offset(rawMp3Bytes)
        if (isNonMpegContainerHeader(rawMp3Bytes, audioStart)) {
            return if (audioStart > 0) {
                rawMp3Bytes.copyOfRange(audioStart, rawMp3Bytes.size)
            } else {
                rawMp3Bytes
            }
        }
        val audioEnd = stripTrailingId3v1EndOffset(rawMp3Bytes, audioStart)
        val tag = buildId3v23Tag(title, artist, album, lyrics, coverBytes, coverMime)
        val audioLen = max(0, audioEnd - audioStart)
        val out = ByteArray(tag.size + audioLen)
        System.arraycopy(tag, 0, out, 0, tag.size)
        if (audioLen > 0) {
            System.arraycopy(rawMp3Bytes, audioStart, out, tag.size, audioLen)
        }
        return out
    }

    fun writeId3v23ToMp3File(
        mp3File: File,
        title: String,
        artist: String,
        album: String,
        lyrics: String = "",
        coverBytes: ByteArray? = null,
        coverMime: String = "image/jpeg"
    ): Boolean {
        if (!mp3File.exists() || !mp3File.isFile) return false
        val head = ByteArray(16)
        val readCount = try {
            FileInputStream(mp3File).use { fis -> fis.read(head) }
        } catch (_: Throwable) {
            return false
        }
        if (readCount <= 0) return false
        if (isNonMpegContainerHeader(head, 0, readCount)) {
            return false
        }
        if (readCount >= 4 &&
            head[0] == 'I'.code.toByte() &&
            head[1] == 'D'.code.toByte() &&
            head[2] == '3'.code.toByte() &&
            (head[3].toInt() and 0xFF) in 2..4
        ) {
            if (healCorruptedNonMpegOfflineFile(mp3File)) {
                return false
            }
        }
        val tmp = File(mp3File.parentFile ?: return false, "${mp3File.name}.id3tmp")
        return try {
            val raw = mp3File.readBytes()
            val updated = writeId3v23ToMp3Bytes(raw, title, artist, album, lyrics, coverBytes, coverMime)
            FileOutputStream(tmp).use { it.write(updated) }
            if (!tmp.renameTo(mp3File)) {
                mp3File.writeBytes(updated)
                tmp.delete()
            }
            true
        } catch (_: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            false
        }
    }

    // --- Lossless MPEG Audio Frame Trimmer ---

    private val BITRATES_V1_L1 = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448, 0)
    private val BITRATES_V1_L2 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 0)
    private val BITRATES_V1_L3 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private val BITRATES_V2_L1 = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256, 0)
    private val BITRATES_V2_L23 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)

    private val SAMPLE_RATES_V1 = intArrayOf(44100, 48000, 32000)
    private val SAMPLE_RATES_V2 = intArrayOf(22050, 24000, 16000)
    private val SAMPLE_RATES_V25 = intArrayOf(11025, 12000, 8000)

    private fun parseMpegFrameSize(bytes: ByteArray, pos: Int, end: Int): Int {
        if (pos + 4 > end) return -1
        val b0 = bytes[pos].toInt() and 0xFF
        val b1 = bytes[pos + 1].toInt() and 0xFF
        val b2 = bytes[pos + 2].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return -1
        val versionBits = (b1 ushr 3) and 0x03 // 3=V1, 2=V2, 0=V2.5, 1=reserved
        val layerBits = (b1 ushr 1) and 0x03   // 3=L1, 2=L2, 1=L3, 0=reserved
        val bitrateIdx = (b2 ushr 4) and 0x0F
        val sampleRateIdx = (b2 ushr 2) and 0x03
        val padding = (b2 ushr 1) and 0x01
        if (versionBits == 1 || layerBits == 0 || bitrateIdx == 0 || bitrateIdx == 15 || sampleRateIdx == 3) {
            return -1
        }
        val isV1 = versionBits == 3
        val sampleRate = when (versionBits) {
            3 -> SAMPLE_RATES_V1[sampleRateIdx]
            2 -> SAMPLE_RATES_V2[sampleRateIdx]
            else -> SAMPLE_RATES_V25[sampleRateIdx]
        }
        val bitrateKbps = when {
            isV1 && layerBits == 3 -> BITRATES_V1_L1[bitrateIdx]
            isV1 && layerBits == 2 -> BITRATES_V1_L2[bitrateIdx]
            isV1 && layerBits == 1 -> BITRATES_V1_L3[bitrateIdx]
            !isV1 && layerBits == 3 -> BITRATES_V2_L1[bitrateIdx]
            else -> BITRATES_V2_L23[bitrateIdx]
        }
        if (bitrateKbps <= 0 || sampleRate <= 0) return -1
        val size = when (layerBits) {
            3 -> ((12 * bitrateKbps * 1000) / sampleRate + padding) * 4
            2 -> (144 * bitrateKbps * 1000) / sampleRate + padding
            else -> {
                val coef = if (isV1) 144 else 72
                (coef * bitrateKbps * 1000) / sampleRate + padding
            }
        }
        return if (size >= 24 && pos + size <= end) size else -1
    }

    private fun isXingOrInfoFrame(bytes: ByteArray, start: Int, frameSize: Int): Boolean {
        val searchEnd = min(bytes.size, start + min(frameSize, 64))
        for (i in (start + 4)..(searchEnd - 4)) {
            val c0 = bytes[i].toInt() and 0xFF
            val c1 = bytes[i + 1].toInt() and 0xFF
            val c2 = bytes[i + 2].toInt() and 0xFF
            val c3 = bytes[i + 3].toInt() and 0xFF
            val isXing = c0 == 'X'.code && c1 == 'i'.code && c2 == 'n'.code && c3 == 'g'.code
            val isInfo = c0 == 'I'.code && c1 == 'n'.code && c2 == 'f'.code && c3 == 'o'.code
            if (isXing || isInfo) return true
        }
        return false
    }

    fun trimMp3AudioPayload(
        rawMp3Bytes: ByteArray,
        startFraction: Float,
        endFraction: Float
    ): ByteArray {
        val sFrac = startFraction.coerceIn(0f, 0.98f)
        val eFrac = endFraction.coerceIn(sFrac + 0.01f, 1f)
        if (sFrac <= 0.002f && eFrac >= 0.998f) return rawMp3Bytes

        val audioStart = skipId3v2Offset(rawMp3Bytes)
        val audioEnd = stripTrailingId3v1EndOffset(rawMp3Bytes, audioStart)
        if (audioEnd <= audioStart) return rawMp3Bytes

        val frameStarts = ArrayList<Int>(4096)
        val frameSizes = ArrayList<Int>(4096)
        var pos = audioStart
        while (pos + 4 <= audioEnd) {
            val sz = parseMpegFrameSize(rawMp3Bytes, pos, audioEnd)
            if (sz > 0) {
                val nextPos = pos + sz
                // Require consecutive sync or end-of-stream so stray 0xFF 0xE0 bytes don't confuse parser
                if (frameStarts.isNotEmpty() || nextPos >= audioEnd - 4 || parseMpegFrameSize(rawMp3Bytes, nextPos, audioEnd) > 0) {
                    frameStarts.add(pos)
                    frameSizes.add(sz)
                    pos = nextPos
                    continue
                }
            }
            pos++
        }

        if (frameStarts.size < 8) return rawMp3Bytes

        val dataFirstIdx = if (sFrac > 0.005f && isXingOrInfoFrame(rawMp3Bytes, frameStarts[0], frameSizes[0])) 1 else 0
        val usableCount = frameStarts.size - dataFirstIdx
        if (usableCount < 2) return rawMp3Bytes

        val relStart = (usableCount * sFrac).toInt().coerceIn(0, usableCount - 1)
        val relEnd = (usableCount * eFrac).toInt().coerceIn(relStart + 1, usableCount)
        val keepStartByte = frameStarts[dataFirstIdx + relStart]
        val lastIdx = dataFirstIdx + relEnd - 1
        val keepEndByte = min(audioEnd, frameStarts[lastIdx] + frameSizes[lastIdx])
        val sliceLen = max(0, keepEndByte - keepStartByte)

        val out = ByteArray(audioStart + sliceLen)
        if (audioStart > 0) {
            System.arraycopy(rawMp3Bytes, 0, out, 0, audioStart)
        }
        if (sliceLen > 0) {
            System.arraycopy(rawMp3Bytes, keepStartByte, out, audioStart, sliceLen)
        }
        return out
    }
}

/**
 * Stores user-edited metadata overrides (title, artist, album, custom cover, custom lyrics)
 * for any offline, local, or cloud track.
 */
class TrackMetadataOverrideStore(private val context: Context) {

    data class TrackMetadataOverride(
        val trackId: String,
        val title: String,
        val artist: String,
        val album: String = "",
        val customCoverPath: String = "",
        val customLyrics: String = "",
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    private val storeFile = File(context.filesDir, "track_metadata_overrides_v1.json")
    private val customCoversDir = File(context.filesDir, "custom_covers").apply { mkdirs() }
    private val overrides = ConcurrentHashMap<String, TrackMetadataOverride>()

    @Volatile
    private var loaded = false

    private fun keyFor(trackId: String): String = ZAudioController.fastPureTrackId(trackId)

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!storeFile.exists()) return
        try {
            val arr = JSONArray(storeFile.readText(Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                overrides[id] = TrackMetadataOverride(
                    trackId = id,
                    title = obj.optString("title", ""),
                    artist = obj.optString("artist", ""),
                    album = obj.optString("album", ""),
                    customCoverPath = obj.optString("cover", ""),
                    customLyrics = obj.optString("lyrics", ""),
                    updatedAtMs = obj.optLong("ts", 0L)
                )
            }
        } catch (_: Throwable) {}
    }

    @Synchronized
    private fun persistToDisk() {
        try {
            val arr = JSONArray()
            for (ov in overrides.values) {
                arr.put(JSONObject().apply {
                    put("id", ov.trackId)
                    put("title", ov.title)
                    put("artist", ov.artist)
                    put("album", ov.album)
                    put("cover", ov.customCoverPath)
                    put("lyrics", ov.customLyrics)
                    put("ts", ov.updatedAtMs)
                })
            }
            val tmp = File(storeFile.parentFile ?: context.filesDir, "${storeFile.name}.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storeFile)) {
                storeFile.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Throwable) {}
    }

    fun get(trackId: String): TrackMetadataOverride? {
        ensureLoaded()
        return overrides[trackId] ?: overrides[keyFor(trackId)]
    }

    fun put(override: TrackMetadataOverride) {
        ensureLoaded()
        val k = keyFor(override.trackId)
        overrides[k] = override.copy(trackId = k)
        persistToDisk()
    }

    fun saveCustomCoverFromUri(trackId: String, uri: Uri): String? {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (bytes.isEmpty() || bytes.size > 20 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > 1200 || bounds.outHeight / sample > 1200) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            ) ?: return null
            val scaled = if (max(bmp.width, bmp.height) > 900) {
                val ratio = 900f / max(bmp.width, bmp.height).toFloat()
                Bitmap.createScaledBitmap(
                    bmp,
                    max(1, (bmp.width * ratio).toInt()),
                    max(1, (bmp.height * ratio).toInt()),
                    true
                )
            } else bmp
            if (!customCoversDir.exists()) customCoversDir.mkdirs()
            val outFile = File(customCoversDir, "${keyFor(trackId)}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            if (scaled !== bmp) bmp.recycle()
            scaled.recycle()
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun deleteCustomCoverFile(path: String) {
        if (path.isBlank()) return
        try {
            val f = File(path)
            if (f.exists() && f.parentFile?.absolutePath == customCoversDir.absolutePath) {
                f.delete()
            }
        } catch (_: Throwable) {}
    }

    fun applyTo(track: TrackItem): TrackItem {
        val ov = get(track.id) ?: return track
        val coverFile = ov.customCoverPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.length() > 128L }
        val coverUri = coverFile?.let { Uri.fromFile(it).toString() }
        return track.copy(
            title = ov.title.ifBlank { track.title },
            artist = ov.artist.ifBlank { track.artist },
            albumTitle = ov.album.ifBlank { track.albumTitle },
            coverUrl = coverUri ?: track.coverUrl,
            thumbUrl = coverUri ?: track.thumbUrl
        )
    }
}
