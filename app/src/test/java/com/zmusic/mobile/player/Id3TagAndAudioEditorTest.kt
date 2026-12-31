package com.zmusic.mobile.player

import com.zmusic.mobile.ui.ZGraphicsPipeline
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Id3TagAndAudioEditorTest {

    private fun buildSyntheticMpeg1L3Frames(frameCount: Int): ByteArray {
        // MPEG1 Layer III, 128 kbps, 44100 Hz, no padding -> 417 bytes/frame
        val frameSize = 417
        val out = ByteArray(frameCount * frameSize)
        for (i in 0 until frameCount) {
            val base = i * frameSize
            out[base] = 0xFF.toByte()
            out[base + 1] = 0xFB.toByte()
            out[base + 2] = 0x90.toByte()
            out[base + 3] = 0x00.toByte()
            // Stamp frame index so we can inspect surviving audio data
            out[base + 4] = (i and 0xFF).toByte()
        }
        return out
    }

    @Test
    fun id3v23RoundTripCyrillicLyricsAndCover() {
        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5)
        val audioPayload = buildSyntheticMpeg1L3Frames(10)
        val lrc = "[00:01.00]Привет мир\n[00:05.50]Вторая строка"

        val tagged = Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(
            rawMp3Bytes = audioPayload,
            title = "Ночной Фростморн",
            artist = "Падший Дух",
            album = "ZMusic Альбом",
            lyrics = lrc,
            coverBytes = fakeCover,
            coverMime = "image/jpeg"
        )

        val parsed = Id3TagAndAudioEditor.readId3v2Tags(tagged)
        assertNotNull(parsed)
        assertEquals("Ночной Фростморн", parsed?.title)
        assertEquals("Падший Дух", parsed?.artist)
        assertEquals("ZMusic Альбом", parsed?.album)
        assertEquals(lrc, parsed?.lyrics)
        assertArrayEquals(fakeCover, parsed?.coverBytes)
        assertEquals("image/jpeg", parsed?.coverMime)

        val audioStart = Id3TagAndAudioEditor.skipId3v2Offset(tagged)
        assertEquals(audioPayload.size, tagged.size - audioStart)
        assertEquals(0xFF.toByte(), tagged[audioStart])
        assertEquals(0xFB.toByte(), tagged[audioStart + 1])

        // Re-tagging must replace old tag instead of stacking tags or corrupting frames
        val retagged = Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(
            rawMp3Bytes = tagged,
            title = "Новый Тайтл",
            artist = "Новый Артист",
            album = "V2",
            lyrics = "",
            coverBytes = null
        )
        val reparsed = Id3TagAndAudioEditor.readId3v2Tags(retagged)
        assertEquals("Новый Тайтл", reparsed?.title)
        assertEquals("Новый Артист", reparsed?.artist)
        val newAudioStart = Id3TagAndAudioEditor.skipId3v2Offset(retagged)
        assertEquals(audioPayload.size, retagged.size - newAudioStart)
        assertEquals(0xFF.toByte(), retagged[newAudioStart])
        assertEquals(0xFB.toByte(), retagged[newAudioStart + 1])
    }

    @Test
    fun trimMp3AudioPayloadKeepsFrameBoundaries() {
        val frames = buildSyntheticMpeg1L3Frames(40)
        val tagged = Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(
            rawMp3Bytes = frames,
            title = "TrimMe",
            artist = "Tester",
            album = "Test"
        )
        val originalAudioStart = Id3TagAndAudioEditor.skipId3v2Offset(tagged)
        val trimmed = Id3TagAndAudioEditor.trimMp3AudioPayload(tagged, 0.25f, 0.75f)
        val trimmedAudioStart = Id3TagAndAudioEditor.skipId3v2Offset(trimmed)

        assertEquals(originalAudioStart, trimmedAudioStart)
        assertEquals(0xFF.toByte(), trimmed[trimmedAudioStart])
        assertEquals(0xFB.toByte(), trimmed[trimmedAudioStart + 1])

        val trimmedAudioBytes = trimmed.size - trimmedAudioStart
        val frameCount = trimmedAudioBytes / 417
        assertEquals(0, trimmedAudioBytes % 417)
        assertTrue("Expected ~20 frames, got $frameCount", frameCount in 19..21)
        // First kept frame should be frame #10 (0.25 * 40)
        assertEquals(10.toByte(), trimmed[trimmedAudioStart + 4])
    }

    @Test
    fun visualBeatEnvelopeAndQuantizerBehaveSmoothly() {
        val env = ZGraphicsPipeline.VisualBeatEnvelope()
        assertEquals(0f, env.value, 0.0001f)

        val rising = env.step(1.0f, dtSec = 1f / 60f)
        assertTrue("Attack should jump sharply", rising > 0.35f)

        val falling = env.step(0.0f, dtSec = 1f / 60f)
        assertTrue("Release should decay gently", falling < rising && falling > 0.25f)

        assertEquals(0f, ZGraphicsPipeline.quantizeForGlassCache(0.02f), 0.0001f)
        assertEquals(1f, ZGraphicsPipeline.quantizeForGlassCache(1.4f), 0.0001f)
        val qMid = ZGraphicsPipeline.quantizeForGlassCache(0.51f)
        assertEquals(0.5f, qMid, 0.01f)
    }

    @Test
    fun fastPureTrackIdMatchesLegacyRegex() {
        val samples = listOf(
            "123456:7890",
            "local_ms_42",
            "sc_track-99",
            "id/with spaces?and:colon",
            "",
            "abc123"
        )
        val regex = Regex("[^a-zA-Z0-9_-]")
        for (raw in samples) {
            val expected = raw.substringBefore(":").replace(regex, "_")
            val actual = ZAudioController.fastPureTrackId(raw)
            assertEquals("Mismatch for '$raw'", expected, actual)
        }
    }

    @Test
    fun nonMpegContainersAreProtectedFromId3PrependAndHealed() {
        val fakeMp4 = ByteArray(128) { (it * 3).toByte() }.apply {
            this[0] = 0x00; this[1] = 0x00; this[2] = 0x00; this[3] = 0x18
            val ftyp = "ftypisom".toByteArray(Charsets.ISO_8859_1)
            System.arraycopy(ftyp, 0, this, 4, ftyp.size)
        }
        val fakeWebm = ByteArray(128) { (it * 5).toByte() }.apply {
            this[0] = 0x1A.toByte()
            this[1] = 0x45.toByte()
            this[2] = 0xDF.toByte()
            this[3] = 0xA3.toByte()
        }

        // Bytes-level protection: must not prepend ID3 to MP4/WebM
        assertArrayEquals(fakeMp4, Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(fakeMp4, "T", "A", "Al"))
        assertArrayEquals(fakeWebm, Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(fakeWebm, "T", "A", "Al"))

        val tmpDir = java.nio.file.Files.createTempDirectory("zmusic_id3_heal_").toFile()
        try {
            val mp4File = File(tmpDir, "yt_track.mp3").apply { writeBytes(fakeMp4) }
            assertFalse(Id3TagAndAudioEditor.writeId3v23ToMp3File(mp4File, "T", "A", "Al"))
            assertArrayEquals(fakeMp4, mp4File.readBytes())

            val webmFile = File(tmpDir, "yt_webm.mp3").apply { writeBytes(fakeWebm) }
            assertFalse(Id3TagAndAudioEditor.writeId3v23ToMp3File(webmFile, "T", "A", "Al"))
            assertArrayEquals(fakeWebm, webmFile.readBytes())

            // Simulate previously corrupted offline file: ID3v2.3 prepended before MP4 ftyp
            val badTag = Id3TagAndAudioEditor.buildId3v23Tag("Broken", "Artist", "Album")
            val corrupted = ByteArray(badTag.size + fakeMp4.size)
            System.arraycopy(badTag, 0, corrupted, 0, badTag.size)
            System.arraycopy(fakeMp4, 0, corrupted, badTag.size, fakeMp4.size)
            val corruptedFile = File(tmpDir, "corrupted_mp4.mp3").apply { writeBytes(corrupted) }

            assertTrue(Id3TagAndAudioEditor.healCorruptedNonMpegOfflineFile(corruptedFile))
            assertArrayEquals(fakeMp4, corruptedFile.readBytes())
            // Already healed -> returns false
            assertFalse(Id3TagAndAudioEditor.healCorruptedNonMpegOfflineFile(corruptedFile))

            // Legitimate MP3 with ID3v2.3 must stay untouched
            val realMp3 = Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(
                buildSyntheticMpeg1L3Frames(4),
                "Legit",
                "Artist",
                "Album"
            )
            val realMp3File = File(tmpDir, "legit.mp3").apply { writeBytes(realMp3) }
            assertFalse(Id3TagAndAudioEditor.healCorruptedNonMpegOfflineFile(realMp3File))
            assertArrayEquals(realMp3, realMp3File.readBytes())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
