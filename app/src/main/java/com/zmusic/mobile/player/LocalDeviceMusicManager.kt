package com.zmusic.mobile.player

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Local device audio scanner (MediaStore.Audio + app-imported MP3/FLAC/OGG/M4A/WAV)
 * and ID3v2.3 public exporter into Music/ZMusic. Zero extra dependencies, zero `!!`.
 */
object LocalDeviceMusicManager {

    private val AUDIO_EXTS = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "opus")

    fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasAudioReadPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, requiredAudioPermission()) == PackageManager.PERMISSION_GRANTED
    }

    fun importedLocalDir(context: Context): File =
        File(context.filesDir, "imported_local").apply { mkdirs() }

    private fun sanitizeFileName(raw: String, fallback: String): String {
        val cleaned = raw
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
        return cleaned.ifBlank { fallback }
    }

    internal fun isAudioFileName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTS
    }

    internal const val MIN_LOCAL_TRACK_DURATION_MS: Long = 45_000L

    internal fun isWithinLocalDurationLimit(
        durMs: Long,
        maxDurationMs: Long,
        minDurationMs: Long = MIN_LOCAL_TRACK_DURATION_MS
    ): Boolean {
        if (durMs < minDurationMs) return false
        if (maxDurationMs > 0L && durMs > maxDurationMs) return false
        return true
    }

    internal fun isExcludedSystemOrVoicePath(relOrAbsPath: String): Boolean {
        val p = relOrAbsPath.replace('\\', '/').lowercase()
        return p.contains("whatsapp voice notes") ||
            p.contains("whatsapp audio/sent") ||
            p.contains("callrecordings") ||
            p.contains("call_rec") ||
            p.contains("sound_recorder/call") ||
            p.contains("recordings/call") ||
            p.contains("voice recorder") ||
            p.contains("/ringtones/") ||
            p.startsWith("ringtones/") ||
            p.contains("/notifications/") ||
            p.startsWith("notifications/") ||
            p.contains("/alarms/") ||
            p.startsWith("alarms/") ||
            p.contains("/android/data/") ||
            p.contains("/android/obb/")
    }

    internal fun splitArtistTitleFallback(
        rawTitle: String,
        rawArtist: String,
        displayName: String,
        fallbackArtist: String = "На устройстве"
    ): Pair<String, String> {
        val cleanArtist = if (rawArtist.isBlank() || rawArtist.equals("<unknown>", ignoreCase = true)) "" else rawArtist.trim()
        val baseTitle = rawTitle.trim().ifBlank { displayName.substringBeforeLast('.').trim() }
        if (cleanArtist.isEmpty() && baseTitle.isNotBlank()) {
            val separators = listOf(" - ", " — ", " – ")
            for (sep in separators) {
                val idx = baseTitle.indexOf(sep)
                if (idx > 0 && idx + sep.length < baseTitle.length) {
                    val left = baseTitle.substring(0, idx).trim()
                    val right = baseTitle.substring(idx + sep.length).trim()
                    if (left.length in 1..60 && right.isNotBlank()) {
                        return left to right
                    }
                }
            }
        }
        return cleanArtist.ifBlank { fallbackArtist } to baseTitle.ifBlank { "Аудио" }
    }

    @Suppress("DEPRECATION")
    private fun collectUnindexedPublicAudioFiles(
        seenFileKeys: Set<String>,
        seenPaths: Set<String>
    ): List<File> {
        val out = ArrayList<File>(32)
        val roots = listOfNotNull(
            try { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) } catch (_: Throwable) { null },
            try { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) } catch (_: Throwable) { null },
            try { File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Telegram") } catch (_: Throwable) { null }
        ).filter { it.exists() && it.isDirectory }.distinctBy { it.absolutePath.lowercase() }

        var inspected = 0
        val maxInspect = 400
        val maxCollect = 60

        fun walkDir(dir: File, depth: Int) {
            if (depth > 2 || inspected >= maxInspect || out.size >= maxCollect) return
            val children = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
            for (child in children) {
                if (inspected >= maxInspect || out.size >= maxCollect) return
                val abs = child.absolutePath
                if (isExcludedSystemOrVoicePath(abs)) continue
                if (child.isDirectory) {
                    if (!child.name.startsWith(".")) {
                        walkDir(child, depth + 1)
                    }
                } else if (child.isFile) {
                    inspected++
                    if (!isAudioFileName(child.name)) continue
                    val len = child.length()
                    if (len < 16_384L) continue
                    val pathKey = abs.lowercase()
                    val fileKey = "${child.name.lowercase()}|$len"
                    if (pathKey in seenPaths || fileKey in seenFileKeys) continue
                    out.add(child)
                }
            }
        }

        for (root in roots) {
            walkDir(root, 0)
        }
        return out
    }

    fun scanDeviceAudioTracks(
        context: Context,
        likedIds: Set<String>,
        overrides: TrackMetadataOverrideStore,
        maxDurationMs: Long = 0L
    ): List<TrackItem> {
        val results = ArrayList<TrackItem>(128)
        val seenKeys = HashSet<String>()
        val seenFileKeys = HashSet<String>()
        val seenPaths = HashSet<String>()

        // 1. Manually imported audio files inside filesDir/imported_local (work even without MediaStore permission!)
        val impDir = importedLocalDir(context)
        impDir.listFiles()
            ?.filter { it.isFile && isAudioFileName(it.name) && it.length() > 4 * 1024L }
            ?.sortedByDescending { it.lastModified() }
            ?.forEach { file ->
                val tr = buildTrackItemFromLocalFile(
                    file = file,
                    id = "local_imp_${file.nameWithoutExtension}",
                    likedIds = likedIds,
                    overrides = overrides
                )
                if (tr != null) {
                    results.add(tr)
                    seenKeys.add(tr.id)
                    seenFileKeys.add("${file.name.lowercase()}|${file.length()}")
                    seenPaths.add(file.absolutePath.lowercase())
                }
            }

        // 2. Shared phone music library via MediaStore.Audio
        if (hasAudioReadPermission(context)) {
            val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.RELATIVE_PATH
            } else {
                "_data"
            }
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.IS_MUSIC,
                MediaStore.Audio.Media.IS_RINGTONE,
                MediaStore.Audio.Media.IS_NOTIFICATION,
                MediaStore.Audio.Media.IS_ALARM,
                pathColumn
            )
            val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
            try {
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                    val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                    val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                    val isMusicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                    val isRingtoneCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
                    val isNotifCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
                    val isAlarmCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
                    val pathCol = cursor.getColumnIndex(pathColumn)

                    while (cursor.moveToNext()) {
                        if (idCol < 0) continue
                        val mediaId = cursor.getLong(idCol)
                        val durMs = if (durCol >= 0) cursor.getLong(durCol) else 0L
                        val displayName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                        val fileSize = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val isMusic = if (isMusicCol >= 0) cursor.getInt(isMusicCol) else 0
                        val isRingtone = if (isRingtoneCol >= 0) cursor.getInt(isRingtoneCol) else 0
                        val isNotif = if (isNotifCol >= 0) cursor.getInt(isNotifCol) else 0
                        val isAlarm = if (isAlarmCol >= 0) cursor.getInt(isAlarmCol) else 0
                        val relOrDataPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""

                        if (fileSize in 1 until 16_384L) continue
                        if ((isRingtone == 1 || isNotif == 1 || isAlarm == 1) && isMusic != 1) continue
                        if (relOrDataPath.isNotBlank() && isExcludedSystemOrVoicePath(relOrDataPath)) continue
                        if (isMusic != 1 && !isAudioFileName(displayName)) continue

                        val lowerPath = relOrDataPath.lowercase()
                        val minDur = MIN_LOCAL_TRACK_DURATION_MS
                        if (!isWithinLocalDurationLimit(durMs, maxDurationMs, minDur)) continue
                        if (lowerPath.isNotBlank() && isExcludedSystemOrVoicePath(lowerPath)) continue

                        val trackId = "local_ms_$mediaId"
                        if (!seenKeys.add(trackId)) continue

                        val rawTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty().trim() else ""
                        val rawArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty().trim() else ""
                        val (artist, title) = splitArtistTitleFallback(rawTitle, rawArtist, displayName)
                        val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol).orEmpty().trim() else ""
                        val album = if (rawAlbum == "<unknown>") "" else rawAlbum
                        val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else -1L
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId).toString()
                        val artUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            contentUri
                        } else if (albumId > 0L) {
                            "content://media/external/audio/albumart/$albumId"
                        } else {
                            ""
                        }

                        if (displayName.isNotBlank() && fileSize > 0L) {
                            seenFileKeys.add("${displayName.lowercase()}|$fileSize")
                        }
                        if (relOrDataPath.startsWith("/")) {
                            seenPaths.add(relOrDataPath.lowercase())
                        }

                        val base = TrackItem(
                            id = trackId,
                            title = title,
                            artist = artist,
                            albumTitle = album,
                            durationMs = durMs,
                            coverUrl = artUri,
                            thumbUrl = artUri,
                            liked = likedIds.contains(trackId),
                            source = MusicSource.LOCAL,
                            sourceMeta = contentUri
                        )
                        results.add(overrides.applyTo(base))
                    }
                }
            } catch (_: Throwable) {}

            // 3. Fast fallback for freshly dropped files in Music/Download/Telegram not yet indexed by MediaStore
            val unindexed = collectUnindexedPublicAudioFiles(seenFileKeys, seenPaths)
            if (unindexed.isNotEmpty()) {
                for (file in unindexed) {
                    val fsId = "local_fs_${file.absolutePath.hashCode().toUInt().toString(16)}"
                    if (!seenKeys.add(fsId)) continue
                    val tr = buildTrackItemFromLocalFile(
                        file = file,
                        id = fsId,
                        likedIds = likedIds,
                        overrides = overrides
                    )
                    if (tr != null && isWithinLocalDurationLimit(tr.durationMs, maxDurationMs)) {
                        results.add(tr)
                    }
                }
                try {
                    MediaScannerConnection.scanFile(
                        context,
                        unindexed.map { it.absolutePath }.toTypedArray(),
                        null,
                        null
                    )
                } catch (_: Throwable) {}
            }
        }

        return results
    }

    private fun buildTrackItemFromLocalFile(
        file: File,
        id: String,
        likedIds: Set<String>,
        overrides: TrackMetadataOverrideStore
    ): TrackItem? {
        if (!file.exists() || file.length() < 1024L) return null
        val id3 = if (file.extension.equals("mp3", ignoreCase = true)) {
            Id3TagAndAudioEditor.readId3v2Tags(file)
        } else null
        var retTitle = ""
        var retArtist = ""
        var retAlbum = ""
        var durMs = 0L
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            retTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim()
            retArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
            retAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim()
            durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
        } finally {
            try { mmr.release() } catch (_: Throwable) {}
        }
        val title = id3?.title?.takeIf { it.isNotBlank() }
            ?: retTitle.ifBlank { file.nameWithoutExtension }
        val artist = id3?.artist?.takeIf { it.isNotBlank() }
            ?: retArtist.ifBlank { "Импортированный" }
        val album = id3?.album?.takeIf { it.isNotBlank() } ?: retAlbum
        val coverUrl = if (id3?.coverBytes != null) "id3cover://${file.absolutePath}" else ""
        val base = TrackItem(
            id = id,
            title = title,
            artist = artist,
            albumTitle = album,
            durationMs = durMs.coerceAtLeast(1000L),
            coverUrl = coverUrl,
            thumbUrl = coverUrl,
            liked = likedIds.contains(id),
            source = MusicSource.LOCAL,
            sourceMeta = Uri.fromFile(file).toString()
        )
        return overrides.applyTo(base)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun importAudioFileFromUri(
        context: Context,
        uri: Uri,
        overrides: TrackMetadataOverrideStore,
        likedIds: Set<String>
    ): TrackItem? {
        return try {
            val rawName = queryDisplayName(context, uri).ifBlank {
                uri.lastPathSegment?.substringAfterLast('/') ?: "track_${System.currentTimeMillis()}.mp3"
            }
            val ext = rawName.substringAfterLast('.', "mp3").lowercase().let {
                if (it in AUDIO_EXTS) it else "mp3"
            }
            val baseName = sanitizeFileName(rawName.substringBeforeLast('.'), "track_${System.currentTimeMillis()}")
            val stamp = System.currentTimeMillis()
            val safeKey = "${baseName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36)}_$stamp"
            val dest = File(importedLocalDir(context), "$safeKey.$ext")
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: return null
            if (copied < 2048L) {
                dest.delete()
                return null
            }
            buildTrackItemFromLocalFile(
                file = dest,
                id = "local_imp_${dest.nameWithoutExtension}",
                likedIds = likedIds,
                overrides = overrides
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun exportTrackToPublicMusic(
        context: Context,
        track: TrackItem,
        sourceFile: File,
        coverBitmap: Bitmap?,
        lyricsText: String = ""
    ): Result<String> {
        return try {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                return Result.failure(IllegalStateException("Аудиофайл не найден на устройстве"))
            }
            val rawBytes = sourceFile.readBytes()
            val existingCover = Id3TagAndAudioEditor.readId3v2Tags(rawBytes)?.coverBytes
            val jpegBytes = coverBitmap?.takeIf { !it.isRecycled }?.let { bmp ->
                try {
                    ByteArrayOutputStream().use { bos ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 90, bos)
                        bos.toByteArray()
                    }
                } catch (_: Throwable) {
                    null
                }
            } ?: existingCover

            val taggedBytes = if (sourceFile.extension.equals("mp3", ignoreCase = true) ||
                Id3TagAndAudioEditor.skipId3v2Offset(rawBytes) > 0 ||
                (rawBytes.size > 2 && rawBytes[0] == 0xFF.toByte() && (rawBytes[1].toInt() and 0xE0) == 0xE0)
            ) {
                Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(
                    rawMp3Bytes = rawBytes,
                    title = track.title,
                    artist = track.artist,
                    album = track.albumTitle.ifBlank { "ZMusic" },
                    lyrics = lyricsText,
                    coverBytes = jpegBytes,
                    coverMime = "image/jpeg"
                )
            } else {
                rawBytes
            }

            val ext = sourceFile.extension.lowercase().let { if (it in AUDIO_EXTS) it else "mp3" }
            val safeArtist = sanitizeFileName(track.artist, "Unknown")
            val safeTitle = sanitizeFileName(track.title, track.id)
            val fileName = "$safeArtist - $safeTitle.$ext"
            val mime = when (ext) {
                "flac" -> "audio/flac"
                "m4a", "aac" -> "audio/mp4"
                "ogg", "opus" -> "audio/ogg"
                "wav" -> "audio/wav"
                else -> "audio/mpeg"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relPath = "${Environment.DIRECTORY_MUSIC}/ZMusic"
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, mime)
                    put(MediaStore.Audio.Media.TITLE, track.title)
                    put(MediaStore.Audio.Media.ARTIST, track.artist)
                    put(MediaStore.Audio.Media.ALBUM, track.albumTitle.ifBlank { "ZMusic" })
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("MediaStore не создал файл"))
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        out.write(taggedBytes)
                    } ?: throw IllegalStateException("Не удалось открыть поток записи")
                    val doneVals = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, doneVals, null, null)
                } catch (e: Throwable) {
                    try { resolver.delete(itemUri, null, null) } catch (_: Throwable) {}
                    throw e
                }
                Result.success("Music/ZMusic/$fileName")
            } else {
                @Suppress("DEPRECATION")
                val musicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "ZMusic"
                ).apply { mkdirs() }
                val dest = File(musicDir, fileName)
                FileOutputStream(dest).use { it.write(taggedBytes) }
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
                Result.success("Music/ZMusic/$fileName")
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }
}
