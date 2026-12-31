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

    @Test
    fun alreadyRescaledUltraSlowIsNotDoubleStretched() {
        val frames = 1400 // 140.0s @ 10 Hz
        val mid = FloatArray(frames)
        val side = FloatArray(frames)
        val bass = FloatArray(frames)
        for (i in 0 until frames) {
            val t = i * 0.1f
            bass[i] = 1800f
            side[i] = 350f
            // Real vocals already at 10.0s..60.0s matching already-rescaled LRC
            mid[i] = if (t in 10.0f..60.0f) 3400f else 180f
        }
        val profile = AudioWaveformLyricsAligner.buildNormalizedVocalCurve(mid, side, bass, hasStereoSide = true)
        val rescaledLines = (0 until 12).map { idx ->
            LyricLine(10.0f + idx * 4.0f, "Ultra slow line $idx")
        }
        val tempoProfile = YandexMusicApi.detectLyricsTempoProfile("Say My Name (Ultra Slowed)")
        val aligned = AudioWaveformLyricsAligner.alignSyncedLyricsToProfile(
            lines = rescaledLines,
            profile = profile,
            tempoProfile = tempoProfile,
            alreadyRescaled = true
        )
        // Either untouched (null) or barely adjusted without double-stretching!
        if (aligned != null) {
            val vocals = aligned.filter { !it.isInstrumental }
            assertEquals(12, vocals.size)
            val pace = (vocals.last().timeSec - vocals.first().timeSec) / 11f
            assertTrue("Expected pace near 4.0s (no double-stretch), got $pace", pace in 3.3f..4.7f)
            assertTrue("Expected start near 10.0s, got ${vocals.first().timeSec}", vocals.first().timeSec in 8.0f..12.0f)
        }
    }

    @Test
    fun normalTrackWithAccurateLrcRemainsUntouchedAndShiftsRigidlyWhenOffset() {
        val frames = 900 // 90.0s @ 10 Hz
        val mid = FloatArray(frames)
        val side = FloatArray(frames)
        val bass = FloatArray(frames)
        for (i in 0 until frames) {
            val t = i * 0.1f
            bass[i] = 1400f
            side[i] = 350f
            mid[i] = if (t in 8.0f..38.0f) 3300f else 160f
        }
        val profile = AudioWaveformLyricsAligner.buildNormalizedVocalCurve(mid, side, bass, hasStereoSide = true)
        val normalProfile = YandexMusicApi.detectLyricsTempoProfile("Normal Indie Song")

        // Already accurately aligned -> must return null (do NOT touch!)
        val accurateLines = (0 until 10).map { idx -> LyricLine(8.0f + idx * 3.0f, "Accurate line $idx") }
        val untouched = AudioWaveformLyricsAligner.alignSyncedLyricsToProfile(accurateLines, profile, normalProfile)
        assertEquals("Accurate normal LRC should remain untouched", null, untouched)

        // Shifted 3.0s too early -> rigid shift +3.0s preserving exact 3.0s spacing!
        val earlyLines = (0 until 10).map { idx -> LyricLine(5.0f + idx * 3.0f, "Early line $idx") }
        val shifted = AudioWaveformLyricsAligner.alignSyncedLyricsToProfile(earlyLines, profile, normalProfile)
        assertNotNull("Expected rigid shift for 3s early normal track", shifted)
        val sVocals = (shifted ?: emptyList()).filter { !it.isInstrumental }
        assertEquals(10, sVocals.size)
        assertTrue("Expected first line shifted near 8.0s, got ${sVocals.first().timeSec}", sVocals.first().timeSec in 7.2f..8.8f)
        val avgGap = (sVocals.last().timeSec - sVocals.first().timeSec) / 9f
        assertEquals("Normal track inter-line rhythm must stay rigid at 3.0s", 3.0f, avgGap, 0.05f)
    }

    @Test
    fun linearSlowedTrackAlignsRigidlyAcrossAllVersesWithoutStanzaJumps() {
        val frames = 1200 // 120.0s @ 10 Hz
        val mid = FloatArray(frames)
        val side = FloatArray(frames)
        val bass = FloatArray(frames)
        for (i in 0 until frames) {
            val t = i * 0.1f
            bass[i] = 1600f
            side[i] = 350f
            // Constant 1.25x slowdown: vocals run steadily 10.0..60.0s (16 lines * 3.125s = 50s)
            mid[i] = if (t in 10.0f..60.0f) 3400f else 170f
        }
        val profile = AudioWaveformLyricsAligner.buildNormalizedVocalCurve(mid, side, bass, hasStereoSide = true)
        val origLines = (0 until 16).map { idx ->
            LyricLine(8.0f + idx * 2.5f, "Verse line $idx")
        }
        val slowedProfile = YandexMusicApi.detectLyricsTempoProfile("Night Drive (Slowed)")
        val aligned = AudioWaveformLyricsAligner.alignSyncedLyricsToProfile(origLines, profile, slowedProfile)
        assertNotNull(aligned)
        val vocals = (aligned ?: emptyList()).filter { !it.isInstrumental }
        assertEquals(16, vocals.size)
        assertTrue("Expected start near 10.0s, got ${vocals.first().timeSec}", vocals.first().timeSec in 8.5f..11.5f)
        // Verify uniform inter-line gaps (no artificial 8- or 10-line stanza jump!)
        val gaps = (1 until vocals.size).map { vocals[it].timeSec - vocals[it - 1].timeSec }
        val minGap = gaps.minOrNull() ?: 0f
        val maxGap = gaps.maxOrNull() ?: 0f
        assertTrue("Expected uniform rigid spacing without jumps, got min=$minGap max=$maxGap", (maxGap - minGap) < 0.25f)
        assertTrue("Expected stretched pace near 3.125s, got $minGap", minGap in 2.75f..3.55f)
    }
}
