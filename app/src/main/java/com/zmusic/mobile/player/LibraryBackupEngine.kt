package com.zmusic.mobile.player

import com.zmusic.mobile.model.ListeningHistoryEntry
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.UserPlaylist
import org.json.JSONArray
import org.json.JSONObject

internal data class BackupExternalLike(
    val track: TrackItem,
    val likedAtMs: Long,
    val anchorYandexIds: List<String>
)

internal data class BackupSettingsSnapshot(
    val visualThemeId: Int? = null,
    val arthasSecretUnlocked: Boolean? = null,
    val dynamicAccentEnabled: Boolean? = null,
    val bpmPulseEnabled: Boolean? = null,
    val motionCoverEnabled: Boolean? = null,
    val simpleSettingsMode: Boolean? = null,
    val gaplessEnabled: Boolean? = null,
    val loudnessNormEnabled: Boolean? = null,
    val playPauseFadeMs: Int? = null,
    val streamQualityId: Int? = null,
    val musicSourceId: Int? = null,
    val autoResumeOnHeadset: Boolean? = null,
    val autoDownloadFavorites: Boolean? = null,
    val sleepFadeOutEnabled: Boolean? = null,
    val studioSoundModeId: Int? = null,
    val studioSoundIntensity: Float? = null,
    val studioStereoWidth: Float? = null,
    val eqEnabled: Boolean? = null,
    val eqPresetId: Int? = null,
    val eqBandsDb: List<Float>? = null,
    val bassBoostLevel: Float? = null,
    val playbackSpeed: Float? = null,
    val crossfadeSec: Float? = null,
    val waveMoodId: String? = null,
    val waveCharacterId: String? = null,
    val waveLanguageId: String? = null,
    val waveAllPlatformsMix: Boolean? = null
)

internal data class BackupStatsSnapshot(
    val totalListenedSeconds: Long,
    val totalTracksPlayedCount: Int,
    val artistPlayCounts: Map<String, Int>
)

internal data class FullBackupPayload(
    val version: Int = 3,
    val exportedAt: Long = System.currentTimeMillis(),
    val likedTracks: List<TrackItem> = emptyList(),
    val likedCustomOrder: List<String> = emptyList(),
    val externalLikes: List<BackupExternalLike> = emptyList(),
    val playlists: List<UserPlaylist> = emptyList(),
    val downloadedTracks: List<TrackItem> = emptyList(),
    val dislikedTrackIds: List<String> = emptyList(),
    val playQueue: List<TrackItem> = emptyList(),
    val currentIndex: Int = -1,
    val activeSourceTitle: String = "",
    val activeChipLabel: String = "",
    val lastTrackId: String = "",
    val listeningHistory: List<ListeningHistoryEntry> = emptyList(),
    val stats: BackupStatsSnapshot? = null,
    val settings: BackupSettingsSnapshot? = null,
    val telegramAudioFileIds: Map<String, String> = emptyMap()
)

/**
 * Pure-Kotlin ordering, merging, and safety helpers for Persistent Library Vault v3.
 * Zero org.json / Android dependencies so all logic is deterministically JVM-testable.
 */
internal fun canonicalTrackKey(track: TrackItem): String =
    if (track.source == MusicSource.YANDEX) track.id.substringBefore(":") else track.id

internal fun applyCustomTrackOrder(
    tracks: List<TrackItem>,
    customOrderKeys: List<String>
): List<TrackItem> {
    if (customOrderKeys.isEmpty() || tracks.isEmpty()) return tracks

    val deduped = ArrayList<TrackItem>(tracks.size)
    val seenInput = HashSet<String>(tracks.size)
    for (tr in tracks) {
        val key = canonicalTrackKey(tr)
        if (seenInput.add(key)) {
            deduped.add(tr)
        }
    }

    val orderSet = customOrderKeys.toHashSet()
    val byKey = HashMap<String, TrackItem>(deduped.size)
    var firstKnownIndex = -1
    for (i in deduped.indices) {
        val tr = deduped[i]
        val key = canonicalTrackKey(tr)
        byKey[key] = tr
        if (firstKnownIndex < 0 && key in orderSet) {
            firstKnownIndex = i
        }
    }
    if (firstKnownIndex < 0) return deduped

    val result = ArrayList<TrackItem>(deduped.size)
    val emitted = HashSet<String>(deduped.size)

    // New likes added above the previously ordered block stay at the top.
    for (i in 0 until firstKnownIndex) {
        val tr = deduped[i]
        val key = canonicalTrackKey(tr)
        if (key !in orderSet && emitted.add(key)) {
            result.add(tr)
        }
    }

    // Previously ordered tracks appear in exact saved drag-and-drop sequence.
    for (key in customOrderKeys) {
        val tr = byKey[key] ?: continue
        if (emitted.add(key)) {
            result.add(tr)
        }
    }

    // Remaining older/paginated tracks keep their relative order at the end.
    for (tr in deduped) {
        val key = canonicalTrackKey(tr)
        if (emitted.add(key)) {
            result.add(tr)
        }
    }

    return result
}

internal fun updateCustomOrderOnMove(currentTracksAfterMove: List<TrackItem>): List<String> {
    val out = ArrayList<String>(currentTracksAfterMove.size)
    val seen = HashSet<String>(currentTracksAfterMove.size)
    for (tr in currentTracksAfterMove) {
        if (tr.isDemo) continue
        val key = canonicalTrackKey(tr)
        if (key.isNotBlank() && seen.add(key)) {
            out.add(key)
        }
    }
    return out
}

internal fun updateCustomOrderOnLikeToggle(
    existingOrder: List<String>,
    track: TrackItem,
    isLiked: Boolean
): List<String> {
    if (existingOrder.isEmpty() || track.isDemo) return existingOrder
    val key = canonicalTrackKey(track)
    if (key.isBlank()) return existingOrder
    val filtered = existingOrder.filterNot { it == key }
    return if (isLiked) listOf(key) + filtered else filtered
}

internal fun mergePlaylistsPreservingOrder(
    existing: List<UserPlaylist>,
    incoming: List<UserPlaylist>
): List<UserPlaylist> {
    if (incoming.isEmpty()) return existing

    val filteredExisting = existing.filterNot {
        (it.id == "pl_drive" || it.id == "pl_chill") && it.tracks.isEmpty()
    }

    val result = ArrayList<UserPlaylist>(incoming.size + filteredExisting.size)
    val seenIds = HashSet<String>()
    val nonEmptyNames = HashSet<String>()

    for (pl in incoming) {
        if (pl.id.isBlank() || !seenIds.add(pl.id)) continue
        result.add(pl)
        if (pl.tracks.isNotEmpty()) {
            nonEmptyNames.add(pl.name.trim().lowercase())
        }
    }

    for (pl in filteredExisting) {
        if (pl.id in seenIds) continue
        val normName = pl.name.trim().lowercase()
        if (normName in nonEmptyNames) continue
        seenIds.add(pl.id)
        result.add(pl)
    }

    return result
}

internal fun hasMeaningfulUserData(
    likedTracks: List<TrackItem>,
    externalLikesCount: Int,
    playlists: List<UserPlaylist>,
    customOrderCount: Int,
    downloadedCount: Int
): Boolean {
    return externalLikesCount > 0 ||
        customOrderCount > 0 ||
        downloadedCount > 0 ||
        likedTracks.any { !it.isDemo } ||
        playlists.any { it.tracks.isNotEmpty() }
}

/**
 * Deterministic fingerprint over all meaningful backup content, ignoring [FullBackupPayload.exportedAt],
 * so background flushes skip redundant disk/MediaStore writes when nothing changed.
 */
internal fun computeStableBackupFingerprint(payload: FullBackupPayload): Int {
    var h = 17
    fun mixInt(v: Int) {
        h = 31 * h + v
    }
    fun mixLong(v: Long) {
        h = 31 * h + (v xor (v ushr 32)).toInt()
    }
    fun mixStr(s: String?) {
        mixInt(s?.hashCode() ?: 0)
    }

    mixInt(payload.version)
    mixInt(payload.likedTracks.size)
    for (tr in payload.likedTracks) {
        mixStr(tr.id)
    }
    mixInt(payload.likedCustomOrder.size)
    for (k in payload.likedCustomOrder) {
        mixStr(k)
    }
    mixInt(payload.externalLikes.size)
    for (rec in payload.externalLikes) {
        mixStr(rec.track.id)
        mixLong(rec.likedAtMs)
        mixInt(rec.anchorYandexIds.hashCode())
    }
    mixInt(payload.playlists.size)
    for (pl in payload.playlists) {
        mixStr(pl.id)
        mixStr(pl.name)
        mixInt(pl.tracks.size)
        for (tr in pl.tracks) {
            mixStr(tr.id)
        }
    }
    mixInt(payload.downloadedTracks.size)
    for (tr in payload.downloadedTracks) {
        mixStr(tr.id)
    }
    mixInt(payload.dislikedTrackIds.size)
    for (id in payload.dislikedTrackIds) {
        mixStr(id)
    }
    mixInt(payload.playQueue.size)
    for (tr in payload.playQueue) {
        mixStr(tr.id)
    }
    mixInt(payload.currentIndex)
    mixStr(payload.activeSourceTitle)
    mixStr(payload.activeChipLabel)
    mixStr(payload.lastTrackId)
    mixInt(payload.listeningHistory.size)
    payload.listeningHistory.firstOrNull()?.let {
        mixStr(it.track.id)
        mixLong(it.playedAtMs)
    }
    mixInt(payload.stats?.hashCode() ?: 0)
    mixInt(payload.settings?.hashCode() ?: 0)
    mixInt(payload.telegramAudioFileIds.size)
    for (k in payload.telegramAudioFileIds.keys.sorted()) {
        mixStr(k)
        mixStr(payload.telegramAudioFileIds[k])
    }
    return h
}

/**
 * JSON serializer/deserializer for ZMusic Persistent Library Vault v3.
 * Supports reading v3 (full vault), v2 (externalLikes + playlists), and legacy v1 (playlist array).
 * Intentionally excludes credentials (no tokens, no saved accounts).
 */
internal object LibraryBackupCodec {
    const val CURRENT_VERSION = 3
    private const val MAX_LIKED_TRACKS = 3000
    private const val MAX_QUEUE_TRACKS = 150
    private const val MAX_HISTORY_ENTRIES = 180
    private const val MAX_DISLIKED_IDS = 500
    private const val MAX_DOWNLOADED_TRACKS = 2000
    private const val MAX_TG_AUDIO_MAP = 2000

    private fun trackToJson(t: TrackItem): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("artist", t.artist)
        put("album", t.albumTitle)
        put("dur", t.durationMs)
        put("cover", t.coverUrl)
        put("thumb", t.thumbUrl)
        put("liked", t.liked)
        put("gain", t.normGainDb.toDouble())
        put("src", t.source.name)
        put("smeta", t.sourceMeta)
        if (t.likedAtMs > 0L) put("likedAt", t.likedAtMs)
    }

    private fun jsonToTrack(o: JSONObject): TrackItem? {
        val id = o.optString("id")
        val title = o.optString("title")
        if (id.isBlank() || title.isBlank()) return null
        return TrackItem(
            id = id,
            title = title,
            artist = o.optString("artist", "Неизвестный исполнитель"),
            albumTitle = o.optString("album", ""),
            durationMs = o.optLong("dur", 0L),
            coverUrl = o.optString("cover", ""),
            thumbUrl = o.optString("thumb", ""),
            liked = o.optBoolean("liked", false),
            normGainDb = o.optDouble("gain", 0.0).toFloat(),
            source = MusicSource.fromNameOrId(o.optString("src", "YANDEX")),
            sourceMeta = o.optString("smeta", ""),
            likedAtMs = o.optLong("likedAt", o.optLong("likedAtMs", 0L))
        )
    }

    private fun encodeSettings(s: BackupSettingsSnapshot): JSONObject = JSONObject().apply {
        s.visualThemeId?.let { put("visualThemeId", it) }
        s.arthasSecretUnlocked?.let { put("arthasSecretUnlocked", it) }
        s.dynamicAccentEnabled?.let { put("dynamicAccentEnabled", it) }
        s.bpmPulseEnabled?.let { put("bpmPulseEnabled", it) }
        s.motionCoverEnabled?.let { put("motionCoverEnabled", it) }
        s.simpleSettingsMode?.let { put("simpleSettingsMode", it) }
        s.gaplessEnabled?.let { put("gaplessEnabled", it) }
        s.loudnessNormEnabled?.let { put("loudnessNormEnabled", it) }
        s.playPauseFadeMs?.let { put("playPauseFadeMs", it) }
        s.streamQualityId?.let { put("streamQualityId", it) }
        s.musicSourceId?.let { put("musicSourceId", it) }
        s.autoResumeOnHeadset?.let { put("autoResumeOnHeadset", it) }
        s.autoDownloadFavorites?.let { put("autoDownloadFavorites", it) }
        s.sleepFadeOutEnabled?.let { put("sleepFadeOutEnabled", it) }
        s.studioSoundModeId?.let { put("studioSoundModeId", it) }
        s.studioSoundIntensity?.let { put("studioSoundIntensity", it.toDouble()) }
        s.studioStereoWidth?.let { put("studioStereoWidth", it.toDouble()) }
        s.eqEnabled?.let { put("eqEnabled", it) }
        s.eqPresetId?.let { put("eqPresetId", it) }
        s.eqBandsDb?.let { bands ->
            val arr = JSONArray()
            bands.forEach { arr.put(it.toDouble()) }
            put("eqBandsDb", arr)
        }
        s.bassBoostLevel?.let { put("bassBoostLevel", it.toDouble()) }
        s.playbackSpeed?.let { put("playbackSpeed", it.toDouble()) }
        s.crossfadeSec?.let { put("crossfadeSec", it.toDouble()) }
        s.waveMoodId?.let { put("waveMoodId", it) }
        s.waveCharacterId?.let { put("waveCharacterId", it) }
        s.waveLanguageId?.let { put("waveLanguageId", it) }
        s.waveAllPlatformsMix?.let { put("waveAllPlatformsMix", it) }
    }

    private fun decodeSettings(o: JSONObject): BackupSettingsSnapshot {
        fun optIntOrNull(k: String): Int? = if (o.has(k) && !o.isNull(k)) o.optInt(k) else null
        fun optBoolOrNull(k: String): Boolean? = if (o.has(k) && !o.isNull(k)) o.optBoolean(k) else null
        fun optFloatOrNull(k: String): Float? = if (o.has(k) && !o.isNull(k)) o.optDouble(k).toFloat() else null
        fun optStrOrNull(k: String): String? = if (o.has(k) && !o.isNull(k)) o.optString(k) else null
        val bands = o.optJSONArray("eqBandsDb")?.let { arr ->
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optDouble(i, 0.0).toFloat()
                    add(if (v.isFinite()) v else 0f)
                }
            }
        }
        return BackupSettingsSnapshot(
            visualThemeId = optIntOrNull("visualThemeId"),
            arthasSecretUnlocked = optBoolOrNull("arthasSecretUnlocked"),
            dynamicAccentEnabled = optBoolOrNull("dynamicAccentEnabled"),
            bpmPulseEnabled = optBoolOrNull("bpmPulseEnabled"),
            motionCoverEnabled = optBoolOrNull("motionCoverEnabled"),
            simpleSettingsMode = optBoolOrNull("simpleSettingsMode"),
            gaplessEnabled = optBoolOrNull("gaplessEnabled"),
            loudnessNormEnabled = optBoolOrNull("loudnessNormEnabled"),
            playPauseFadeMs = optIntOrNull("playPauseFadeMs"),
            streamQualityId = optIntOrNull("streamQualityId"),
            musicSourceId = optIntOrNull("musicSourceId"),
            autoResumeOnHeadset = optBoolOrNull("autoResumeOnHeadset"),
            autoDownloadFavorites = optBoolOrNull("autoDownloadFavorites"),
            sleepFadeOutEnabled = optBoolOrNull("sleepFadeOutEnabled"),
            studioSoundModeId = optIntOrNull("studioSoundModeId"),
            studioSoundIntensity = optFloatOrNull("studioSoundIntensity"),
            studioStereoWidth = optFloatOrNull("studioStereoWidth"),
            eqEnabled = optBoolOrNull("eqEnabled"),
            eqPresetId = optIntOrNull("eqPresetId"),
            eqBandsDb = bands,
            bassBoostLevel = optFloatOrNull("bassBoostLevel"),
            playbackSpeed = optFloatOrNull("playbackSpeed"),
            crossfadeSec = optFloatOrNull("crossfadeSec"),
            waveMoodId = optStrOrNull("waveMoodId"),
            waveCharacterId = optStrOrNull("waveCharacterId"),
            waveLanguageId = optStrOrNull("waveLanguageId"),
            waveAllPlatformsMix = optBoolOrNull("waveAllPlatformsMix")
        )
    }

    fun encodeV3(payload: FullBackupPayload, indentSpaces: Int = 2): String {
        val root = JSONObject()
        root.put("zmusicBackupVersion", CURRENT_VERSION)
        root.put("exportedAt", payload.exportedAt)

        val likedArr = JSONArray()
        payload.likedTracks.filterNot { it.isDemo }.take(MAX_LIKED_TRACKS).forEach {
            likedArr.put(trackToJson(it.copy(liked = true)))
        }
        root.put("likedTracks", likedArr)

        val orderArr = JSONArray()
        payload.likedCustomOrder.distinct().take(MAX_LIKED_TRACKS).forEach { orderArr.put(it) }
        root.put("likedCustomOrder", orderArr)

        val extArr = JSONArray()
        payload.externalLikes.forEach { rec ->
            val o = trackToJson(rec.track.copy(liked = true, likedAtMs = rec.likedAtMs))
            o.put("likedAtMs", rec.likedAtMs)
            val aArr = JSONArray()
            rec.anchorYandexIds.forEach { aArr.put(it) }
            o.put("anchors", aArr)
            extArr.put(o)
        }
        root.put("externalLikes", extArr)

        val plArr = JSONArray()
        payload.playlists.forEach { pl ->
            val o = JSONObject()
            o.put("id", pl.id)
            o.put("name", pl.name)
            val tArr = JSONArray()
            pl.tracks.filterNot { it.isDemo }.forEach { tArr.put(trackToJson(it)) }
            o.put("tracks", tArr)
            plArr.put(o)
        }
        root.put("playlists", plArr)

        val dlArr = JSONArray()
        payload.downloadedTracks.filterNot { it.isDemo }.take(MAX_DOWNLOADED_TRACKS).forEach {
            dlArr.put(trackToJson(it))
        }
        root.put("downloadedTracks", dlArr)

        val dislikeArr = JSONArray()
        payload.dislikedTrackIds.distinct().take(MAX_DISLIKED_IDS).forEach { dislikeArr.put(it) }
        root.put("dislikedTrackIds", dislikeArr)

        val qArr = JSONArray()
        payload.playQueue.filterNot { it.isDemo }.take(MAX_QUEUE_TRACKS).forEach { qArr.put(trackToJson(it)) }
        root.put("playQueue", qArr)
        root.put("currentIndex", payload.currentIndex)
        root.put("activeSourceTitle", payload.activeSourceTitle)
        root.put("activeChipLabel", payload.activeChipLabel)
        root.put("lastTrackId", payload.lastTrackId)

        val hArr = JSONArray()
        payload.listeningHistory.filterNot { it.track.isDemo }.take(MAX_HISTORY_ENTRIES).forEach { entry ->
            hArr.put(JSONObject().apply {
                put("playedAtMs", entry.playedAtMs)
                put("track", trackToJson(entry.track))
            })
        }
        root.put("listeningHistory", hArr)

        payload.stats?.let { st ->
            root.put("stats", JSONObject().apply {
                put("totalListenedSeconds", st.totalListenedSeconds)
                put("totalTracksPlayedCount", st.totalTracksPlayedCount)
                val artObj = JSONObject()
                st.artistPlayCounts.forEach { (k, v) -> artObj.put(k, v) }
                put("artistPlayCounts", artObj)
            })
        }

        payload.settings?.let { st ->
            root.put("settings", encodeSettings(st))
        }

        if (payload.telegramAudioFileIds.isNotEmpty()) {
            val tgObj = JSONObject()
            var count = 0
            for ((k, v) in payload.telegramAudioFileIds) {
                if (count >= MAX_TG_AUDIO_MAP) break
                val cleanK = k.trim()
                val cleanV = v.trim()
                if (cleanK.isNotBlank() && cleanV.isNotBlank()) {
                    tgObj.put(cleanK, cleanV)
                    count++
                }
            }
            root.put("tgAudioFiles", tgObj)
        }

        return if (indentSpaces > 0) root.toString(indentSpaces) else root.toString()
    }

    private fun parsePlaylistsArray(arr: JSONArray?): List<UserPlaylist> {
        if (arr == null) return emptyList()
        val out = ArrayList<UserPlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim().ifBlank { "Импорт #${i + 1}" }
            val id = o.optString("id").trim().ifBlank { "pl_imp_${i}_$name".hashCode().toString() }
            val tArr = o.optJSONArray("tracks")
            val tracks = buildList {
                if (tArr != null) {
                    for (j in 0 until tArr.length()) {
                        tArr.optJSONObject(j)?.let { jsonToTrack(it) }?.let { add(it) }
                    }
                }
            }
            out.add(UserPlaylist(id, name, tracks))
        }
        return out
    }

    private fun parseTracksArray(arr: JSONArray?): List<TrackItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<TrackItem>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { jsonToTrack(it) }?.let { out.add(it) }
        }
        return out
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    fun decode(rawJson: String): FullBackupPayload? {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return null
        return try {
            if (trimmed.startsWith("[")) {
                val playlists = parsePlaylistsArray(JSONArray(trimmed))
                if (playlists.isEmpty()) return null
                return FullBackupPayload(version = 1, exportedAt = 0L, playlists = playlists)
            }
            if (!trimmed.startsWith("{")) return null

            val root = JSONObject(trimmed)
            val isStructuredVault = root.has("zmusicBackupVersion") ||
                root.has("externalLikes") ||
                root.has("playlists") ||
                root.has("likedTracks") ||
                root.has("likedCustomOrder") ||
                root.has("downloadedTracks") ||
                root.has("settings") ||
                root.has("tgAudioFiles")

            if (!isStructuredVault) {
                val single = parsePlaylistsArray(JSONArray().put(root))
                return if (single.isEmpty()) null else FullBackupPayload(version = 1, exportedAt = 0L, playlists = single)
            }

            val extArr = root.optJSONArray("externalLikes")
            val externalLikes = ArrayList<BackupExternalLike>()
            if (extArr != null) {
                for (i in 0 until extArr.length()) {
                    val obj = extArr.optJSONObject(i) ?: continue
                    val tr = jsonToTrack(obj) ?: continue
                    if (tr.source == MusicSource.YANDEX) continue
                    val likedAt = obj.optLong("likedAtMs", obj.optLong("likedAt", 0L))
                    val anchors = parseStringArray(obj.optJSONArray("anchors"))
                    externalLikes.add(
                        BackupExternalLike(
                            track = tr.copy(liked = true, likedAtMs = likedAt),
                            likedAtMs = likedAt,
                            anchorYandexIds = anchors
                        )
                    )
                }
            }

            val histArr = root.optJSONArray("listeningHistory")
            val history = ArrayList<ListeningHistoryEntry>()
            if (histArr != null) {
                for (i in 0 until histArr.length()) {
                    val item = histArr.optJSONObject(i) ?: continue
                    val tr = item.optJSONObject("track")?.let { jsonToTrack(it) } ?: continue
                    history.add(ListeningHistoryEntry(tr, item.optLong("playedAtMs", 0L)))
                }
            }

            val stats = root.optJSONObject("stats")?.let { so ->
                val counts = HashMap<String, Int>()
                so.optJSONObject("artistPlayCounts")?.let { ao ->
                    val keys = ao.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        counts[k] = ao.optInt(k, 0)
                    }
                }
                BackupStatsSnapshot(
                    totalListenedSeconds = so.optLong("totalListenedSeconds", 0L),
                    totalTracksPlayedCount = so.optInt("totalTracksPlayedCount", 0),
                    artistPlayCounts = counts
                )
            }

            val settings = root.optJSONObject("settings")?.let { decodeSettings(it) }

            val tgAudioMap = HashMap<String, String>()
            root.optJSONObject("tgAudioFiles")?.let { to ->
                val keys = to.keys()
                while (keys.hasNext()) {
                    val k = keys.next().trim()
                    val v = to.optString(k, "").trim()
                    if (k.isNotBlank() && v.isNotBlank()) {
                        tgAudioMap[k] = v
                    }
                }
            }

            FullBackupPayload(
                version = root.optInt("zmusicBackupVersion", 2),
                exportedAt = root.optLong("exportedAt", 0L),
                likedTracks = parseTracksArray(root.optJSONArray("likedTracks")).map { it.copy(liked = true) },
                likedCustomOrder = parseStringArray(root.optJSONArray("likedCustomOrder")),
                externalLikes = externalLikes,
                playlists = parsePlaylistsArray(root.optJSONArray("playlists")),
                downloadedTracks = parseTracksArray(root.optJSONArray("downloadedTracks")),
                dislikedTrackIds = parseStringArray(root.optJSONArray("dislikedTrackIds")),
                playQueue = parseTracksArray(root.optJSONArray("playQueue")),
                currentIndex = root.optInt("currentIndex", -1),
                activeSourceTitle = root.optString("activeSourceTitle", ""),
                activeChipLabel = root.optString("activeChipLabel", ""),
                lastTrackId = root.optString("lastTrackId", ""),
                listeningHistory = history,
                stats = stats,
                settings = settings,
                telegramAudioFileIds = tgAudioMap
            )
        } catch (_: Exception) {
            null
        }
    }
}
