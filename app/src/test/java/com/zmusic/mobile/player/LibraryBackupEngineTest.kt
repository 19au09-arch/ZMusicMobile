package com.zmusic.mobile.player

import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.UserPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBackupEngineTest {

    private fun track(id: String, source: MusicSource = MusicSource.YANDEX, isDemo: Boolean = false) = TrackItem(
        id = id,
        title = "Title $id",
        artist = "Artist $id",
        source = source,
        isDemo = isDemo
    )

    @Test
    fun applyCustomTrackOrder_preservesExactDragOrderAndPrependsNewLikes() {
        val incoming = listOf(
            track("new_1:1"),
            track("c:10"),
            track("a:20"),
            track("b:30"),
            track("old_1:99")
        )
        val savedOrder = listOf("b", "c", "a")

        val result = applyCustomTrackOrder(incoming, savedOrder)
        assertEquals(
            listOf("new_1:1", "b:30", "c:10", "a:20", "old_1:99"),
            result.map { it.id }
        )
    }

    @Test
    fun updateCustomOrderOnLikeToggle_insertsNewAtTopAndRemovesUnliked() {
        val initial = listOf("a", "b", "c")
        val added = updateCustomOrderOnLikeToggle(initial, track("d:40"), isLiked = true)
        assertEquals(listOf("d", "a", "b", "c"), added)

        val movedToTop = updateCustomOrderOnLikeToggle(added, track("c:30"), isLiked = true)
        assertEquals(listOf("c", "d", "a", "b"), movedToTop)

        val removed = updateCustomOrderOnLikeToggle(movedToTop, track("a:10"), isLiked = false)
        assertEquals(listOf("c", "d", "b"), removed)
    }

    @Test
    fun mergePlaylistsPreservingOrder_keepsOrderDeduplicatesAndDropsEmptyDefaults() {
        val existing = listOf(
            UserPlaylist("pl_drive", "В дорогу", emptyList()),
            UserPlaylist("pl_chill", "Ночной вайб", emptyList()),
            UserPlaylist("pl_local", "Extra", listOf(track("x"))),
            UserPlaylist("pl_dup_name", "Мой вайб", emptyList())
        )
        val incoming = listOf(
            UserPlaylist("pl_2", "Мой вайб", listOf(track("t1"), track("t2"))),
            UserPlaylist("pl_1", "Спорт", listOf(track("t3"))),
            UserPlaylist("pl_2", "Дубликат", listOf(track("t9")))
        )

        val merged = mergePlaylistsPreservingOrder(existing, incoming)
        assertEquals(listOf("pl_2", "pl_1", "pl_local"), merged.map { it.id })
        assertEquals(listOf("t1", "t2"), merged[0].tracks.map { it.id })
    }

    @Test
    fun hasMeaningfulUserData_rejectsFreshInstallEmptyDefaults() {
        val defaultEmpty = listOf(
            UserPlaylist("pl_drive", "В дорогу", emptyList()),
            UserPlaylist("pl_chill", "Ночной вайб", emptyList())
        )
        assertFalse(
            hasMeaningfulUserData(
                likedTracks = listOf(track("demo_1", isDemo = true)),
                externalLikesCount = 0,
                playlists = defaultEmpty,
                customOrderCount = 0,
                downloadedCount = 0
            )
        )
        assertTrue(
            hasMeaningfulUserData(
                likedTracks = listOf(track("123:456")),
                externalLikesCount = 0,
                playlists = defaultEmpty,
                customOrderCount = 0,
                downloadedCount = 0
            )
        )
        assertTrue(
            hasMeaningfulUserData(
                likedTracks = emptyList(),
                externalLikesCount = 0,
                playlists = listOf(UserPlaylist("pl_1", "Test", listOf(track("sc_1", MusicSource.SOUNDCLOUD)))),
                customOrderCount = 0,
                downloadedCount = 0
            )
        )
    }

    @Test
    fun computeStableBackupFingerprint_ignoresTimestampAndDetectsOrderChange() {
        val base = FullBackupPayload(
            version = 3,
            exportedAt = 1000L,
            likedTracks = listOf(track("a:1"), track("b:2")),
            likedCustomOrder = listOf("a", "b"),
            playlists = listOf(UserPlaylist("pl_1", "Mix", listOf(track("t1")))),
            settings = BackupSettingsSnapshot(visualThemeId = 1, gaplessEnabled = true)
        )
        val sameWithNewTime = base.copy(exportedAt = 999999L)
        assertEquals(
            computeStableBackupFingerprint(base),
            computeStableBackupFingerprint(sameWithNewTime)
        )

        val reorderedOrder = base.copy(likedCustomOrder = listOf("b", "a"))
        assertFalse(computeStableBackupFingerprint(base) == computeStableBackupFingerprint(reorderedOrder))

        val reorderedLikes = base.copy(likedTracks = listOf(track("b:2"), track("a:1")))
        assertFalse(computeStableBackupFingerprint(base) == computeStableBackupFingerprint(reorderedLikes))
    }

    @Test
    fun computeStableBackupFingerprint_detectsTelegramAudioMapChange() {
        val base = FullBackupPayload(
            version = 3,
            exportedAt = 1000L,
            likedTracks = listOf(track("a:1")),
            telegramAudioFileIds = mapOf("a" to "file_id_1")
        )
        val sameDifferentOrder = base.copy(
            telegramAudioFileIds = linkedMapOf("b" to "file_id_2", "a" to "file_id_1")
        )
        val sameEntriesDiffInsertion = FullBackupPayload(
            version = 3,
            exportedAt = 2000L,
            likedTracks = listOf(track("a:1")),
            telegramAudioFileIds = linkedMapOf("a" to "file_id_1", "b" to "file_id_2")
        )
        assertFalse(computeStableBackupFingerprint(base) == computeStableBackupFingerprint(sameDifferentOrder))
        assertEquals(
            computeStableBackupFingerprint(sameDifferentOrder),
            computeStableBackupFingerprint(sameEntriesDiffInsertion)
        )
    }
}
