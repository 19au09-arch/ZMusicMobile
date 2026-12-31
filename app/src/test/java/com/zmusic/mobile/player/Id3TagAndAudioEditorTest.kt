package com.zmusic.mobile.player

import com.zmusic.mobile.ui.ZGraphicsPipeline
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
