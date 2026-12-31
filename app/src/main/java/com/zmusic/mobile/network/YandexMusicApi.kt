package com.zmusic.mobile.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.zmusic.mobile.model.AlbumDetailData
import com.zmusic.mobile.model.AllSearchResult
import com.zmusic.mobile.model.ArtistBriefData
import com.zmusic.mobile.model.CurationCard
import com.zmusic.mobile.model.SearchAlbumItem
import com.zmusic.mobile.model.SearchArtistItem
import com.zmusic.mobile.model.StreamQuality
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.UserProfile
import com.zmusic.mobile.model.WaveCharacter
import com.zmusic.mobile.model.WaveFetchResult
import com.zmusic.mobile.model.WaveLanguage
import com.zmusic.mobile.model.WaveMood
import com.zmusic.mobile.model.WaveStation
import com.zmusic.mobile.model.WaveTuningConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

object YandexMusicApi {
    private const val BASE_URL = "https://api.music.yandex.net"
    private const val CLIENT_HEADER = "YandexMusicAndroid/24023621"
    private const val USER_AGENT = "Yandex-Music-API"
    private const val MP3_SALT = "XGRlBW9FXlekgbPrRHuSiA"
    private const val SIGN_HMAC_KEY = "p93jhgh689SBReK6ghtw62"

    private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()

    /**
     * Общий HTTP/2 Keep-Alive пул на 16 горячих TLS-соединений.
     * Используется и API-запросами, и обложками, и потоковым движком Media3 ExoPlayer (0 лишних TLS-рукопожатий!).
     */
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        })
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .proxySelector(DpiBypass.proxySelector)
        .dns(DpiBypass.dns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Выделенный быстрый пул для загрузки обложек (до 12 параллельных запросов на CDN-хост,
     * короткие таймауты против зависших узлов и HTTP/1.1 для стабильного обхода DPI на sndcdn.com).
     */
    private val coverBypassClient: OkHttpClient by lazy {
        val disp = okhttp3.Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 12
        }
        okHttpClient.newBuilder()
            .dispatcher(disp)
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    val defaultStations = listOf(
        WaveStation("user:onyourwave", "Моя волна", "Персональный поток по вкусу", Color(0xFF1A4CFF)),
        WaveStation("activity:driving", "В дороге с музыкой", "Бодрый ритм в пути", Color(0xFF22C55E)),
        WaveStation("mood:energetic", "Бодрый заряд", "Максимальный темп и бас", Color(0xFFFF3B7F)),
        WaveStation("genre:phonk", "Фонк и хардтек", "Ночной бит и скорость", Color(0xFF8B5CF6)),
        WaveStation("activity:workout", "Тренироваться в ритме", "Энергия для спорта", Color(0xFFF59E0B)),
        WaveStation("genre:ruspop", "Это русский поп", "Главные хиты и новинки", Color(0xFFEC4899)),
        WaveStation("genre:alternative", "Альтернатива", "Нестандартное звучание", Color(0xFF14B8A6)),
        WaveStation("mood:calm", "Спокойный фокус", "Без лишнего шума", Color(0xFF0EA5E9))
    )

    private val curationDefaultMeta = mapOf(
        "playlistOfTheDay" to ("Плейлист дня" to "Свежая подборка на сегодня"),
        "neverHeard" to ("Дежавю" to "Новое, но знакомое"),
        "missedLikes" to ("Тайник" to "Забытые любимые треки"),
        "recentTracks" to ("Премьера" to "Новинки любимых артистов")
    )

    // RAM-кэш готовых ImageBitmap с лимитом 28 МБ
    private val imageCache = object : LruCache<String, ImageBitmap>(minOf(28 * 1024, maxOf(8 * 1024, (Runtime.getRuntime().maxMemory() / 1024L / 7L).toInt()))) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return max(1, (value.width * value.height * 4) / 1024)
        }
    }

    // RAM-кэш Android Bitmap для шторки уведомлений / экрана блокировки (до 4 МБ)
    private val notifBitmapCache = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = max(1, value.byteCount / 1024)
    }

    private val dominantColorCache = object : LruCache<String, Color>(512) {}
    private const val DEFAULT_HTTP_TIMEOUT_MS = 9000
    private const val COVER_DISK_MAX_BYTES = 40L * 1024L * 1024L
    private val timeoutClients = java.util.concurrent.ConcurrentHashMap<Int, OkHttpClient>()
    private val streamUrlCache = HashMap<String, Pair<String, Long>>()
    private val inflightStreamUrls = HashMap<String, CompletableDeferred<String?>>()
    private val inflightCovers = HashMap<String, CompletableDeferred<Pair<ImageBitmap?, Color?>>>()

    @Volatile
    private var appContextRef: android.content.Context? = null

    @Volatile
    private var coverDiskDir: File? = null

    @Volatile
    private var lyricsDiskDir: File? = null

    private val lyricsMemCache = object : LruCache<String, String>(64) {}
    private const val LYRICS_DISK_TTL_MS = 30L * 24L * 60L * 60L * 1000L

    @Volatile
    private var singleHopFileInfoSupported: Boolean = true
    private val singleHopFailStreak = java.util.concurrent.atomic.AtomicInteger(0)

    fun initDiskCache(cacheRoot: File, appContext: android.content.Context? = null) {
        if (appContext != null) {
            appContextRef = appContext.applicationContext
        }
        coverDiskDir = File(cacheRoot, "covers_disk").apply { mkdirs() }
        lyricsDiskDir = File(cacheRoot, "lyrics_cache_v4").apply { mkdirs() }
        try {
            for (oldName in listOf("lyrics_cache_v1", "lyrics_cache_v2", "lyrics_cache_v3")) {
                val legacyDir = File(cacheRoot, oldName)
                if (legacyDir.exists()) {
                    legacyDir.listFiles()?.forEach { it.delete() }
                    legacyDir.delete()
                }
            }
        } catch (_: Throwable) {}
    }

    fun invalidateCachedCover(url: String) {
        if (url.isBlank()) return
        synchronized(imageCache) { imageCache.remove(url) }
        synchronized(notifBitmapCache) { notifBitmapCache.remove(url) }
        synchronized(dominantColorCache) { dominantColorCache.remove(url) }
        try {
            coverDiskDir?.let { dir ->
                val f = File(dir, "${md5Hex(url)}.img")
                if (f.exists()) f.delete()
            }
        } catch (_: Throwable) {}
    }

    private fun lyricsFileFor(trackId: String): File? {
        val dir = lyricsDiskDir ?: return null
        val safe = trackId.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(96)
        return File(dir, "$safe.lrc")
    }

    fun peekMemoryCachedLyrics(trackId: String): String? {
        if (trackId.isBlank()) return null
        return synchronized(lyricsMemCache) { lyricsMemCache.get(trackId) }
    }

    fun readCachedLyrics(trackId: String): String? {
        if (trackId.isBlank()) return null
        synchronized(lyricsMemCache) {
            lyricsMemCache.get(trackId)?.let { return it }
        }
        val f = lyricsFileFor(trackId) ?: return null
        return try {
            if (!f.exists() || f.length() < 16L) return null
            if (System.currentTimeMillis() - f.lastModified() > LYRICS_DISK_TTL_MS) {
                f.delete()
                return null
            }
            val txt = f.readText(Charsets.UTF_8).trim()
            if (txt.length > 15) {
                synchronized(lyricsMemCache) { lyricsMemCache.put(trackId, txt) }
                txt
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun writeCachedLyrics(trackId: String, lrc: String) {
        if (trackId.isBlank() || lrc.length < 16) return
        if (com.zmusic.mobile.player.AudioWaveformLyricsAligner.isLyricsStatusText(lrc)) return
        synchronized(lyricsMemCache) { lyricsMemCache.put(trackId, lrc) }
        try {
            lyricsFileFor(trackId)?.writeText(lrc, Charsets.UTF_8)
        } catch (_: Exception) {}
    }

    suspend fun prefetchLyrics(track: TrackItem, token: String) {
        if (track.isDemo || readCachedLyrics(track.id) != null) return
        try {
            fetchLyrics(track, token)
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    fun getDiskCoverCacheBytes(): Long {
        return coverDiskDir?.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearDiskCoverCache() {
        coverDiskDir?.listFiles()?.forEach { it.delete() }
    }

    fun getCachedImage(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        return synchronized(imageCache) { imageCache.get(url) }
    }

    fun getCachedNotifBitmap(url: String): Bitmap? {
        if (url.isBlank()) return null
        val cached = synchronized(notifBitmapCache) { notifBitmapCache.get(url) }
        if (cached != null && !cached.isRecycled) return cached
        val recovered = try {
            val img = synchronized(imageCache) { imageCache.get(url) }
            img?.asAndroidBitmap()?.takeIf { !it.isRecycled }
        } catch (_: Throwable) {
            null
        }
        if (recovered != null) {
            synchronized(notifBitmapCache) { notifBitmapCache.put(url, recovered) }
        }
        return recovered
    }

    fun getCachedColor(url: String): Color? = synchronized(dominantColorCache) { dominantColorCache.get(url) }

    /** Удаляет самые старые файлы обложек, пока размер диска не уложится в лимит (40 МБ). */
    private fun trimCoverDiskCache() {
        val dir = coverDiskDir ?: return
        try {
            val files = dir.listFiles() ?: return
            var total = files.sumOf { it.length() }
            if (total <= COVER_DISK_MAX_BYTES) return
            for (f in files.sortedBy { it.lastModified() }) {
                if (total <= COVER_DISK_MAX_BYTES * 9 / 10) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        } catch (_: Exception) {}
    }

    fun peekCachedStreamUrl(trackId: String, quality: StreamQuality = StreamQuality.HIGH_320): String? {
        if (trackId.isBlank()) return null
        val pureId = trackId.substringBefore(":")
        val now = System.currentTimeMillis()
        val key = "${pureId}_q${quality.id}"
        synchronized(streamUrlCache) {
            streamUrlCache[key]?.let { (url, ts) ->
                if (now - ts < 6 * 60 * 1000L) return url
            }
        }
        return null
    }

    fun invalidateCachedStreamUrl(trackId: String) {
        val pureId = trackId.substringBefore(":")
        synchronized(streamUrlCache) {
            StreamQuality.entries.forEach { q ->
                streamUrlCache.remove("${pureId}_q${q.id}")
            }
        }
    }

    private fun httpRequest(
        urlStr: String,
        method: String = "GET",
        token: String? = null,
        formBody: String? = null,
        jsonBody: String? = null,
        timeoutMs: Int = DEFAULT_HTTP_TIMEOUT_MS
    ): Pair<Int, String> {
        val reqBuilder = Request.Builder()
            .url(urlStr)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")

        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "OAuth $token")
            reqBuilder.header("X-Yandex-Music-Client", CLIENT_HEADER)
        }

        when {
            jsonBody != null -> reqBuilder.method(method, jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            formBody != null -> reqBuilder.method(method, formBody.toRequestBody(FORM_MEDIA_TYPE))
            method.equals("POST", ignoreCase = true) -> reqBuilder.post("".toRequestBody(FORM_MEDIA_TYPE))
            else -> reqBuilder.get()
        }

        val client = if (timeoutMs != DEFAULT_HTTP_TIMEOUT_MS) {
            // Клиенты с нестандартным таймаутом кэшируются; все они делят общий ConnectionPool/Dispatcher.
            timeoutClients.getOrPut(timeoutMs) {
                okHttpClient.newBuilder()
                    .callTimeout(timeoutMs.toLong() + 1500L, TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .build()
            }
        } else {
            okHttpClient
        }

        val isIdempotentGet = method.equals("GET", ignoreCase = true) && jsonBody == null && formBody == null
        val t0 = System.currentTimeMillis()
        var lastErr: java.io.IOException? = null
        val attempts = if (isIdempotentGet) 2 else 1
        for (attempt in 0 until attempts) {
            val req = if (attempt > 0) {
                reqBuilder.header("Connection", "close").build()
            } else {
                reqBuilder.build()
            }
            try {
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    return resp.code to text
                }
            } catch (e: java.io.IOException) {
                lastErr = e
                if (attempt + 1 >= attempts || System.currentTimeMillis() - t0 >= 3_000L || Thread.currentThread().isInterrupted) {
                    throw e
                }
                try { Thread.sleep(60L) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw e
                }
            }
        }
        throw lastErr ?: java.io.IOException("HTTP request failed for $urlStr")
    }

    /**
     * Трёхуровневая загрузка обложек с дедупликацией параллельных запросов:
     * 1) RAM LruCache (0 мс) -> 2) Дисковый JPEG-кэш (~1.5 мс, работает офлайн!) -> 3) HTTP/2 пул OkHttp.
     */
    suspend fun loadCoverImage(url: String): Pair<ImageBitmap?, Color?> = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null to null
        getCachedImage(url)?.let { cached ->
            return@withContext cached to getCachedColor(url)
        }

        var deferred: CompletableDeferred<Pair<ImageBitmap?, Color?>>? = null
        var isOwner = false
        synchronized(inflightCovers) {
            getCachedImage(url)?.let { cached ->
                return@withContext cached to getCachedColor(url)
            }
            val existing = inflightCovers[url]
            if (existing != null) {
                deferred = existing
            } else {
                val created = CompletableDeferred<Pair<ImageBitmap?, Color?>>()
                inflightCovers[url] = created
                deferred = created
                isOwner = true
            }
        }

        if (!isOwner) {
            return@withContext try {
                deferred?.await() ?: (null to null)
            } catch (e: CancellationException) { throw e } catch (_: Throwable) {
                null to null
            }
        }

        var result: Pair<ImageBitmap?, Color?> = null to null
        try {
            val maxDim = com.zmusic.mobile.perf.DevicePerf.coverMaxDim()
            var bmp: Bitmap? = null

            // Local cover schemes: file://, absolute path, content://, and id3cover://
            when {
                url.startsWith("id3cover://") -> {
                    val mp3Path = url.removePrefix("id3cover://")
                    val coverBytes = com.zmusic.mobile.player.Id3TagAndAudioEditor.readId3v2Tags(File(mp3Path))?.coverBytes
                    if (coverBytes != null && coverBytes.isNotEmpty()) {
                        bmp = decodeSampledBitmapFromBytes(coverBytes, maxDim = maxDim)
                    }
                }
                url.startsWith("file://") || url.startsWith("/") -> {
                    val path = if (url.startsWith("file://")) android.net.Uri.parse(url).path ?: url.removePrefix("file://") else url
                    val f = File(path)
                    if (f.exists() && f.length() > 128L) {
                        bmp = decodeSampledBitmapFromFile(f.absolutePath, maxDim = maxDim)
                    }
                }
                url.startsWith("content://") -> {
                    val ctx = appContextRef
                    if (ctx != null) {
                        val uri = android.net.Uri.parse(url)
                        val isMediaAudioUri = url.startsWith("content://media/") && url.contains("/audio/media/")
                        if (isMediaAudioUri) {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                bmp = try {
                                    ctx.contentResolver.loadThumbnail(uri, android.util.Size(maxDim, maxDim), null)
                                } catch (_: Throwable) {
                                    null
                                }
                            }
                            if (bmp == null) {
                                val mmr = android.media.MediaMetadataRetriever()
                                try {
                                    mmr.setDataSource(ctx, uri)
                                    val pic = mmr.embeddedPicture?.takeIf { it.size > 128 }
                                    if (pic != null) {
                                        bmp = decodeSampledBitmapFromBytes(pic, maxDim = maxDim)
                                    }
                                } catch (_: Throwable) {
                                } finally {
                                    try { mmr.release() } catch (_: Throwable) {}
                                }
                            }
                        } else {
                            val bytes = try {
                                ctx.contentResolver.openInputStream(uri)?.use { stream ->
                                    val bos = java.io.ByteArrayOutputStream()
                                    val buf = ByteArray(16 * 1024)
                                    var total = 0
                                    while (true) {
                                        val n = stream.read(buf)
                                        if (n <= 0) break
                                        total += n
                                        if (total > 10 * 1024 * 1024) break
                                        bos.write(buf, 0, n)
                                    }
                                    bos.toByteArray()
                                }
                            } catch (_: Throwable) {
                                null
                            }
                            if (bytes != null && bytes.size > 128) {
                                bmp = decodeSampledBitmapFromBytes(bytes, maxDim = maxDim)
                            }
                            if (bmp == null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                bmp = try {
                                    ctx.contentResolver.loadThumbnail(uri, android.util.Size(maxDim, maxDim), null)
                                } catch (_: Throwable) {
                                    null
                                }
                            }
                        }
                    }
                }
            }

            val isLocalScheme = url.startsWith("id3cover://") || url.startsWith("file://") ||
                url.startsWith("/") || url.startsWith("content://")
            val diskDir = coverDiskDir
            val diskFile = if (!isLocalScheme && diskDir != null) File(diskDir, "${md5Hex(url)}.img") else null

            if (!isLocalScheme && bmp == null && diskFile != null && diskFile.exists() && diskFile.length() > 256L) {
                bmp = decodeSampledBitmapFromFile(diskFile.absolutePath, maxDim = maxDim)
                if (bmp == null) diskFile.delete() else diskFile.setLastModified(System.currentTimeMillis())
            }

            if (!isLocalScheme && bmp == null) {
                val normalized = if (url.startsWith("http://", ignoreCase = true)) {
                    "https://" + url.removePrefix("http://")
                } else url
                val isSoundCloudArt = normalized.contains("sndcdn.com", ignoreCase = true)
                val isBypassArt = isSoundCloudArt || DpiBypass.shouldBypassHost(
                    try { android.net.Uri.parse(normalized).host } catch (_: Exception) { null }
                )

                val candidates = ArrayList<String>(4).apply {
                    add(normalized)
                    if (isSoundCloudArt) {
                        if (normalized.contains("-t500x500")) {
                            add(normalized.replace("-t500x500", "-t300x300"))
                            add(normalized.replace("-t500x500", "-large"))
                        } else if (normalized.contains("-t200x200")) {
                            add(normalized.replace("-t200x200", "-large"))
                        }
                    }
                }.distinct()

                val reqUa = if (isBypassArt) MusicSourceRouter.WEB_UA else USER_AGENT
                val client = if (isBypassArt) coverBypassClient else okHttpClient

                for (candUrl in candidates) {
                    var bytes: ByteArray? = null
                    // 1. Для SoundCloud CDN (sndcdn.com) при включённом обходе бьём сразу через анти-16КБ чанкер + hedged-гонку!
                    if (isSoundCloudArt && DpiBypass.isEnabled()) {
                        bytes = com.zmusic.mobile.player.BypassChunkedDataSource.downloadCoverViaBypass(candUrl)
                    }
                    // 2. Обычный (или резервный HTTP/1.1) запрос через coverBypassClient / okHttpClient
                    if (bytes == null) {
                        try {
                            val req = Request.Builder()
                                .url(candUrl)
                                .header("User-Agent", reqUa)
                                .build()
                            client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    bytes = resp.body?.bytes()
                                }
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Throwable) {}
                    }
                    val loadedBytes = bytes
                    if (loadedBytes != null && loadedBytes.size in 257..(14 * 1024 * 1024)) {
                        bmp = decodeSampledBitmapFromBytes(loadedBytes, maxDim = com.zmusic.mobile.perf.DevicePerf.coverMaxDim())
                        if (bmp != null) {
                            if (diskFile != null) {
                                val tmp = File(diskFile.parentFile, "${diskFile.name}.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
                                try {
                                    tmp.writeBytes(loadedBytes)
                                    if (!tmp.renameTo(diskFile)) {
                                        if (diskFile.exists()) diskFile.delete()
                                        tmp.renameTo(diskFile)
                                    }
                                    trimCoverDiskCache()
                                } catch (e: CancellationException) {
                                    try { tmp.delete() } catch (_: Throwable) {}
                                    throw e
                                } catch (_: Throwable) {
                                    try { tmp.delete() } catch (_: Throwable) {}
                                }
                            }
                            break
                        }
                    }
                }
            }

            val finalBmp = bmp
            if (finalBmp != null) {
                val dom = extractDominantAuraColor(finalBmp)
                val imgBmp = finalBmp.asImageBitmap()
                synchronized(imageCache) { imageCache.put(url, imgBmp) }
                synchronized(notifBitmapCache) { notifBitmapCache.put(url, finalBmp) }
                synchronized(dominantColorCache) { dominantColorCache.put(url, dom) }
                result = imgBmp to dom
            }
        } catch (e: CancellationException) { throw e } catch (_: Throwable) {
            result = null to null
        } finally {
            synchronized(inflightCovers) {
                inflightCovers.remove(url)
            }
            deferred?.complete(result)
        }
        result
    }

    private fun computeInSampleSize(outWidth: Int, outHeight: Int, maxDim: Int): Int {
        var sample = 1
        if (outWidth <= 0 || outHeight <= 0) return 1
        while ((outWidth / sample) > maxDim * 2 || (outHeight / sample) > maxDim * 2) {
            sample *= 2
        }
        if ((outWidth / sample) > maxDim || (outHeight / sample) > maxDim) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun decodeSampledBitmapFromBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeSampledBitmapFromFile(path: String, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractDominantAuraColor(bmp: Bitmap): Color {
        val w = bmp.width
        val h = bmp.height
        if (w < 4 || h < 4) return Color(0xFF1336C8)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var cnt = 0L
        val stepX = max(1, w / 12)
        val stepY = max(1, h / 12)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val sat = maxOf(r, g, b) - minOf(r, g, b)
                val weight = if (sat > 35) 3L else 1L
                rSum += r * weight
                gSum += g * weight
                bSum += b * weight
                cnt += weight
                x += stepX
            }
            y += stepY
        }
        if (cnt == 0L) return Color(0xFF1336C8)
        val r = (rSum / cnt).toInt().coerceIn(20, 210)
        val g = (gSum / cnt).toInt().coerceIn(22, 195)
        val b = (bSum / cnt).toInt().coerceIn(40, 235)
        return Color(r / 255f, g / 255f, b / 255f, 1f)
    }

    suspend fun fetchUserProfile(token: String): UserProfile? = withContext(Dispatchers.IO) {
        coroutineScope {
            try {
                val statusDeferred = async { httpRequest("$BASE_URL/account/status", token = token, timeoutMs = 5500) }
                val infoDeferred = async {
                    try {
                        httpRequest("https://login.yandex.ru/info?format=json", token = token, timeoutMs = 3500)
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        0 to ""
                    }
                }

                val (code, body) = statusDeferred.await()
                if (code != 200) return@coroutineScope null
                val res = JSONObject(body).optJSONObject("result") ?: return@coroutineScope null
                val acc = res.optJSONObject("account") ?: return@coroutineScope null
                val uid = acc.optLong("uid", 0L).takeIf { it > 0L }?.toString() ?: acc.optString("uid")
                if (uid.isBlank()) return@coroutineScope null
                val login = acc.optString("login", "")
                var displayName = acc.optString("displayName")
                    .ifBlank { acc.optString("fullName") }
                    .ifBlank { login }
                    .ifBlank { "Пользователь Яндекс" }
                val hasPlus = res.optJSONObject("plus")?.optBoolean("hasPlus", false) ?: false
                var avatarUrl = "https://avatars.yandex.net/get-yapic/$uid/islands-200"

                val (iCode, iBody) = infoDeferred.await()
                if (iCode == 200 && iBody.startsWith("{")) {
                    val info = JSONObject(iBody)
                    val avId = info.optString("default_avatar_id")
                    if (avId.isNotBlank()) avatarUrl = "https://avatars.yandex.net/get-yapic/$avId/islands-200"
                    val alt = info.optString("display_name").ifBlank { info.optString("real_name") }
                    if (alt.isNotBlank()) displayName = alt
                }

                UserProfile(
                    isAuthorized = true,
                    uid = uid,
                    login = login,
                    displayName = displayName,
                    avatarUrl = avatarUrl,
                    hasPlus = hasPlus
                )
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                null
            }
        }
    }

    private fun buildCoverUrl(rawUri: String, size: String): String {
        val clean = rawUri.trim()
        if (clean.isBlank()) return ""
        val withHttps = "https://" + clean.removePrefix("https://").removePrefix("http://")
        return if (withHttps.contains("%%")) withHttps.replace("%%", size) else withHttps
    }

    private fun extractPlaylistCoverUri(plObj: JSONObject): String {
        val cov = plObj.optJSONObject("cover")
        if (cov != null) {
            val uri = cov.optString("uri")
            if (uri.isNotBlank()) return uri
            val items = cov.optJSONArray("itemsUri")
            if (items != null && items.length() > 0) {
                val first = items.optString(0)
                if (first.isNotBlank()) return first
            }
        }
        val og = plObj.optString("ogImage")
        if (og.isNotBlank()) return og
        val noText = plObj.optJSONObject("coverWithoutText")?.optString("uri").orEmpty()
        return noText
    }

    private fun parseTrackObj(obj: JSONObject, likedSet: Set<String> = emptySet()): TrackItem? {
        val rawId = obj.opt("id")?.toString() ?: return null
        if (rawId.isBlank()) return null
        val title = obj.optString("title", "").trim()
        if (title.isBlank()) return null
        val version = obj.optString("version", "").trim()
        val fullTitle = if (version.isNotBlank() && !title.contains(version, ignoreCase = true)) "$title ($version)" else title

        val artistsArr = obj.optJSONArray("artists")
        val artists = buildList {
            if (artistsArr != null) {
                for (i in 0 until artistsArr.length()) {
                    val name = artistsArr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                    if (name.isNotBlank()) add(name)
                }
            }
        }.joinToString(", ").ifBlank { "Неизвестный исполнитель" }

        val albumsArr = obj.optJSONArray("albums")
        val firstAlbum = albumsArr?.optJSONObject(0)
        val albumId = firstAlbum?.opt("id")?.toString().orEmpty()
        val albumTitle = firstAlbum?.optString("title", "").orEmpty()
        val durationMs = obj.optLong("durationMs", 0L)

        val rawCover = obj.optString("coverUri")
            .ifBlank { obj.optString("ogImage") }
            .ifBlank { firstAlbum?.optString("coverUri").orEmpty() }
        val coverUrl = buildCoverUrl(rawCover, "600x600")
        val thumbUrl = buildCoverUrl(rawCover, "200x200")
        val pureId = rawId.substringBefore(":")

        // Выравнивание громкости (LUFS R128 / ReplayGain из метаданных Яндекс Музыки)
        val r128 = obj.optJSONObject("r128")
        val normObj = obj.optJSONObject("normalization")
        val normGainDb = when {
            r128 != null && r128.has("i") -> (-14.0 - r128.optDouble("i", -14.0)).toFloat().coerceIn(-12f, 6f)
            normObj != null && normObj.has("gain") -> normObj.optDouble("gain", 0.0).toFloat().coerceIn(-12f, 6f)
            else -> 0f
        }

        return TrackItem(
            id = rawId,
            title = fullTitle,
            artist = artists,
            albumTitle = albumTitle,
            albumId = albumId,
            durationMs = durationMs,
            coverUrl = coverUrl,
            thumbUrl = thumbUrl,
            liked = likedSet.contains(pureId) || likedSet.contains(rawId),
            normGainDb = normGainDb
        )
    }

    private fun parseIsoTimestampToMs(raw: String): Long {
        val s = raw.trim()
        if (s.length < 19) return 0L
        return try {
            java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                val core = s.take(19) // yyyy-MM-dd'T'HH:mm:ss
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                sdf.parse(core)?.time ?: 0L
            } catch (_: Exception) {
                0L
            }
        }
    }

    private fun fetchTracksBatchSync(
        token: String,
        idsChunk: List<String>,
        likedPureIds: Set<String>,
        forceLiked: Boolean = false,
        likedTimestampByPureId: Map<String, Long> = emptyMap()
    ): List<TrackItem> {
        if (idsChunk.isEmpty()) return emptyList()
        val form = "track-ids=" + URLEncoder.encode(idsChunk.joinToString(","), "UTF-8")
        val (tCode, tBody) = httpRequest("$BASE_URL/tracks", method = "POST", token = token, formBody = form, timeoutMs = 8000)
        if (tCode != 200) return emptyList()
        val arr = JSONObject(tBody).optJSONArray("result") ?: return emptyList()

        // Сохраняем точный порядок запрошенного idsChunk (POST /tracks не всегда гарантирует порядок при составных ID!)
        val byPureId = LinkedHashMap<String, TrackItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val parsed = parseTrackObj(obj, likedPureIds) ?: continue
            val pid = parsed.id.substringBefore(":")
            val ts = likedTimestampByPureId[pid] ?: 0L
            val enriched = if (forceLiked || ts > 0L) {
                parsed.copy(liked = if (forceLiked) true else parsed.liked, likedAtMs = ts)
            } else parsed
            byPureId.putIfAbsent(pid, enriched)
        }

        val ordered = ArrayList<TrackItem>(idsChunk.size)
        val emitted = HashSet<String>(idsChunk.size)
        for (reqId in idsChunk) {
            val pid = reqId.substringBefore(":")
            val item = byPureId[pid]
            if (item != null && emitted.add(pid)) {
                ordered.add(item)
            }
        }
        // На случай, если сервер вернул ремапнутый ID
        for ((pid, item) in byPureId) {
            if (emitted.add(pid)) ordered.add(item)
        }
        return ordered
    }

    /**
     * Прогрессивная загрузка «Мне нравится» с учётом серверного времени лайка (timestamp):
     * 1) Первые 40 треков прилетают и рендерятся мгновенно (~180–250 мс) в строгом хронологическом порядке;
     * 2) Остальные чанки по 150 треков догружаются параллельно в фоне и бесшовно добавляются в список!
     */
    suspend fun fetchLikedTracksProgressive(
        token: String,
        uid: String,
        onFirstBatch: suspend (firstTracks: List<TrackItem>, totalCount: Int, likedIds: Set<String>) -> Unit,
        onAppendBatch: suspend (moreTracks: List<TrackItem>) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpRequest("$BASE_URL/users/$uid/likes/tracks", token = token, timeoutMs = 12000)
            if (code != 200) return@withContext false
            val tracksMeta = JSONObject(body).optJSONObject("result")?.optJSONObject("library")?.optJSONArray("tracks")
                ?: return@withContext false

            data class RawLikeMeta(val fullId: String, val pureId: String, val tsMs: Long, val originalOrder: Int)

            val totalCount = tracksMeta.length()
            val rawEntries = ArrayList<RawLikeMeta>(totalCount)
            val likedPureIds = HashSet<String>(totalCount)
            var validTsCount = 0
            for (i in 0 until totalCount) {
                val item = tracksMeta.optJSONObject(i) ?: continue
                val tid = item.opt("id")?.toString().orEmpty()
                val aid = item.opt("albumId")?.toString().orEmpty()
                if (tid.isNotBlank()) {
                    likedPureIds.add(tid)
                    val ts = parseIsoTimestampToMs(item.optString("timestamp", ""))
                    if (ts > 0L) validTsCount++
                    val full = if (aid.isNotBlank() && aid != "null") "$tid:$aid" else tid
                    rawEntries.add(RawLikeMeta(full, tid, ts, i))
                }
            }
            if (rawEntries.isEmpty()) {
                onFirstBatch(emptyList(), totalCount, likedPureIds)
                return@withContext true
            }

            // Если Яндекс отдал ISO-timestamps — гарантируем строгую сортировку от самых свежих лайков к старым!
            val sortedEntries = if (validTsCount >= rawEntries.size / 2) {
                rawEntries.sortedWith(compareByDescending<RawLikeMeta> { it.tsMs }.thenBy { it.originalOrder })
            } else {
                rawEntries
            }

            // Загружаем ВСЮ библиотеку без обрезки на 500 треков!
            val limit = sortedEntries.size
            val allIds = ArrayList<String>(limit)
            val tsMap = HashMap<String, Long>(limit)
            val fallbackNow = System.currentTimeMillis()
            for (idx in 0 until limit) {
                val e = sortedEntries[idx]
                allIds.add(e.fullId)
                tsMap[e.pureId] = if (e.tsMs > 0L) e.tsMs else (fallbackNow - idx * 1000L)
            }

            val firstSlice = allIds.take(40)
            val firstTracks = fetchTracksBatchSync(token, firstSlice, likedPureIds, forceLiked = true, likedTimestampByPureId = tsMap)
            onFirstBatch(firstTracks, totalCount, likedPureIds)

            if (allIds.size > 40) {
                val remainingChunks = allIds.drop(40).chunked(150)
                var loadedChunks = 0
                // Грузим парами параллельно, сохраняя точный порядок добавления лайков + ретрай при сбое чанка
                for (pair in remainingChunks.chunked(2)) {
                    val fetchedPair = coroutineScope {
                        pair.map { chunk ->
                            async(Dispatchers.IO) {
                                val firstTry = fetchTracksBatchSync(token, chunk, likedPureIds, forceLiked = true, likedTimestampByPureId = tsMap)
                                if (firstTry.isNotEmpty() || chunk.isEmpty()) {
                                    firstTry
                                } else {
                                    delay(300L)
                                    fetchTracksBatchSync(token, chunk, likedPureIds, forceLiked = true, likedTimestampByPureId = tsMap)
                                }
                            }
                        }.awaitAll()
                    }
                    for (batch in fetchedPair) {
                        if (batch.isNotEmpty()) {
                            onAppendBatch(batch)
                        }
                    }
                    loadedChunks += pair.size
                    if (loadedChunks >= 4) {
                        // Небольшая пауза на больших библиотеках (600+ треков), чтобы API Яндекса не отдавал 429
                        delay(55L)
                    }
                }
            }
            true
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            false
        }
    }

    /**
     * Загрузка персональных подборок Яндекс Музыки (Плейлист дня, Дежавю, Тайник, Премьера)
     * + синхронизированных облачных плейлистов аккаунта пользователя!
     */
    suspend fun fetchCurationsAndCloudPlaylists(
        token: String,
        uid: String,
        likedIds: Set<String>
    ): List<CurationCard> = withContext(Dispatchers.IO) {
        coroutineScope {
            val feedDeferred = async {
                try {
                    httpRequest("$BASE_URL/feed", token = token, timeoutMs = 6500)
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    0 to ""
                }
            }
            val playlistsDeferred = async {
                try {
                    if (uid.isNotBlank()) httpRequest("$BASE_URL/users/$uid/playlists/list", token = token, timeoutMs = 6000)
                    else 0 to ""
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    0 to ""
                }
            }

            val cards = ArrayList<CurationCard>()

            val (fCode, fBody) = feedDeferred.await()
            if (fCode == 200 && fBody.startsWith("{")) {
                val genArr = JSONObject(fBody).optJSONObject("result")?.optJSONArray("generatedPlaylists")
                if (genArr != null) {
                    for (i in 0 until genArr.length()) {
                        val gp = genArr.optJSONObject(i) ?: continue
                        val ctype = gp.optString("type")
                        val pl = gp.optJSONObject("data") ?: continue
                        if (ctype.isBlank()) continue
                        val (defTitle, defSub) = curationDefaultMeta[ctype] ?: (ctype to "Персональная подборка")
                        val title = pl.optString("title").ifBlank { defTitle }
                        val desc = pl.optString("description").ifBlank { defSub }
                        val ownerUid = pl.optLong("uid", 0L).takeIf { it > 0L }?.toString()
                            ?: pl.optJSONObject("owner")?.opt("uid")?.toString().orEmpty()
                        val kind = pl.opt("kind")?.toString().orEmpty()
                        val cnt = pl.optInt("trackCount", 0)
                        val coverUrl = buildCoverUrl(extractPlaylistCoverUri(pl), "400x400")

                        val inlineTracks = parseInlinePlaylistTracks(pl.optJSONArray("tracks"), likedIds)
                        cards.add(
                            CurationCard(
                                key = ctype,
                                title = title,
                                subtitle = desc,
                                coverUrl = coverUrl,
                                uid = ownerUid,
                                kind = kind,
                                trackCount = max(cnt, inlineTracks.size),
                                isPersonalCuration = true,
                                preloadedTracks = inlineTracks
                            )
                        )
                    }
                }
            }

            val (pCode, pBody) = playlistsDeferred.await()
            if (pCode == 200 && pBody.startsWith("{")) {
                val plArr = JSONObject(pBody).optJSONArray("result")
                if (plArr != null) {
                    for (i in 0 until minOf(plArr.length(), 50)) {
                        val pl = plArr.optJSONObject(i) ?: continue
                        val ownerUid = pl.optLong("uid", 0L).takeIf { it > 0L }?.toString()
                            ?: pl.optJSONObject("owner")?.opt("uid")?.toString().orEmpty()
                            .ifBlank { uid }
                        val kind = pl.opt("kind")?.toString().orEmpty()
                        if (ownerUid.isBlank() || kind.isBlank()) continue
                        val title = pl.optString("title").ifBlank { "Плейлист #$kind" }
                        val cnt = pl.optInt("trackCount", 0)
                        val coverUrl = buildCoverUrl(extractPlaylistCoverUri(pl), "400x400")
                        cards.add(
                            CurationCard(
                                key = "pl:$ownerUid:$kind",
                                title = title,
                                subtitle = if (cnt > 0) "Яндекс Плейлист • $cnt треков" else "Яндекс Плейлист",
                                coverUrl = coverUrl,
                                uid = ownerUid,
                                kind = kind,
                                trackCount = cnt,
                                isPersonalCuration = false
                            )
                        )
                    }
                }
            }
            cards
        }
    }

    private fun parseInlinePlaylistTracks(tracksArr: JSONArray?, likedIds: Set<String>): List<TrackItem> {
        if (tracksArr == null || tracksArr.length() == 0) return emptyList()
        return buildList {
            for (i in 0 until tracksArr.length()) {
                val entry = tracksArr.optJSONObject(i) ?: continue
                val trObj = entry.optJSONObject("track") ?: entry
                if (trObj.has("title")) {
                    parseTrackObj(trObj, likedIds)?.let { add(it) }
                }
            }
        }
    }

    suspend fun fetchPlaylistTracks(
        token: String,
        ownerUid: String,
        kind: String,
        likedIds: Set<String>
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        if (token.isBlank() || ownerUid.isBlank() || kind.isBlank()) return@withContext emptyList()
        try {
            val (code, body) = httpRequest("$BASE_URL/users/$ownerUid/playlists/$kind", token = token, timeoutMs = 7000)
            if (code != 200) return@withContext emptyList()
            val plObj = JSONObject(body).optJSONObject("result") ?: return@withContext emptyList()
            val tracksArr = plObj.optJSONArray("tracks") ?: return@withContext emptyList()
            val inline = parseInlinePlaylistTracks(tracksArr, likedIds)
            if (inline.isNotEmpty()) return@withContext inline

            val ids = ArrayList<String>(tracksArr.length())
            for (i in 0 until tracksArr.length()) {
                val item = tracksArr.optJSONObject(i) ?: continue
                val tid = item.opt("id")?.toString().orEmpty()
                val aid = item.opt("albumId")?.toString().orEmpty()
                if (tid.isNotBlank()) {
                    ids.add(if (aid.isNotBlank() && aid != "null") "$tid:$aid" else tid)
                }
            }
            if (ids.size <= 150) {
                fetchTracksBatchSync(token, ids, likedIds)
            } else {
                val allTracks = ArrayList<TrackItem>(ids.size)
                for (chunk in ids.chunked(150)) {
                    val part = fetchTracksBatchSync(token, chunk, likedIds)
                    if (part.isNotEmpty()) allTracks.addAll(part)
                }
                allTracks
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchChartTracks(token: String, likedIds: Set<String>): List<TrackItem> = withContext(Dispatchers.IO) {
        try {
            val (code, body) = httpRequest("$BASE_URL/landing3/chart", token = token)
            if (code != 200) return@withContext emptyList()
            val tracksArr = JSONObject(body)
                .optJSONObject("result")
                ?.optJSONObject("chart")
                ?.optJSONArray("tracks") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until minOf(tracksArr.length(), 45)) {
                    val trObj = tracksArr.optJSONObject(i)?.optJSONObject("track") ?: continue
                    parseTrackObj(trObj, likedIds)?.let { add(it) }
                }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Применяет 3-осевые настройки конструктора «Моей волны» (`moodEnergy`, `diversity`, `language`)
     * напрямую в облачном движке Яндекс Rotor (`settings2`), чтобы сервер Яндекса сразу перестроил поток!
     */
    @Volatile private var lastRotorSettingsKey: String = ""
    @Volatile private var lastRotorSettingsTs: Long = 0L
    private const val ROTOR_SETTINGS_TTL_MS = 20 * 60 * 1000L

    /**
     * Применяет 3-осевую настройку «Моей волны» (Мотив • Характер • Язык)
     * напрямую в облачном движке Яндекс Rotor (`settings2`), с кэшем чтобы не тормозить повторные батчи.
     */
    suspend fun applyRotorSettings2(
        token: String,
        tuning: WaveTuningConfig,
        stationId: String = "user:onyourwave"
    ): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext false
        val safeStation = stationId.ifBlank { "user:onyourwave" }
        val key = "${token.hashCode()}|$safeStation|${tuning.mood?.id.orEmpty()}|${tuning.character?.id.orEmpty()}|${tuning.language?.id.orEmpty()}"
        val now = System.currentTimeMillis()
        if (key == lastRotorSettingsKey && now - lastRotorSettingsTs < ROTOR_SETTINGS_TTL_MS) {
            return@withContext true
        }
        try {
            val encId = safeStation.split(":").joinToString(":") { URLEncoder.encode(it, "UTF-8") }
            val payload = JSONObject().apply {
                put("moodEnergy", tuning.mood?.rotorEnergy ?: "all")
                put("diversity", tuning.character?.rotorDiversity ?: "default")
                put("language", tuning.language?.rotorLanguage ?: "any")
                put("type", "rotor")
            }
            val (code, _) = httpRequest(
                urlStr = "$BASE_URL/rotor/station/$encId/settings2",
                method = "POST",
                token = token,
                jsonBody = payload.toString(),
                timeoutMs = 2500
            )
            if (code in 200..299) {
                lastRotorSettingsKey = key
                lastRotorSettingsTs = now
                true
            } else {
                false
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            false
        }
    }

    /**
     * Запрос следующей порции «Моей волны» (Rotor) с передачей `queue=lastTrackId` и сохранением `batchId`,
     * чтобы волна не повторяла одни и те же треки и мгновенно адаптировалась!
     */
    suspend fun fetchWaveTracksWithMeta(
        token: String,
        stationId: String,
        likedIds: Set<String>,
        queueLastTrackId: String = "",
        tuning: WaveTuningConfig? = null
    ): WaveFetchResult = withContext(Dispatchers.IO) {
        if (tuning != null) {
            applyRotorSettings2(token, tuning, stationId)
        }
        suspend fun requestStation(stId: String): WaveFetchResult? {
            val encId = stId.split(":").joinToString(":") { URLEncoder.encode(it, "UTF-8") }
            val queueParam = if (queueLastTrackId.isNotBlank()) {
                "&queue=" + URLEncoder.encode(queueLastTrackId.substringBefore(":"), "UTF-8")
            } else ""
            val (code, body) = httpRequest("$BASE_URL/rotor/station/$encId/tracks?settings2=true$queueParam", token = token)
            if (code != 200) return null
            val res = JSONObject(body).optJSONObject("result") ?: return null
            val batchId = res.optString("batchId", "")
            val seq = res.optJSONArray("sequence") ?: return null
            var lastId = queueLastTrackId
            val tracks = buildList {
                for (i in 0 until seq.length()) {
                    val trObj = seq.optJSONObject(i)?.optJSONObject("track") ?: continue
                    parseTrackObj(trObj, likedIds)?.let { parsed ->
                        lastId = parsed.id.substringBefore(":")
                        add(parsed)
                    }
                }
            }
            return if (tracks.isNotEmpty()) WaveFetchResult(tracks, batchId, lastId) else null
        }

        try {
            requestStation(stationId)
                ?: (if (stationId != "user:onyourwave") requestStation("user:onyourwave") else null)
                ?: WaveFetchResult(emptyList())
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            WaveFetchResult(emptyList())
        }
    }

    suspend fun sendRotorFeedback(
        token: String,
        stationId: String,
        feedbackType: String,
        trackId: String = "",
        batchId: String = "",
        totalPlayedSeconds: Float = 0f
    ) = withContext(Dispatchers.IO) {
        if (token.isBlank() || stationId.isBlank()) return@withContext
        try {
            val encId = stationId.split(":").joinToString(":") { URLEncoder.encode(it, "UTF-8") }
            val batchQuery = if (batchId.isNotBlank()) "?batch-id=${URLEncoder.encode(batchId, "UTF-8")}" else ""
            val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val payload = JSONObject().apply {
                put("type", feedbackType)
                put("timestamp", isoFmt.format(Date()))
                if (feedbackType == "radioStarted") put("from", "mobile")
                if (trackId.isNotBlank()) put("trackId", trackId.substringBefore(":"))
                if (totalPlayedSeconds > 0.1f && (feedbackType == "trackFinished" || feedbackType == "skip")) {
                    put("totalPlayedSeconds", totalPlayedSeconds.toDouble())
                }
            }
            httpRequest(
                urlStr = "$BASE_URL/rotor/station/$encId/feedback$batchQuery",
                method = "POST",
                token = token,
                jsonBody = payload.toString(),
                timeoutMs = 4500
            )
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    private fun parseArtistObj(obj: JSONObject): SearchArtistItem? {
        val id = obj.opt("id")?.toString().orEmpty()
        val name = obj.optString("name").trim()
        if (id.isBlank() || name.isBlank()) return null
        val genresArr = obj.optJSONArray("genres")
        val genres = buildList {
            if (genresArr != null) {
                for (i in 0 until minOf(2, genresArr.length())) {
                    val g = genresArr.optString(i).trim()
                    if (g.isNotBlank()) add(g)
                }
            }
        }.joinToString(" • ")
        val rawCov = obj.optJSONObject("cover")?.optString("uri")
            .orEmpty()
            .ifBlank { obj.optString("ogImage") }
        return SearchArtistItem(
            id = id,
            name = name,
            genres = genres,
            coverUrl = buildCoverUrl(rawCov, "200x200")
        )
    }

    private fun parseAlbumObj(obj: JSONObject): SearchAlbumItem? {
        val id = obj.opt("id")?.toString().orEmpty()
        val title = obj.optString("title").trim()
        if (id.isBlank() || title.isBlank()) return null
        val artistsArr = obj.optJSONArray("artists")
        val artist = buildList {
            if (artistsArr != null) {
                for (i in 0 until artistsArr.length()) {
                    val n = artistsArr.optJSONObject(i)?.optString("name").orEmpty().trim()
                    if (n.isNotBlank()) add(n)
                }
            }
        }.joinToString(", ")
        val rawCov = obj.optString("coverUri").ifBlank { obj.optString("ogImage") }
        return SearchAlbumItem(
            id = id,
            title = title,
            artist = artist,
            year = obj.optInt("year", 0),
            trackCount = obj.optInt("trackCount", 0),
            coverUrl = buildCoverUrl(rawCov, "300x300")
        )
    }

    /**
     * Мультикатегорийный поиск как в оригинальном Яндекс Музыке и ym_bridge.py (`SEARCH_ALL`):
     * возвращает Лучшего исполнителя, список Артистов, Альбомы и полный список Треков!
     */
    suspend fun searchAll(token: String, query: String, likedIds: Set<String>): AllSearchResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext AllSearchResult()
        coroutineScope {
            try {
                val q = URLEncoder.encode(clean, "UTF-8")
                val allDef = async { httpRequest("$BASE_URL/search?text=$q&page=0&type=all&nocorrect=false", token = token, timeoutMs = 6000) }
                val tracksDef = async { httpRequest("$BASE_URL/search?text=$q&page=0&type=track&nocorrect=false", token = token, timeoutMs = 6000) }

                val (allCode, allBody) = allDef.await()
                var bestArtist: SearchArtistItem? = null
                val artists = ArrayList<SearchArtistItem>()
                val albums = ArrayList<SearchAlbumItem>()
                val tracks = ArrayList<TrackItem>()
                val seenTrackIds = HashSet<String>()

                if (allCode == 200 && allBody.startsWith("{")) {
                    val res = JSONObject(allBody).optJSONObject("result")
                    if (res != null) {
                        val best = res.optJSONObject("best")
                        if (best?.optString("type") == "artist") {
                            best.optJSONObject("result")?.let { bestArtist = parseArtistObj(it) }
                        }
                        val arArr = res.optJSONObject("artists")?.optJSONArray("results")
                        if (arArr != null) {
                            for (i in 0 until minOf(10, arArr.length())) {
                                arArr.optJSONObject(i)?.let { parseArtistObj(it) }?.let { artists.add(it) }
                            }
                        }
                        val alArr = res.optJSONObject("albums")?.optJSONArray("results")
                        if (alArr != null) {
                            for (i in 0 until minOf(10, alArr.length())) {
                                alArr.optJSONObject(i)?.let { parseAlbumObj(it) }?.let { albums.add(it) }
                            }
                        }
                        val trArr = res.optJSONObject("tracks")?.optJSONArray("results")
                        if (trArr != null) {
                            for (i in 0 until trArr.length()) {
                                val parsed = trArr.optJSONObject(i)?.let { parseTrackObj(it, likedIds) } ?: continue
                                if (seenTrackIds.add(parsed.id)) tracks.add(parsed)
                            }
                        }
                    }
                }

                val (tCode, tBody) = tracksDef.await()
                if (tCode == 200 && tBody.startsWith("{")) {
                    val trArr = JSONObject(tBody).optJSONObject("result")?.optJSONObject("tracks")?.optJSONArray("results")
                    if (trArr != null) {
                        for (i in 0 until minOf(35, trArr.length())) {
                            val parsed = trArr.optJSONObject(i)?.let { parseTrackObj(it, likedIds) } ?: continue
                            if (seenTrackIds.add(parsed.id)) tracks.add(parsed)
                        }
                    }
                }

                if (bestArtist == null && artists.isNotEmpty()) {
                    bestArtist = artists.first()
                }
                AllSearchResult(
                    bestArtist = bestArtist,
                    artists = artists,
                    albums = albums,
                    tracks = tracks
                )
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                AllSearchResult()
            }
        }
    }

    suspend fun fetchArtistTracks(
        token: String,
        artistId: String,
        artistName: String,
        likedIds: Set<String>
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext emptyList()
        try {
            if (artistId.isNotBlank()) {
                val (code, body) = httpRequest(
                    "$BASE_URL/artists/${URLEncoder.encode(artistId, "UTF-8")}/tracks?page=0&page-size=45",
                    token = token,
                    timeoutMs = 6500
                )
                if (code == 200) {
                    val arr = JSONObject(body).optJSONObject("result")?.optJSONArray("tracks")
                    if (arr != null && arr.length() > 0) {
                        return@withContext buildList {
                            for (i in 0 until arr.length()) {
                                arr.optJSONObject(i)?.let { parseTrackObj(it, likedIds) }?.let { add(it) }
                            }
                        }
                    }
                }
            }
            searchAll(token, artistName, likedIds).tracks
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchAlbumTracks(
        token: String,
        albumId: String,
        likedIds: Set<String>
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        if (token.isBlank() || albumId.isBlank()) return@withContext emptyList()
        try {
            val (code, body) = httpRequest(
                "$BASE_URL/albums/${URLEncoder.encode(albumId, "UTF-8")}/with-tracks",
                token = token,
                timeoutMs = 6500
            )
            if (code != 200) return@withContext emptyList()
            val volumes = JSONObject(body).optJSONObject("result")?.optJSONArray("volumes") ?: return@withContext emptyList()
            buildList {
                for (v in 0 until volumes.length()) {
                    val vol = volumes.optJSONArray(v) ?: continue
                    for (i in 0 until vol.length()) {
                        vol.optJSONObject(i)?.let { parseTrackObj(it, likedIds) }?.let { add(it) }
                    }
                }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun setTrackLiked(token: String, uid: String, trackId: String, like: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank() || uid.isBlank() || trackId.isBlank()) return@withContext false
        try {
            val action = if (like) "add-multiple" else "remove"
            val pureId = trackId.substringBefore(":")
            val (code, _) = httpRequest(
                "$BASE_URL/users/$uid/likes/tracks/$action",
                method = "POST",
                token = token,
                formBody = "track-ids=${URLEncoder.encode(pureId, "UTF-8")}"
            )
            code in 200..299
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            false
        }
    }

    suspend fun setArtistLiked(token: String, uid: String, artistId: String, like: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank() || uid.isBlank() || artistId.isBlank()) return@withContext false
        try {
            val action = if (like) "add-multiple" else "remove"
            val (code, _) = httpRequest(
                "$BASE_URL/users/$uid/likes/artists/$action",
                method = "POST",
                token = token,
                formBody = "artist-ids=${URLEncoder.encode(artistId, "UTF-8")}"
            )
            code in 200..299
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            false
        }
    }

    suspend fun setAlbumLiked(token: String, uid: String, albumId: String, like: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank() || uid.isBlank() || albumId.isBlank()) return@withContext false
        try {
            val action = if (like) "add-multiple" else "remove"
            val (code, _) = httpRequest(
                "$BASE_URL/users/$uid/likes/albums/$action",
                method = "POST",
                token = token,
                formBody = "album-ids=${URLEncoder.encode(albumId, "UTF-8")}"
            )
            code in 200..299
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            false
        }
    }

    suspend fun resolveTrackAlbumId(token: String, trackId: String): String = withContext(Dispatchers.IO) {
        if (token.isBlank() || trackId.isBlank()) return@withContext ""
        try {
            val pureId = trackId.substringBefore(":")
            val (code, body) = httpRequest(
                "$BASE_URL/tracks/${URLEncoder.encode(pureId, "UTF-8")}",
                token = token,
                timeoutMs = 5500
            )
            if (code != 200) return@withContext ""
            val arr = JSONObject(body).optJSONArray("result") ?: return@withContext ""
            arr.optJSONObject(0)
                ?.optJSONArray("albums")
                ?.optJSONObject(0)
                ?.opt("id")
                ?.toString()
                .orEmpty()
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            ""
        }
    }

    suspend fun fetchArtistBriefInfo(
        token: String,
        artistId: String,
        artistName: String,
        likedIds: Set<String>
    ): ArtistBriefData = withContext(Dispatchers.IO) {
        val fallback = ArtistBriefData(id = artistId, name = artistName)
        if (token.isBlank()) return@withContext fallback
        try {
            var resolvedId = artistId.trim()
            var resolvedName = artistName.trim()
            var resolvedCover = ""
            var resolvedGenres = ""

            if (resolvedId.isBlank() && resolvedName.isNotBlank()) {
                val sr = searchAll(token, resolvedName, likedIds)
                val matched = sr.bestArtist
                    ?: sr.artists.firstOrNull { it.name.equals(resolvedName, ignoreCase = true) }
                    ?: sr.artists.firstOrNull()
                if (matched != null) {
                    resolvedId = matched.id
                    resolvedName = matched.name.ifBlank { resolvedName }
                    resolvedCover = matched.coverUrl
                    resolvedGenres = matched.genres
                }
            }

            if (resolvedId.isBlank()) {
                val tracks = if (resolvedName.isNotBlank()) searchAll(token, resolvedName, likedIds).tracks else emptyList()
                return@withContext ArtistBriefData(
                    id = "",
                    name = resolvedName,
                    coverUrl = resolvedCover.ifBlank { tracks.firstOrNull()?.coverUrl.orEmpty() },
                    genres = resolvedGenres,
                    topTracks = tracks
                )
            }

            val encId = URLEncoder.encode(resolvedId, "UTF-8")
            var monthlyListeners = 0L
            var likesCount = 0
            val mergedTracks = ArrayList<TrackItem>(60)
            val seenIds = HashSet<String>()

            coroutineScope {
                val briefDef = async {
                    try {
                        httpRequest("$BASE_URL/artists/$encId/brief-info", token = token, timeoutMs = 6500)
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        0 to ""
                    }
                }
                val tracksDef = async {
                    try {
                        httpRequest("$BASE_URL/artists/$encId/tracks?page=0&page-size=50", token = token, timeoutMs = 6500)
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        0 to ""
                    }
                }
                val (briefCode, briefBody) = briefDef.await()
                val (trCode, trBody) = tracksDef.await()

                if (briefCode == 200 && briefBody.isNotBlank()) {
                    val result = JSONObject(briefBody).optJSONObject("result")
                    if (result != null) {
                        val artistObj = result.optJSONObject("artist")
                        if (artistObj != null) {
                            resolvedName = artistObj.optString("name", resolvedName).ifBlank { resolvedName }
                            val rawCover = artistObj.optJSONObject("cover")?.optString("uri").orEmpty()
                                .ifBlank { artistObj.optString("ogImage") }
                            if (rawCover.isNotBlank()) {
                                resolvedCover = buildCoverUrl(rawCover, "600x600")
                            }
                            val genresArr = artistObj.optJSONArray("genres")
                            if (genresArr != null && genresArr.length() > 0) {
                                resolvedGenres = buildList {
                                    for (i in 0 until genresArr.length()) {
                                        val g = genresArr.optString(i, "").trim()
                                        if (g.isNotBlank()) add(g)
                                    }
                                }.joinToString(", ")
                            }
                            likesCount = artistObj.optInt("likesCount", 0)
                        }
                        val statsObj = result.optJSONObject("stats")
                        if (statsObj != null) {
                            monthlyListeners = statsObj.optLong("lastMonthListeners", 0L)
                        }
                        val popArr = result.optJSONArray("popularTracks")
                        if (popArr != null) {
                            for (i in 0 until popArr.length()) {
                                val tr = popArr.optJSONObject(i)?.let { parseTrackObj(it, likedIds) } ?: continue
                                if (seenIds.add(tr.id.substringBefore(":"))) {
                                    mergedTracks.add(tr)
                                }
                            }
                        }
                    }
                }

                if (trCode == 200 && trBody.isNotBlank()) {
                    val arr = JSONObject(trBody).optJSONObject("result")?.optJSONArray("tracks")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val tr = arr.optJSONObject(i)?.let { parseTrackObj(it, likedIds) } ?: continue
                            if (seenIds.add(tr.id.substringBefore(":"))) {
                                mergedTracks.add(tr)
                            }
                        }
                    }
                }
            }

            if (mergedTracks.isEmpty() && resolvedName.isNotBlank()) {
                mergedTracks.addAll(searchAll(token, resolvedName, likedIds).tracks)
            }

            ArtistBriefData(
                id = resolvedId,
                name = resolvedName,
                coverUrl = resolvedCover,
                genres = resolvedGenres,
                monthlyListeners = monthlyListeners,
                likesCount = likesCount,
                topTracks = mergedTracks
            )
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            fallback
        }
    }

    suspend fun fetchAlbumDetail(
        token: String,
        albumId: String,
        likedIds: Set<String>
    ): AlbumDetailData? = withContext(Dispatchers.IO) {
        if (token.isBlank() || albumId.isBlank()) return@withContext null
        try {
            val (code, body) = httpRequest(
                "$BASE_URL/albums/${URLEncoder.encode(albumId, "UTF-8")}/with-tracks",
                token = token,
                timeoutMs = 6500
            )
            if (code != 200) return@withContext null
            val res = JSONObject(body).optJSONObject("result") ?: return@withContext null
            val title = res.optString("title", "").trim()
            val artistsArr = res.optJSONArray("artists")
            val artist = buildList {
                if (artistsArr != null) {
                    for (i in 0 until artistsArr.length()) {
                        val n = artistsArr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                        if (n.isNotBlank()) add(n)
                    }
                }
            }.joinToString(", ")
            val year = res.optInt("year", 0)
            val genre = res.optString("genre", "").trim()
            val rawCover = res.optString("coverUri").ifBlank { res.optString("ogImage") }
            val coverUrl = if (rawCover.isNotBlank()) buildCoverUrl(rawCover, "600x600") else ""
            val likesCount = res.optInt("likesCount", 0)
            val volumes = res.optJSONArray("volumes")
            val tracks = buildList {
                if (volumes != null) {
                    for (v in 0 until volumes.length()) {
                        val vol = volumes.optJSONArray(v) ?: continue
                        for (i in 0 until vol.length()) {
                            vol.optJSONObject(i)?.let { parseTrackObj(it, likedIds) }?.let { add(it) }
                        }
                    }
                }
            }
            AlbumDetailData(
                id = albumId,
                title = title,
                artist = artist,
                year = year,
                genre = genre,
                coverUrl = coverUrl,
                likesCount = likesCount,
                tracks = tracks
            )
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            null
        }
    }

    /**
     * Поиск трека по строчке текста песни из головы (#30):
     * ищет совпадения текста в LRCLIB + полнотекстовом индексе Яндекс Музыки и возвращает готовые к запуску треки с найденной цитатой!
     */
    suspend fun searchTracksByLyricLine(
        token: String,
        lyricPhrase: String,
        likedIds: Set<String>
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val clean = lyricPhrase.trim()
        if (clean.isBlank()) return@withContext emptyList()
        coroutineScope {
            val lrcCandidatesDef = async {
                try {
                    val enc = URLEncoder.encode(clean, "UTF-8")
                    val (code, body) = httpRequest("https://lrclib.net/api/search?q=$enc", timeoutMs = 5500)
                    if (code == 200 && body.startsWith("[")) {
                        val arr = JSONArray(body)
                        val lowerQ = clean.lowercase()
                        buildList {
                            val seenPairs = HashSet<String>()
                            for (i in 0 until minOf(18, arr.length())) {
                                val o = arr.optJSONObject(i) ?: continue
                                val artist = o.optString("artistName").trim()
                                val title = o.optString("trackName").trim()
                                if (artist.isBlank() || title.isBlank()) continue
                                val pairKey = "${artist.lowercase()}|${title.lowercase()}"
                                if (!seenPairs.add(pairKey)) continue
                                val plain = o.optString("plainLyrics")
                                val matchedLine = plain.lines()
                                    .map { it.trim() }
                                    .firstOrNull { it.lowercase().contains(lowerQ) }
                                    ?: plain.lines().map { it.trim() }.firstOrNull { it.length > 6 }.orEmpty()
                                add(Triple(artist, title, matchedLine))
                                if (size >= 7) break
                            }
                        }
                    } else emptyList<Triple<String, String, String>>()
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    emptyList<Triple<String, String, String>>()
                }
            }

            val ymDirectDef = async {
                if (token.isNotBlank()) searchAll(token, clean, likedIds).tracks.take(15)
                else emptyList()
            }

            val lrcTriples = lrcCandidatesDef.await()
            val resolvedFromLrc = if (token.isNotBlank() && lrcTriples.isNotEmpty()) {
                lrcTriples.map { (artist, title, snippet) ->
                    async {
                        try {
                            val q = URLEncoder.encode("$artist $title", "UTF-8")
                            val (code, body) = httpRequest(
                                "$BASE_URL/search?text=$q&page=0&type=track&nocorrect=false",
                                token = token,
                                timeoutMs = 4500
                            )
                            if (code == 200 && body.startsWith("{")) {
                                val first = JSONObject(body)
                                    .optJSONObject("result")
                                    ?.optJSONObject("tracks")
                                    ?.optJSONArray("results")
                                    ?.optJSONObject(0)
                                first?.let { parseTrackObj(it, likedIds) }?.copy(
                                    matchedLyricSnippet = if (snippet.isNotBlank()) "«$snippet»" else ""
                                )
                            } else null
                        } catch (e: CancellationException) { throw e } catch (_: Exception) {
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
            } else emptyList()

            val ymDirect = ymDirectDef.await()
            val merged = ArrayList<TrackItem>(resolvedFromLrc.size + ymDirect.size)
            val seenIds = HashSet<String>()
            for (t in resolvedFromLrc) {
                if (seenIds.add(t.id)) merged.add(t)
            }
            for (t in ymDirect) {
                if (seenIds.add(t.id)) merged.add(t)
            }
            merged
        }
    }

    /**
     * Мгновенное разрешение прямой CDN-ссылки с учётом ручного выбора качества пользователем (`StreamQuality`):
     * 1) Пробует 1-шаговый подписанный `/get-file-info`;
     * 2) При необходимости бесшовно откатывается на 2-шаговый `/tracks/{id}/download-info` по тому же горячему HTTP/2 сокету.
     */
    suspend fun resolveDirectStreamUrl(
        token: String,
        trackId: String,
        quality: StreamQuality = StreamQuality.HIGH_320
    ): String? = withContext(Dispatchers.IO) {
        if (token.isBlank() || trackId.isBlank()) return@withContext null
        val pureId = trackId.substringBefore(":")
        val cacheKey = "${pureId}_q${quality.id}"
        val now = System.currentTimeMillis()

        synchronized(streamUrlCache) {
            streamUrlCache[cacheKey]?.let { (cachedUrl, ts) ->
                if (now - ts < 6 * 60 * 1000L) return@withContext cachedUrl
            }
        }

        var deferred: CompletableDeferred<String?>? = null
        var isOwner = false
        synchronized(inflightStreamUrls) {
            synchronized(streamUrlCache) {
                streamUrlCache[cacheKey]?.let { (cachedUrl, ts) ->
                    if (System.currentTimeMillis() - ts < 6 * 60 * 1000L) return@withContext cachedUrl
                }
            }
            val existing = inflightStreamUrls[cacheKey]
            if (existing != null) {
                deferred = existing
            } else {
                val created = CompletableDeferred<String?>()
                inflightStreamUrls[cacheKey] = created
                deferred = created
                isOwner = true
            }
        }

        if (!isOwner) {
            val inflight = deferred ?: return@withContext null
            return@withContext try {
                inflight.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        var resolvedUrl: String? = null
        try {
            if (singleHopFileInfoSupported && pureId.all { it.isDigit() }) {
                resolvedUrl = tryResolveSingleHopFileInfo(token, pureId, quality)
            }
            if (resolvedUrl.isNullOrBlank()) {
                resolvedUrl = tryResolveTwoHopDownloadInfo(token, pureId, quality)
            }

            val nonBlankUrl = resolvedUrl
            if (!nonBlankUrl.isNullOrBlank()) {
                synchronized(streamUrlCache) {
                    if (streamUrlCache.size > 512) {
                        val cutoff = System.currentTimeMillis() - 18 * 60 * 1000L
                        val expired = streamUrlCache.entries.filter { it.value.second < cutoff }.map { it.key }
                        expired.forEach { streamUrlCache.remove(it) }
                    }
                    streamUrlCache[cacheKey] = nonBlankUrl to System.currentTimeMillis()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            resolvedUrl = null
        } finally {
            synchronized(inflightStreamUrls) {
                inflightStreamUrls.remove(cacheKey)
            }
            deferred?.complete(resolvedUrl)
        }
        resolvedUrl
    }

    private fun tryResolveSingleHopFileInfo(
        token: String,
        pureId: String,
        streamQuality: StreamQuality
    ): String? {
        return try {
            val ts = (System.currentTimeMillis() / 1000L).toString()
            val quality = when (streamQuality) {
                StreamQuality.HIGH_320 -> "hq"
                StreamQuality.BALANCED_192 -> "nq"
                StreamQuality.ECONOMY_128 -> "lq"
            }
            val codecs = "mp3,aac"
            val transports = "raw"
            val signMsg = "${ts}${pureId}${quality}mp3aacraw"
            val rawB64 = hmacSha256Base64(signMsg, SIGN_HMAC_KEY).removeSuffix("=")
            val encSig = URLEncoder.encode(rawB64, "UTF-8")
            val url = "$BASE_URL/get-file-info?ts=$ts&trackId=$pureId&quality=$quality&codecs=$codecs&transports=$transports&sign=$encSig"
            val (code, body) = httpRequest(url, token = token, timeoutMs = 4500)
            if (code == 405 || code == 501) {
                singleHopFileInfoSupported = false
                return null
            }
            if (code in 400..404) {
                if (singleHopFailStreak.incrementAndGet() >= 3) {
                    singleHopFileInfoSupported = false
                }
                return null
            }
            if (code != 200) return null
            singleHopFailStreak.set(0)
            val dlInfo = JSONObject(body).optJSONObject("result")?.optJSONObject("downloadInfo") ?: return null
            val direct = dlInfo.optString("url")
            direct.takeIf { it.startsWith("http") }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryResolveTwoHopDownloadInfo(
        token: String,
        pureId: String,
        streamQuality: StreamQuality
    ): String? {
        val (code, body) = httpRequest("$BASE_URL/tracks/$pureId/download-info", token = token, timeoutMs = 5500)
        if (code != 200) return null
        val arr = JSONObject(body).optJSONArray("result") ?: return null
        val targetKbps = when (streamQuality) {
            StreamQuality.HIGH_320 -> 320
            StreamQuality.BALANCED_192 -> 192
            StreamQuality.ECONOMY_128 -> 128
        }
        var chosenMp3Url = ""
        var bestScore = Int.MAX_VALUE
        var fallbackAnyCodecUrl = ""
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val codec = item.optString("codec")
            val br = item.optInt("bitrateInKbps", 192)
            val infoUrl = item.optString("downloadInfoUrl")
            if (infoUrl.isBlank()) continue
            if (fallbackAnyCodecUrl.isBlank()) fallbackAnyCodecUrl = infoUrl
            if (codec != "mp3") continue
            val dist = abs(br - targetKbps)
            if (dist < bestScore) {
                bestScore = dist
                chosenMp3Url = infoUrl
            }
        }
        val chosenUrl = chosenMp3Url.ifBlank { fallbackAnyCodecUrl }
        if (chosenUrl.isBlank()) return null
        val sep = if (chosenUrl.contains("?")) "&" else "?"
        val (iCode, iBody) = httpRequest("${chosenUrl}${sep}format=json", token = token, timeoutMs = 5500)
        if (iCode != 200) return null
        val info = JSONObject(iBody)
        val host = info.optString("host")
        val path = info.optString("path")
        val ts = info.optString("ts")
        val s = info.optString("s")
        if (host.isBlank() || path.isBlank() || ts.isBlank() || s.isBlank()) return null

        val cleanPath = path.removePrefix("/")
        val sign = md5Hex("$MP3_SALT$cleanPath$s")
        return "https://$host/get-mp3/$sign/$ts/$cleanPath"
    }

    suspend fun downloadFileToDisk(url: String, destFile: File): Boolean = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext false
        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        try {
            destFile.parentFile?.mkdirs()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            val dlClient = okHttpClient.newBuilder()
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            dlClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val stream = resp.body?.byteStream() ?: return@withContext false
                stream.use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                        }
                    }
                }
            }
            if (tmp.length() > 16 * 1024) {
                if (destFile.exists()) destFile.delete()
                tmp.renameTo(destFile)
            } else {
                tmp.delete()
                false
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    private val lrcNoiseBracketsRegex = Regex("""(?i)\s*[\(\[\{][^)\]\}]*(?:hardstyle|хардстайл|hardtekk|хардтек|tekkno|gym\s+hardstyle|zyzz|tekk|hypertechno|gabber|rave|brazilian\s+phonk|drift\s+phonk|phonk|фонк|slow(?:ed)?|ультра\s*слоу|супер\s*слоу|слоу|замедлен\w*|реверб|reverb|daycore|sped\s*up|speed\s*up|nightcore|ускорен\w*|спидап|найткор|official|lyric|audio|video|prod\.?|feat\.?|ft\.?|remix|ремикс|edit|bootleg|rework|vip|extended|tiktok|tik\s*tok|bass\s*boost|jumpstyle|hq|hd|4k|version|ver\.?|cover|flip|mashup)[^)\]\}]*[\)\]\}]""")
    private val unbracketedNoiseRegex = Regex("""(?i)(?<=\S)\s+(?:\bx\s+tiktok\s+version|\btiktok\s+version|\btik\s*tok\s+version|\bgym\s+hardstyle|\bbrazilian\s+phonk|\bdrift\s+phonk|\bhardstyle\b|(?<![\p{L}\p{N}])хардстайл(?![\p{L}\p{N}])|\bhardtekk\b|(?<![\p{L}\p{N}])хардтек(?![\p{L}\p{N}])|\btekkno\b|\bjumpstyle\b|\bhypertechno\b|\bgabber\b|\bzyzz\b|\bphonk\s+edit\b|\bphonk\b|(?<![\p{L}\p{N}])фонк(?![\p{L}\p{N}])|\bultra\s+slow(?:ed)?|\bsuper\s+slow(?:ed)?|\bextreme\s+slow(?:ed)?|\bvery\s+slow(?:ed)?|\bmega\s+slow(?:ed)?|\bslow(?:ed)?\s*(?:\+|&|and)\s*reverb|\bslowed\b|\bslow\b|\bdaycore\b|(?<![\p{L}\p{N}])ультра\s+слоу|(?<![\p{L}\p{N}])супер\s+слоу|(?<![\p{L}\p{N}])слоу(?![\p{L}\p{N}])|(?<![\p{L}\p{N}])замедлен[\p{L}]*|(?<![\p{L}\p{N}])реверб(?![\p{L}\p{N}])|\bsped\s*up|\bspeed\s*up|\bnightcore|(?<![\p{L}\p{N}])ускорен[\p{L}]*|(?<![\p{L}\p{N}])спидап|(?<![\p{L}\p{N}])найткор|\bbass\s*boost(?:ed)?|\bextended(?:\s+mix)?|\bbootleg\b|\brework\b|\bvip\b|\bofficial\s+(?:audio|video|music\s+video|lyric\s+video)|\blyrics?\b|\bprod\.?\s*(?:by\s+)?[\w.-]+).*$""")
    private val anyBracketsRegex = Regex("""\s*[\(\[].*?[\)\]]""")
    private val featTailRegex = Regex("""(?i)\s+(?:feat\.?|ft\.?|prod\.?\s*by|prod\.?)\s+.*$""")
    private val lrcLineParseRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\](.*)""")
    private val lrcAnyTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")
    private val latinOnlyCheck = Regex("""^[a-zA-Z0-9\s'.,!?-]+$""")
    private val clubIntroRegex = Regex("""(?i)hardstyle|хардстайл|hardtekk|хардтек|tekkno|jumpstyle|tekk|hypertechno|gabber|zyzz|phonk|фонк|rave""")
    private val ultraSlowRegex = Regex("""(?i)ultra\s*slow|super\s*slow|extreme\s*slow|very\s*slow|mega\s*slow|ультра\s*слоу|супер\s*слоу|x0\.[567]""")
    private val slowTagRegex = Regex("""(?i)\bslow(?:ed)?\b|daycore|(?<![\p{L}\p{N}])слоу(?![\p{L}\p{N}])|замедлен""")
    private val spedUpTagRegex = Regex("""(?i)sped\s*up|speed\s*up|nightcore|ускорен|спидап|найткор|\bfast\s+version""")
    private val remixCutRegex = Regex("""(?i)\bremix\b|ремикс|\bedit\b|\bbootleg\b|\bflip\b|\bmashup\b|\bvip\b|\brework\b""")

    internal enum class LyricsTempoKind(val defaultSpeedRatio: Double) {
        ULTRA_SLOW(0.70),
        SLOW(0.84),
        NORMAL(1.00),
        REMIX_CUT(1.00),
        SPED_UP(1.20);

        val isTempoModified: Boolean
            get() = this == ULTRA_SLOW || this == SLOW || this == SPED_UP
    }

    internal data class LyricsTempoProfile(
        val kind: LyricsTempoKind,
        val hasClubIntro: Boolean
    )

    internal fun detectLyricsTempoProfile(rawTitle: String, rawArtist: String = ""): LyricsTempoProfile {
        val low = rawTitle.lowercase(Locale.ROOT)
        val combined = if (rawArtist.isBlank()) low else "$low ${rawArtist.lowercase(Locale.ROOT)}"
        val hasClub = clubIntroRegex.containsMatchIn(low) || clubIntroRegex.containsMatchIn(combined)
        val kind = when {
            ultraSlowRegex.containsMatchIn(combined) -> LyricsTempoKind.ULTRA_SLOW
            slowTagRegex.containsMatchIn(low) -> LyricsTempoKind.SLOW
            spedUpTagRegex.containsMatchIn(low) -> LyricsTempoKind.SPED_UP
            hasClub || remixCutRegex.containsMatchIn(low) -> LyricsTempoKind.REMIX_CUT
            else -> LyricsTempoKind.NORMAL
        }
        return LyricsTempoProfile(kind = kind, hasClubIntro = hasClub)
    }

    private val mashupKeywordRegex = Regex(
        """(?iu)(?<![\p{L}\p{N}])(?:mashup|мэшап|мешап|megamix|мегамикс|medley)(?![\p{L}\p{N}])"""
    )
    private val mashupSeparatorRegex = Regex("""(?iu)\s+(?:vs\.?|/|×|\+)\s+|\s+x\s+""")
    private val alphaCharsRegex = Regex("""\p{L}""")
    private val mashupModifierTokens = setOf(
        "reverb", "реверб", "slowed", "slow", "слоу", "sped", "speed", "up",
        "nightcore", "найткор", "daycore", "bass", "boost", "boosted", "басс",
        "remix", "ремикс", "edit", "version", "ver", "tiktok", "tik", "tok",
        "prod", "8d", "loop", "clean", "explicit", "extended", "intro", "outro",
        "ultra", "super", "mega", "very", "extreme", "hardstyle", "hardtekk", "phonk"
    )
    private val genericArtistNames = setOf(
        "", "unknown", "unknown artist", "youtube", "soundcloud", "vk",
        "vk music", "various artists", "неизвестный исполнитель", "неизвестный",
        "music", "topic", "audio"
    )
    private val artistSplitRegex = Regex("""(?i)\s*(?:,|;|&|/|\×|\bfeat\.?\b|\bft\.?\b|\s+x\s+)\s*""")

    internal fun isMashupTrack(title: String, artist: String = ""): Boolean {
        if (mashupKeywordRegex.containsMatchIn(title) || mashupKeywordRegex.containsMatchIn(artist)) {
            return true
        }
        val titleBody = title
            .replace(anyBracketsRegex, " ")
            .replace(featTailRegex, " ")
            .let { t ->
                val dashSplit = t.split(Regex("""\s+[—–-]\s+"""), limit = 2)
                if (dashSplit.size == 2) dashSplit[1] else t
            }
            .trim()
        val match = mashupSeparatorRegex.find(titleBody) ?: return false
        val left = titleBody.substring(0, match.range.first).trim()
        val right = titleBody.substring(match.range.last + 1).trim()
        val leftLetters = alphaCharsRegex.findAll(left).count()
        val rightLetters = alphaCharsRegex.findAll(right).count()
        if (leftLetters < 2 || rightLetters < 2) return false
        val leftLow = left.lowercase(Locale.ROOT)
        val rightLow = right.lowercase(Locale.ROOT)
        if (leftLow.contains("prod") || rightLow.contains("prod")) return false
        // Reject audio-effect pairs like "Slowed + Reverb" or "Slow + Bass Boost"
        val rightWords = rightLow.replace(Regex("""[^\p{L}\p{N}\s]+"""), " ").trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val leftWords = leftLow.replace(Regex("""[^\p{L}\p{N}\s]+"""), " ").trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val leftLast = leftWords.lastOrNull().orEmpty()
        val rightAllModifiers = rightWords.isNotEmpty() && rightWords.all { it in mashupModifierTokens }
        val leftAllModifiers = leftWords.isNotEmpty() && leftWords.all { it in mashupModifierTokens }
        if (rightAllModifiers || leftAllModifiers) return false
        if (leftLast in setOf("slowed", "slow", "слоу", "sped", "speed", "bass") &&
            rightWords.firstOrNull().orEmpty() in setOf("reverb", "реверб", "bass", "boost", "boosted", "slowed", "slow")
        ) {
            return false
        }
        return true
    }

    internal fun isStrictLyricsTitleMatch(queryTitle: String, candidateTitle: String): Boolean {
        fun normalize(raw: String): String = raw
            .replace(anyBracketsRegex, " ")
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}\s]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

        val qNorm = normalize(queryTitle)
        val cNorm = normalize(candidateTitle)
        if (qNorm.isEmpty() || cNorm.isEmpty()) return false
        if (qNorm == cNorm) return true
        if (qNorm.length < 4 || cNorm.length < 4) return false

        val qTokens = qNorm.split(' ').filter { it.length >= 2 }.toSet()
        val cTokens = cNorm.split(' ').filter { it.length >= 2 }.toSet()
        if (qTokens.isEmpty() || cTokens.isEmpty()) return false
        if (cTokens.size > qTokens.size * 2 + 2) return false
        val overlap = qTokens.count { it in cTokens }
        return overlap.toFloat() / qTokens.size.toFloat() >= 0.60f
    }

    private fun normalizeArtistForMatch(raw: String): String = raw
        .replace(anyBracketsRegex, " ")
        .replace(featTailRegex, " ")
        .replace(Regex("""(?i)\s*-\s*topic\s*$"""), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("""[^\p{L}\p{N}\s]+"""), " ")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()

    internal fun isGenericTrackArtist(artist: String): Boolean {
        val norm = normalizeArtistForMatch(artist)
        return norm in genericArtistNames
    }

    internal fun isDistinctiveRemixTitle(cleanedTitle: String): Boolean {
        val norm = cleanedTitle
            .replace(anyBracketsRegex, " ")
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}\s]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        val tokens = norm.split(' ').filter { it.length >= 2 }
        return tokens.size >= 2 || (tokens.size == 1 && tokens[0].length >= 10)
    }

    private fun cyrillicOrLatinEquivalent(a: String, b: String): Boolean {
        if (a == b) return true
        if (minOf(a.length, b.length) >= 4 && (a.contains(b) || b.contains(a))) return true
        val ta = translitLatinToCyrillic(a)
        if (ta != null) {
            if (ta == b || (minOf(ta.length, b.length) >= 4 && (ta.contains(b) || b.contains(ta)))) return true
        }
        val tb = translitLatinToCyrillic(b)
        if (tb != null) {
            if (tb == a || (minOf(tb.length, a.length) >= 4 && (tb.contains(a) || a.contains(tb)))) return true
        }
        // Loose phonetic overlap for known transliteration spelling variants (e.g. Oxxxymiron / Оксимирон)
        if (ta != null && minOf(ta.length, b.length) >= 5 && phoneticCollapse(ta) == phoneticCollapse(b)) return true
        if (tb != null && minOf(tb.length, a.length) >= 5 && phoneticCollapse(tb) == phoneticCollapse(a)) return true
        return false
    }

    private fun phoneticCollapse(s: String): String = s
        .replace(Regex("""(кс)+"""), "кс")
        .replace(Regex("""([а-яa-z])\1+"""), "$1")
        .replace('ы', 'и')
        .replace('э', 'е')
        .replace('ё', 'е')

    internal fun isLyricsArtistMatch(
        trackArtist: String,
        trackTitle: String,
        candidateArtist: String
    ): Boolean {
        val candParts = candidateArtist
            .split(artistSplitRegex)
            .map { normalizeArtistForMatch(it) }
            .filter { it.isNotEmpty() && it !in genericArtistNames }
        if (candParts.isEmpty()) return false

        val trackParts = LinkedHashSet<String>()
        trackArtist.split(artistSplitRegex)
            .map { normalizeArtistForMatch(it) }
            .filter { it.isNotEmpty() && it !in genericArtistNames }
            .forEach { trackParts.add(it) }
        val cleanTitle = cleanTitleForLyricsSearch(trackTitle)
        val dashSplit = cleanTitle.split(Regex("""\s+[—–-]\s+"""), limit = 2)
        if (dashSplit.size == 2) {
            val fromTitle = normalizeArtistForMatch(dashSplit[0])
            if (fromTitle.length >= 2 && fromTitle !in genericArtistNames) {
                trackParts.add(fromTitle)
            }
        }
        if (trackParts.isEmpty()) return false

        for (tp in trackParts) {
            val tTokens = tp.split(' ').filter { it.length >= 2 }.toSet()
            for (cp in candParts) {
                if (cyrillicOrLatinEquivalent(tp, cp)) return true
                val cTokens = cp.split(' ').filter { it.length >= 2 }.toSet()
                if (tTokens.isNotEmpty() && cTokens.isNotEmpty()) {
                    val overlap = tTokens.count { tt -> cTokens.any { ct -> cyrillicOrLatinEquivalent(tt, ct) } }
                    val minSize = minOf(tTokens.size, cTokens.size)
                    if (minSize > 0 && overlap.toFloat() / minSize.toFloat() >= 0.50f) return true
                }
            }
        }
        return false
    }

    internal fun isPlausibleLyricsDuration(
        candDurSec: Double,
        trackDurSec: Double,
        tempoProfile: LyricsTempoProfile
    ): Boolean {
        if (candDurSec <= 15.0 || trackDurSec <= 15.0) return true
        return if (tempoProfile.kind == LyricsTempoKind.NORMAL && !tempoProfile.hasClubIntro) {
            abs(candDurSec - trackDurSec) <= maxOf(22.0, trackDurSec * 0.25)
        } else {
            // Short club/TikTok cuts (e.g. 1:49 hardtekk edit of a 4:31 original) need a wide upper bound
            candDurSec in 35.0..480.0
        }
    }

    internal fun isAcceptableLyricsCandidate(
        trackTitle: String,
        trackArtist: String,
        cleanedTitle: String,
        candTitle: String,
        candArtist: String,
        candDurSec: Double,
        trackDurSec: Double,
        tempoProfile: LyricsTempoProfile
    ): Boolean {
        if (!isStrictLyricsTitleMatch(cleanedTitle, candTitle)) return false
        if (!isPlausibleLyricsDuration(candDurSec, trackDurSec, tempoProfile)) return false

        val cleanTitle = cleanTitleForLyricsSearch(trackTitle)
        val hasDashArtist = cleanTitle.split(Regex("""\s+[—–-]\s+"""), limit = 2).size == 2
        val hasRealArtist = !isGenericTrackArtist(trackArtist) || hasDashArtist
        val isRemixOrModified = tempoProfile.kind != LyricsTempoKind.NORMAL || tempoProfile.hasClubIntro

        return if (hasRealArtist) {
            if (isLyricsArtistMatch(trackArtist, trackTitle, candArtist)) {
                true
            } else {
                isRemixOrModified && isDistinctiveRemixTitle(cleanedTitle)
            }
        } else {
            isDistinctiveRemixTitle(cleanedTitle)
        }
    }

    internal fun cleanTitleForLyricsSearch(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(lrcNoiseBracketsRegex, " ")
            .replace(anyBracketsRegex, " ")
            .replace(unbracketedNoiseRegex, " ")
            .replace(featTailRegex, " ")
            .replace(Regex("""(?i)\bprod\.?\s+by\b.*$"""), " ")
            .replace(Regex("""(?i)\b(?:official\s+(?:audio|video|lyric\s+video)|lyric\s+video|tiktok\s+version|bass\s+boosted|full\s+version)\b"""), " ")
            .replace(Regex("""\s*\|.*$"""), " ")
            .replace(Regex("""#[^\s]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '-', '–', '—', '|', '•')
        return cleaned.ifBlank { rawTitle.trim() }
    }

    internal fun computeSafeLrcSpeedRatio(
        profile: LyricsTempoProfile,
        candDurSec: Double,
        trackDurSec: Double
    ): Double {
        val hasDurs = candDurSec > 20.0 && trackDurSec > 20.0
        val rawRatio = if (hasDurs) candDurSec / trackDurSec else profile.kind.defaultSpeedRatio
        return when (profile.kind) {
            LyricsTempoKind.ULTRA_SLOW -> when {
                !hasDurs -> 0.70
                rawRatio in 0.38..0.86 -> rawRatio
                rawRatio > 0.86 -> 0.70
                else -> 0.42
            }
            LyricsTempoKind.SLOW -> when {
                !hasDurs -> 0.84
                rawRatio in 0.50..0.93 -> rawRatio
                rawRatio > 0.93 -> 0.84
                else -> 0.52
            }
            LyricsTempoKind.SPED_UP -> when {
                !hasDurs -> 1.20
                rawRatio in 1.06..1.85 -> rawRatio
                rawRatio < 1.06 -> 1.20
                else -> 1.75
            }
            LyricsTempoKind.REMIX_CUT -> {
                if (hasDurs && rawRatio in 0.93..1.08) rawRatio else 1.0
            }
            LyricsTempoKind.NORMAL -> {
                if (hasDurs && rawRatio in 0.90..1.10) rawRatio else 1.0
            }
        }
    }

    private fun maxLrcTimestampSec(lrc: String): Double {
        var maxSec = 0.0
        for (m in lrcAnyTagRegex.findAll(lrc)) {
            val mins = m.groupValues[1].toIntOrNull() ?: 0
            val secs = m.groupValues[2].toIntOrNull() ?: 0
            val fracRaw = m.groupValues[3]
            val fracSec = when (fracRaw.length) {
                1 -> (fracRaw.toIntOrNull() ?: 0) / 10.0
                2 -> (fracRaw.toIntOrNull() ?: 0) / 100.0
                3 -> (fracRaw.toIntOrNull() ?: 0) / 1000.0
                else -> 0.0
            }
            val total = mins * 60.0 + secs + fracSec
            if (total > maxSec) maxSec = total
        }
        return maxSec
    }

    private fun translitLatinToCyrillic(raw: String): String? {
        val clean = raw.trim().lowercase(Locale.ROOT)
        if (clean.length < 4 || !latinOnlyCheck.matches(clean)) return null
        val digraphs = listOf(
            "shch" to "щ", "sch" to "щ",
            "zh" to "ж", "ch" to "ч", "sh" to "ш",
            "ts" to "ц", "tc" to "ц", "cz" to "ц",
            "ya" to "я", "ja" to "я",
            "yu" to "ю", "ju" to "ю",
            "yo" to "ё", "jo" to "ё",
            "ye" to "е", "je" to "е",
            "kh" to "х", "iy" to "ий", "yy" to "ый"
        )
        val singles = mapOf(
            'a' to "а", 'b' to "б", 'v' to "в", 'w' to "в", 'g' to "г",
            'd' to "д", 'e' to "е", 'z' to "з", 'i' to "и", 'y' to "ы",
            'k' to "к", 'c' to "к", 'l' to "л", 'm' to "м", 'n' to "н",
            'o' to "о", 'p' to "п", 'r' to "р", 's' to "с", 't' to "т",
            'u' to "у", 'f' to "ф", 'h' to "х", 'j' to "й", 'q' to "к",
            'x' to "кс"
        )
        val sb = StringBuilder(clean.length)
        var i = 0
        while (i < clean.length) {
            var matched = false
            for ((lat, cyr) in digraphs) {
                if (clean.startsWith(lat, i)) {
                    sb.append(cyr)
                    i += lat.length
                    matched = true
                    break
                }
            }
            if (!matched) {
                val ch = clean[i]
                sb.append(singles[ch] ?: ch)
                i++
            }
        }
        val out = sb.toString().trim()
        return out.takeIf { it.length >= 3 && it != clean }
    }

    internal fun rescaleLrcTimestamps(
        lrc: String,
        speedRatio: Double,
        maxDurationSec: Double = 0.0
    ): String {
        val shouldScale = speedRatio in 0.35..2.20 && abs(speedRatio - 1.0) >= 0.025
        val shouldTrim = maxDurationSec > 20.0
        if (!shouldScale && !shouldTrim) return lrc

        val effRatio = if (shouldScale) speedRatio else 1.0
        val processed = lrc.lines().mapNotNull { line ->
            val trimmed = line.trim()
            val m = lrcLineParseRegex.matchEntire(trimmed)
            if (m == null) {
                line
            } else {
                val mins = m.groupValues[1].toIntOrNull() ?: 0
                val secs = m.groupValues[2].toIntOrNull() ?: 0
                val fracRaw = m.groupValues[3]
                val fracSec = when (fracRaw.length) {
                    1 -> (fracRaw.toIntOrNull() ?: 0) / 10.0
                    2 -> (fracRaw.toIntOrNull() ?: 0) / 100.0
                    3 -> (fracRaw.toIntOrNull() ?: 0) / 1000.0
                    else -> 0.0
                }
                val origSec = mins * 60.0 + secs + fracSec
                val scaledSec = (origSec / effRatio).coerceAtLeast(0.0)
                if (shouldTrim && scaledSec > maxDurationSec - 0.8) {
                    null
                } else {
                    val outMin = (scaledSec / 60.0).toInt()
                    val outRem = scaledSec - outMin * 60.0
                    val outWhole = outRem.toInt()
                    val outCs = ((outRem - outWhole) * 100.0).roundToInt().coerceIn(0, 99)
                    "[%02d:%02d.%02d]%s".format(java.util.Locale.US, outMin, outWhole, outCs, m.groupValues[4])
                }
            }
        }
        val timedCount = processed.count { lrcLineParseRegex.matches(it.trim()) }
        return if (shouldTrim && timedCount < 4) {
            // Если обрезка оставила < 4 строк, возвращаем только масштабированный текст без обрезки
            if (shouldScale) rescaleLrcTimestamps(lrc, speedRatio, maxDurationSec = 0.0) else lrc
        } else {
            processed.joinToString("\n")
        }
    }

    /**
     * Умная авто-синхронизация обычного текста без таймкодов под длительность и темп трека:
     * учитывает замедленные / hardstyle-версии и не сжимает длинный текст в короткий ремикс.
     */
    fun autoSyncPlainLyricsToLrc(
        plainText: String,
        durationMs: Long,
        trackTitle: String = ""
    ): String {
        val rawLines = plainText.lines().map { it.trim() }
        val nonEmptyCount = rawLines.count { it.isNotBlank() && !it.startsWith("[") }
        val durSec = (durationMs / 1000.0).coerceIn(45.0, 600.0)
        if (nonEmptyCount < 4 || durSec < 30.0) return plainText.trim()

        val profile = detectLyricsTempoProfile(trackTitle)
        val introSec = when {
            profile.hasClubIntro -> (durSec * 0.14).coerceIn(10.0, 24.0)
            profile.kind == LyricsTempoKind.ULTRA_SLOW -> (durSec * 0.10).coerceIn(6.0, 18.0)
            else -> (durSec * 0.075).coerceIn(4.0, 14.0)
        }
        val outroSec = (durSec * 0.07).coerceIn(4.0, 14.0)
        val activeSpan = (durSec - introSec - outroSec).coerceAtLeast(20.0)

        data class WeightedLine(val text: String, val weight: Double)
        val weighted = ArrayList<WeightedLine>()
        for (ln in rawLines) {
            if (ln.startsWith("[") && ln.endsWith("]")) continue // пропускаем теги [Припев] / [Verse 1]
            if (ln.isBlank()) {
                if (weighted.isNotEmpty() && weighted.last().text.isNotEmpty()) {
                    weighted.add(WeightedLine("", 0.65)) // пауза между куплетами
                }
            } else {
                val w = (ln.length.coerceIn(6, 72) / 24.0).coerceIn(0.55, 2.2)
                weighted.add(WeightedLine(ln, w))
            }
        }
        val totalW = weighted.sumOf { it.weight }.coerceAtLeast(1.0)
        val minSecPerUnit = when (profile.kind) {
            LyricsTempoKind.ULTRA_SLOW -> 4.3
            LyricsTempoKind.SLOW -> 3.4
            LyricsTempoKind.SPED_UP -> 2.0
            LyricsTempoKind.REMIX_CUT, LyricsTempoKind.NORMAL -> 2.6
        }
        val secPerWeight = maxOf(activeSpan / totalW, minSecPerUnit)
        var cursorSec = introSec
        val outLines = ArrayList<String>()
        for (item in weighted) {
            if (outLines.size >= 4 && cursorSec > durSec - 1.5) break
            if (item.text.isNotEmpty()) {
                val m = (cursorSec / 60.0).toInt()
                val rem = cursorSec - m * 60.0
                val s = rem.toInt()
                val cs = ((rem - s) * 100.0).roundToInt().coerceIn(0, 99)
                outLines.add("[%02d:%02d.%02d] %s".format(java.util.Locale.US, m, s, cs, item.text))
            }
            cursorSec += item.weight * secPerWeight
        }
        return outLines.joinToString("\n").trim()
    }

    private suspend fun fetchOfficialYandexLyricsById(pureId: String, token: String): Pair<String, Boolean>? {
        if (token.isBlank() || pureId.isBlank() || !pureId.all { it.isDigit() }) return null
        for (fmt in listOf("LRC", "TEXT")) {
            try {
                val ts = (System.currentTimeMillis() / 1000L).toString()
                val sig = hmacSha256Base64("$pureId$ts", SIGN_HMAC_KEY)
                val encSig = URLEncoder.encode(sig, "UTF-8")
                val url = "$BASE_URL/tracks/$pureId/lyrics?format=$fmt&timeStamp=$ts&sign=$encSig"
                val (code, body) = httpRequest(url, token = token, timeoutMs = 4500)
                if (code == 200) {
                    val dlUrl = JSONObject(body).optJSONObject("result")?.optString("downloadUrl").orEmpty()
                    if (dlUrl.isNotBlank()) {
                        val (tCode, txt) = httpRequest(dlUrl, timeoutMs = 4500)
                        if (tCode == 200 && txt.trim().length > 12) {
                            return txt.trim() to (fmt == "LRC" && lrcLineParseRegex.containsMatchIn(txt))
                        }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        return null
    }

    private fun fetchNetEaseSyncedLyrics(
        artist: String,
        title: String,
        durSec: Int,
        tempoProfile: LyricsTempoProfile,
        rawTrackTitle: String = title,
        rawTrackArtist: String = artist
    ): String? {
        return try {
            val q = "$artist $title".trim()
            if (q.length < 2) return null
            val formBody = "s=${URLEncoder.encode(q, "UTF-8")}&type=1&offset=0&total=true&limit=6"
                .toRequestBody("application/x-www-form-urlencoded".toMediaType())
            val searchReq = Request.Builder()
                .url("https://music.163.com/api/search/get/web")
                .header("Referer", "https://music.163.com")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .post(formBody)
                .build()
            val (songId, candDurSec) = okHttpClient.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (!body.startsWith("{")) return null
                val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return null
                val expectedDur = if (durSec > 15) durSec * tempoProfile.kind.defaultSpeedRatio else -1.0
                var pickedId = 0L
                var pickedDur = 0
                var bestScore = -999.0
                for (i in 0 until songs.length()) {
                    val s = songs.optJSONObject(i) ?: continue
                    val nm = s.optString("name").trim()
                    val id = s.optLong("id", 0L)
                    if (id <= 0L || nm.isBlank()) continue
                    val dSec = (s.optLong("duration", 0L) / 1000L).toInt()
                    val arArr = s.optJSONArray("artists")
                    val candArtistStr = buildList {
                        if (arArr != null) {
                            for (aIdx in 0 until arArr.length()) {
                                val an = arArr.optJSONObject(aIdx)?.optString("name").orEmpty().trim()
                                if (an.isNotBlank()) add(an)
                            }
                        }
                    }.joinToString(", ")

                    if (!isAcceptableLyricsCandidate(
                            trackTitle = rawTrackTitle,
                            trackArtist = rawTrackArtist,
                            cleanedTitle = title,
                            candTitle = nm,
                            candArtist = candArtistStr,
                            candDurSec = dSec.toDouble(),
                            trackDurSec = durSec.toDouble(),
                            tempoProfile = tempoProfile
                        )
                    ) {
                        continue
                    }

                    var score = if (nm.equals(title, ignoreCase = true)) 60.0 else 35.0
                    if (isLyricsArtistMatch(rawTrackArtist, rawTrackTitle, candArtistStr)) {
                        score += 50.0
                    }
                    if (expectedDur > 15.0 && dSec > 15) {
                        score += 40.0 - minOf(abs(dSec - expectedDur), 60.0) * 0.65
                    }
                    if (score > bestScore) {
                        bestScore = score
                        pickedId = id
                        pickedDur = dSec
                    }
                }
                pickedId to pickedDur
            }
            if (songId <= 0L) return null
            val lrcReq = Request.Builder()
                .url("https://music.163.com/api/song/lyric?os=pc&id=$songId&lv=-1")
                .header("Referer", "https://music.163.com")
                .header("User-Agent", "Mozilla/5.0")
                .get()
                .build()
            okHttpClient.newCall(lrcReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (!body.startsWith("{")) return null
                val lrc = JSONObject(body).optJSONObject("lrc")?.optString("lyric").orEmpty().trim()
                if (lrc.length > 25) {
                    val ratio = computeSafeLrcSpeedRatio(tempoProfile, candDurSec.toDouble(), durSec.toDouble())
                    val scaled = rescaleLrcTimestamps(lrc, ratio, durSec.toDouble())
                    return if (abs(ratio - 1.0) >= 0.025) "[re:zmusic-rescaled]\n$scaled" else scaled
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchLyrics(track: TrackItem, token: String): String = withContext(Dispatchers.IO) {
        val durSec = (track.durationMs / 1000.0).roundToInt()
        val tempoProfile = detectLyricsTempoProfile(track.title, track.artist)

        // 0. Мгновенный RAM / Disk кэш (< 2 мс!)
        if (durSec > 15) {
            readCachedLyrics(track.id)?.let { return@withContext it }
        }

        val pureId = track.id.substringBefore(":")

        // 1. Прямой официальный LRC/TEXT Яндекс Музыки
        fetchOfficialYandexLyricsById(pureId, token)?.let { (txt, isSynced) ->
            val res = if (isSynced) {
                val lastTs = maxLrcTimestampSec(txt)
                if (tempoProfile.kind in setOf(LyricsTempoKind.ULTRA_SLOW, LyricsTempoKind.SLOW) &&
                    durSec > 25 && lastTs > 20.0 && lastTs < durSec * 0.76
                ) {
                    val safeRatio = computeSafeLrcSpeedRatio(tempoProfile, lastTs / 0.90, durSec.toDouble())
                    "[re:zmusic-rescaled]\n" + rescaleLrcTimestamps(txt, safeRatio, durSec.toDouble())
                } else {
                    txt
                }
            } else {
                "[re:zmusic-plain-autosync]\n" + autoSyncPlainLyricsToLrc(txt, track.durationMs, track.title)
            }
            if (durSec > 15) writeCachedLyrics(track.id, res)
            else synchronized(lyricsMemCache) { lyricsMemCache.put(track.id, res) }
            return@withContext res
        }

        // 2. Мэшапы: не подставляем чужой текст от половины названия! Только точное совпадение полного названия.
        if (isMashupTrack(track.title, track.artist)) {
            val fullQ = "${track.artist.substringBefore(",").trim()} ${track.title}".trim()
            try {
                val url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(fullQ, "UTF-8")
                val (sCode, sBody) = httpRequest(url, timeoutMs = 3800)
                if (sCode == 200 && sBody.startsWith("[")) {
                    val arr = JSONArray(sBody)
                    for (i in 0 until minOf(arr.length(), 6)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val rowTitle = o.optString("trackName")
                        if (!isStrictLyricsTitleMatch(track.title, rowTitle)) continue
                        val candDur = o.optDouble("duration", -1.0)
                        if (candDur > 15.0 && !isPlausibleLyricsDuration(candDur, durSec.toDouble(), tempoProfile)) continue
                        val sy = o.optString("syncedLyrics")
                        if (sy.length > 12 && !sy.equals("null", true)) {
                            writeCachedLyrics(track.id, sy)
                            return@withContext sy
                        }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            return@withContext "Мэшап: точного текста нет в базе — запускаем «✦ ИИ-текст» из аудио..."
        }

        // 2. Глубокая очистка скобочного И безскобочного мусора (Hardstyle / Ultra Slow / Slowed / Nightcore / VK / TikTok)
        val cleanedNoMod = cleanTitleForLyricsSearch(track.title)
        val isRemixOrModified = tempoProfile.kind != LyricsTempoKind.NORMAL || tempoProfile.hasClubIntro

        val candidatePairs = LinkedHashSet<Pair<String, String>>()
        val primaryArtist = track.artist
            .substringBefore(",")
            .replace(featTailRegex, "")
            .trim()

        // Если на SoundCloud/YouTube в сам title записано "Artist — Track Name", вытаскиваем настоящего артиста и название!
        val dashSplit = cleanedNoMod.split(Regex("""\s+[—–-]\s+"""), limit = 2)
        if (dashSplit.size == 2 && dashSplit[0].length in 2..42 && dashSplit[1].length >= 2) {
            candidatePairs.add(dashSplit[0].trim() to dashSplit[1].trim())
        }
        if (primaryArtist.isNotBlank()) {
            candidatePairs.add(primaryArtist to cleanedNoMod)
        }
        if (dashSplit.size == 2 && primaryArtist.isNotBlank()) {
            candidatePairs.add(primaryArtist to dashSplit[1].trim())
        }
        // Авто-транслитерация русских треков, записанных латиницей ("ne nado stesnyatsya" -> "не надо стесняться")
        val baseTitleForTranslit = if (dashSplit.size == 2) dashSplit[1].trim() else cleanedNoMod
        translitLatinToCyrillic(baseTitleForTranslit)?.let { cyrTitle ->
            if (primaryArtist.isNotBlank()) candidatePairs.add(primaryArtist to cyrTitle)
            if (primaryArtist.isBlank() || (isRemixOrModified && isDistinctiveRemixTitle(cyrTitle))) {
                candidatePairs.add("" to cyrTitle)
            }
        }
        if (candidatePairs.isEmpty()) {
            candidatePairs.add("" to cleanedNoMod)
        }

        // 2а. Точный поиск ремикс/slowed LRC в LRCLIB по исходному названию ДО очистки модификаторов!
        if ((tempoProfile.kind.isTempoModified || tempoProfile.hasClubIntro) && durSec > 15) {
            try {
                val exactQ = "$primaryArtist ${track.title}".trim()
                val tempoKw = when (tempoProfile.kind) {
                    LyricsTempoKind.ULTRA_SLOW -> "ultra slowed"
                    LyricsTempoKind.SLOW -> "slowed"
                    LyricsTempoKind.SPED_UP -> "sped up"
                    else -> "hardstyle"
                }
                val exactQueries = listOf(exactQ, "$cleanedNoMod $tempoKw".trim()).distinct()
                for (q in exactQueries) {
                    val url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(q, "UTF-8")
                    val (sCode, sBody) = httpRequest(url, timeoutMs = 3800)
                    if (sCode == 200 && sBody.startsWith("[")) {
                        val arr = JSONArray(sBody)
                        var exactHit = ""
                        var exactRatio = 1.0
                        var bestDiff = 999.0
                        val cleanLow = cleanedNoMod.lowercase(Locale.ROOT)
                        for (i in 0 until minOf(arr.length(), 8)) {
                            val o = arr.optJSONObject(i) ?: continue
                            val rowTitle = o.optString("trackName")
                            val rowLow = rowTitle.lowercase(Locale.ROOT)
                            if (cleanLow.length >= 3 && !rowLow.contains(cleanLow)) continue
                            val rowProfile = detectLyricsTempoProfile(rowTitle)
                            if (rowProfile.kind != tempoProfile.kind) continue
                            val candDur = o.optDouble("duration", -1.0)
                            if (candDur <= 15.0) continue
                            val diff = abs(candDur - durSec)
                            val sy = o.optString("syncedLyrics")
                            if (diff <= 8.0 && sy.length > 12 && !sy.equals("null", true) && diff < bestDiff) {
                                bestDiff = diff
                                exactHit = sy
                                exactRatio = candDur / durSec.toDouble()
                            }
                        }
                        if (exactHit.isNotBlank()) {
                            val scaled = rescaleLrcTimestamps(exactHit, exactRatio, durSec.toDouble())
                            val res = if (abs(exactRatio - 1.0) >= 0.025) "[re:zmusic-rescaled]\n$scaled" else "[re:zmusic-exact-lrc]\n$scaled"
                            writeCachedLyrics(track.id, res)
                            return@withContext res
                        }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }

        // 2б. Кросс-поиск LRC в базе Яндекс Музыки для треков из SoundCloud / YouTube / Spotify / VK!
        if (token.isNotBlank() && track.source != com.zmusic.mobile.model.MusicSource.YANDEX) {
            val crossQueries = candidatePairs.take(3).map { (a, t) -> "$a $t".trim() to t }.toMutableList()
            if (cleanedNoMod.length >= 4 &&
                isRemixOrModified &&
                isDistinctiveRemixTitle(cleanedNoMod) &&
                crossQueries.none { it.first.equals(cleanedNoMod, ignoreCase = true) }
            ) {
                crossQueries.add(cleanedNoMod to cleanedNoMod)
            }
            for ((q, candT) in crossQueries) {
                try {
                    if (q.length < 3) continue
                    val ymHits = searchAll(token, q, emptySet()).tracks.take(8)
                    val matched = ymHits
                        .filter { hit ->
                            isAcceptableLyricsCandidate(
                                trackTitle = track.title,
                                trackArtist = track.artist,
                                cleanedTitle = candT,
                                candTitle = hit.title,
                                candArtist = hit.artist,
                                candDurSec = hit.durationMs / 1000.0,
                                trackDurSec = durSec.toDouble(),
                                tempoProfile = tempoProfile
                            )
                        }
                        .sortedByDescending { isLyricsArtistMatch(track.artist, track.title, it.artist) }
                        .firstOrNull()
                    if (matched != null) {
                        val ymPid = matched.id.substringBefore(":")
                        val ymLrc = fetchOfficialYandexLyricsById(ymPid, token)
                        if (ymLrc != null) {
                            val ratio = computeSafeLrcSpeedRatio(
                                tempoProfile,
                                matched.durationMs / 1000.0,
                                durSec.toDouble()
                            )
                            val res = if (ymLrc.second) {
                                val scaled = rescaleLrcTimestamps(ymLrc.first, ratio, durSec.toDouble())
                                if (abs(ratio - 1.0) >= 0.025) "[re:zmusic-rescaled]\n$scaled" else scaled
                            } else {
                                "[re:zmusic-plain-autosync]\n" + autoSyncPlainLyricsToLrc(ymLrc.first, track.durationMs, track.title)
                            }
                            if (durSec > 15) writeCachedLyrics(track.id, res)
                            else synchronized(lyricsMemCache) { lyricsMemCache.put(track.id, res) }
                            return@withContext res
                        }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }
        }

        // 3. ПАРАЛЛЕЛЬНЫЙ поиск по 3 базам сразу: LRCLIB + NetEase + Lyrics.ovh (в 2.5–3x быстрее!)
        val parallelResult = coroutineScope {
            val lrclibJob = async(Dispatchers.IO) {
                var bestPlain = ""
                val searchList = candidatePairs.toMutableList()
                val titleOnly = if (dashSplit.size == 2) dashSplit[1].trim() else cleanedNoMod
                if (titleOnly.length >= 3 &&
                    (primaryArtist.isBlank() || (isRemixOrModified && isDistinctiveRemixTitle(titleOnly))) &&
                    searchList.none { it.first.isBlank() && it.second.equals(titleOnly, true) }
                ) {
                    searchList.add("" to titleOnly)
                }
                val expectedOrigDur = if (durSec > 15) durSec * tempoProfile.kind.defaultSpeedRatio else -1.0
                for ((candA, candT) in searchList.take(4)) {
                    try {
                        val encA = URLEncoder.encode(candA, "UTF-8")
                        val encT = URLEncoder.encode(candT, "UTF-8")
                        if (candA.isNotBlank() && !tempoProfile.kind.isTempoModified && !tempoProfile.hasClubIntro && durSec > 15) {
                            val getUrl = "https://lrclib.net/api/get?artist_name=$encA&track_name=$encT&duration=$durSec"
                            val (gCode, gBody) = httpRequest(getUrl, timeoutMs = 4200)
                            if (gCode == 200 && gBody.startsWith("{")) {
                                val obj = JSONObject(gBody)
                                val candDur = obj.optDouble("duration", -1.0)
                                val rowTitle = obj.optString("trackName").ifBlank { candT }
                                val rowArtist = obj.optString("artistName").ifBlank { candA }
                                if (isAcceptableLyricsCandidate(
                                        trackTitle = track.title,
                                        trackArtist = track.artist,
                                        cleanedTitle = candT,
                                        candTitle = rowTitle,
                                        candArtist = rowArtist,
                                        candDurSec = candDur,
                                        trackDurSec = durSec.toDouble(),
                                        tempoProfile = tempoProfile
                                    )
                                ) {
                                    val synced = obj.optString("syncedLyrics")
                                    if (synced.length > 12 && !synced.equals("null", true)) {
                                        val ratio = computeSafeLrcSpeedRatio(tempoProfile, candDur, durSec.toDouble())
                                        val scaled = rescaleLrcTimestamps(synced, ratio, durSec.toDouble())
                                        val tagged = if (abs(ratio - 1.0) >= 0.025) "[re:zmusic-rescaled]\n$scaled" else scaled
                                        return@async tagged to ""
                                    }
                                    val plain = obj.optString("plainLyrics")
                                    if (plain.length > 12 && !plain.equals("null", true) && bestPlain.isBlank()) bestPlain = plain
                                }
                            }
                        }

                        val searchUrl = if (candA.isNotBlank()) {
                            "https://lrclib.net/api/search?q=" + URLEncoder.encode("$candA $candT", "UTF-8")
                        } else {
                            "https://lrclib.net/api/search?track_name=$encT"
                        }
                        val (sCode, sBody) = httpRequest(searchUrl, timeoutMs = 4500)
                        if (sCode == 200 && sBody.startsWith("[")) {
                            val arr = JSONArray(sBody)
                            var bestSynced = ""
                            var bestCandDur = -1.0
                            var bestScore = -999.0
                            for (i in 0 until minOf(arr.length(), 10)) {
                                val o = arr.optJSONObject(i) ?: continue
                                val rowTitle = o.optString("trackName")
                                val rowArtist = o.optString("artistName")
                                val candDur = o.optDouble("duration", -1.0)
                                if (!isAcceptableLyricsCandidate(
                                        trackTitle = track.title,
                                        trackArtist = track.artist,
                                        cleanedTitle = candT,
                                        candTitle = rowTitle,
                                        candArtist = rowArtist,
                                        candDurSec = candDur,
                                        trackDurSec = durSec.toDouble(),
                                        tempoProfile = tempoProfile
                                    )
                                ) {
                                    continue
                                }
                                val expectedDiff = if (expectedOrigDur > 15.0 && candDur > 15.0) abs(candDur - expectedOrigDur) else 0.0
                                var score = 100.0 - minOf(expectedDiff, 60.0)
                                if (isLyricsArtistMatch(track.artist, track.title, rowArtist)) {
                                    score += 50.0
                                }
                                val rowProfile = detectLyricsTempoProfile(rowTitle)
                                if (rowProfile.kind == LyricsTempoKind.NORMAL && tempoProfile.kind != LyricsTempoKind.NORMAL) {
                                    score += 12.0
                                }
                                val sy = o.optString("syncedLyrics")
                                if (sy.length > 12 && !sy.equals("null", true)) {
                                    if (score > bestScore) {
                                        bestScore = score
                                        bestSynced = sy
                                        bestCandDur = candDur
                                    }
                                }
                                if (bestPlain.isBlank()) {
                                    val pl = o.optString("plainLyrics")
                                    if (pl.length > 12 && !pl.equals("null", true)) bestPlain = pl
                                }
                            }
                            if (bestSynced.isNotBlank()) {
                                val safeRatio = computeSafeLrcSpeedRatio(tempoProfile, bestCandDur, durSec.toDouble())
                                val scaled = rescaleLrcTimestamps(bestSynced, safeRatio, durSec.toDouble())
                                val tagged = if (abs(safeRatio - 1.0) >= 0.025) "[re:zmusic-rescaled]\n$scaled" else scaled
                                return@async tagged to ""
                            }
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }
                "" to bestPlain
            }

            val netEaseJob = async(Dispatchers.IO) {
                for ((candA, candT) in candidatePairs.take(3)) {
                    val neLrc = fetchNetEaseSyncedLyrics(
                        artist = candA,
                        title = candT,
                        durSec = durSec,
                        tempoProfile = tempoProfile,
                        rawTrackTitle = track.title,
                        rawTrackArtist = track.artist
                    )
                    if (!neLrc.isNullOrBlank()) return@async neLrc
                }
                ""
            }

            val ovhJob = async(Dispatchers.IO) {
                val (candA, candT) = candidatePairs.firstOrNull { it.first.isNotBlank() } ?: return@async ""
                try {
                    val ovhUrl = "https://api.lyrics.ovh/v1/${URLEncoder.encode(candA, "UTF-8")}/${URLEncoder.encode(candT, "UTF-8")}"
                    val (oCode, oBody) = httpRequest(ovhUrl, timeoutMs = 4200)
                    if (oCode == 200 && oBody.startsWith("{")) {
                        val lyr = JSONObject(oBody).optString("lyrics").trim()
                        if (lyr.length > 20) return@async lyr
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                ""
            }

            val (lrcSynced, lrcPlain) = lrclibJob.await()
            if (lrcSynced.isNotBlank()) {
                netEaseJob.cancel()
                ovhJob.cancel()
                return@coroutineScope lrcSynced
            }
            val neRes = netEaseJob.await()
            if (neRes.isNotBlank()) {
                ovhJob.cancel()
                return@coroutineScope neRes
            }
            val ovhRes = ovhJob.await()
            val plain = lrcPlain.ifBlank { ovhRes }
            if (plain.isNotBlank()) "[re:zmusic-plain-autosync]\n" + autoSyncPlainLyricsToLrc(plain, track.durationMs, track.title) else ""
        }

        if (parallelResult.isNotBlank()) {
            if (durSec > 15) writeCachedLyrics(track.id, parallelResult)
            else synchronized(lyricsMemCache) { lyricsMemCache.put(track.id, parallelResult) }
            return@withContext parallelResult
        }

        "Текст для этого трека пока недоступен."
    }

    // --- Универсальный парсер переноса музыки: SoundCloud, Spotify, YouTube, Яндекс, Apple Music, VK, CSV/M3U/Текст ---
    data class ExternalImportSourceResult(
        val sourceLabel: String,
        val playlistTitle: String,
        val directTracks: List<TrackItem> = emptyList(),
        val searchQueries: List<String> = emptyList()
    )

    private fun fetchWebHtmlFollowingRedirects(urlStr: String, timeoutMs: Int = 8500): Pair<String, String> {
        val client = timeoutClients.getOrPut(timeoutMs) {
            okHttpClient.newBuilder()
                .followRedirects(true)
                .followSslRedirects(true)
                .callTimeout(timeoutMs.toLong() + 1500L, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                .build()
        }
        val reqBuilder = Request.Builder()
            .url(urlStr)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
            )
            .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
        // Если ссылка ведёт на VK — подкладываем сохранённые куки VK из WebView для доступа к плейлистам
        if (urlStr.contains("vk.com", ignoreCase = true) || urlStr.contains("vk.ru", ignoreCase = true)) {
            try {
                val cm = android.webkit.CookieManager.getInstance()
                val vkCookie = listOf(cm.getCookie("https://vk.com"), cm.getCookie("https://vk.ru"))
                    .filterNotNull()
                    .filter { it.isNotBlank() }
                    .joinToString("; ")
                if (vkCookie.isNotBlank()) reqBuilder.header("Cookie", vkCookie)
            } catch (_: Exception) {}
        }
        val req = reqBuilder.get().build()
        client.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val body = resp.body?.string().orEmpty()
            return finalUrl to body
        }
    }

    private fun cleanImportedTrackQuery(raw: String): String {
        return raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace(
                Regex(
                    """\s*[\(\[]\s*(official\s*(music\s*)?video|official\s*audio|lyric\s*video|lyrics|visualizer|hd|hq|4k|prod\.?[^\)\]]*|free\s*dl|out\s*now)\s*[\)\]]""",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun extractHtmlMeta(html: String, prop: String): String {
        val m1 = Regex(
            """<meta[^>]+(?:property|name)\s*=\s*["']$prop["'][^>]+content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)
        if (m1 != null) return cleanImportedTrackQuery(m1.groupValues[1])
        val m2 = Regex(
            """<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+(?:property|name)\s*=\s*["']$prop["']""",
            RegexOption.IGNORE_CASE
        ).find(html)
        return if (m2 != null) cleanImportedTrackQuery(m2.groupValues[1]) else ""
    }

    suspend fun parseExternalMusicSource(
        rawInput: String,
        token: String,
        likedIds: Set<String>
    ): ExternalImportSourceResult = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return@withContext ExternalImportSourceResult("Текст", "Импортированный плейлист")
        }

        val firstUrlMatch = Regex("""https?://[^\s<>"]+""").find(trimmed)
        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotBlank() }

        // Если вставлена одиночная ссылка на внешний музыкальный сервис
        if (firstUrlMatch != null && lines.size == 1) {
            val rawUrl = firstUrlMatch.value
            val lowerUrl = rawUrl.lowercase()

            // 1. Ссылка Яндекс Музыки (прямой перенос 1-в-1 без потерь!)
            if (lowerUrl.contains("music.yandex.")) {
                try {
                    val plMatch = Regex("""users/([^/?#]+)/playlists/(\d+)""", RegexOption.IGNORE_CASE).find(rawUrl)
                    if (plMatch != null && token.isNotBlank()) {
                        val owner = plMatch.groupValues[1]
                        val kind = plMatch.groupValues[2]
                        var title = "Плейлист Яндекс ($owner)"
                        try {
                            val (c, b) = httpRequest("$BASE_URL/users/$owner/playlists/$kind", token = token, timeoutMs = 6000)
                            if (c == 200) {
                                val t = JSONObject(b).optJSONObject("result")?.optString("title").orEmpty()
                                if (t.isNotBlank()) title = t
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                        val tracks = fetchPlaylistTracks(token, owner, kind, likedIds)
                        return@withContext ExternalImportSourceResult("Яндекс Музыка", title, directTracks = tracks)
                    }
                    val trMatch = Regex("""album/(\d+)/track/(\d+)""", RegexOption.IGNORE_CASE).find(rawUrl)
                        ?: Regex("""track/(\d+)""", RegexOption.IGNORE_CASE).find(rawUrl)
                    if (trMatch != null && token.isNotBlank()) {
                        val idSpec = if (trMatch.groupValues.size >= 3 && trMatch.groupValues[2].isNotBlank()) {
                            "${trMatch.groupValues[2]}:${trMatch.groupValues[1]}"
                        } else trMatch.groupValues[1]
                        val tracks = fetchTracksBatchSync(token, listOf(idSpec), likedIds)
                        val title = tracks.firstOrNull()?.title?.let { "Импорт: $it" } ?: "Импорт из Яндекс Музыки"
                        return@withContext ExternalImportSourceResult("Яндекс Музыка", title, directTracks = tracks)
                    }
                    val albMatch = Regex("""album/(\d+)""", RegexOption.IGNORE_CASE).find(rawUrl)
                    if (albMatch != null && token.isNotBlank()) {
                        val tracks = fetchAlbumTracks(token, albMatch.groupValues[1], likedIds)
                        val title = tracks.firstOrNull()?.albumTitle?.ifBlank { null } ?: "Альбом из Яндекс Музыки"
                        return@withContext ExternalImportSourceResult("Яндекс Музыка", title, directTracks = tracks)
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }

            // 2. Ссылка SoundCloud (soundcloud.com / on.soundcloud.com — треки и сеты/плейлисты!)
            if (lowerUrl.contains("soundcloud.com")) {
                val queries = ArrayList<String>()
                var plTitle = "SoundCloud Импорт"
                var resolvedUrl = rawUrl
                try {
                    val (finalUrl, html) = fetchWebHtmlFollowingRedirects(rawUrl)
                    resolvedUrl = finalUrl
                    val ogTitle = extractHtmlMeta(html, "og:title")
                    if (ogTitle.isNotBlank()) plTitle = ogTitle

                    // Парсим window.__sc_hydration = [...];
                    val hydIdx = html.indexOf("__sc_hydration")
                    if (hydIdx >= 0) {
                        val arrStart = html.indexOf('[', hydIdx)
                        val scriptEnd = html.indexOf(";</script>", arrStart.coerceAtLeast(0))
                        if (arrStart >= 0 && scriptEnd > arrStart) {
                            val jsonStr = html.substring(arrStart, scriptEnd).trim()
                            val hydArr = JSONArray(jsonStr)
                            for (i in 0 until hydArr.length()) {
                                val item = hydArr.optJSONObject(i) ?: continue
                                val kind = item.optString("hydratable")
                                val data = item.optJSONObject("data") ?: continue
                                if (kind == "playlist") {
                                    val t = data.optString("title").trim()
                                    if (t.isNotBlank()) plTitle = "SC • $t"
                                    val trArr = data.optJSONArray("tracks")
                                    if (trArr != null) {
                                        for (j in 0 until trArr.length()) {
                                            val tr = trArr.optJSONObject(j) ?: continue
                                            val trTitle = tr.optString("title").trim()
                                            val user = tr.optJSONObject("user")?.optString("username").orEmpty().trim()
                                            if (trTitle.isNotBlank()) {
                                                val q = if (user.isNotBlank() && !trTitle.contains(" - ") && !trTitle.contains(" — ")) {
                                                    "$user — $trTitle"
                                                } else trTitle
                                                queries.add(cleanImportedTrackQuery(q))
                                            }
                                        }
                                    }
                                } else if (kind == "sound" && queries.isEmpty()) {
                                    val trTitle = data.optString("title").trim()
                                    val user = data.optJSONObject("user")?.optString("username").orEmpty().trim()
                                    if (trTitle.isNotBlank()) {
                                        val q = if (user.isNotBlank() && !trTitle.contains(" - ") && !trTitle.contains(" — ")) {
                                            "$user — $trTitle"
                                        } else trTitle
                                        queries.add(cleanImportedTrackQuery(q))
                                    }
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}

                // Фолбэк через официальный публичный SoundCloud oEmbed
                if (queries.isEmpty()) {
                    try {
                        val enc = URLEncoder.encode(resolvedUrl.substringBefore("?"), "UTF-8")
                        val (_, body) = fetchWebHtmlFollowingRedirects("https://soundcloud.com/oembed?format=json&url=$enc", 6000)
                        if (body.trimStart().startsWith("{")) {
                            val o = JSONObject(body)
                            val t = o.optString("title").trim()
                            val a = o.optString("author_name").trim()
                            if (t.isNotBlank()) {
                                plTitle = "SC • $t"
                                val q = if (a.isNotBlank() && !t.lowercase().contains(a.lowercase())) "$a — $t" else t
                                queries.add(cleanImportedTrackQuery(q))
                            }
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                }

                // Фолбэк по URL-слагу (soundcloud.com/artist/track-name)
                if (queries.isEmpty()) {
                    val slugMatch = Regex("""soundcloud\.com/([^/?#]+)/([^/?#]+)""", RegexOption.IGNORE_CASE).find(resolvedUrl)
                    if (slugMatch != null) {
                        val u = slugMatch.groupValues[1].replace('-', ' ')
                        val t = slugMatch.groupValues[2].replace('-', ' ')
                        if (!u.equals("sets", true)) {
                            queries.add(cleanImportedTrackQuery("$u — $t"))
                        }
                    }
                }
                return@withContext ExternalImportSourceResult("SoundCloud", plTitle, searchQueries = queries.distinct())
            }

            // 3. Ссылка Spotify (open.spotify.com / spotify.link — плейлисты до 100 треков, альбомы и треки!)
            if (lowerUrl.contains("spotify.com") || lowerUrl.contains("spotify.link")) {
                val queries = ArrayList<String>()
                var plTitle = "Spotify Импорт"
                try {
                    val resolved = if (lowerUrl.contains("spotify.link")) {
                        fetchWebHtmlFollowingRedirects(rawUrl, 6000).first
                    } else rawUrl
                    val spMatch = Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track)/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
                        .find(resolved)
                    if (spMatch != null) {
                        val entityType = spMatch.groupValues[1].lowercase()
                        val entityId = spMatch.groupValues[2]
                        val (_, embedHtml) = fetchWebHtmlFollowingRedirects("https://open.spotify.com/embed/$entityType/$entityId", 8500)
                        val nextMatch = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(embedHtml)
                        if (nextMatch != null) {
                            val root = JSONObject(nextMatch.groupValues[1])
                            val entity = root.optJSONObject("props")
                                ?.optJSONObject("pageProps")
                                ?.optJSONObject("state")
                                ?.optJSONObject("data")
                                ?.optJSONObject("entity")
                            if (entity != null) {
                                val name = entity.optString("name").ifBlank { entity.optString("title") }.trim()
                                if (name.isNotBlank()) plTitle = "Spotify • $name"
                                val trackList = entity.optJSONArray("trackList")
                                if (trackList != null && trackList.length() > 0) {
                                    for (i in 0 until trackList.length()) {
                                        val tr = trackList.optJSONObject(i) ?: continue
                                        val t = tr.optString("title").trim()
                                        val sub = tr.optString("subtitle").replace("\u00A0", " ").trim()
                                        if (t.isNotBlank()) {
                                            queries.add(cleanImportedTrackQuery(if (sub.isNotBlank()) "$sub — $t" else t))
                                        }
                                    }
                                } else if (entityType == "track") {
                                    val t = entity.optString("title").ifBlank { name }
                                    val artistsArr = entity.optJSONArray("artists")
                                    val artist = artistsArr?.optJSONObject(0)?.optString("name").orEmpty()
                                        .ifBlank { entity.optString("subtitle") }
                                    if (t.isNotBlank()) {
                                        queries.add(cleanImportedTrackQuery(if (artist.isNotBlank()) "$artist — $t" else t))
                                    }
                                }
                            }
                        }
                    }
                    if (queries.isEmpty()) {
                        val enc = URLEncoder.encode(resolved.substringBefore("?"), "UTF-8")
                        val (_, oBody) = fetchWebHtmlFollowingRedirects("https://open.spotify.com/oembed?url=$enc", 6000)
                        if (oBody.trimStart().startsWith("{")) {
                            val t = JSONObject(oBody).optString("title").trim()
                            if (t.isNotBlank()) {
                                plTitle = "Spotify • $t"
                                queries.add(cleanImportedTrackQuery(t))
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                return@withContext ExternalImportSourceResult("Spotify", plTitle, searchQueries = queries.distinct())
            }

            // 4. Ссылка YouTube / YouTube Music (плейлисты и одиночные треки/клипы — прямой импорт videoId!)
            if (lowerUrl.contains("youtube.com") || lowerUrl.contains("youtu.be")) {
                val queries = ArrayList<String>()
                val ytDirect = ArrayList<TrackItem>()
                val seenVids = HashSet<String>()
                var plTitle = "YouTube Импорт"
                try {
                    val listMatch = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(rawUrl)
                    if (listMatch != null && (lowerUrl.contains("/playlist") || !lowerUrl.contains("watch"))) {
                        val listId = listMatch.groupValues[1]
                        val (_, html) = fetchWebHtmlFollowingRedirects("https://www.youtube.com/playlist?list=$listId", 10000)
                        val og = extractHtmlMeta(html, "og:title")
                        if (og.isNotBlank() && !og.equals("YouTube", true)) plTitle = "YT • $og"
                        Regex(""""playlistVideoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})","thumbnail":\{.*?\},"title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"\}""").findAll(html).forEach { m ->
                            val vid = m.groupValues[1]
                            val rawTitle = m.groupValues[2].replace("\\\"", "\"").replace("\\u0026", "&")
                            val cleaned = cleanImportedTrackQuery(rawTitle)
                            if (cleaned.length >= 2) {
                                queries.add(cleaned)
                                if (seenVids.add(vid)) {
                                    val parts = cleaned.split(Regex("""\s+[—–-]\s+"""), limit = 2)
                                    val artist = if (parts.size == 2) parts[0].trim() else "YouTube"
                                    val title = if (parts.size == 2) parts[1].trim() else cleaned
                                    val tid = "yt_$vid"
                                    ytDirect.add(
                                        TrackItem(
                                            id = tid,
                                            title = title,
                                            artist = artist,
                                            albumTitle = plTitle,
                                            durationMs = 0L,
                                            coverUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                            thumbUrl = "https://i.ytimg.com/vi/$vid/mqdefault.jpg",
                                            liked = likedIds.contains(tid),
                                            source = com.zmusic.mobile.model.MusicSource.YOUTUBE,
                                            sourceMeta = vid
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (queries.isEmpty()) {
                        val enc = URLEncoder.encode(rawUrl, "UTF-8")
                        val (_, oBody) = fetchWebHtmlFollowingRedirects("https://www.youtube.com/oembed?format=json&url=$enc", 6000)
                        if (oBody.trimStart().startsWith("{")) {
                            val o = JSONObject(oBody)
                            val t = cleanImportedTrackQuery(o.optString("title"))
                            val author = o.optString("author_name").removeSuffix(" - Topic").trim()
                            if (t.isNotBlank()) {
                                plTitle = "YT • $t"
                                val q = if (author.isNotBlank() && !t.contains("-") && !t.contains("—")) "$author — $t" else t
                                queries.add(cleanImportedTrackQuery(q))
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                return@withContext ExternalImportSourceResult("YouTube", plTitle, directTracks = ytDirect, searchQueries = queries.distinct())
            }

            // 5. Apple Music / VK Музыка / прочие музыкальные веб-страницы
            try {
                val (_, html) = fetchWebHtmlFollowingRedirects(rawUrl, 8000)
                val queries = ArrayList<String>()
                val ogTitle = extractHtmlMeta(html, "og:title").ifBlank { "Импорт по ссылке" }
                val srcLabel = when {
                    lowerUrl.contains("apple.com") -> "Apple Music"
                    lowerUrl.contains("vk.com") || lowerUrl.contains("vk.ru") -> "VK Музыка"
                    else -> "Веб-ссылка"
                }
                // VK audio rows
                Regex("""audio_row__performers[^>]*>(.*?)</div>.*?audio_row__title_inner[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
                    .findAll(html).forEach { m ->
                        val perf = m.groupValues[1].replace(Regex("<[^>]+>"), "").trim()
                        val tit = m.groupValues[2].replace(Regex("<[^>]+>"), "").trim()
                        if (perf.isNotBlank() && tit.isNotBlank()) {
                            queries.add(cleanImportedTrackQuery("$perf — $tit"))
                        }
                    }
                // Apple Music / Schema.org MusicRecording
                if (queries.isEmpty()) {
                    Regex(""""@type"\s*:\s*"MusicRecording"\s*,\s*"name"\s*:\s*"([^"]+)"""").findAll(html).forEach { m ->
                        val name = cleanImportedTrackQuery(m.groupValues[1])
                        if (name.length >= 2) queries.add(name)
                    }
                }
                if (queries.isEmpty() && ogTitle.isNotBlank() && ogTitle != "Импорт по ссылке") {
                    queries.add(cleanImportedTrackQuery(ogTitle.substringBefore(" | ").substringBefore(" — Apple Music")))
                }
                return@withContext ExternalImportSourceResult(srcLabel, ogTitle, searchQueries = queries.distinct())
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                return@withContext ExternalImportSourceResult("Ссылка", "Импорт по ссылке")
            }
        }

        // 6. Текстовый список, M3U, пачка ссылок или CSV (Exportify / TuneMyMusic / Soundiiz)
        var plName = "Перенесённая музыка"
        val queries = ArrayList<String>()
        val firstHeaderLower = lines.firstOrNull().orEmpty().lowercase()

        // Поддержка CSV из Exportify / TuneMyMusic («Track Name», «Artist Name(s)»)
        if (lines.size >= 2 && firstHeaderLower.contains(",") &&
            (firstHeaderLower.contains("track name") || firstHeaderLower.contains("title")) &&
            firstHeaderLower.contains("artist")
        ) {
            fun splitCsvRow(row: String): List<String> {
                val out = ArrayList<String>()
                val sb = StringBuilder()
                var inQuotes = false
                for (ch in row) {
                    if (ch == '"') inQuotes = !inQuotes
                    else if (ch == ',' && !inQuotes) {
                        out.add(sb.toString().trim())
                        sb.setLength(0)
                    } else sb.append(ch)
                }
                out.add(sb.toString().trim())
                return out
            }
            val headerLine = lines.firstOrNull() ?: return@withContext ExternalImportSourceResult("CSV Импорт", "Spotify / CSV Импорт")
            val cols = splitCsvRow(headerLine).map { it.lowercase() }
            val trackIdx = cols.indexOfFirst { it.contains("track name") || it == "title" || it == "track" }
            val artistIdx = cols.indexOfFirst { it.contains("artist") }
            if (trackIdx >= 0) {
                for (i in 1 until lines.size) {
                    val vals = splitCsvRow(lines[i])
                    val tr = vals.getOrNull(trackIdx).orEmpty().trim('"')
                    val ar = if (artistIdx >= 0) vals.getOrNull(artistIdx).orEmpty().trim('"').replace(';', ',') else ""
                    if (tr.isNotBlank()) {
                        queries.add(cleanImportedTrackQuery(if (ar.isNotBlank()) "$ar — $tr" else tr))
                    }
                }
                return@withContext ExternalImportSourceResult("CSV Импорт", "Spotify / CSV Импорт", searchQueries = queries.distinct())
            }
        }

        for (ln in lines) {
            when {
                ln.equals("#EXTM3U", ignoreCase = true) -> Unit
                ln.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val info = ln.substringAfter(",", "").trim()
                    if (info.length >= 3) queries.add(cleanImportedTrackQuery(info))
                }
                ln.startsWith("#") -> {
                    plName = ln.removePrefix("#").replace(Regex("""\(\d+.*\)$"""), "").trim().ifBlank { plName }
                }
                ln.startsWith("http://") || ln.startsWith("https://") -> {
                    // Если вставили список из нескольких ссылок SoundCloud / Spotify / YouTube
                    val sub = parseExternalMusicSource(ln, token, likedIds)
                    queries.addAll(sub.searchQueries)
                }
                else -> {
                    val cleaned = cleanImportedTrackQuery(ln.replace(Regex("""^\d+[\.\)]\s*"""), ""))
                    if (cleaned.length >= 3) queries.add(cleaned)
                }
            }
        }
        ExternalImportSourceResult("Список треков", plName, searchQueries = queries.distinct())
    }

    private fun md5Hex(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun hmacSha256Base64(data: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return Base64.encodeToString(mac.doFinal(data.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
}
