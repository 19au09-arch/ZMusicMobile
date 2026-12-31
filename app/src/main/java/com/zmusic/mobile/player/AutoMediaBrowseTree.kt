package com.zmusic.mobile.player

import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.os.Bundle
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.WaveMood

/**
 * Android Auto & SystemUI MediaBrowser browse tree using framework MediaBrowser APIs (0 KB extra deps).
 */
object AutoMediaBrowseTree {

    const val ROOT_ID = "zmusic_root"
    private const val CAT_WAVE = "cat_wave"
    private const val CAT_LIKED = "cat_liked"
    private const val CAT_OFFLINE = "cat_offline"
    private const val CAT_PLAYLISTS = "cat_playlists"
    private const val CAT_QUEUE = "cat_queue"

    private fun browsableItem(id: String, title: String, subtitle: String = ""): MediaBrowser.MediaItem {
        val desc = MediaDescription.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setSubtitle(subtitle)
            .build()
        return MediaBrowser.MediaItem(desc, MediaBrowser.MediaItem.FLAG_BROWSABLE)
    }

    private fun playableItem(
        id: String,
        title: String,
        subtitle: String = "",
        description: String = ""
    ): MediaBrowser.MediaItem {
        val desc = MediaDescription.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setDescription(description)
            .build()
        return MediaBrowser.MediaItem(desc, MediaBrowser.MediaItem.FLAG_PLAYABLE)
    }

    private fun trackMediaItem(prefix: String, track: TrackItem): MediaBrowser.MediaItem =
        playableItem(
            id = "$prefix:${track.id}",
            title = track.title,
            subtitle = track.artist,
            description = track.albumTitle.ifBlank { track.source.title }
        )

    fun loadChildren(ctrl: ZAudioController, parentId: String): MutableList<MediaBrowser.MediaItem> {
        val items = ArrayList<MediaBrowser.MediaItem>()
        when {
            parentId == ROOT_ID -> {
                items.add(browsableItem(CAT_WAVE, "Моя волна", "Живой поток и настроения"))
                items.add(browsableItem(CAT_LIKED, "Мне нравится", "${ctrl.likedTracks.size} треков"))
                items.add(
                    browsableItem(
                        CAT_OFFLINE,
                        "Офлайн и На устройстве",
                        "${ctrl.downloadedTrackIds.size + ctrl.localDeviceTracks.size} треков"
                    )
                )
                items.add(
                    browsableItem(
                        CAT_PLAYLISTS,
                        "Плейлисты и Очередь",
                        "${ctrl.userPlaylists.size} плейлистов"
                    )
                )
            }
            parentId == CAT_WAVE -> {
                items.add(playableItem("wave:my", "Моя волна", "Умный персональный поток"))
                items.add(playableItem("wave:collection", "Волна по коллекции", "По вашим лайкам"))
                WaveMood.entries.forEach { mood ->
                    items.add(playableItem("wave:mood:${mood.id}", "Волна: ${mood.title}", mood.badge))
                }
            }
            parentId == CAT_LIKED -> {
                ctrl.likedTracks.take(150).forEach { tr ->
                    items.add(trackMediaItem("liked", tr))
                }
            }
            parentId == CAT_OFFLINE -> {
                val seen = HashSet<String>()
                ctrl.getDownloadedTracksList().take(150).forEach { tr ->
                    if (seen.add(tr.id)) items.add(trackMediaItem("offline", tr))
                }
                ctrl.localDeviceTracks.take(150).forEach { tr ->
                    if (seen.add(tr.id)) items.add(trackMediaItem("local", tr))
                }
            }
            parentId == CAT_PLAYLISTS -> {
                if (ctrl.playQueue.isNotEmpty()) {
                    items.add(browsableItem(CAT_QUEUE, "Текущая очередь", "${ctrl.playQueue.size} треков"))
                }
                ctrl.userPlaylists.forEach { pl ->
                    items.add(browsableItem("pl_dir:${pl.id}", pl.name, "${pl.tracks.size} треков"))
                }
            }
            parentId == CAT_QUEUE -> {
                ctrl.playQueue.take(150).forEachIndexed { idx, tr ->
                    items.add(playableItem("queue:$idx", tr.title, tr.artist, ctrl.activeSourceTitle))
                }
            }
            parentId.startsWith("pl_dir:") -> {
                val plId = parentId.removePrefix("pl_dir:")
                val pl = ctrl.userPlaylists.firstOrNull { it.id == plId }
                pl?.tracks?.take(150)?.forEachIndexed { idx, tr ->
                    items.add(playableItem("pl_track:$plId:$idx", tr.title, tr.artist, pl.name))
                }
            }
        }
        return items
    }

    fun playFromMediaId(ctrl: ZAudioController, mediaId: String, extras: Bundle? = null) {
        when {
            mediaId == "wave:my" -> ctrl.startWaveStation("user:onyourwave")
            mediaId == "wave:collection" -> ctrl.startWaveByCollection()
            mediaId.startsWith("wave:mood:") -> {
                val moodId = mediaId.removePrefix("wave:mood:")
                val mood = WaveMood.fromId(moodId)
                if (mood != null) {
                    ctrl.selectWaveMood(mood)
                } else {
                    ctrl.startWaveStation("user:onyourwave")
                }
            }
            mediaId.startsWith("liked:") -> {
                val tid = mediaId.removePrefix("liked:")
                val list = ctrl.likedTracks.toList()
                val idx = list.indexOfFirst { it.id == tid }
                if (idx >= 0) ctrl.playTrackFromList(list, idx, "Мне нравится", "Лайки")
            }
            mediaId.startsWith("offline:") -> {
                val tid = mediaId.removePrefix("offline:")
                val list = ctrl.getDownloadedTracksList()
                val idx = list.indexOfFirst { it.id == tid }
                if (idx >= 0) ctrl.playTrackFromList(list, idx, "Скачанные треки", "Офлайн")
            }
            mediaId.startsWith("local:") -> {
                val tid = mediaId.removePrefix("local:")
                val list = ctrl.localDeviceTracks.toList()
                val idx = list.indexOfFirst { it.id == tid }
                if (idx >= 0) ctrl.playTrackFromList(list, idx, "На устройстве", "Локально")
            }
            mediaId.startsWith("queue:") -> {
                val idx = mediaId.removePrefix("queue:").toIntOrNull() ?: 0
                if (idx in ctrl.playQueue.indices) ctrl.playQueueIndex(idx)
            }
            mediaId.startsWith("pl_track:") -> {
                val rest = mediaId.removePrefix("pl_track:")
                val plId = rest.substringBeforeLast(":")
                val idx = rest.substringAfterLast(":").toIntOrNull() ?: 0
                val pl = ctrl.userPlaylists.firstOrNull { it.id == plId }
                if (pl != null && idx in pl.tracks.indices) {
                    ctrl.playTrackFromList(pl.tracks, idx, pl.name, "Плейлист")
                }
            }
            else -> {
                if (extras != null && ctrl.currentTrack == null && ctrl.playQueue.isNotEmpty()) {
                    ctrl.playQueueIndex(0)
                }
            }
        }
    }

    fun playFromSearch(ctrl: ZAudioController, rawQuery: String) {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) {
            if (ctrl.currentTrack != null) ctrl.resume() else ctrl.startWaveStation("user:onyourwave")
            return
        }
        val pool = (ctrl.likedTracks + ctrl.getDownloadedTracksList() + ctrl.localDeviceTracks).distinctBy { it.id }
        val matchIdx = pool.indexOfFirst {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
        if (matchIdx >= 0) {
            ctrl.playTrackFromList(pool, matchIdx, "Поиск: $rawQuery", "Auto")
        } else {
            ctrl.startWaveStation("user:onyourwave")
        }
    }
}
