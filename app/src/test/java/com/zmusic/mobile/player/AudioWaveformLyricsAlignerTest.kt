package com.zmusic.mobile.player

import com.zmusic.mobile.model.LyricLine
import com.zmusic.mobile.network.YandexMusicApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioWaveformLyricsAlignerTest {

    private fun buildSayMyNameHardstyleUltraSlowProfile(): AudioWaveformLyricsAligner.AudioVocalProfile {
        val frames = 1150 // 115.0s @ 10 Hz
        val mid = FloatArray(frames)
        val side = FloatArray(frames)
        val bass = FloatArray(frames)

        for (i in 0 until frames) {
            val t = i * 0.1f
            when {
                // 0..24.0s: loud Hardstyle kick + bass intro (narrow 1-frame mid kick spikes every 0.6s)
                t < 24.0f -> {
                    bass[i] = 4800f
                    mid[i] = if (i % 6 == 0) 3200f else 180f
                    side[i] = 1200f
                }
                // 24.0..38.3s: Stanza 1 center vocals at 1.43x slower Ultra Slow tempo
                t in 24.0f..38.3f -> {
                    bass[i] = 1600f
                    mid[i] = 3400f
                    side[i] = 320f
                }
                // 38.3..60.3s: 22s Hardstyle bass + wide stereo supersaw synth drop (no vocals)
                t in 38.3f..60.3f -> {
                    bass[i] = 4600f
                    mid[i] = 1800f
                    side[i] = 3600f
                }
                // 60.3..74.6s: Stanza 2 center vocals at 1.43x slower Ultra Slow tempo
                t in 60.3f..74.6f -> {
                    bass[i] = 1500f
                    mid[i] = 3500f
                    side[i] = 300f
                }
                // 74.6..115.0s: instrumental outro
                else -> {
                    bass[i] = 2800f
                    mid[i] = if (i % 6 == 0) 2400f else 220f
                    side[i] = 1400f
                }
            }
        }
        return AudioWaveformLyricsAligner.buildNormalizedVocalCurve(
            midVocalRms = mid,
            sideVocalRms = side,
            bassRms = bass,
            hasStereoSide = true,
            frameSec = 0.10f
        )
    }

    @Test
    fun vocalCurveRejectsHardstyleKicksAndStereoSynthDrops() {
        val profile = buildSayMyNameHardstyleUltraSlowProfile()
        fun meanRange(startSec: Float, endSec: Float): Float {
            val i0 = (startSec / profile.frameSec).toInt()
            val i1 = (endSec / profile.frameSec).toInt()
            var s = 0f
            for (i in i0 until i1) s += profile.vocalProb[i]
            return s / (i1 - i0)
        }
        assertTrue("Intro should be suppressed, got ${meanRange(2f, 22f)}", meanRange(2f, 22f) < 0.25f)
        assertTrue("Stanza 1 should be strong, got ${meanRange(25f, 37f)}", meanRange(25f, 37f) > 0.70f)
        assertTrue("Synth drop should be suppressed, got ${meanRange(40f, 58f)}", meanRange(40f, 58f) < 0.25f)
        assertTrue("Stanza 2 should be strong, got ${meanRange(61f, 73f)}", meanRange(61f, 73f) > 0.70f)
    }

    @Test
    fun syncedAlignerLocksTempoIntroAndDropForHardstyleUltraSlow() {
        val profile = buildSayMyNameHardstyleUltraSlowProfile()
        val origLines = listOf(
            // Stanza 1 (1.0x original: 2.5s/line)
            LyricLine(8.0f, "Say my name"),
            LyricLine(10.5f, "Say my name"),
            LyricLine(13.0f, "When no one is around you"),
            LyricLine(15.5f, "Say baby I love you"),
            // Stanza 2 (only ~4s gap in original!)
            LyricLine(22.0f, "If you ain't runnin game"),
            LyricLine(24.5f, "Say my name"),
            LyricLine(27.0f, "Say my name"),
            LyricLine(29.5f, "You actin kinda shady"),
            // Stanza 3 (cut from this remix!)
            LyricLine(65.0f, "Cut verse line one"),
            LyricLine(67.5f, "Cut verse line two"),
            LyricLine(70.0f, "Cut verse line three"),
            LyricLine(72.5f, "Cut verse line four")
        )
        val tempoProfile = YandexMusicApi.detectLyricsTempoProfile("Say My Name Hardstyle Ultra Slow")
        val aligned = AudioWaveformLyricsAligner.alignSyncedLyricsToProfile(origLines, profile, tempoProfile)
        assertNotNull(aligned)
        val lines = aligned ?: emptyList()

        val vocals = lines.filter { !it.isInstrumental }
        assertTrue("Expected at least 8 vocal lines placed, got ${vocals.size}", vocals.size >= 8)
        // Stanza 1 snaps to ~24.0s intro end
        assertTrue("Stanza 1 start expected 22.5..25.5, got ${vocals[0].timeSec}", vocals[0].timeSec in 22.5f..25.5f)
        // Intra-stanza pace stretches from 2.5s toward ~3.55s (1.43x slower)
        val pace = (vocals[3].timeSec - vocals[0].timeSec) / 3f
        assertTrue("Expected stretched pace 3.1..4.0, got $pace", pace in 3.1f..4.0f)
        // Stanza 2 waits through the entire 22s bass drop and lands near 60.3s
        assertTrue("Stanza 2 start expected 58.0..62.5, got ${vocals[4].timeSec}", vocals[4].timeSec in 58.0f..62.5f)
        // Instrumental drop marker inserted between Stanza 1 and Stanza 2
        val hasDropMarker = lines.any { it.isInstrumental && it.timeSec in 38.0f..60.0f }
        assertTrue("Expected ♪ marker during 38..60s drop, got $lines", hasDropMarker)
    }

    @Test
    fun plainTextAlignerSkipsIntroAndMidDrop() {
        val profile = buildSayMyNameHardstyleUltraSlowProfile()
        val plain = """
            Say my name one
            Say my name two
            Say my name three
            Say my name four
            Drop ended line five
            Drop ended line six
            Drop ended line seven
            Drop ended line eight
        """.trimIndent()

        val aligned = AudioWaveformLyricsAligner.alignPlainTextToProfile(plain, profile)
        assertNotNull(aligned)
        val lines = aligned ?: emptyList()
        val vocals = lines.filter { !it.isInstrumental }
        assertEquals(8, vocals.size)
        assertTrue("Line 0 expected >= 23.0s, got ${vocals[0].timeSec}", vocals[0].timeSec >= 23.0f)
        assertTrue("Line 4 expected >= 59.0s, got ${vocals[4].timeSec}", vocals[4].timeSec >= 59.0f)
        assertTrue("Expected ♪ drop marker in plain alignment", lines.any { it.isInstrumental && it.timeSec in 38.0f..60.0f })
    }

    @Test
    fun normalTrackWithImmediateVocalsDoesNotCreateFakeLongIntro() {
        val frames = 900 // 90.0s @ 10 Hz
        val mid = FloatArray(frames)
        val side = FloatArray(frames)
        val bass = FloatArray(frames)
        for (i in 0 until frames) {
            val t = i * 0.1f
            bass[i] = 1400f
            side[i] = 350f
            mid[i] = if (t >= 1.5f) 3200f else 180f
        }
        val profile = AudioWaveformLyricsAligner.buildNormalizedVocalCurve(mid, side, bass, hasStereoSide = true)
        val lines = listOf(
            LyricLine(1.5f, "Opening line one"),
            LyricLine(4.5f, "Opening line two"),
            LyricLine(7.5f, "Opening line three"),
            LyricLine(10.5f, "Opening line four"),
            LyricLine(13.5f, "Chorus line five"),
            LyricLine(16.5f, "Chorus line six"),
            LyricLine(19.5f, "Chorus line seven"),
            LyricLine(22.5f, "Chorus line eight")
        )
        val normalProfile = YandexMusicApi.detectLyricsTempoProfile("Regular Pop Song")
        val aligned = AudioWaveformLyricsAligner.alignSyncedLyricsToProfile(lines, profile, normalProfile)
        if (aligned != null) {
            val firstVocal = aligned.first { !it.isInstrumental }
            assertTrue("Expected first vocal near 1.5s, got ${firstVocal.timeSec}", firstVocal.timeSec in 0.5f..3.5f)
        }
    }

    @Test
    fun plainTextAlignerStartsEarlyWhenVocalsBeginImmediately() {
        val frames = 800 // 80.0s @ 10 Hz
        val mid = FloatArray(frames)
        val side = FloatArray(frames)
        val bass = FloatArray(frames)
        for (i in 0 until frames) {
            val t = i * 0.1f
            bass[i] = 1100f
            side[i] = 400f
            mid[i] = when {
                t < 1.5f -> 150f
                t < 25.0f -> 1400f // gentle opening verse (~0.35 normalized)
                else -> 3200f      // louder chorus
            }
        }
        val profile = AudioWaveformLyricsAligner.buildNormalizedVocalCurve(mid, side, bass, hasStereoSide = true)
        val plain = """
            Gentle verse one
            Gentle verse two
            Gentle verse three
            Gentle verse four
            Loud chorus five
            Loud chorus six
            Loud chorus seven
            Loud chorus eight
        """.trimIndent()
        val aligned = AudioWaveformLyricsAligner.alignPlainTextToProfile(plain, profile)
        assertNotNull(aligned)
        val firstVocal = (aligned ?: emptyList()).first { !it.isInstrumental }
        assertTrue("Expected gentle verse start <= 4.0s, got ${firstVocal.timeSec}", firstVocal.timeSec <= 4.0f)
    }
}
