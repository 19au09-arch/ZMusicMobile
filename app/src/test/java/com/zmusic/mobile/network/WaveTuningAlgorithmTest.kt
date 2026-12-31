package com.zmusic.mobile.network

import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.WaveCharacter
import com.zmusic.mobile.model.WaveLanguage
import com.zmusic.mobile.model.WaveMood
import com.zmusic.mobile.model.WaveTuningConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveTuningAlgorithmTest {

    private fun track(
        id: String,
        title: String,
        artist: String = "Artist",
        liked: Boolean = false,
        durationMs: Long = 180_000L
    ) = TrackItem(
        id = id,
        title = title,
        artist = artist,
        durationMs = durationMs,
        liked = liked,
        source = MusicSource.YANDEX
    )

    @Test
    fun buildTunedQuery_preservesStationContextAndAppliesAxes() {
        val tuning = WaveTuningConfig(
            mood = WaveMood.CALM,
            character = WaveCharacter.UNKNOWN,
            language = WaveLanguage.FOREIGN
        )
        val genreQ = MusicSourceRouter.buildTunedQuery("rock alternative", tuning)
        assertTrue(genreQ.contains("rock alternative"))
        assertTrue(genreQ.contains("chill"))
        assertTrue(genreQ.contains("underground"))

        val defaultQ = MusicSourceRouter.buildTunedQuery("popular music mix", tuning)
        assertFalse(defaultQ.contains("popular music mix"))
        assertTrue(defaultQ.contains("chill"))
    }

    @Test
    fun matchesWaveMoodScore_boostsMatchingAndPenalizesOpposite() {
        val phonk = track("1", "Night Drift Phonk Bass")
        val lullaby = track("2", "Soft Ambient Sleep Lullaby")

        assertTrue(MusicSourceRouter.matchesWaveMoodScore(phonk, WaveMood.DRIVE) > 0)
        assertTrue(MusicSourceRouter.matchesWaveMoodScore(lullaby, WaveMood.DRIVE) < 0)
        assertTrue(MusicSourceRouter.matchesWaveMoodScore(lullaby, WaveMood.CALM) > 0)
        assertTrue(MusicSourceRouter.matchesWaveMoodScore(phonk, WaveMood.CALM) < 0)
        assertEquals(0, MusicSourceRouter.matchesWaveMoodScore(phonk, null))
    }

    @Test
    fun applyWaveTuningToPool_appliesDislikeLanguageMoodCharacterAndCooldown() {
        val disliked = track("dis1", "Bad Track", artist = "CoolArtist")
        val ruCalm = track("ru1", "Тихая ночь", artist = "Пианист")
        val ruDrive = track("ru2", "Жесткий дрифт фонк", artist = "Стрит")
        val enCalm = track("en1", "Midnight Chill Lofi", artist = "SoftArtist")
        val cooledArtist = track("ru3", "Спокойный дождь", artist = "SkipMe")
        val alreadyLiked = track("ru4", "Любимый чилл", artist = "FavArtist", liked = true)

        val tuning = WaveTuningConfig(
            mood = WaveMood.CALM,
            character = WaveCharacter.UNKNOWN,
            language = WaveLanguage.RUSSIAN,
            dislikedIds = setOf("dis1"),
            cooldownArtists = setOf("skipme")
        )

        val result = MusicSourceRouter.applyWaveTuningToPool(
            rawCandidates = listOf(disliked, enCalm, ruDrive, cooledArtist, alreadyLiked, ruCalm),
            likedTracks = listOf(alreadyLiked),
            likedIds = setOf("ru4"),
            excludeIds = emptySet(),
            tuning = tuning
        )

        val ids = result.map { it.id }
        assertFalse("Disliked track must be removed", "dis1" in ids)
        assertFalse("Foreign track must be filtered for RUSSIAN", "en1" in ids)
        assertFalse("Liked track must be filtered for UNKNOWN", "ru4" in ids)
        assertEquals("ru1", ids.first())
        assertEquals("ru3", ids.last())
    }
}
