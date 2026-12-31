package com.zmusic.mobile.player

import com.zmusic.mobile.MainActivity
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.network.DpiBypass
import com.zmusic.mobile.network.MusicSourceRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BugFixRegressionTest {

    @Test
    fun remapIndexAfterMove_tracksMovedAndShiftedIndices() {
        assertEquals(4, ZAudioController.remapIndexAfterMove(index = 1, fromIndex = 1, toIndex = 4))
        assertEquals(1, ZAudioController.remapIndexAfterMove(index = 2, fromIndex = 1, toIndex = 4))
        assertEquals(3, ZAudioController.remapIndexAfterMove(index = 4, fromIndex = 1, toIndex = 4))
        assertEquals(0, ZAudioController.remapIndexAfterMove(index = 0, fromIndex = 1, toIndex = 4))
        assertEquals(5, ZAudioController.remapIndexAfterMove(index = 5, fromIndex = 1, toIndex = 4))
        assertEquals(3, ZAudioController.remapIndexAfterMove(index = 2, fromIndex = 4, toIndex = 1))
        assertEquals(2, ZAudioController.remapIndexAfterMove(index = 1, fromIndex = 4, toIndex = 1))
    }

    @Test
    fun remapBackStackAfterRemove_dropsRemovedAndShiftsHigher() {
        val remapped = ZAudioController.remapBackStackAfterRemove(
            stack = listOf(0, 2, 4, 5, 9),
            removedIndex = 2,
            newQueueSize = 5
        )
        assertEquals(listOf(0, 3, 4), remapped)
        assertEquals(emptyList<Int>(), ZAudioController.remapBackStackAfterRemove(listOf(0, 1), 0, 0))
    }

    @Test
    fun redactCrashTrace_redactsOauthBearerQueryAndTelegramBotTokens() {
        val fakeRaw = """
            java.io.IOException: failed request
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secretpayload.sig
            Authorization: OAuth y0_AgAAAA_REAL_SECRET_TOKEN
            url=https://oauth.example/cb?access_token=abc123&oauth_token=xyz789
            tg=https://api.telegram.org/bot123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw/getMe
            at com.zmusic.mobile.player.ZAudioController.play(ZAudioController.kt:42)
        """.trimIndent()

        val redacted = MainActivity.redactCrashTrace(fakeRaw)
        assertFalse(redacted.contains("secretpayload"))
        assertFalse(redacted.contains("y0_AgAAAA_REAL_SECRET_TOKEN"))
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("xyz789"))
        assertFalse(redacted.contains("AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
        assertTrue(redacted.contains("OAuth [REDACTED]"))
        assertTrue(redacted.contains("access_token=[REDACTED]"))
        assertTrue(redacted.contains("oauth_token=[REDACTED]"))
        assertTrue(redacted.contains("bot[REDACTED]"))
        assertTrue(redacted.contains("ZAudioController.kt:42"))
    }

    @Test
    fun domainFamilyKey_normalizesSubdomainsForRouteCache() {
        assertEquals("googlevideo.com", DpiBypass.domainFamilyKey("rr2---sn-gvnuxaxjvh-jx.googlevideo.com"))
        assertEquals("youtube.com", DpiBypass.domainFamilyKey("music.youtube.com"))
        assertEquals("youtube.com", DpiBypass.domainFamilyKey("youtu.be"))
        assertEquals("soundcloud.cloud", DpiBypass.domainFamilyKey("playback.media-streaming.soundcloud.cloud"))
        assertEquals("sndcdn.com", DpiBypass.domainFamilyKey("i1.sndcdn.com"))
        assertEquals("soundcloud.com", DpiBypass.domainFamilyKey("api-v2.soundcloud.com"))
        assertEquals("spotify.com", DpiBypass.domainFamilyKey("open.spotify.com"))
        assertEquals("scdn.co", DpiBypass.domainFamilyKey("i.scdn.co"))
        assertEquals("spotifycdn.com", DpiBypass.domainFamilyKey("image-cdn-ak.spotifycdn.com"))
    }

    @Test
    fun sourceCircuitBreaker_coolsDownBrokenExternalServicesOnly() {
        MusicSourceRouter.resetSourceHealth()
        val t0 = 1_000_000L

        MusicSourceRouter.recordSourceOutcome(MusicSource.YANDEX, success = false, nowMs = t0)
        MusicSourceRouter.recordSourceOutcome(MusicSource.YANDEX, success = false, nowMs = t0)
        assertFalse(MusicSourceRouter.isSourceInCooldown(MusicSource.YANDEX, nowMs = t0 + 1_000L))

        MusicSourceRouter.recordSourceOutcome(MusicSource.LOCAL, success = false, nowMs = t0)
        MusicSourceRouter.recordSourceOutcome(MusicSource.LOCAL, success = false, nowMs = t0)
        assertFalse(MusicSourceRouter.isSourceInCooldown(MusicSource.LOCAL, nowMs = t0 + 1_000L))

        MusicSourceRouter.recordSourceOutcome(MusicSource.SOUNDCLOUD, success = false, nowMs = t0)
        assertFalse(MusicSourceRouter.isSourceInCooldown(MusicSource.SOUNDCLOUD, nowMs = t0 + 1_000L))

        MusicSourceRouter.recordSourceOutcome(MusicSource.SOUNDCLOUD, success = false, nowMs = t0 + 500L)
        assertTrue(MusicSourceRouter.isSourceInCooldown(MusicSource.SOUNDCLOUD, nowMs = t0 + 1_000L))
        assertFalse(MusicSourceRouter.isSourceInCooldown(MusicSource.SOUNDCLOUD, nowMs = t0 + 46_000L))

        MusicSourceRouter.recordSourceOutcome(MusicSource.SOUNDCLOUD, success = true, nowMs = t0 + 2_000L)
        assertFalse(MusicSourceRouter.isSourceInCooldown(MusicSource.SOUNDCLOUD, nowMs = t0 + 2_500L))
        MusicSourceRouter.resetSourceHealth()
    }

    @Test
    fun resolveWaveRelaunchStation_neverRevertsToCollectionWhenDisabled() {
        assertEquals(
            "smart:collection",
            ZAudioController.resolveWaveRelaunchStation(waveAllPlatformsMix = true, activeStationId = "user:onyourwave")
        )
        assertEquals(
            "user:onyourwave",
            ZAudioController.resolveWaveRelaunchStation(waveAllPlatformsMix = false, activeStationId = "smart:collection")
        )
        assertEquals(
            "user:onyourwave",
            ZAudioController.resolveWaveRelaunchStation(waveAllPlatformsMix = false, activeStationId = "")
        )
        assertEquals(
            "genre:phonk",
            ZAudioController.resolveWaveRelaunchStation(waveAllPlatformsMix = false, activeStationId = "genre:phonk")
        )
        assertEquals(
            "smart:track:123",
            ZAudioController.resolveWaveRelaunchStation(waveAllPlatformsMix = false, activeStationId = "smart:track:123")
        )
    }

    @Test
    fun computeSkipDebounceMs_zeroForInstantAndNinetyForRapidSkip() {
        assertEquals(0L, ZAudioController.computeSkipDebounceMs(nowMs = 1_000L, lastSwitchAtMs = 950L, hasInstantSource = true))
        assertEquals(0L, ZAudioController.computeSkipDebounceMs(nowMs = 1_000L, lastSwitchAtMs = 0L, hasInstantSource = true))
        assertEquals(90L, ZAudioController.computeSkipDebounceMs(nowMs = 1_200L, lastSwitchAtMs = 1_000L, hasInstantSource = false))
        assertEquals(90L, ZAudioController.computeSkipDebounceMs(nowMs = 1_349L, lastSwitchAtMs = 1_000L, hasInstantSource = false))
        assertEquals(10L, ZAudioController.computeSkipDebounceMs(nowMs = 1_350L, lastSwitchAtMs = 1_000L, hasInstantSource = false))
        assertEquals(10L, ZAudioController.computeSkipDebounceMs(nowMs = 1_000L, lastSwitchAtMs = 0L, hasInstantSource = false))
    }

    @Test
    fun bumpPrewarmGeneration_strictlyMonotonic() {
        val g1 = BypassChunkedDataSource.bumpPrewarmGeneration()
        val g2 = BypassChunkedDataSource.bumpPrewarmGeneration()
        val g3 = BypassChunkedDataSource.bumpPrewarmGeneration()
        assertTrue(g2 > g1 && g3 > g2)
    }

    @Test
    fun pickBestMatchingCandidate_rejectsUnrelatedAndAcceptsMatch() {
        val target = com.zmusic.mobile.model.TrackItem(
            id = "sc_1",
            title = "Midnight Drift",
            artist = "Kordhell",
            albumTitle = "Single",
            durationMs = 150_000L,
            coverUrl = "",
            thumbUrl = "",
            source = MusicSource.SOUNDCLOUD
        )
        val unrelated = com.zmusic.mobile.model.TrackItem(
            id = "ym_1",
            title = "Солнечный день",
            artist = "Другой Артист",
            albumTitle = "Альбом",
            durationMs = 210_000L,
            coverUrl = "",
            thumbUrl = "",
            source = MusicSource.YANDEX
        )
        val matching = com.zmusic.mobile.model.TrackItem(
            id = "ym_2",
            title = "Midnight Drift",
            artist = "Kordhell",
            albumTitle = "Single",
            durationMs = 151_000L,
            coverUrl = "",
            thumbUrl = "",
            source = MusicSource.YANDEX
        )
        assertEquals(null, MusicSourceRouter.pickBestMatchingCandidate(target, listOf(unrelated)))
        assertEquals(matching.id, MusicSourceRouter.pickBestMatchingCandidate(target, listOf(unrelated, matching))?.id)
    }

    @Test
    fun expandBilingualSearchQueries_usesOxxxymironSpelling() {
        val (queries, canonical) = MusicSourceRouter.expandBilingualSearchQueries("оксимирон")
        assertEquals("Oxxxymiron", canonical)
        assertTrue("Expected Oxxxymiron in $queries", queries.contains("Oxxxymiron"))
        assertFalse("Unexpected typo Oxxxymoron in $queries", queries.contains("Oxxxymoron"))
    }

    @Test
    fun shouldBypassHost_routesBlockedServicesAndKeepsYandexVkDirect() {
        assertTrue(DpiBypass.shouldBypassHost("api-v2.soundcloud.com"))
        assertTrue(DpiBypass.shouldBypassHost("playback.media-streaming.soundcloud.cloud"))
        assertTrue(DpiBypass.shouldBypassHost("i1.sndcdn.com"))
        assertTrue(DpiBypass.shouldBypassHost("music.youtube.com"))
        assertTrue(DpiBypass.shouldBypassHost("rr1---sn-abc.googlevideo.com"))
        assertTrue(DpiBypass.shouldBypassHost("open.spotify.com"))
        assertTrue(DpiBypass.shouldBypassHost("api-partner.spotify.com"))
        assertTrue(DpiBypass.shouldBypassHost("translate.googleapis.com"))
        assertFalse(DpiBypass.shouldBypassHost("api.music.yandex.net"))
        assertFalse(DpiBypass.shouldBypassHost("vk.com"))
    }

    @Test
    fun computeHeadAndTailRanges_handlesSmallMediumAndLargeBundles() {
        val chunk = 12 * 1024
        val head = 240 * 1024
        val tail = 192 * 1024

        // Already satisfied by first chunk
        assertTrue(BypassChunkedDataSource.computeHeadAndTailRanges(10_000L, chunk, head, tail, chunk).isEmpty())
        assertTrue(BypassChunkedDataSource.computeHeadAndTailRanges(chunk.toLong(), chunk, head, tail, chunk).isEmpty())

        // Medium bundle (<= head + tail): contiguous full coverage from firstChunkRead..total-1
        val medTotal = 300_000L
        val medRanges = BypassChunkedDataSource.computeHeadAndTailRanges(medTotal, chunk, head, tail, chunk)
        assertEquals(chunk.toLong(), medRanges.first().first)
        assertEquals(medTotal - 1L, medRanges.last().last)
        for (i in 1 until medRanges.size) {
            assertEquals(medRanges[i - 1].last + 1L, medRanges[i].first)
        }

        // Large 1.2 MB bundle: head slice + tail slice, skipping the middle!
        val largeTotal = 1_200_000L
        val largeRanges = BypassChunkedDataSource.computeHeadAndTailRanges(largeTotal, chunk, head, tail, chunk)
        assertEquals(chunk.toLong(), largeRanges.first().first)
        assertEquals(largeTotal - 1L, largeRanges.last().last)
        val totalRequestedBytes = largeRanges.sumOf { it.last - it.first + 1L }
        assertEquals((head - chunk).toLong() + tail.toLong(), totalRequestedBytes)
        val hasGap = (1 until largeRanges.size).any { largeRanges[it].first > largeRanges[it - 1].last + 1L }
        assertTrue("Expected skipped middle gap in $largeRanges", hasGap)
    }
}
