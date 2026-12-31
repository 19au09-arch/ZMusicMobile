package com.zmusic.mobile.network

import com.zmusic.mobile.player.AudioWaveformLyricsAligner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTempoSyncTest {

    @Test
    fun cleanTitleStripsHardstyleUltraSlowLatinAndCyrillic() {
        assertEquals(
            "Say My Name",
            YandexMusicApi.cleanTitleForLyricsSearch("Say My Name Hardstyle Ultra Slow")
        )
        assertEquals(
            "Сей май нейм",
            YandexMusicApi.cleanTitleForLyricsSearch("Сей май нейм хардстайл ультра слоу")
        )
        // Does not erase real song titles starting with "Slow"
        assertEquals(
            "Slow Dancing in the Dark",
            YandexMusicApi.cleanTitleForLyricsSearch("Slow Dancing in the Dark")
        )
    }

    @Test
    fun detectsUltraSlowHardstyleProfile() {
        val profile = YandexMusicApi.detectLyricsTempoProfile("Say My Name Hardstyle Ultra Slow")
        assertEquals(YandexMusicApi.LyricsTempoKind.ULTRA_SLOW, profile.kind)
        assertTrue(profile.hasClubIntro)
    }

    @Test
    fun cutUltraSlowRemixNeverSpeedsUpLyrics() {
        val profile = YandexMusicApi.detectLyricsTempoProfile("Say My Name Hardstyle Ultra Slow")
        // Original 245s, cut hardstyle ultra-slow edit 160s -> rawRatio = 1.53 (previously rushed lyrics 1.53x!)
        val ratio = YandexMusicApi.computeSafeLrcSpeedRatio(
            profile = profile,
            candDurSec = 245.0,
            trackDurSec = 160.0
        )
        assertEquals(0.70, ratio, 0.001)
    }

    @Test
    fun fullLengthUltraSlowScalesBelowOldFloor() {
        val profile = YandexMusicApi.detectLyricsTempoProfile("Say My Name (Ultra Slowed)")
        // Original 160s, full ultra-slow 310s -> ratio = 0.516
        val ratio = YandexMusicApi.computeSafeLrcSpeedRatio(
            profile = profile,
            candDurSec = 160.0,
            trackDurSec = 310.0
        )
        assertEquals(160.0 / 310.0, ratio, 0.001)

        val rescaled = YandexMusicApi.rescaleLrcTimestamps("[01:00.00] Say my name", ratio)
        assertTrue("Expected timestamp around 01:56, got: $rescaled", rescaled.startsWith("[01:56."))
    }

    @Test
    fun nonSlowedHardstyleCutRemixKeepsOriginalTempo() {
        val profile = YandexMusicApi.detectLyricsTempoProfile("Say My Name (Hardstyle Remix)")
        val ratio = YandexMusicApi.computeSafeLrcSpeedRatio(
            profile = profile,
            candDurSec = 240.0,
            trackDurSec = 155.0
        )
        assertEquals(1.0, ratio, 0.001)
    }

    @Test
    fun isMashupTrack_detectsMashupsWithoutFalsePositivesOnNormalTracks() {
        assertTrue(YandexMusicApi.isMashupTrack("Say My Name (Mashup)"))
        assertTrue(YandexMusicApi.isMashupTrack("Трек А мэшап Трек Б"))
        assertTrue(YandexMusicApi.isMashupTrack("Мешап дня", "DJ Mix"))
        assertTrue(YandexMusicApi.isMashupTrack("Numb vs Encore"))
        assertTrue(YandexMusicApi.isMashupTrack("Blinding Lights x Starboy"))
        assertTrue(YandexMusicApi.isMashupTrack("Song One / Song Two"))
        assertTrue(YandexMusicApi.isMashupTrack("Track A + Track B"))

        assertTrue(!YandexMusicApi.isMashupTrack("Say My Name (Hardtekk Ultra Slowed)"))
        assertTrue(!YandexMusicApi.isMashupTrack("AC/DC Tribute", "Rock Band"))
        assertTrue(!YandexMusicApi.isMashupTrack("Силуэт", "SLYKT x Friend"))
        assertTrue(!YandexMusicApi.isMashupTrack("Night Drive (feat. Someone)"))
    }

    @Test
    fun isStrictLyricsTitleMatch_blocksShortFalseSubstrings() {
        assertTrue(YandexMusicApi.isStrictLyricsTitleMatch("Say My Name", "Say My Name (Slowed)"))
        assertTrue(YandexMusicApi.isStrictLyricsTitleMatch("Силуэт", "Силуэт"))

        assertTrue(!YandexMusicApi.isStrictLyricsTitleMatch("Me", "Say My Name"))
        assertTrue(!YandexMusicApi.isStrictLyricsTitleMatch("Me (Hardtekk Ultra)", "Say My Name"))
        assertTrue(!YandexMusicApi.isStrictLyricsTitleMatch("Run", "If You Ain't Runnin Game"))
        assertTrue(!YandexMusicApi.isStrictLyricsTitleMatch("One", "Twenty One Pilots Greatest Hits Medley Mix"))
    }

    @Test
    fun isMashupTrack_rejectsAudioModifiersLikeSlowedPlusReverb() {
        assertFalse(YandexMusicApi.isMashupTrack("Say My Name Slowed + Reverb"))
        assertFalse(YandexMusicApi.isMashupTrack("winter (slowed + reverb)"))
        assertFalse(YandexMusicApi.isMashupTrack("Track Slow + Bass Boost"))
        assertTrue(YandexMusicApi.isMashupTrack("Track A + Track B"))
    }

    @Test
    fun winterByHishinarRejectsUnrelatedArtistAndAcceptsMatchingArtist() {
        val profile = YandexMusicApi.detectLyricsTempoProfile("winter", "Hishinar")
        assertFalse(
            YandexMusicApi.isAcceptableLyricsCandidate(
                trackTitle = "winter",
                trackArtist = "Hishinar",
                cleanedTitle = "winter",
                candTitle = "Winter",
                candArtist = "Some Russian Rapper",
                candDurSec = 104.0,
                trackDurSec = 104.0,
                tempoProfile = profile
            )
        )
        assertFalse(
            YandexMusicApi.isAcceptableLyricsCandidate(
                trackTitle = "winter",
                trackArtist = "Hishinar",
                cleanedTitle = "winter",
                candTitle = "Winter",
                candArtist = "Hishinar",
                candDurSec = 190.0,
                trackDurSec = 104.0,
                tempoProfile = profile
            )
        )
        assertTrue(
            YandexMusicApi.isAcceptableLyricsCandidate(
                trackTitle = "winter",
                trackArtist = "Hishinar",
                cleanedTitle = "winter",
                candTitle = "Winter",
                candArtist = "Hishinar",
                candDurSec = 104.0,
                trackDurSec = 104.0,
                tempoProfile = profile
            )
        )
    }

    @Test
    fun sayMyNameHardtekkCutStillMatchesFullLengthOriginal() {
        val profile = YandexMusicApi.detectLyricsTempoProfile("Say My Name (Hardtekk Ultra Slowed)", "Pupi")
        assertTrue(
            YandexMusicApi.isAcceptableLyricsCandidate(
                trackTitle = "Say My Name (Hardtekk Ultra Slowed)",
                trackArtist = "Pupi",
                cleanedTitle = "Say My Name",
                candTitle = "Say My Name",
                candArtist = "Destiny's Child",
                candDurSec = 271.0,
                trackDurSec = 109.0,
                tempoProfile = profile
            )
        )
    }

    @Test
    fun isLyricsArtistMatch_handlesTranslitAndDashTitleAndRejectsOthers() {
        assertTrue(YandexMusicApi.isLyricsArtistMatch("Oxxxymiron", "Город под подошвой", "Оксимирон"))
        assertTrue(YandexMusicApi.isLyricsArtistMatch("SoundCloud", "Hishinar — winter", "Hishinar"))
        assertFalse(YandexMusicApi.isLyricsArtistMatch("Hishinar", "winter", "Totally Different Artist"))
    }

    @Test
    fun isLyricsStatusText_identifiesMashupAndAiErrorsWithoutHidingRealLyrics() {
        assertTrue(
            AudioWaveformLyricsAligner.isLyricsStatusText(
                "Мэшап: точного текста нет в базе — запускаем «✦ ИИ-текст» из аудио..."
            )
        )
        assertTrue(AudioWaveformLyricsAligner.isLyricsStatusText("Не удалось загрузить аудиоданные для анализа"))
        assertTrue(AudioWaveformLyricsAligner.isLyricsStatusText("Разборчивый вокал не обнаружен (возможно, плотный бит)"))
        assertTrue(AudioWaveformLyricsAligner.isLyricsStatusText("Загрузка текста песни..."))
        assertFalse(AudioWaveformLyricsAligner.isLyricsStatusText("[00:10.00] Say my name when no one is around you"))
        assertFalse(AudioWaveformLyricsAligner.isLyricsStatusText("В Атлантик-Сити - не лезь в чужие сани"))
    }
}
