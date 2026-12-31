package com.zmusic.mobile.network

import android.content.Context
import android.content.SharedPreferences
import com.zmusic.mobile.model.AllSearchResult
import com.zmusic.mobile.model.ArtistBriefData
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.SearchArtistItem
import com.zmusic.mobile.model.StreamQuality
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.WaveCharacter
import com.zmusic.mobile.model.WaveFetchResult
import com.zmusic.mobile.model.WaveLanguage
import com.zmusic.mobile.model.WaveMood
import com.zmusic.mobile.model.WaveTuningConfig
import com.zmusic.mobile.model.splitTrackArtists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Единый мульти-источниковый слой (как в Spide):
 * - SoundCloud (прямой поиск, чарты, похожие треки и HLS/progressive потоки без аккаунта)
 * - YouTube Music (InnerTube поиск, тренды, радио RDAMVM и прямые m4a/opus потоки без аккаунта)
 * - Audius (100% открытый официальный REST API без ключей и блокировок, прямой MP3 320)
 * - Яндекс Музыка (родной клиентский API)
 * - Умный Fallback при воспроизведении, если трек недоступен в исходном сервисе.
 */
object MusicSourceRouter {

    private const val STREAM_URL_TTL_MS = 6 * 60 * 1000L
    private const val SC_CLIENT_ID_TTL_MS = 7L * 24 * 60 * 60 * 1000L
    const val YANDEX_UA = "Yandex-Music-API"
    const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    const val MOBILE_WEB_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"
    const val YOUTUBE_VR_UA =
        "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    const val YOUTUBE_IOS_UA =
        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    const val YOUTUBE_ANDROID_UA =
        "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip"
    const val YOUTUBE_MUSIC_UA =
        "com.google.android.apps.youtube.music/8.05.51 (Linux; U; Android 14) gzip"

    private val JSON_MT = "application/json; charset=utf-8".toMediaType()

    private val openUrlCache = HashMap<String, Pair<String, Long>>()
    private val streamUserAgentMap = ConcurrentHashMap<String, String>()
    private val forceVerifyYtIds = ConcurrentHashMap.newKeySet<String>()
    private val scClientIdMutex = Mutex()
    private val spTokenMutex = Mutex()

    @Volatile
    private var routerPrefs: SharedPreferences? = null

    @Volatile
    private var cachedSoundCloudClientId: String = ""
    @Volatile
    private var cachedSoundCloudClientIdTs: Long = 0L

    @Volatile
    private var cachedSpotifyToken: String = ""
    @Volatile
    private var cachedSpotifyTokenTs: Long = 0L
    @Volatile
    private var cachedSpotifySearchHash: String = "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751"
    @Volatile
    private var cachedSpotifyChartTracks: List<TrackItem> = emptyList()
    @Volatile
    private var cachedSpotifyChartTs: Long = 0L
    @Volatile
    private var userSpotifyBearerToken: String = ""

    // Кольцевая анти-повторная память «Моей волны» (до 240 последних выданных треков, сохраняется между запусками!)
    private const val MAX_WAVE_RECENT_RING = 240
    private val waveRecentRing = LinkedHashSet<String>()
    private val waveSeedRotationCursor = AtomicInteger(0)

    fun init(context: Context) {
        DpiBypass.init(context)
        if (routerPrefs != null) return
        val sp = context.applicationContext.getSharedPreferences("zmusic_sources_cache", Context.MODE_PRIVATE)
        routerPrefs = sp
        val savedCid = sp.getString("sc_client_id", "").orEmpty().trim()
        val savedTs = sp.getLong("sc_client_id_ts", 0L)
        if (savedCid.length in 20..44 && System.currentTimeMillis() - savedTs < SC_CLIENT_ID_TTL_MS) {
            cachedSoundCloudClientId = savedCid
            cachedSoundCloudClientIdTs = savedTs
        }
        val savedSpHash = sp.getString("sp_search_hash", "").orEmpty().trim()
        if (savedSpHash.length == 64 && savedSpHash.all { it in '0'..'9' || it in 'a'..'f' }) {
            cachedSpotifySearchHash = savedSpHash
        }
        userSpotifyBearerToken = sp.getString("sp_user_bearer", "").orEmpty().trim()
        val savedWaveRing = sp.getString("wave_recent_ring_v1", "").orEmpty()
        if (savedWaveRing.isNotBlank()) {
            synchronized(waveRecentRing) {
                savedWaveRing.split('\n')
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .takeLast(MAX_WAVE_RECENT_RING)
                    .forEach { waveRecentRing.add(it) }
            }
        }
        // Тихий фоновый прогрев SoundCloud client_id при старте, чтобы самый первый поиск в SC никогда не возвращал 0!
        if (cachedSoundCloudClientId.length < 20) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO).launch {
                try {
                    kotlinx.coroutines.delay(900L)
                    ensureSoundCloudClientId()
                } catch (_: Throwable) {}
            }
        }
    }

    fun updateUserSpotifyBearer(token: String) {
        val clean = token.trim().removePrefix("Bearer ").trim()
        if (clean.length < 20) return
        userSpotifyBearerToken = clean
        try {
            routerPrefs?.edit()?.putString("sp_user_bearer", clean)?.apply()
        } catch (_: Exception) {}
    }

    private fun getVkCookies(): String {
        return try {
            val cm = android.webkit.CookieManager.getInstance()
            val merged = LinkedHashMap<String, String>()
            for (domain in listOf("https://vk.com", "https://m.vk.com", "https://vk.ru", "https://m.vk.ru")) {
                val raw = cm.getCookie(domain).orEmpty()
                if (raw.isBlank()) continue
                for (pair in raw.split(";")) {
                    val trimmed = pair.trim()
                    val eq = trimmed.indexOf('=')
                    if (eq > 0) {
                        merged[trimmed.substring(0, eq).trim()] = trimmed
                    }
                }
            }
            merged.values.joinToString("; ")
        } catch (_: Exception) {
            ""
        }
    }

    fun hasVkSession(): Boolean {
        return getVkCookies().contains("remixsid=")
    }

    fun updateSoundCloudClientId(cid: String) {
        val clean = cid.trim()
        if (clean.length !in 20..44 || !clean.all { it.isLetterOrDigit() }) return
        val now = System.currentTimeMillis()
        cachedSoundCloudClientId = clean
        cachedSoundCloudClientIdTs = now
        try {
            routerPrefs?.edit()
                ?.putString("sc_client_id", clean)
                ?.putLong("sc_client_id_ts", now)
                ?.apply()
        } catch (_: Exception) {}
    }

    fun invalidateSoundCloudClientId() {
        cachedSoundCloudClientId = ""
        cachedSoundCloudClientIdTs = 0L
        try {
            routerPrefs?.edit()?.remove("sc_client_id")?.remove("sc_client_id_ts")?.apply()
        } catch (_: Exception) {}
    }

    /**
     * Подбирает точный User-Agent для ExoPlayer (OkHttpDataSource) в зависимости от хоста потока.
     * Критично для YouTube (googlevideo.com отклоняет 403 при несоответствии UA клиенту InnerTube!)
     * и SoundCloud/Audius (которым нужен стандартный браузерный UA, а не Yandex-Music-API).
     */
    fun resolveUserAgentForStreamUrl(url: String): String {
        streamUserAgentMap[url]?.let { return it }
        val lower = url.lowercase()
        return when {
            lower.contains("googlevideo.com") || lower.contains("youtube.com") || lower.contains("youtu.be") -> {
                // По параметру c= в URL googlevideo определяем точный клиент, даже если запись вытеснилась
                when {
                    lower.contains("c=ios") -> YOUTUBE_IOS_UA
                    lower.contains("c=android_music") -> YOUTUBE_MUSIC_UA
                    lower.contains("c=android_vr") -> YOUTUBE_VR_UA
                    lower.contains("c=android") -> YOUTUBE_ANDROID_UA
                    else -> YOUTUBE_VR_UA
                }
            }
            lower.contains("yandex.") -> YANDEX_UA
            else -> WEB_UA
        }
    }

    private fun rememberStreamUserAgent(url: String, ua: String) {
        if (streamUserAgentMap.size > 256) {
            streamUserAgentMap.clear()
        }
        streamUserAgentMap[url] = ua
    }

    private const val SOURCE_COOLDOWN_MS = 45_000L
    private data class SourceHealth(val consecutiveFails: Int = 0, val cooldownUntilMs: Long = 0L)
    private val sourceHealthMap = ConcurrentHashMap<MusicSource, SourceHealth>()

    internal fun isSourceInCooldown(source: MusicSource, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (source == MusicSource.YANDEX || source == MusicSource.LOCAL) return false
        val stat = sourceHealthMap[source] ?: return false
        return stat.cooldownUntilMs > nowMs
    }

    fun recordSourceOutcome(source: MusicSource, success: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (source == MusicSource.YANDEX || source == MusicSource.LOCAL) return
        if (success) {
            sourceHealthMap.remove(source)
            return
        }
        val prev = sourceHealthMap[source] ?: SourceHealth()
        val fails = (prev.consecutiveFails + 1).coerceAtMost(10)
        val cooldownUntil = if (fails >= 2) nowMs + SOURCE_COOLDOWN_MS else prev.cooldownUntilMs
        sourceHealthMap[source] = SourceHealth(consecutiveFails = fails, cooldownUntilMs = cooldownUntil)
    }

    fun resetSourceHealth() {
        sourceHealthMap.clear()
    }

    private val openHttpClient by lazy {
        val disp = okhttp3.Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 12
        }
        YandexMusicApi.okHttpClient.newBuilder()
            .dispatcher(disp)
            // HTTP/1.1 исключает каскадный StreamResetException: CANCEL на AWS CloudFront и ТСПУ
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val probeHttpClient by lazy {
        YandexMusicApi.okHttpClient.newBuilder()
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Быстрая проверка доступности аудиопотока (Range 0-12287 с Connection: close) до передачи в ExoPlayer:
     * мгновенно отсекает YouTube HTTP 403 (PO-token gate) и битые ссылки без попадания под 16 КБ ТСПУ!
     */
    private fun probeAudioStreamOk(url: String, userAgent: String): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-8191")
                .header("Connection", "close")
                .get()
                .build()
            probeHttpClient.newCall(req).execute().use { resp ->
                resp.code == 200 || resp.code == 206
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        var lastErr: Exception? = null
        val t0 = System.currentTimeMillis()
        repeat(2) { attempt ->
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", WEB_UA)
                    .header("Accept", "application/json, text/html;q=0.9, */*;q=0.8")
                    .apply {
                        if (attempt > 0) header("Connection", "close")
                        headers.forEach { (k, v) -> header(k, v) }
                    }
                    .get()
                    .build()
                openHttpClient.newCall(req).execute().use { resp ->
                    return resp.code to resp.body?.string().orEmpty()
                }
            } catch (e: Exception) {
                lastErr = e
                val elapsed = System.currentTimeMillis() - t0
                if (attempt == 0 && elapsed < 3_000L && !Thread.currentThread().isInterrupted) {
                    try { Thread.sleep(80L) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw e
                    }
                } else {
                    throw lastErr ?: e
                }
            }
        }
        throw lastErr ?: java.io.IOException("HTTP GET failed for $url")
    }

    private fun httpPostJson(url: String, json: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        var lastErr: Exception? = null
        val t0 = System.currentTimeMillis()
        repeat(2) { attempt ->
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", WEB_UA)
                    .header("Accept", "application/json")
                    .apply {
                        if (attempt > 0) header("Connection", "close")
                        headers.forEach { (k, v) -> header(k, v) }
                    }
                    .post(json.toRequestBody(JSON_MT))
                    .build()
                openHttpClient.newCall(req).execute().use { resp ->
                    return resp.code to resp.body?.string().orEmpty()
                }
            } catch (e: Exception) {
                lastErr = e
                val elapsed = System.currentTimeMillis() - t0
                if (attempt == 0 && elapsed < 3_000L && !Thread.currentThread().isInterrupted) {
                    try { Thread.sleep(80L) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw e
                    }
                } else {
                    throw lastErr ?: e
                }
            }
        }
        throw lastErr ?: java.io.IOException("HTTP POST failed for $url")
    }

    fun peekCachedStreamUrl(track: TrackItem, quality: StreamQuality): String? {
        if (track.source == MusicSource.YANDEX) {
            return YandexMusicApi.peekCachedStreamUrl(track.id, quality)
        }
        val key = "${track.id}_q${quality.id}"
        val now = System.currentTimeMillis()
        synchronized(openUrlCache) {
            openUrlCache[key]?.let { (url, ts) ->
                if (now - ts < STREAM_URL_TTL_MS) return url
            }
        }
        return null
    }

    fun invalidateCachedStreamUrl(trackId: String) {
        YandexMusicApi.invalidateCachedStreamUrl(trackId)
        if (trackId.startsWith("yt_")) {
            if (forceVerifyYtIds.size > 128) forceVerifyYtIds.clear()
            forceVerifyYtIds.add(trackId.removePrefix("yt_"))
        }
        synchronized(openUrlCache) {
            StreamQuality.entries.forEach { q ->
                openUrlCache.remove("${trackId}_q${q.id}")
            }
        }
    }

    fun clearStreamUrlsOnNetworkSwitch() {
        resetSourceHealth()
        synchronized(openUrlCache) {
            openUrlCache.clear()
        }
    }

    private fun putCachedStreamUrl(trackId: String, quality: StreamQuality, url: String) {
        synchronized(openUrlCache) {
            if (openUrlCache.size > 384) {
                val cutoff = System.currentTimeMillis() - STREAM_URL_TTL_MS
                val expired = openUrlCache.entries.filter { it.value.second < cutoff }.map { it.key }
                expired.forEach { openUrlCache.remove(it) }
            }
            openUrlCache["${trackId}_q${quality.id}"] = url to System.currentTimeMillis()
        }
    }

    // ============================================================================================
    // 1. SOUNDCLOUD (Web v2 API + автоизвлечение client_id + HLS/progressive потоки)
    // ============================================================================================

    private val SC_CLIENT_ID_REGEX = Regex("""client_id\s*[:=]\s*["']([a-zA-Z0-9]{20,44})["']""")
    private val SC_SCRIPT_URL_REGEX = Regex("""https://[a-zA-Z0-9.-]*sndcdn\.com/assets/[0-9a-zA-Z_.-]+\.js""")

    private suspend fun ensureSoundCloudClientId(forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedSoundCloudClientId.length >= 20 && now - cachedSoundCloudClientIdTs < SC_CLIENT_ID_TTL_MS) {
            return cachedSoundCloudClientId
        }
        return scClientIdMutex.withLock {
            val nowLocked = System.currentTimeMillis()
            if (!forceRefresh && cachedSoundCloudClientId.length >= 20 && nowLocked - cachedSoundCloudClientIdTs < SC_CLIENT_ID_TTL_MS) {
                return@withLock cachedSoundCloudClientId
            }
            try {
                // Параллельно запрашиваем лёгкую мобильную и десктопную версии SoundCloud (с фоллбэком против 16 КБ троттлинга HTML)
                val pages = coroutineScope {
                    val mobJob = async(Dispatchers.IO) {
                        try {
                            val (c, body) = httpGet("https://m.soundcloud.com", mapOf("User-Agent" to MOBILE_WEB_UA))
                            if (c == 200 && body.length > 4000) c to body
                            else {
                                val raw = com.zmusic.mobile.player.BypassChunkedDataSource
                                    .downloadBytesViaBypass("https://m.soundcloud.com")
                                    ?.toString(Charsets.UTF_8).orEmpty()
                                if (raw.isNotBlank()) 200 to raw else c to body
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) {
                            0 to ""
                        }
                    }
                    val webJob = async(Dispatchers.IO) {
                        try {
                            val (c, body) = httpGet("https://soundcloud.com")
                            if (c == 200 && body.length > 4000) c to body
                            else {
                                val raw = com.zmusic.mobile.player.BypassChunkedDataSource
                                    .downloadBytesViaBypass("https://soundcloud.com")
                                    ?.toString(Charsets.UTF_8).orEmpty()
                                if (raw.isNotBlank()) 200 to raw else c to body
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) {
                            0 to ""
                        }
                    }
                    listOf(mobJob.await(), webJob.await())
                }

                // 1. Иногда client_id прямо в inline-скрипте HTML
                for ((code, html) in pages) {
                    if (code == 200 && html.isNotBlank()) {
                        val direct = SC_CLIENT_ID_REGEX.find(html)?.groupValues?.getOrNull(1)
                        if (!direct.isNullOrBlank()) {
                            updateSoundCloudClientId(direct)
                            return@withLock direct
                        }
                    }
                }

                // 2. Собираем JS-бандлы и проверяем их параллельно батчами по 4 (экономим время и не упираемся в таймаут)
                val scriptUrls = LinkedHashSet<String>()
                for ((code, html) in pages) {
                    if (code != 200 || html.isBlank()) continue
                    SC_SCRIPT_URL_REGEX.findAll(html)
                        .map { it.value }
                        .toList()
                        .asReversed()
                        .take(10)
                        .forEach { scriptUrls.add(it) }
                }

                for (batch in scriptUrls.toList().chunked(4)) {
                    val foundCid = coroutineScope {
                        batch.map { jsUrl ->
                            async(Dispatchers.IO) {
                                try {
                                    if (DpiBypass.isEnabled()) {
                                        // Сначала читаем только начало и конец крупного JS-бандла (экономит 3–5× TCP-соединений через ByeDPI)
                                        val partial = com.zmusic.mobile.player.BypassChunkedDataSource
                                            .downloadHeadAndTailTextViaBypass(jsUrl)
                                            .orEmpty()
                                        val quickHit = if (partial.isNotBlank()) {
                                            SC_CLIENT_ID_REGEX.find(partial)?.groupValues?.getOrNull(1)
                                        } else null
                                        if (!quickHit.isNullOrBlank()) {
                                            return@async quickHit
                                        }
                                        val fullBody = com.zmusic.mobile.player.BypassChunkedDataSource
                                            .downloadBytesViaBypass(jsUrl)
                                            ?.toString(Charsets.UTF_8)
                                            .orEmpty()
                                            .ifBlank {
                                                val (jc, js) = httpGet(jsUrl)
                                                if (jc == 200) js else ""
                                            }
                                        if (fullBody.isNotBlank()) {
                                            SC_CLIENT_ID_REGEX.find(fullBody)?.groupValues?.getOrNull(1)
                                        } else null
                                    } else {
                                        val (jc, js) = httpGet(jsUrl)
                                        if (jc == 200 && js.isNotBlank()) {
                                            SC_CLIENT_ID_REGEX.find(js)?.groupValues?.getOrNull(1)
                                        } else null
                                    }
                                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                                    null
                                }
                            }
                        }.awaitAll().firstOrNull { !it.isNullOrBlank() }
                    }
                    if (!foundCid.isNullOrBlank()) {
                        updateSoundCloudClientId(foundCid)
                        return@withLock foundCid
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            cachedSoundCloudClientId
        }
    }

    fun parseSoundCloudTrackPublic(o: JSONObject, likedIds: Set<String>): TrackItem? =
        parseSoundCloudTrack(o, likedIds)

    /**
     * Разрешает любую публичную ссылку SoundCloud (трек или плейлист/сет) напрямую в нативные TrackItem
     * через api-v2.soundcloud.com/resolve — без потери треков и без повторного поиска в Яндексе!
     */
    suspend fun resolveSoundCloudPublicUrl(
        url: String,
        likedIds: Set<String>
    ): Pair<String, List<TrackItem>> = withContext(Dispatchers.IO) {
        val cid = ensureSoundCloudClientId()
        if (cid.isBlank() || url.isBlank()) return@withContext ("SoundCloud" to emptyList())
        try {
            val enc = URLEncoder.encode(url.substringBefore("?"), "UTF-8")
            var (code, body) = httpGet("https://api-v2.soundcloud.com/resolve?url=$enc&client_id=$cid")
            if (code == 401 || code == 403) {
                val freshCid = ensureSoundCloudClientId(forceRefresh = true)
                if (freshCid.isNotBlank()) {
                    val retry = httpGet("https://api-v2.soundcloud.com/resolve?url=$enc&client_id=$freshCid")
                    code = retry.first
                    body = retry.second
                }
            }
            if (code != 200 || !body.trimStart().startsWith("{")) return@withContext ("SoundCloud" to emptyList())
            val obj = JSONObject(body)
            val kind = obj.optString("kind")
            if (kind == "track") {
                val tr = parseSoundCloudTrack(obj, likedIds)
                if (tr != null) return@withContext ("SC • ${tr.title}" to listOf(tr))
            } else if (kind == "playlist") {
                val title = obj.optString("title").trim().ifBlank { "Плейлист SoundCloud" }
                val tracksArr = obj.optJSONArray("tracks") ?: return@withContext ("SC • $title" to emptyList())
                val resolved = ArrayList<TrackItem>()
                val stubIds = ArrayList<Long>()
                for (i in 0 until tracksArr.length()) {
                    val item = tracksArr.optJSONObject(i) ?: continue
                    val parsed = parseSoundCloudTrack(item, likedIds)
                    if (parsed != null) {
                        resolved.add(parsed)
                    } else {
                        val id = item.optLong("id", 0L)
                        if (id > 0L) stubIds.add(id)
                    }
                }
                // SoundCloud в плейлистах после 5-го трека отдаёт только ID — добираем их пачкой по 50!
                val activeCid = cachedSoundCloudClientId.ifBlank { cid }
                for (chunk in stubIds.take(100).chunked(50)) {
                    val idsStr = chunk.joinToString(",")
                    val (tc, tb) = httpGet("https://api-v2.soundcloud.com/tracks?ids=$idsStr&client_id=$activeCid")
                    if (tc == 200 && tb.trimStart().startsWith("[")) {
                        val arr = JSONArray(tb)
                        for (k in 0 until arr.length()) {
                            arr.optJSONObject(k)?.let { parseSoundCloudTrack(it, likedIds) }?.let { resolved.add(it) }
                        }
                    }
                }
                return@withContext ("SC • $title" to resolved.distinctBy { it.id })
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        "SoundCloud" to emptyList()
    }

    private fun parseSoundCloudTrack(o: JSONObject, likedIds: Set<String>): TrackItem? {
        val rawId = o.optLong("id", 0L)
        if (rawId <= 0L) return null
        val title = o.optString("title").trim()
        if (title.isBlank()) return null

        val userObj = o.optJSONObject("user")
        val artist = userObj?.optString("username").orEmpty().trim().ifBlank { "SoundCloud Artist" }
        val durMs = o.optLong("full_duration", o.optLong("duration", 0L))
        val artRaw = o.optString("artwork_url")
            .ifBlank { userObj?.optString("avatar_url").orEmpty() }
            .trim()
            .let { if (it.startsWith("http://", ignoreCase = true)) "https://" + it.removePrefix("http://") else it }
        val coverUrl = artRaw.replace("-large", "-t500x500")
        val thumbUrl = artRaw.replace("-large", "-t200x200")
        val trackAuth = o.optString("track_authorization").trim()

        // Выбираем лучший незашифрованный поток SoundCloud (в 2025/2026 почти весь каталог на HLS AAC 160k / MP3 HLS!):
        // Приоритет: progressive (!snipped) > hls audio/mp4 (!snipped) > hls (!snipped) > snipped (помечаем SNIP:: для авто-добора полной версии!)
        var bestUrl = ""
        var bestScore = -1
        var bestIsSnipped = false
        val policy = o.optString("policy").trim()
        val playableDurMs = o.optLong("duration", durMs)
        val policyForcedSnip = policy.equals("SNIP", ignoreCase = true) ||
            (durMs > 48_000L && playableDurMs in 1..33_000L)
        val transcodings = o.optJSONObject("media")?.optJSONArray("transcodings")
        if (transcodings != null) {
            for (i in 0 until transcodings.length()) {
                val tr = transcodings.optJSONObject(i) ?: continue
                val fmt = tr.optJSONObject("format")
                val proto = fmt?.optString("protocol").orEmpty()
                val mime = fmt?.optString("mime_type").orEmpty()
                val snipped = tr.optBoolean("snipped", false) || policyForcedSnip
                val u = tr.optString("url")
                if (u.isBlank()) continue
                // Пропускаем DRM-зашифрованные cbc/ctr-encrypted-hls и мёртвый audio/mpegurl (404)
                if (proto.contains("encrypted", ignoreCase = true)) continue
                if (mime.equals("audio/mpegurl", ignoreCase = true)) continue

                val score = when {
                    proto == "progressive" && !snipped -> 100
                    proto == "hls" && mime.contains("audio/mp4") && !snipped -> 92
                    proto == "hls" && !snipped -> 85
                    proto == "progressive" -> 40
                    proto == "hls" -> 30
                    else -> 0
                }
                if (score > bestScore) {
                    bestScore = score
                    bestUrl = u
                    bestIsSnipped = snipped
                }
            }
        }
        val rawPacked = if (bestUrl.isNotBlank()) {
            if (trackAuth.isNotBlank()) "$bestUrl|$trackAuth" else bestUrl
        } else ""
        val metaPacked = if (rawPacked.isNotBlank() && bestIsSnipped) "SNIP::$rawPacked" else rawPacked

        val trackId = "sc_$rawId"
        return TrackItem(
            id = trackId,
            title = title,
            artist = artist,
            albumTitle = "SoundCloud",
            durationMs = durMs,
            coverUrl = coverUrl,
            thumbUrl = thumbUrl,
            liked = likedIds.contains(trackId),
            source = MusicSource.SOUNDCLOUD,
            sourceMeta = metaPacked
        )
    }

    suspend fun searchSoundCloud(query: String, likedIds: Set<String>, limit: Int = 25): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            var cid = ensureSoundCloudClientId()
            if (cid.isBlank()) {
                // Холодный старт ByeDPI: даём 350 мс и пробуем добыть client_id повторно
                kotlinx.coroutines.delay(350L)
                cid = ensureSoundCloudClientId(forceRefresh = true)
            }
            if (cid.isBlank()) return@withContext emptyList()
            try {
                val enc = URLEncoder.encode(query, "UTF-8")
                var (code, body) = try {
                    httpGet("https://api-v2.soundcloud.com/search/tracks?q=$enc&client_id=$cid&limit=$limit")
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    0 to ""
                }
                if (code == 401 || code == 403 || code == 0) {
                    if (code == 401 || code == 403) {
                        cid = ensureSoundCloudClientId(forceRefresh = true)
                    }
                    if (cid.isNotBlank()) {
                        val retry = httpGet(
                            "https://api-v2.soundcloud.com/search/tracks?q=$enc&client_id=$cid&limit=$limit",
                            mapOf("Connection" to "close")
                        )
                        code = retry.first
                        body = retry.second
                    }
                }
                if (code != 200 || !body.trimStart().startsWith("{")) return@withContext emptyList()
                val arr = JSONObject(body).optJSONArray("collection") ?: return@withContext emptyList()
                val full = ArrayList<TrackItem>()
                val secondary = ArrayList<TrackItem>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val tr = parseSoundCloudTrack(obj, likedIds) ?: continue
                    if (tr.sourceMeta.isNotBlank() && !tr.sourceMeta.startsWith("SNIP::")) full.add(tr) else secondary.add(tr)
                }
                (full + secondary).take(limit)
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                emptyList()
            }
        }

    suspend fun fetchSoundCloudChart(likedIds: Set<String>, genreSlug: String = "all-music"): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val cid = ensureSoundCloudClientId()
            if (cid.isBlank()) return@withContext emptyList()
            try {
                val encGenre = URLEncoder.encode("soundcloud:genres:$genreSlug", "UTF-8")
                val url = "https://api-v2.soundcloud.com/charts?kind=top&genre=$encGenre&high_tier_only=false&limit=30&client_id=$cid"
                val (code, body) = httpGet(url)
                if (code == 200 && body.trimStart().startsWith("{")) {
                    val arr = JSONObject(body).optJSONArray("collection")
                    if (arr != null && arr.length() > 0) {
                        val playable = ArrayList<TrackItem>()
                        val secondary = ArrayList<TrackItem>()
                        for (i in 0 until arr.length()) {
                            val tObj = arr.optJSONObject(i)?.optJSONObject("track") ?: continue
                            val tr = parseSoundCloudTrack(tObj, likedIds) ?: continue
                            if (tr.sourceMeta.isNotBlank()) playable.add(tr) else secondary.add(tr)
                        }
                        val combined = playable + secondary
                        if (combined.isNotEmpty()) return@withContext combined
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            searchSoundCloud(if (genreSlug == "all-music") "phonk hip hop 2025" else genreSlug, likedIds, 25)
        }

    suspend fun fetchSoundCloudRelated(seedTrackId: String, likedIds: Set<String>): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val cid = ensureSoundCloudClientId()
            val numId = seedTrackId.removePrefix("sc_").takeWhile { it.isDigit() }
            if (cid.isBlank() || numId.isBlank()) return@withContext emptyList()
            try {
                val url = "https://api-v2.soundcloud.com/tracks/$numId/related?client_id=$cid&limit=20"
                val (code, body) = httpGet(url)
                if (code != 200 || !body.trimStart().startsWith("{")) return@withContext emptyList()
                val arr = JSONObject(body).optJSONArray("collection") ?: return@withContext emptyList()
                val playable = ArrayList<TrackItem>()
                val secondary = ArrayList<TrackItem>()
                for (i in 0 until arr.length()) {
                    val tr = arr.optJSONObject(i)?.let { parseSoundCloudTrack(it, likedIds) } ?: continue
                    if (tr.sourceMeta.isNotBlank()) playable.add(tr) else secondary.add(tr)
                }
                playable + secondary
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                emptyList()
            }
        }

    private suspend fun resolveSoundCloudStream(
        track: TrackItem,
        prewarm: Boolean = true,
        allowSnippedStub: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        var cid = ensureSoundCloudClientId()
        if (cid.isBlank()) return@withContext null
        var packed = track.sourceMeta
        if (packed.isBlank()) {
            val numId = track.id.removePrefix("sc_").takeWhile { it.isDigit() }
            if (numId.isNotBlank()) {
                try {
                    var (c, b) = httpGet("https://api-v2.soundcloud.com/tracks/$numId?client_id=$cid")
                    if (c == 401 || c == 403) {
                        cid = ensureSoundCloudClientId(forceRefresh = true)
                        if (cid.isNotBlank()) {
                            val retry = httpGet("https://api-v2.soundcloud.com/tracks/$numId?client_id=$cid")
                            c = retry.first
                            b = retry.second
                        }
                    }
                    if (c == 200 && b.trimStart().startsWith("{")) {
                        val parsed = parseSoundCloudTrack(JSONObject(b), emptySet())
                        if (parsed != null) packed = parsed.sourceMeta
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }
        }
        if (packed.isBlank()) return@withContext null
        if (packed.startsWith("SNIP::")) {
            // Если это 30-секундный Go+ превью-огрызок — сначала даём Fallback-движку найти 100% полную версию трека!
            if (!allowSnippedStub) return@withContext null
            packed = packed.removePrefix("SNIP::")
        }
        val transcodingUrl = packed.substringBefore("|")
        val trackAuth = packed.substringAfter("|", "")
        try {
            val sep = if (transcodingUrl.contains("?")) "&" else "?"
            val authPart = if (trackAuth.isNotBlank()) "&track_authorization=${URLEncoder.encode(trackAuth, "UTF-8")}" else ""
            var (code, body) = httpGet("${transcodingUrl}${sep}client_id=$cid$authPart")
            if (code == 401 || code == 403) {
                cid = ensureSoundCloudClientId(forceRefresh = true)
                if (cid.isNotBlank()) {
                    val retry = httpGet("${transcodingUrl}${sep}client_id=$cid$authPart")
                    code = retry.first
                    body = retry.second
                }
            }
            if (code == 200 && body.trimStart().startsWith("{")) {
                val streamUrl = JSONObject(body).optString("url")
                if (streamUrl.startsWith("http")) {
                    if (prewarm) {
                        com.zmusic.mobile.player.BypassChunkedDataSource.prewarmUrlAsync(streamUrl)
                    }
                    return@withContext streamUrl
                }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        null
    }

    /**
     * Прямой импорт библиотеки авторизованного аккаунта SoundCloud по oauth_token из CookieManager
     * (работает даже для HttpOnly кук, которые не видны из JS!). Возвращает настоящие TrackItem с HLS-потоками.
     */
    suspend fun fetchSoundCloudAccountLibrary(
        oauthToken: String,
        likedIds: Set<String>
    ): Pair<String, List<TrackItem>> = withContext(Dispatchers.IO) {
        val cleanTok = oauthToken.trim().removePrefix("OAuth ").trim()
        var cid = ensureSoundCloudClientId()
        if (cleanTok.isBlank() || cid.isBlank()) return@withContext ("SoundCloud" to emptyList())
        val authHeaders = mapOf("Authorization" to "OAuth $cleanTok")
        try {
            var (meCode, meBody) = httpGet("https://api-v2.soundcloud.com/me?client_id=$cid", authHeaders)
            if (meCode == 401 || meCode == 403) {
                val fresh = ensureSoundCloudClientId(forceRefresh = true)
                if (fresh.isNotBlank()) {
                    cid = fresh
                    val retry = httpGet("https://api-v2.soundcloud.com/me?client_id=$cid", authHeaders)
                    meCode = retry.first
                    meBody = retry.second
                }
            }
            if (meCode != 200 || !meBody.trimStart().startsWith("{")) {
                return@withContext ("SoundCloud" to emptyList())
            }
            val meObj = JSONObject(meBody)
            val uid = meObj.optLong("id", 0L)
            val uname = meObj.optString("username").trim().ifBlank { "SoundCloud" }
            if (uid <= 0L) return@withContext ("SoundCloud" to emptyList())

            val collected = ArrayList<TrackItem>()
            val seenIds = HashSet<String>()

            // 1. Все лайки пользователя (до 200 треков)
            var nextUrl: String? = "https://api-v2.soundcloud.com/users/$uid/track_likes?limit=100&client_id=$cid"
            var pages = 0
            while (!nextUrl.isNullOrBlank() && pages < 3 && collected.size < 200) {
                pages++
                val sep = if (nextUrl.contains("?")) "&" else "?"
                val reqUrl = if (nextUrl.contains("client_id=")) nextUrl else "${nextUrl}${sep}client_id=$cid"
                val (lc, lb) = httpGet(reqUrl, authHeaders)
                if (lc != 200 || !lb.trimStart().startsWith("{")) break
                val lObj = JSONObject(lb)
                val col = lObj.optJSONArray("collection")
                if (col != null) {
                    for (i in 0 until col.length()) {
                        val item = col.optJSONObject(i) ?: continue
                        val trObj = item.optJSONObject("track") ?: item
                        val parsed = parseSoundCloudTrack(trObj, likedIds) ?: continue
                        if (seenIds.add(parsed.id)) collected.add(parsed)
                    }
                }
                val nextHref = lObj.optString("next_href")
                nextUrl = if (nextHref.startsWith("http")) nextHref else null
            }

            // 2. Если лайков мало — добираем треки из плейлистов пользователя
            if (collected.size < 10) {
                val (pc, pb) = httpGet(
                    "https://api-v2.soundcloud.com/users/$uid/playlists_without_albums?limit=15&client_id=$cid",
                    authHeaders
                )
                if (pc == 200 && pb.trimStart().startsWith("{")) {
                    val pCol = JSONObject(pb).optJSONArray("collection")
                    if (pCol != null) {
                        for (i in 0 until pCol.length()) {
                            val tracksArr = pCol.optJSONObject(i)?.optJSONArray("tracks") ?: continue
                            for (j in 0 until tracksArr.length()) {
                                val trObj = tracksArr.optJSONObject(j) ?: continue
                                val parsed = parseSoundCloudTrack(trObj, likedIds) ?: continue
                                if (seenIds.add(parsed.id)) collected.add(parsed)
                            }
                        }
                    }
                }
            }

            return@withContext ("SoundCloud • $uname" to collected)
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            "SoundCloud" to emptyList()
        }
    }

    /**
     * Прямой импорт Любимых треков Spotify по перехваченному Bearer-токену из WebView-сессии.
     */
    suspend fun fetchSpotifyAccountLikes(bearerToken: String): Pair<String, List<String>> = withContext(Dispatchers.IO) {
        val cleanTok = bearerToken.trim().removePrefix("Bearer ").trim()
        if (cleanTok.length < 20) return@withContext ("Spotify" to emptyList())
        val headers = mapOf("Authorization" to "Bearer $cleanTok")
        val out = ArrayList<String>()
        try {
            var nextUrl: String? = "https://api.spotify.com/v1/me/tracks?limit=50"
            var pages = 0
            while (!nextUrl.isNullOrBlank() && pages < 4) {
                pages++
                val (code, body) = httpGet(nextUrl, headers)
                if (code != 200 || !body.trimStart().startsWith("{")) break
                val obj = JSONObject(body)
                val items = obj.optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val tr = items.optJSONObject(i)?.optJSONObject("track") ?: continue
                        val name = tr.optString("name").trim()
                        val arts = tr.optJSONArray("artists")
                        val artistStr = buildList {
                            if (arts != null) {
                                for (a in 0 until arts.length()) {
                                    arts.optJSONObject(a)?.optString("name")?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                            }
                        }.joinToString(", ")
                        if (name.isNotBlank()) {
                            out.add(if (artistStr.isNotBlank()) "$artistStr — $name" else name)
                        }
                    }
                }
                val nxt = obj.optString("next")
                nextUrl = if (nxt.startsWith("http")) nxt else null
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        "Spotify • Любимые треки" to out.distinct()
    }
    // ============================================================================================
    // 2. SPOTIFY (Pathfinder v2 GraphQL через ByeDPI + анонимный embed-токен + автообновление хэша)
    // ============================================================================================

    private const val SPOTIFY_TOKEN_TTL_MS = 35 * 60 * 1000L
    // Компактный embed одного трека (~8 КБ gzip — строго ниже порога 16 КБ ТСПУ!) + полный Top 50 резервом
    private const val SPOTIFY_COMPACT_TRACK_EMBED = "https://open.spotify.com/embed/track/4cOdK2wGLETKBW3PvgPWqT"
    private const val SPOTIFY_TOP50_EMBED = "https://open.spotify.com/embed/playlist/37i9dQZEVXbMDoHDwVN2tF"

    /**
     * Двунаправленный словарь билингвальных артистов СНГ/мира (кириллица <-> латиница):
     * решает проблему, когда «фейс» или «FACE» не находится или тонет среди иностранных треков Facetime / Poker Face!
     */
    private val BILINGUAL_ARTIST_ALIASES: List<Pair<String, List<String>>> = listOf(
        "FACE" to listOf("фейс", "фэйс", "иван дрёмин"),
        "MORGENSHTERN" to listOf("моргенштерн", "морген"),
        "PHARAOH" to listOf("фараон"),
        "kizaru" to listOf("кизару"),
        "OBLADAET" to listOf("обладает", "обла"),
        "OG Buda" to listOf("ог буда", "буда", "og buda"),
        "MAYOT" to listOf("майот"),
        "Big Baby Tape" to listOf("биг бейби тейп", "тейп", "big baby tape"),
        "Платина" to listOf("platina", "платина"),
        "Скриптонит" to listOf("scriptonite", "skriptonit", "скриптонит"),
        "Oxxxymiron" to listOf("оксимирон", "окси"),
        "Markul" to listOf("маркул"),
        "SALUKI" to listOf("салуки"),
        "Toxi$" to listOf("токсис", "toxis"),
        "MACAN" to listOf("макан"),
        "Kai Angel" to listOf("кай энджел", "кай ангел"),
        "9mice" to listOf("9майс", "найн майс"),
        "INSTASAMKA" to listOf("инстасамка"),
        "Miyagi" to listOf("мияги"),
        "GONE.Fludd" to listOf("гон фладд", "гонфлад", "гон флад"),
        "Boulevard Depo" to listOf("бульвар депо"),
        "FEDUK" to listOf("федук"),
        "SLAVA MARLOW" to listOf("слава мэрлоу", "слава марлоу"),
        "ROCKET" to listOf("рокет"),
        "FRIENDLY THUG 52 NGG" to listOf("френдли таг", "friendly thug"),
        "ALBLAK 52" to listOf("алблак", "alblak"),
        "ЛСП" to listOf("lsp", "лсп"),
        "Пошлая Молли" to listOf("poshlaya molly", "пошлая молли"),
        "Три дня дождя" to listOf("tri dnya dozhdya", "три дня дождя"),
        "Баста" to listOf("basta", "баста"),
        "Хаски" to listOf("husky", "хаски"),
        "Элджей" to listOf("eldzhey", "allj", "элджей"),
        "Егор Крид" to listOf("egor kreed", "крид", "егор крид")
    )

    internal fun expandBilingualSearchQueries(rawQuery: String): Pair<List<String>, String?> {
        val clean = rawQuery.trim()
        val low = clean.lowercase()
        val out = LinkedHashSet<String>()
        out.add(clean)
        var canonicalArtist: String? = null

        for ((canonical, aliases) in BILINGUAL_ARTIST_ALIASES) {
            val canLow = canonical.lowercase()
            val allForms = listOf(canLow) + aliases.map { it.lowercase() }
            // 1. Точное совпадение имени артиста («фейс» или «FACE»)
            if (low in allForms) {
                canonicalArtist = canonical
                out.add(canonical)
                aliases.firstOrNull()?.let { out.add(it) }
                break
            }
            // 2. Префикс «фейс юморист» -> «FACE юморист»
            val matchedPrefix = allForms.firstOrNull { low.startsWith("$it ") }
            if (matchedPrefix != null) {
                canonicalArtist = canonical
                val tail = clean.substring(matchedPrefix.length).trim()
                if (tail.isNotBlank()) {
                    out.add("$canonical $tail")
                    aliases.firstOrNull()?.let { out.add("$it $tail") }
                }
                break
            }
        }
        return out.toList().take(3) to canonicalArtist
    }

    private suspend fun ensureSpotifyAnonymousToken(forceRefresh: Boolean = false): String {
        if (userSpotifyBearerToken.length >= 20 && !forceRefresh) {
            return userSpotifyBearerToken
        }
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedSpotifyToken.length >= 20 && now - cachedSpotifyTokenTs < SPOTIFY_TOKEN_TTL_MS) {
            return cachedSpotifyToken
        }
        return spTokenMutex.withLock {
            val nowLocked = System.currentTimeMillis()
            if (!forceRefresh && cachedSpotifyToken.length >= 20 && nowLocked - cachedSpotifyTokenTs < SPOTIFY_TOKEN_TTL_MS) {
                return@withLock cachedSpotifyToken
            }
            for (embedUrl in listOf(SPOTIFY_COMPACT_TRACK_EMBED, SPOTIFY_TOP50_EMBED)) {
                try {
                    val (code, html) = httpGet(
                        embedUrl,
                        mapOf("Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8")
                    )
                    if (code == 200 && html.contains("__NEXT_DATA__")) {
                        val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                        if (m != null) {
                            val nd = m.groupValues[1]
                            val tok = Regex(""""accessToken"\s*:\s*"([^"]+)"""").find(nd)?.groupValues?.getOrNull(1).orEmpty()
                            if (tok.length >= 20) {
                                cachedSpotifyToken = tok
                                cachedSpotifyTokenTs = nowLocked
                            }
                            if (embedUrl == SPOTIFY_TOP50_EMBED) {
                                val parsedChart = parseSpotifyEmbedTrackList(nd, emptySet())
                                if (parsedChart.isNotEmpty()) {
                                    cachedSpotifyChartTracks = parsedChart
                                    cachedSpotifyChartTs = nowLocked
                                }
                            }
                            if (cachedSpotifyToken.length >= 20) break
                        }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }
            cachedSpotifyToken
        }
    }

    private fun refreshSpotifySearchHashSync(): String {
        try {
            val (c1, html) = httpGet("https://open.spotify.com/")
            if (c1 != 200) return cachedSpotifySearchHash
            val wpUrl = Regex("""https://open\.spotifycdn\.com/cdn/build/web-player/web-player\.[a-f0-9]+\.js""")
                .find(html)?.value ?: return cachedSpotifySearchHash
            val (c2, wpJs) = httpGet(wpUrl)
            if (c2 != 200) return cachedSpotifySearchHash
            val chId = Regex("""(\d+):"xpui-routes-search"""").find(wpJs)?.groupValues?.getOrNull(1)
                ?: return cachedSpotifySearchHash
            val chHash = Regex("""\b$chId:"([a-f0-9]{8})"""").find(wpJs)?.groupValues?.getOrNull(1)
                ?: return cachedSpotifySearchHash
            val (c3, chunkJs) = httpGet("https://open.spotifycdn.com/cdn/build/web-player/xpui-routes-search.$chHash.js")
            if (c3 != 200) return cachedSpotifySearchHash
            val found = Regex(""""searchTracks"\s*,\s*"query"\s*,\s*"([a-f0-9]{64})"""").find(chunkJs)?.groupValues?.getOrNull(1)
                ?: return cachedSpotifySearchHash
            cachedSpotifySearchHash = found
            try { routerPrefs?.edit()?.putString("sp_search_hash", found)?.apply() } catch (_: Exception) {}
            return found
        } catch (_: Exception) {
            return cachedSpotifySearchHash
        }
    }

    private fun parseSpotifyEmbedTrackList(nextDataJson: String, likedIds: Set<String>): List<TrackItem> {
        val out = ArrayList<TrackItem>()
        try {
            val root = JSONObject(nextDataJson)
            val entity = root.optJSONObject("props")
                ?.optJSONObject("pageProps")
                ?.optJSONObject("state")
                ?.optJSONObject("data")
                ?.optJSONObject("entity") ?: return emptyList()
            val coverFallback = entity.optJSONObject("visualIdentity")
                ?.optJSONArray("image")?.optJSONObject(0)?.optString("url").orEmpty()
            val trackList = entity.optJSONArray("trackList") ?: return emptyList()
            for (i in 0 until trackList.length()) {
                val item = trackList.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val artist = item.optString("subtitle").replace("\u00A0", " ").trim().ifBlank { "Spotify" }
                val uri = item.optString("uri")
                val spId = uri.substringAfterLast(":").ifBlank { "${i}_${title.hashCode()}" }
                val durMs = item.optLong("duration", 0L)
                if (title.isBlank()) continue
                val tid = "sp_$spId"
                out.add(
                    TrackItem(
                        id = tid,
                        title = title,
                        artist = artist,
                        albumTitle = "Spotify Top 50",
                        durationMs = durMs,
                        coverUrl = coverFallback,
                        thumbUrl = coverFallback,
                        liked = likedIds.contains(tid),
                        source = MusicSource.SPOTIFY,
                        sourceMeta = "$artist $title"
                    )
                )
            }
        } catch (_: Exception) {}
        return out
    }

    private fun querySpotifyPathfinderOnceSync(
        term: String,
        tok: String,
        hash: String,
        likedIds: Set<String>,
        limit: Int
    ): Triple<Int, String, List<TrackItem>> {
        val payload = JSONObject().apply {
            put("operationName", "searchTracks")
            put("variables", JSONObject().apply {
                put("searchTerm", term)
                put("offset", 0)
                put("limit", limit.coerceIn(1, 30))
                put("numberOfTopResults", 5)
                put("includeAudiobooks", false)
                put("includeArtistHasConcertsField", false)
                put("includePreReleases", false)
                put("includeLocalConcertsField", false)
            })
            put("extensions", JSONObject().apply {
                put("persistedQuery", JSONObject().apply {
                    put("version", 1)
                    put("sha256Hash", hash)
                })
            })
        }
        val (code, body) = httpPostJson(
            "https://api-partner.spotify.com/pathfinder/v2/query",
            payload.toString(),
            headers = mapOf(
                "Authorization" to "Bearer $tok",
                "Origin" to "https://open.spotify.com",
                "Referer" to "https://open.spotify.com/",
                "Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8"
            )
        )
        val parsed = ArrayList<TrackItem>()
        if (code == 200 && body.trimStart().startsWith("{")) {
            val items = JSONObject(body)
                .optJSONObject("data")
                ?.optJSONObject("searchV2")
                ?.optJSONObject("tracksV2")
                ?.optJSONArray("items")
            if (items != null && items.length() > 0) {
                for (i in 0 until items.length()) {
                    val d = items.optJSONObject(i)?.optJSONObject("item")?.optJSONObject("data") ?: continue
                    val spId = d.optString("id").trim()
                    val name = d.optString("name").trim()
                    if (spId.isBlank() || name.isBlank()) continue
                    val artArr = d.optJSONObject("artists")?.optJSONArray("items")
                    val artist = buildList {
                        if (artArr != null) {
                            for (a in 0 until artArr.length()) {
                                artArr.optJSONObject(a)?.optJSONObject("profile")?.optString("name")
                                    ?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                    }.joinToString(", ").ifBlank { "Spotify Artist" }
                    val durMs = d.optJSONObject("duration")?.optLong("totalMilliseconds", 0L) ?: 0L
                    val albumObj = d.optJSONObject("albumOfTrack")
                    val albumName = albumObj?.optString("name").orEmpty().ifBlank { "Spotify" }
                    val sources = albumObj?.optJSONObject("coverArt")?.optJSONArray("sources")
                    var bestCover = ""
                    var bestThumb = ""
                    if (sources != null && sources.length() > 0) {
                        bestThumb = sources.optJSONObject(0)?.optString("url").orEmpty()
                        bestCover = sources.optJSONObject(sources.length() - 1)?.optString("url").orEmpty()
                            .ifBlank { bestThumb }
                    }
                    val tid = "sp_$spId"
                    parsed.add(
                        TrackItem(
                            id = tid,
                            title = name,
                            artist = artist,
                            albumTitle = albumName,
                            durationMs = durMs,
                            coverUrl = bestCover,
                            thumbUrl = bestThumb.ifBlank { bestCover },
                            liked = likedIds.contains(tid),
                            source = MusicSource.SPOTIFY,
                            sourceMeta = "$artist $name"
                        )
                    )
                }
            }
        }
        return Triple(code, body, parsed)
    }

    private fun searchItunesCatalogAsSource(
        query: String,
        country: String,
        targetSource: MusicSource,
        idPrefix: String,
        likedIds: Set<String>,
        limit: Int
    ): List<TrackItem> {
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val (code, body) = httpGet("https://itunes.apple.com/search?term=$enc&country=$country&media=music&entity=song&limit=$limit")
            if (code != 200 || !body.trimStart().startsWith("{")) return emptyList()
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            buildList {
                for (i in 0 until minOf(arr.length(), limit)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawId = o.optLong("trackId", 0L)
                    val title = o.optString("trackName").trim()
                    val artist = o.optString("artistName").trim()
                    if (rawId <= 0L || title.isBlank()) continue
                    val art100 = o.optString("artworkUrl100")
                    val cover = art100.replace("100x100bb", "600x600bb")
                    val tid = "${idPrefix}${rawId}"
                    add(
                        TrackItem(
                            id = tid,
                            title = title,
                            artist = artist.ifBlank { targetSource.title },
                            albumTitle = o.optString("collectionName").ifBlank { targetSource.title },
                            durationMs = o.optLong("trackTimeMillis", 0L),
                            coverUrl = cover,
                            thumbUrl = art100.ifBlank { cover },
                            liked = likedIds.contains(tid),
                            source = targetSource,
                            sourceMeta = "$artist $title"
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun rankTracksForArtistQuery(
        tracks: List<TrackItem>,
        rawQuery: String,
        canonicalArtist: String?
    ): List<TrackItem> {
        if (tracks.size <= 1) return tracks
        val qLow = rawQuery.trim().lowercase()
        val canonLow = canonicalArtist?.lowercase()
        return tracks.sortedByDescending { tr ->
            val aMain = tr.artist.substringBefore(",").trim().lowercase()
            val aFull = tr.artist.lowercase()
            val tLow = tr.title.lowercase()
            var sc = 0
            if (canonLow != null && (aMain == canonLow || splitArtistsLower(tr.artist).any { it == canonLow })) sc += 120
            if (aMain == qLow) sc += 100
            else if (aFull.contains(qLow)) sc += 55
            if (tLow == qLow) sc += 65
            else if (tLow.contains(qLow)) sc += 30
            if (tr.coverUrl.isNotBlank()) sc += 5
            sc
        }
    }

    suspend fun searchSpotify(query: String, likedIds: Set<String>, limit: Int = 25): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val (expandedTerms, canonicalArtist) = expandBilingualSearchQueries(query)

            // Гонка: Pathfinder v2 (ограничен 3.2с) параллельно с глобальным каталогом (iTunes US + Deezer + iTunes RU)
            val (pfResult, fallbackLists) = coroutineScope {
                val pfJob = async(Dispatchers.IO) {
                    withTimeoutOrNull(3_200L) {
                        try {
                            var tok = ensureSpotifyAnonymousToken()
                            if (tok.isNotBlank()) {
                                var hash = cachedSpotifySearchHash
                                repeat(2) { attempt ->
                                    val batches = coroutineScope {
                                        expandedTerms.map { term ->
                                            async(Dispatchers.IO) {
                                                querySpotifyPathfinderOnceSync(term, tok, hash, likedIds, limit)
                                            }
                                        }.awaitAll()
                                    }
                                    val firstCode = batches.firstOrNull()?.first ?: 0
                                    val firstBody = batches.firstOrNull()?.second.orEmpty()
                                    if (firstCode == 401 && attempt == 0) {
                                        userSpotifyBearerToken = ""
                                        tok = ensureSpotifyAnonymousToken(forceRefresh = true)
                                        return@repeat
                                    }
                                    if (firstCode == 200 && firstBody.contains("PersistedQueryNotFound") && attempt == 0) {
                                        hash = refreshSpotifySearchHashSync()
                                        return@repeat
                                    }
                                    val merged = ArrayList<TrackItem>()
                                    val seenIds = HashSet<String>()
                                    val seenKeys = HashSet<String>()
                                    for ((_, _, list) in batches) {
                                        for (tr in list) {
                                            val dk = normalizeDedupKey(tr)
                                            if (seenIds.add(tr.id) && (dk.length <= 3 || seenKeys.add(dk))) {
                                                merged.add(tr)
                                            }
                                        }
                                    }
                                    if (merged.isNotEmpty()) {
                                        return@withTimeoutOrNull rankTracksForArtistQuery(merged, query, canonicalArtist).take(limit)
                                    }
                                }
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                        emptyList()
                    }.orEmpty()
                }
                val fbJob = async(Dispatchers.IO) {
                    coroutineScope {
                        val jobs = buildList {
                            for (term in expandedTerms.take(2)) {
                                add(async(Dispatchers.IO) {
                                    searchItunesCatalogAsSource(term, "US", MusicSource.SPOTIFY, "sp_us_", likedIds, limit)
                                })
                                add(async(Dispatchers.IO) {
                                    searchDeezerAsSource(term, MusicSource.SPOTIFY, "sp_dz_", likedIds, limit)
                                })
                            }
                            expandedTerms.firstOrNull()?.let { firstTerm ->
                                add(async(Dispatchers.IO) {
                                    searchItunesCatalogAsSource(firstTerm, "RU", MusicSource.SPOTIFY, "sp_ru_", likedIds, 15)
                                })
                            }
                        }
                        jobs.awaitAll()
                    }
                }
                pfJob.await() to fbJob.await()
            }

            if (pfResult.isNotEmpty()) {
                return@withContext pfResult
            }

            val seenKeys = HashSet<String>()
            val combined = ArrayList<TrackItem>()
            for (lst in fallbackLists) {
                for (tr in lst) {
                    val dk = normalizeDedupKey(tr)
                    if (dk.length <= 3 || seenKeys.add(dk)) {
                        combined.add(tr)
                    }
                }
            }
            rankTracksForArtistQuery(combined, query, canonicalArtist).take(limit)
        }

    private fun fetchItunesUsTopAsSpotify(likedIds: Set<String>): List<TrackItem> {
        return try {
            val (code, body) = httpGet("https://itunes.apple.com/us/rss/topsongs/limit=30/json")
            if (code != 200 || !body.trimStart().startsWith("{")) return emptyList()
            val entries = JSONObject(body).optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
            val out = ArrayList<TrackItem>(entries.length())
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                val title = e.optJSONObject("im:name")?.optString("label").orEmpty().trim()
                val artist = e.optJSONObject("im:artist")?.optString("label").orEmpty().trim()
                val rawId = e.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id").orEmpty()
                    .ifBlank { "${i}_${title.hashCode()}" }
                val imgs = e.optJSONArray("im:image")
                val thumb = imgs?.optJSONObject(imgs.length() - 1)?.optString("label").orEmpty()
                val cover = thumb.replace("170x170bb", "600x600bb")
                if (title.isBlank()) continue
                val tid = "sp_us_$rawId"
                out.add(
                    TrackItem(
                        id = tid,
                        title = title,
                        artist = artist.ifBlank { "Spotify" },
                        albumTitle = "Spotify Top 50",
                        durationMs = 0L,
                        coverUrl = cover,
                        thumbUrl = thumb.ifBlank { cover },
                        liked = likedIds.contains(tid),
                        source = MusicSource.SPOTIFY,
                        sourceMeta = "$artist $title"
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchSpotifyChart(likedIds: Set<String>): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (cachedSpotifyChartTracks.isNotEmpty() && now - cachedSpotifyChartTs < 30 * 60 * 1000L) {
                return@withContext cachedSpotifyChartTracks.map { it.copy(liked = likedIds.contains(it.id)) }
            }
            val (spTop, usTop, dzTop) = coroutineScope {
                val spJob = async(Dispatchers.IO) {
                    withTimeoutOrNull(3_800L) {
                        try {
                            val (code, html) = httpGet(
                                SPOTIFY_TOP50_EMBED,
                                mapOf("Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8")
                            )
                            if (code == 200 && html.contains("__NEXT_DATA__")) {
                                val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                                if (m != null) {
                                    val nd = m.groupValues[1]
                                    val tok = Regex(""""accessToken"\s*:\s*"([^"]+)"""").find(nd)?.groupValues?.getOrNull(1).orEmpty()
                                    if (tok.length >= 20) {
                                        cachedSpotifyToken = tok
                                        cachedSpotifyTokenTs = now
                                    }
                                    parseSpotifyEmbedTrackList(nd, likedIds)
                                } else emptyList()
                            } else emptyList()
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                    }.orEmpty()
                }
                val usJob = async(Dispatchers.IO) {
                    withTimeoutOrNull(3_000L) { fetchItunesUsTopAsSpotify(likedIds) }.orEmpty()
                }
                val dzJob = async(Dispatchers.IO) {
                    withTimeoutOrNull(3_000L) { fetchDeezerChartAsSource(MusicSource.SPOTIFY, "sp_dz_", likedIds) }.orEmpty()
                }
                Triple(spJob.await(), usJob.await(), dzJob.await())
            }
            val picked = spTop.ifEmpty { usTop }.ifEmpty { dzTop }
            if (picked.isNotEmpty()) {
                cachedSpotifyChartTracks = picked
                cachedSpotifyChartTs = now
            }
            picked.map { it.copy(liked = likedIds.contains(it.id)) }
        }

    // ============================================================================================
    // 2B. VK МУЗЫКА (Нативный al_audio.php при входе в VK + мгновенный RU-каталог без логина)
    // ============================================================================================

    private fun parseVkAudioArray(node: Any?, out: MutableList<TrackItem>, seen: HashSet<String>, likedIds: Set<String>) {
        when (node) {
            is JSONArray -> {
                // Формат VK al_audio: [audioId, ownerId, ..., title, artist, duration, ...]
                if (node.length() >= 6 &&
                    node.optLong(0, 0L) != 0L &&
                    node.opt(3) is String && node.opt(4) is String &&
                    node.optInt(5, 0) in 20..1800
                ) {
                    val aid = node.optLong(0)
                    val oid = node.optLong(1)
                    val title = node.optString(3).replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()
                    val artist = node.optString(4).replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()
                    val durSec = node.optLong(5, 0L)
                    var cover = ""
                    val extra14 = node.optString(14, "")
                    if (extra14.contains("http")) {
                        cover = extra14.split(",").lastOrNull { it.startsWith("http") }.orEmpty()
                    }
                    val tid = "vk_${oid}_${aid}"
                    if (title.isNotBlank() && seen.add(tid)) {
                        out.add(
                            TrackItem(
                                id = tid,
                                title = title,
                                artist = artist.ifBlank { "VK Музыка" },
                                albumTitle = "VK Музыка",
                                durationMs = durSec * 1000L,
                                coverUrl = cover,
                                thumbUrl = cover,
                                liked = likedIds.contains(tid),
                                source = MusicSource.VK,
                                sourceMeta = "$artist $title"
                            )
                        )
                    }
                    return
                }
                for (i in 0 until node.length()) {
                    parseVkAudioArray(node.opt(i), out, seen, likedIds)
                }
            }
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    parseVkAudioArray(node.opt(k), out, seen, likedIds)
                }
            }
        }
    }

    private fun queryVkLoggedInAudioSync(query: String, section: String, likedIds: Set<String>, limit: Int): List<TrackItem> {
        val cookie = getVkCookies()
        if (!cookie.contains("remixsid=")) return emptyList()
        val form = buildString {
            append("al=1&act=section&claim=0&is_layer=0&section=").append(URLEncoder.encode(section, "UTF-8"))
            if (query.isNotBlank()) {
                append("&q=").append(URLEncoder.encode(query, "UTF-8"))
            }
        }
        val formMt = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
        for (base in listOf("https://vk.com", "https://vk.ru")) {
            try {
                val req = Request.Builder()
                    .url("$base/al_audio.php")
                    .header("User-Agent", WEB_UA)
                    .header("Cookie", cookie)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Referer", "$base/audio")
                    .header("Origin", base)
                    .post(form.toRequestBody(formMt))
                    .build()
                openHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    var body = resp.body?.string().orEmpty().trim()
                    if (body.startsWith("<!--")) {
                        val cut = body.indexOf('{').takeIf { it >= 0 } ?: body.indexOf('[')
                        if (cut >= 0) body = body.substring(cut)
                    }
                    val out = ArrayList<TrackItem>()
                    val seen = HashSet<String>()
                    if (body.startsWith("{")) {
                        parseVkAudioArray(JSONObject(body), out, seen, likedIds)
                    } else if (body.startsWith("[")) {
                        parseVkAudioArray(JSONArray(body), out, seen, likedIds)
                    }
                    if (out.isNotEmpty()) return out.take(limit)
                }
            } catch (_: Exception) {}
        }
        return emptyList()
    }

    private fun searchDeezerAsSource(
        query: String,
        targetSource: MusicSource,
        idPrefix: String,
        likedIds: Set<String>,
        limit: Int
    ): List<TrackItem> {
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val (code, body) = httpGet("https://api.deezer.com/search?q=$enc&limit=$limit")
            if (code != 200 || !body.trimStart().startsWith("{")) return emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until minOf(arr.length(), limit)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawId = o.optLong("id", 0L)
                    val title = o.optString("title").trim()
                    val artist = o.optJSONObject("artist")?.optString("name").orEmpty().trim()
                    if (rawId <= 0L || title.isBlank()) continue
                    val durMs = o.optLong("duration", 0L) * 1000L
                    val alb = o.optJSONObject("album")
                    val cover = alb?.optString("cover_big").orEmpty()
                        .ifBlank { alb?.optString("cover_medium").orEmpty() }
                    val thumb = alb?.optString("cover_medium").orEmpty().ifBlank { cover }
                    val tid = "${idPrefix}${rawId}"
                    add(
                        TrackItem(
                            id = tid,
                            title = title,
                            artist = artist.ifBlank { targetSource.title },
                            albumTitle = alb?.optString("title").orEmpty().ifBlank { targetSource.title },
                            durationMs = durMs,
                            coverUrl = cover,
                            thumbUrl = thumb,
                            liked = likedIds.contains(tid),
                            source = targetSource,
                            sourceMeta = "$artist $title"
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchDeezerChartAsSource(
        targetSource: MusicSource,
        idPrefix: String,
        likedIds: Set<String>
    ): List<TrackItem> {
        return try {
            val (code, body) = httpGet("https://api.deezer.com/chart/0/tracks?limit=30")
            if (code != 200 || !body.trimStart().startsWith("{")) return emptyList()
            val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawId = o.optLong("id", 0L)
                    val title = o.optString("title").trim()
                    val artist = o.optJSONObject("artist")?.optString("name").orEmpty().trim()
                    if (rawId <= 0L || title.isBlank()) continue
                    val alb = o.optJSONObject("album")
                    val cover = alb?.optString("cover_big").orEmpty().ifBlank { alb?.optString("cover_medium").orEmpty() }
                    val tid = "${idPrefix}${rawId}"
                    add(
                        TrackItem(
                            id = tid,
                            title = title,
                            artist = artist.ifBlank { targetSource.title },
                            albumTitle = alb?.optString("title").orEmpty().ifBlank { targetSource.title },
                            durationMs = o.optLong("duration", 0L) * 1000L,
                            coverUrl = cover,
                            thumbUrl = alb?.optString("cover_medium").orEmpty().ifBlank { cover },
                            liked = likedIds.contains(tid),
                            source = targetSource,
                            sourceMeta = "$artist $title"
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchItunesRuAsVk(query: String, likedIds: Set<String>, limit: Int): List<TrackItem> {
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val (code, body) = httpGet("https://itunes.apple.com/search?term=$enc&country=RU&media=music&entity=song&limit=$limit")
            if (code != 200 || !body.trimStart().startsWith("{")) return emptyList()
            val arr = JSONObject(body).optJSONArray("results") ?: return emptyList()
            buildList {
                for (i in 0 until minOf(arr.length(), limit)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawId = o.optLong("trackId", 0L)
                    val title = o.optString("trackName").trim()
                    val artist = o.optString("artistName").trim()
                    if (rawId <= 0L || title.isBlank()) continue
                    val art100 = o.optString("artworkUrl100")
                    val cover = art100.replace("100x100bb", "600x600bb")
                    val tid = "vk_ru_$rawId"
                    add(
                        TrackItem(
                            id = tid,
                            title = title,
                            artist = artist.ifBlank { "VK Музыка" },
                            albumTitle = o.optString("collectionName").ifBlank { "VK Музыка" },
                            durationMs = o.optLong("trackTimeMillis", 0L),
                            coverUrl = cover,
                            thumbUrl = art100.ifBlank { cover },
                            liked = likedIds.contains(tid),
                            source = MusicSource.VK,
                            sourceMeta = "$artist $title"
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun searchVk(query: String, likedIds: Set<String>, limit: Int = 25): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val (expandedTerms, canonicalArtist) = expandBilingualSearchQueries(query)
            // 1. Если пользователь вошёл в VK (в т.ч. через перенос аккаунта) — ищем напрямую в VK al_audio.php!
            for (term in expandedTerms.take(2)) {
                val nativeVk = queryVkLoggedInAudioSync(term, "search", likedIds, limit)
                if (nativeVk.isNotEmpty()) {
                    return@withContext rankTracksForArtistQuery(nativeVk, query, canonicalArtist).take(limit)
                }
            }

            // 2. Без логина в VK — мгновенный RU-каталог (iTunes RU + Deezer) с билингвальным расширением!
            val fallbackLists = coroutineScope {
                expandedTerms.take(2).flatMap { term ->
                    listOf(
                        async(Dispatchers.IO) { searchItunesRuAsVk(term, likedIds, limit) },
                        async(Dispatchers.IO) { searchDeezerAsSource(term, MusicSource.VK, "vk_dz_", likedIds, limit) }
                    )
                }.awaitAll()
            }
            val seen = HashSet<String>()
            val merged = ArrayList<TrackItem>()
            fallbackLists.flatten().forEach { tr ->
                val k = normalizeDedupKey(tr)
                if (seen.add(k)) merged.add(tr)
            }
            rankTracksForArtistQuery(merged, query, canonicalArtist).take(limit)
        }

    suspend fun fetchVkChart(likedIds: Set<String>): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val nativeChart = queryVkLoggedInAudioSync("", "explore", likedIds, 30)
            if (nativeChart.isNotEmpty()) return@withContext nativeChart

            // Открытый российский топ-чарт (iTunes Russia Top 30)
            try {
                val (code, body) = httpGet("https://itunes.apple.com/ru/rss/topsongs/limit=30/json")
                if (code == 200 && body.trimStart().startsWith("{")) {
                    val entries = JSONObject(body).optJSONObject("feed")?.optJSONArray("entry")
                    if (entries != null && entries.length() > 0) {
                        val out = ArrayList<TrackItem>(entries.length())
                        for (i in 0 until entries.length()) {
                            val e = entries.optJSONObject(i) ?: continue
                            val title = e.optJSONObject("im:name")?.optString("label").orEmpty().trim()
                            val artist = e.optJSONObject("im:artist")?.optString("label").orEmpty().trim()
                            val rawId = e.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id").orEmpty()
                                .ifBlank { "${i}_${title.hashCode()}" }
                            val imgs = e.optJSONArray("im:image")
                            val thumb = imgs?.optJSONObject(imgs.length() - 1)?.optString("label").orEmpty()
                            val cover = thumb.replace("170x170bb", "600x600bb")
                            if (title.isBlank()) continue
                            val tid = "vk_chart_$rawId"
                            out.add(
                                TrackItem(
                                    id = tid,
                                    title = title,
                                    artist = artist.ifBlank { "VK Чарт" },
                                    albumTitle = "Чарт VK • Россия",
                                    durationMs = 0L,
                                    coverUrl = cover,
                                    thumbUrl = thumb.ifBlank { cover },
                                    liked = likedIds.contains(tid),
                                    source = MusicSource.VK,
                                    sourceMeta = "$artist $title"
                                )
                            )
                        }
                        if (out.isNotEmpty()) return@withContext out
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            fetchDeezerChartAsSource(MusicSource.VK, "vk_dz_", likedIds)
        }

    // ============================================================================================
    // 3. YOUTUBE MUSIC (InnerTube API: поиск песен, радио RDAMVM и прямые аудиопотоки)
    // ============================================================================================

    private fun parseDurationTextToMs(text: String): Long {
        val parts = text.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun extractYtMusicItemsFromJson(root: Any?, out: MutableList<TrackItem>, likedIds: Set<String>, seen: HashSet<String>) {
        when (root) {
            is JSONObject -> {
                val mrlir = root.optJSONObject("musicResponsiveListItemRenderer")
                if (mrlir != null) {
                    val videoId = mrlir.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                        .ifBlank {
                            mrlir.optJSONObject("overlay")
                                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                ?.optJSONObject("content")
                                ?.optJSONObject("musicPlayButtonRenderer")
                                ?.optJSONObject("playNavigationEndpoint")
                                ?.optJSONObject("watchEndpoint")
                                ?.optString("videoId").orEmpty()
                        }
                    if (videoId.length == 11 && seen.add(videoId)) {
                        val cols = mrlir.optJSONArray("flexColumns")
                        var title = ""
                        var artist = ""
                        var durMs = 0L
                        if (cols != null && cols.length() >= 1) {
                            title = cols.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")
                                ?.optJSONArray("runs")
                                ?.optJSONObject(0)
                                ?.optString("text").orEmpty().trim()
                        }
                        if (cols != null && cols.length() >= 2) {
                            val runs = cols.optJSONObject(1)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")
                                ?.optJSONArray("runs")
                            if (runs != null) {
                                val parts = ArrayList<String>()
                                for (r in 0 until runs.length()) {
                                    val txt = runs.optJSONObject(r)?.optString("text").orEmpty().trim()
                                    if (txt.matches(Regex("""^\d+:\d{2}(:\d{2})?$"""))) {
                                        durMs = parseDurationTextToMs(txt)
                                    } else if (txt.isNotBlank() && txt != "•" && !txt.contains("views", true) && !txt.contains("plays", true)) {
                                        if (parts.isEmpty() || (parts.size < 2 && txt == "&" || txt == ",")) {
                                            parts.add(txt)
                                        }
                                    }
                                }
                                artist = parts.joinToString(" ").trim()
                            }
                        }
                        val thumbs = mrlir.optJSONObject("thumbnail")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")
                            ?.optJSONArray("thumbnails")
                        val bestThumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
                        if (title.isNotBlank()) {
                            val tid = "yt_$videoId"
                            out.add(
                                TrackItem(
                                    id = tid,
                                    title = title,
                                    artist = artist.ifBlank { "YouTube Music" },
                                    albumTitle = "YouTube Music",
                                    durationMs = durMs,
                                    coverUrl = bestThumb.replace("w120-h120", "w544-h544").replace("w60-h60", "w544-h544"),
                                    thumbUrl = bestThumb,
                                    liked = likedIds.contains(tid),
                                    source = MusicSource.YOUTUBE,
                                    sourceMeta = videoId
                                )
                            )
                        }
                    }
                }
                val ppvr = root.optJSONObject("playlistPanelVideoRenderer")
                if (ppvr != null) {
                    val videoId = ppvr.optString("videoId")
                    if (videoId.length == 11 && seen.add(videoId)) {
                        val title = ppvr.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty().trim()
                        val artist = ppvr.optJSONObject("shortBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty().trim()
                        val durTxt = ppvr.optJSONObject("lengthText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
                        val thumbs = ppvr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        val bestThumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
                        if (title.isNotBlank()) {
                            val tid = "yt_$videoId"
                            out.add(
                                TrackItem(
                                    id = tid,
                                    title = title,
                                    artist = artist.ifBlank { "YouTube Music" },
                                    albumTitle = "YouTube Music",
                                    durationMs = parseDurationTextToMs(durTxt),
                                    coverUrl = bestThumb.replace("w120-h120", "w544-h544"),
                                    thumbUrl = bestThumb,
                                    liked = likedIds.contains(tid),
                                    source = MusicSource.YOUTUBE,
                                    sourceMeta = videoId
                                )
                            )
                        }
                    }
                }
                val vr = root.optJSONObject("videoRenderer")
                if (vr != null) {
                    val videoId = vr.optString("videoId")
                    if (videoId.length == 11 && seen.add(videoId)) {
                        val title = vr.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty().trim()
                        val artist = vr.optJSONObject("ownerText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
                            .ifBlank { vr.optJSONObject("shortBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty() }
                            .removeSuffix(" - Topic").trim()
                        val durTxt = vr.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
                            .ifBlank { vr.optJSONObject("lengthText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty() }
                        val durMs = parseDurationTextToMs(durTxt)
                        val thumbs = vr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        val bestThumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
                        if (title.isNotBlank() && (durMs == 0L || durMs in 35_000L..660_000L)) {
                            val tid = "yt_$videoId"
                            out.add(
                                TrackItem(
                                    id = tid,
                                    title = title,
                                    artist = artist.ifBlank { "YouTube Music" },
                                    albumTitle = "YouTube",
                                    durationMs = durMs,
                                    coverUrl = bestThumb,
                                    thumbUrl = bestThumb,
                                    liked = likedIds.contains(tid),
                                    source = MusicSource.YOUTUBE,
                                    sourceMeta = videoId
                                )
                            )
                        }
                    }
                }
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k != "musicResponsiveListItemRenderer" && k != "playlistPanelVideoRenderer" && k != "videoRenderer") {
                        extractYtMusicItemsFromJson(root.opt(k), out, likedIds, seen)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until root.length()) {
                    extractYtMusicItemsFromJson(root.opt(i), out, likedIds, seen)
                }
            }
        }
    }

    suspend fun searchYouTubeMusic(query: String, likedIds: Set<String>, limit: Int = 25): List<TrackItem> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val payload = JSONObject().apply {
                    put("query", query)
                    put("params", "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D")
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20260101.01.00")
                            put("hl", "ru")
                            put("gl", "RU")
                        })
                    })
                }
                val (code, body) = httpPostJson(
                    "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
                    payload.toString(),
                    headers = mapOf("Origin" to "https://music.youtube.com", "Referer" to "https://music.youtube.com/")
                )
                if (code == 200 && body.trimStart().startsWith("{")) {
                    val out = ArrayList<TrackItem>()
                    extractYtMusicItemsFromJson(JSONObject(body), out, likedIds, HashSet())
                    if (out.isNotEmpty()) return@withContext out.take(limit)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}

            // Фолбэк на обычный поиск YouTube (WEB), если YouTube Music вернул 0
            try {
                val webPayload = JSONObject().apply {
                    put("query", "$query audio")
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB")
                            put("clientVersion", "2.20260101.00.00")
                            put("hl", "ru")
                            put("gl", "RU")
                        })
                    })
                }
                val (code, body) = httpPostJson(
                    "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
                    webPayload.toString(),
                    headers = mapOf("Origin" to "https://www.youtube.com", "Referer" to "https://www.youtube.com/")
                )
                if (code == 200 && body.trimStart().startsWith("{")) {
                    val out = ArrayList<TrackItem>()
                    extractYtMusicItemsFromJson(JSONObject(body), out, likedIds, HashSet())
                    if (out.isNotEmpty()) return@withContext out.take(limit)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            emptyList()
        }

    suspend fun fetchYouTubeRadio(seedVideoId: String, likedIds: Set<String>): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val vid = seedVideoId.removePrefix("yt_")
            if (vid.length != 11) return@withContext emptyList()
            try {
                val payload = JSONObject().apply {
                    put("videoId", vid)
                    put("playlistId", "RDAMVM$vid")
                    put("isAudioOnly", true)
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20260101.01.00")
                            put("hl", "ru")
                            put("gl", "RU")
                        })
                    })
                }
                val (code, body) = httpPostJson(
                    "https://music.youtube.com/youtubei/v1/next?prettyPrint=false",
                    payload.toString(),
                    headers = mapOf("Origin" to "https://music.youtube.com")
                )
                if (code == 200 && body.trimStart().startsWith("{")) {
                    val out = ArrayList<TrackItem>()
                    extractYtMusicItemsFromJson(JSONObject(body), out, likedIds, HashSet())
                    return@withContext out.filter { it.sourceMeta != vid }.take(25)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            emptyList()
        }

    private data class YtPlayerClientSpec(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String,
        val extraFields: Map<String, Any>
    )

    private suspend fun resolveYouTubeStream(
        videoIdRaw: String,
        quality: StreamQuality,
        prewarm: Boolean = true
    ): String? =
        withContext(Dispatchers.IO) {
            val vid = videoIdRaw.removePrefix("yt_")
            if (vid.length != 11) return@withContext null

            // Порядок клиентов: ANDROID_VR 1.61.48 (не требует PO-токен, HTTP 200 на все аудио-форматы!),
            // затем ANDROID 20.10.38 и IOS 20.10.4 с живой проверкой HTTP 200/206 против 403!
            val clients = listOf(
                YtPlayerClientSpec(
                    clientName = "ANDROID_VR",
                    clientVersion = "1.61.48",
                    clientIdHeader = "28",
                    userAgent = YOUTUBE_VR_UA,
                    extraFields = mapOf(
                        "deviceMake" to "Oculus",
                        "deviceModel" to "Quest 3",
                        "osName" to "Android",
                        "osVersion" to "12L",
                        "androidSdkVersion" to 32
                    )
                ),
                YtPlayerClientSpec(
                    clientName = "ANDROID",
                    clientVersion = "20.10.38",
                    clientIdHeader = "3",
                    userAgent = YOUTUBE_ANDROID_UA,
                    extraFields = mapOf(
                        "osName" to "Android",
                        "osVersion" to "14",
                        "androidSdkVersion" to 34
                    )
                ),
                YtPlayerClientSpec(
                    clientName = "IOS",
                    clientVersion = "20.10.4",
                    clientIdHeader = "5",
                    userAgent = YOUTUBE_IOS_UA,
                    extraFields = mapOf(
                        "deviceMake" to "Apple",
                        "deviceModel" to "iPhone16,2",
                        "osName" to "iPhone",
                        "osVersion" to "18.3.2.22D82"
                    )
                )
            )

            val targetBitrate = when (quality) {
                StreamQuality.HIGH_320 -> 160_000
                StreamQuality.BALANCED_192 -> 128_000
                StreamQuality.ECONOMY_128 -> 64_000
            }

            var unverifiedBackup: Pair<String, String>? = null

            for (spec in clients) {
                try {
                    val clientObj = JSONObject().apply {
                        put("clientName", spec.clientName)
                        put("clientVersion", spec.clientVersion)
                        put("hl", "ru")
                        put("gl", "RU")
                        spec.extraFields.forEach { (k, v) -> put(k, v) }
                    }
                    val payload = JSONObject().apply {
                        put("videoId", vid)
                        put("contentCheckOk", true)
                        put("racyCheckOk", true)
                        put("context", JSONObject().apply { put("client", clientObj) })
                    }
                    val (code, body) = httpPostJson(
                        "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                        payload.toString(),
                        headers = mapOf(
                            "User-Agent" to spec.userAgent,
                            "X-YouTube-Client-Name" to spec.clientIdHeader,
                            "X-YouTube-Client-Version" to spec.clientVersion
                        )
                    )
                    if (code != 200 || !body.trimStart().startsWith("{")) continue
                    val rootJson = JSONObject(body)
                    val playStatus = rootJson.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
                    if (playStatus.isNotBlank() && !playStatus.equals("OK", ignoreCase = true)) continue
                    val streamingData = rootJson.optJSONObject("streamingData") ?: continue

                    val candidates = ArrayList<Pair<String, Int>>()
                    val adaptive = streamingData.optJSONArray("adaptiveFormats")
                    if (adaptive != null) {
                        for (i in 0 until adaptive.length()) {
                            val f = adaptive.optJSONObject(i) ?: continue
                            val mime = f.optString("mimeType")
                            if (!mime.startsWith("audio/")) continue
                            val url = f.optString("url")
                            if (!url.startsWith("http")) continue
                            val bitrate = f.optInt("bitrate", 128_000)
                            val itag = f.optInt("itag", 0)
                            // Предпочитаем AAC 140 (универсальная совместимость MediaCodec/ExoPlayer/текстов) и Opus 251
                            val formatBonus = when {
                                itag == 140 -> 45
                                itag == 251 || mime.contains("opus") -> 40
                                mime.contains("audio/mp4") -> 28
                                else -> 15
                            }
                            val diffPenalty = kotlin.math.abs(bitrate - targetBitrate) / 1000
                            candidates.add(url to (formatBonus - diffPenalty))
                        }
                    }

                    // Резерв: muxed mp4 (itag=18) — содержит аудиодорожку, которую ExoPlayer играет без проблем
                    val muxed = streamingData.optJSONArray("formats")
                    if (muxed != null) {
                        for (i in 0 until muxed.length()) {
                            val f = muxed.optJSONObject(i) ?: continue
                            val url = f.optString("url")
                            if (!url.startsWith("http")) continue
                            candidates.add(url to -50)
                        }
                    }

                    val sorted = candidates.sortedByDescending { it.second }.map { it.first }.distinct()
                    if (sorted.isNotEmpty() && unverifiedBackup == null) {
                        unverifiedBackup = sorted.first() to spec.userAgent
                    }

                    val mustVerify = forceVerifyYtIds.remove(vid)
                    // ANDROID_VR 1.61.48 отдаёт чистый HTTP 200 без PO-токена — не тратим время на probe (кроме ретрая после ошибки!)
                    if (spec.clientName == "ANDROID_VR" && sorted.isNotEmpty() && !mustVerify) {
                        val fastUrl = sorted.first()
                        rememberStreamUserAgent(fastUrl, spec.userAgent)
                        if (prewarm) {
                            com.zmusic.mobile.player.BypassChunkedDataSource.prewarmUrlAsync(fastUrl)
                        }
                        return@withContext fastUrl
                    }

                    // Для ANDROID/IOS (или при ретрае ANDROID_VR) проверяем до 3 лучших кандидатов — отсекаем HTTP 403 до ExoPlayer!
                    for (candUrl in sorted.take(3)) {
                        if (probeAudioStreamOk(candUrl, spec.userAgent)) {
                            rememberStreamUserAgent(candUrl, spec.userAgent)
                            if (prewarm) {
                                com.zmusic.mobile.player.BypassChunkedDataSource.prewarmUrlAsync(candUrl)
                            }
                            return@withContext candUrl
                        }
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }

            // Если probe не прошёл по таймауту сети — пробуем вернуть лучший найденный URL
            unverifiedBackup?.let { (url, ua) ->
                rememberStreamUserAgent(url, ua)
                return@withContext url
            }
            null
        }

    // ============================================================================================
    // ЕДИНЫЙ ФАСАД ДЛЯ ZAudioController: ПОИСК, ЧАРТ, ВОЛНА И УМНЫЙ FALLBACK ПОТОКОВ
    // ============================================================================================

    private fun buildRichExternalSearchResult(
        source: MusicSource,
        query: String,
        tracks: List<TrackItem>
    ): AllSearchResult {
        if (tracks.isEmpty()) return AllSearchResult(tracks = emptyList())
        val (_, canonicalArtist) = expandBilingualSearchQueries(query)
        val qLow = query.trim().lowercase()
        val canonLow = canonicalArtist?.lowercase()

        // Группируем найденных артистов для карточки «Исполнитель» (правильный разбор авторов в VK/SC/YT!)
        val artistCounts = LinkedHashMap<String, Pair<Int, String>>()
        for (tr in tracks) {
            val parts = splitTrackArtists(tr.artist)
            for (art in parts) {
                if (art.length < 2) continue
                val prev = artistCounts[art]
                val cover = prev?.second?.ifBlank { tr.coverUrl } ?: tr.coverUrl
                artistCounts[art] = ((prev?.first ?: 0) + 1) to cover
            }
        }

        val rankedArtists = artistCounts.entries
            .sortedByDescending { (name, pair) ->
                val nLow = name.lowercase()
                var sc = pair.first * 10
                if (canonLow != null && nLow == canonLow) sc += 200
                if (nLow == qLow) sc += 180
                else if (nLow.contains(qLow) || qLow.contains(nLow)) sc += 70
                sc
            }
            .take(5)
            .map { (name, pair) ->
                SearchArtistItem(
                    id = "ext_${source.name.lowercase()}_${name.lowercase()}",
                    name = name,
                    genres = "${source.title} • Исполнитель",
                    coverUrl = pair.second
                )
            }

        val topArt = rankedArtists.firstOrNull()
        val topMatchesQuery = topArt != null && (
            (canonLow != null && topArt.name.equals(canonicalArtist, ignoreCase = true)) ||
                topArt.name.equals(query.trim(), ignoreCase = true) ||
                tracks.count { it.artist.substringBefore(",").trim().equals(topArt.name, ignoreCase = true) } >= 3
            )

        return AllSearchResult(
            bestArtist = if (topMatchesQuery) topArt else null,
            artists = rankedArtists,
            tracks = tracks
        )
    }

    suspend fun fetchSoundCloudArtistBrief(
        artistName: String,
        likedIds: Set<String>
    ): ArtistBriefData? = withContext(Dispatchers.IO) {
        val cleanName = artistName.trim()
        if (cleanName.isBlank()) return@withContext null
        var cid = ensureSoundCloudClientId()
        if (cid.isBlank()) {
            kotlinx.coroutines.delay(300L)
            cid = ensureSoundCloudClientId(forceRefresh = true)
        }
        if (cid.isBlank()) return@withContext null

        try {
            val enc = URLEncoder.encode(cleanName, "UTF-8")
            var (code, body) = try {
                httpGet("https://api-v2.soundcloud.com/search/users?q=$enc&client_id=$cid&limit=8")
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                0 to ""
            }
            if (code == 401 || code == 403) {
                cid = ensureSoundCloudClientId(forceRefresh = true)
                if (cid.isNotBlank()) {
                    val retry = httpGet("https://api-v2.soundcloud.com/search/users?q=$enc&client_id=$cid&limit=8")
                    code = retry.first
                    body = retry.second
                }
            }

            var bestUser: JSONObject? = null
            if (code == 200 && body.trimStart().startsWith("{")) {
                val users = JSONObject(body).optJSONArray("collection")
                if (users != null && users.length() > 0) {
                    val qLow = cleanName.lowercase()
                    var bestScore = Long.MIN_VALUE
                    for (i in 0 until users.length()) {
                        val u = users.optJSONObject(i) ?: continue
                        val uId = u.optLong("id", 0L)
                        if (uId <= 0L) continue
                        val username = u.optString("username", "").trim()
                        val fullName = u.optString("full_name", "").trim()
                        val permalink = u.optString("permalink", "").trim()
                        val trackCount = u.optInt("track_count", 0)
                        val followers = u.optLong("followers_count", 0L)
                        val unLow = username.lowercase()
                        val fnLow = fullName.lowercase()
                        val plLow = permalink.lowercase()
                        var score = (followers.coerceAtMost(500_000L) / 2500L) + if (trackCount > 0) 40L else 0L
                        when {
                            unLow == qLow || fnLow == qLow || plLow == qLow -> score += 1000L
                            unLow.contains(qLow) || qLow.contains(unLow) || fnLow.contains(qLow) -> score += 320L
                        }
                        if (score > bestScore) {
                            bestScore = score
                            bestUser = u
                        }
                    }
                }
            }

            if (bestUser != null) {
                val userId = bestUser.optLong("id", 0L)
                val username = bestUser.optString("username", cleanName).ifBlank { cleanName }
                val followers = bestUser.optLong("followers_count", 0L)
                val rawAvatar = bestUser.optString("avatar_url", "")
                val avatar500 = when {
                    rawAvatar.contains("-large.") -> rawAvatar.replace("-large.", "-t500x500.")
                    rawAvatar.contains("-large") -> rawAvatar.replace("-large", "-t500x500")
                    else -> rawAvatar
                }

                val (tCode, tBody) = try {
                    httpGet("https://api-v2.soundcloud.com/users/$userId/tracks?client_id=$cid&limit=45")
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    0 to ""
                }
                val parsedTracks = ArrayList<Pair<Long, TrackItem>>()
                if (tCode == 200 && tBody.trimStart().startsWith("{")) {
                    val col = JSONObject(tBody).optJSONArray("collection")
                    if (col != null) {
                        for (i in 0 until col.length()) {
                            val obj = col.optJSONObject(i) ?: continue
                            val tr = parseSoundCloudTrack(obj, likedIds) ?: continue
                            val plays = obj.optLong("playback_count", 0L)
                            parsedTracks.add(plays to tr)
                        }
                    }
                }
                val sortedTracks = parsedTracks
                    .sortedWith(
                        compareByDescending<Pair<Long, TrackItem>> {
                            it.second.sourceMeta.isNotBlank() && !it.second.sourceMeta.startsWith("SNIP::")
                        }.thenByDescending { it.first }
                    )
                    .map { it.second }

                if (sortedTracks.isNotEmpty()) {
                    return@withContext ArtistBriefData(
                        id = "ext_soundcloud_$userId",
                        name = username,
                        coverUrl = avatar500.ifBlank { sortedTracks.firstOrNull()?.coverUrl.orEmpty() },
                        genres = "SoundCloud",
                        monthlyListeners = followers,
                        likesCount = followers.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                        topTracks = sortedTracks
                    )
                }
            }

            // Fallback stays strictly on SoundCloud — never redirect to Yandex!
            val scTracks = rankTracksForArtistQuery(searchSoundCloud(cleanName, likedIds, limit = 35), cleanName, cleanName)
            ArtistBriefData(
                id = "ext_soundcloud_${cleanName.lowercase()}",
                name = cleanName,
                coverUrl = scTracks.firstOrNull()?.coverUrl.orEmpty(),
                genres = "SoundCloud",
                topTracks = scTracks
            )
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchArtistTopTracks(
        source: MusicSource,
        artist: SearchArtistItem,
        yandexToken: String,
        likedIds: Set<String>
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        if (source == MusicSource.YANDEX && !artist.id.startsWith("ext_") && yandexToken.isNotBlank()) {
            val ym = YandexMusicApi.fetchArtistTracks(yandexToken, artist.id, artist.name, likedIds)
            if (ym.isNotEmpty()) return@withContext ym
        }
        val targetName = artist.name.trim()
        val raw = when (source) {
            MusicSource.SPOTIFY -> searchSpotify(targetName, likedIds, limit = 30)
            MusicSource.SOUNDCLOUD -> searchSoundCloud(targetName, likedIds, limit = 30)
            MusicSource.YOUTUBE -> searchYouTubeMusic(targetName, likedIds, limit = 30)
            MusicSource.VK -> {
                val vkRaw = searchVk(targetName, likedIds, limit = 35)
                val targetLow = targetName.lowercase()
                val exactAuthor = vkRaw.filter { tr ->
                    splitTrackArtists(tr.artist).any { it.equals(targetLow, ignoreCase = true) }
                }
                val others = vkRaw.filterNot { it in exactAuthor }
                exactAuthor + others
            }
            MusicSource.LOCAL -> emptyList()
            MusicSource.YANDEX -> {
                if (yandexToken.isNotBlank()) YandexMusicApi.fetchArtistTracks(yandexToken, artist.id, targetName, likedIds)
                else searchSpotify(targetName, likedIds, limit = 30)
            }
        }
        rankTracksForArtistQuery(raw, targetName, targetName)
    }

    suspend fun search(
        source: MusicSource,
        query: String,
        yandexToken: String,
        likedIds: Set<String>
    ): AllSearchResult = when (source) {
        MusicSource.YANDEX -> YandexMusicApi.searchAll(yandexToken, query, likedIds)
        MusicSource.SOUNDCLOUD -> buildRichExternalSearchResult(source, query, searchSoundCloud(query, likedIds))
        MusicSource.YOUTUBE -> buildRichExternalSearchResult(source, query, searchYouTubeMusic(query, likedIds))
        MusicSource.SPOTIFY -> buildRichExternalSearchResult(source, query, searchSpotify(query, likedIds))
        MusicSource.VK -> buildRichExternalSearchResult(source, query, searchVk(query, likedIds))
        MusicSource.LOCAL -> AllSearchResult()
    }

    /**
     * Ищет лучший трек по строке по цепочке площадок (при переносе из VK/Spotify/списков):
     * перебирает площадки в заданном приоритете и возвращает первый найденный рабочий трек
     * с той площадки, где он реально есть (Яндекс / SoundCloud / YouTube / Spotify / VK).
     */
    suspend fun findBestTrackAcrossSources(
        query: String,
        priorityOrder: List<MusicSource>,
        yandexToken: String,
        likedIds: Set<String>
    ): TrackItem? = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext null
        for (src in priorityOrder.distinct()) {
            if (src == MusicSource.YANDEX && yandexToken.isBlank()) continue
            val cand = try {
                when (src) {
                    MusicSource.YANDEX -> YandexMusicApi.searchAll(yandexToken, clean, likedIds).tracks.firstOrNull()
                    MusicSource.SOUNDCLOUD -> searchSoundCloud(clean, likedIds, limit = 5)
                        .firstOrNull { it.sourceMeta.isNotBlank() }
                        ?: searchSoundCloud(clean, likedIds, limit = 3).firstOrNull()
                    MusicSource.YOUTUBE -> searchYouTubeMusic(clean, likedIds, limit = 4).firstOrNull()
                    MusicSource.SPOTIFY -> searchSpotify(clean, likedIds, limit = 4).firstOrNull()
                    MusicSource.VK -> searchVk(clean, likedIds, limit = 4).firstOrNull()
                    MusicSource.LOCAL -> null
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                null
            }
            if (cand != null) return@withContext cand
        }
        null
    }

    suspend fun fetchYouTubeChart(likedIds: Set<String>): List<TrackItem> =
        withContext(Dispatchers.IO) {
            val out = ArrayList<TrackItem>(32)
            val seen = HashSet<String>()
            fun appendUnique(items: List<TrackItem>) {
                for (tr in items) {
                    val key = normalizeDedupKey(tr)
                    if (seen.add(key)) out.add(tr)
                }
            }
            // 1. Official YouTube Music Charts browse endpoint
            try {
                val payload = JSONObject().apply {
                    put("browseId", "FEmusic_charts")
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20260101.01.00")
                            put("hl", "ru")
                            put("gl", "RU")
                        })
                    })
                }
                val (code, body) = httpPostJson(
                    "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
                    payload.toString(),
                    headers = mapOf("Origin" to "https://music.youtube.com", "Referer" to "https://music.youtube.com/")
                )
                if (code == 200 && body.trimStart().startsWith("{")) {
                    val chartItems = ArrayList<TrackItem>()
                    extractYtMusicItemsFromJson(JSONObject(body), chartItems, likedIds, HashSet())
                    appendUnique(chartItems)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}

            // 2. Fallback / top-up when charts return only 1 or few tracks
            if (out.size < 15) {
                val (q1, q2, q3) = coroutineScope {
                    val a = async(Dispatchers.IO) { searchYouTubeMusic("top hits music", likedIds, 15) }
                    val b = async(Dispatchers.IO) { searchYouTubeMusic("русские хиты", likedIds, 15) }
                    val c = async(Dispatchers.IO) { searchYouTubeMusic("phonk rap hits", likedIds, 15) }
                    Triple(a.await(), b.await(), c.await())
                }
                appendUnique(q1)
                appendUnique(q2)
                appendUnique(q3)
            }
            out.take(30)
        }

    suspend fun fetchChart(
        source: MusicSource,
        yandexToken: String,
        likedIds: Set<String>
    ): List<TrackItem> = when (source) {
        MusicSource.YANDEX -> YandexMusicApi.fetchChartTracks(yandexToken, likedIds)
        MusicSource.SOUNDCLOUD -> fetchSoundCloudChart(likedIds)
        MusicSource.YOUTUBE -> fetchYouTubeChart(likedIds)
        MusicSource.SPOTIFY -> fetchSpotifyChart(likedIds)
        MusicSource.VK -> fetchVkChart(likedIds)
        MusicSource.LOCAL -> emptyList()
    }

    private fun stationToSearchMood(stationId: String): Pair<String, String> = when {
        stationId.contains("phonk") -> "phonk" to "Electronic"
        stationId.contains("hiphop") || stationId.contains("rap") -> "russian rap hip hop" to "Hip-Hop/Rap"
        stationId.contains("rock") -> "rock alternative" to "Rock"
        stationId.contains("pop") -> "pop hits" to "Pop"
        stationId.contains("electronic") -> "electronic bass" to "Electronic"
        stationId.contains("calm") || stationId.contains("chill") -> "chill lofi ambient" to "Ambient"
        stationId.contains("driving") -> "russian driving music" to "Electronic"
        stationId.contains("workout") || stationId.contains("energetic") -> "workout gym phonk" to "Electronic"
        else -> "popular music mix" to ""
    }

    private fun isRecentlyServedInWave(track: TrackItem): Boolean {
        val dKey = normalizeDedupKey(track)
        synchronized(waveRecentRing) {
            return waveRecentRing.contains("id:${track.id}") ||
                (dKey.length > 3 && waveRecentRing.contains("k:$dKey"))
        }
    }

    private fun rememberServedWaveBatch(tracks: List<TrackItem>) {
        if (tracks.isEmpty()) return
        var snapshotToSave: String? = null
        synchronized(waveRecentRing) {
            for (tr in tracks) {
                if (tr.isDemo) continue
                val idEntry = "id:${tr.id}"
                waveRecentRing.remove(idEntry)
                waveRecentRing.add(idEntry)
                val dKey = normalizeDedupKey(tr)
                if (dKey.length > 3) {
                    val kEntry = "k:$dKey"
                    waveRecentRing.remove(kEntry)
                    waveRecentRing.add(kEntry)
                }
            }
            while (waveRecentRing.size > MAX_WAVE_RECENT_RING * 2) {
                val it = waveRecentRing.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                } else break
            }
            snapshotToSave = waveRecentRing.joinToString("\n")
        }
        if (snapshotToSave != null) {
            try {
                routerPrefs?.edit()?.putString("wave_recent_ring_v1", snapshotToSave)?.apply()
            } catch (_: Exception) {}
        }
    }

    /**
     * Фильтрует батч «Моей волны» от повторов между запусками и ограничивает до 2 треков одного артиста за раз.
     * Если вся библиотека маленькая и свежих треков < 6 — мягко добирает самые старые из памяти в перемешанном порядке.
     */
    private fun filterAndDiversifyWaveBatch(
        candidates: List<TrackItem>,
        excludeIds: Set<String>,
        maxPerArtist: Int = 2,
        targetSize: Int = 26
    ): List<TrackItem> {
        if (candidates.isEmpty()) return emptyList()
        val seenIds = HashSet<String>(excludeIds)
        val seenKeys = HashSet<String>()
        val fresh = ArrayList<TrackItem>()
        val agedBackup = ArrayList<TrackItem>()

        for (tr in candidates) {
            if (tr.isDemo || !isReasonableSongDuration(tr.durationMs)) continue
            if (!seenIds.add(tr.id)) continue
            val dk = normalizeDedupKey(tr)
            if (dk.length > 3 && !seenKeys.add(dk)) continue
            if (!isRecentlyServedInWave(tr)) {
                fresh.add(tr)
            } else {
                agedBackup.add(tr)
            }
        }

        val artistCounts = HashMap<String, Int>()
        val selected = ArrayList<TrackItem>(targetSize)

        fun appendFromPool(pool: List<TrackItem>, enforceArtistCap: Boolean) {
            for (tr in pool) {
                if (selected.size >= targetSize) break
                val mainArt = tr.artist.substringBefore(",").trim().lowercase()
                val curCnt = if (mainArt.isNotBlank()) (artistCounts[mainArt] ?: 0) else 0
                if (enforceArtistCap && mainArt.isNotBlank() && curCnt >= maxPerArtist) continue
                selected.add(tr)
                if (mainArt.isNotBlank()) artistCounts[mainArt] = curCnt + 1
            }
        }

        appendFromPool(fresh, enforceArtistCap = true)
        if (selected.size < 8 && agedBackup.isNotEmpty()) {
            appendFromPool(agedBackup.shuffled(), enforceArtistCap = true)
        }
        if (selected.size < 5) {
            val pickedIds = selected.map { it.id }.toHashSet()
            appendFromPool((fresh + agedBackup.shuffled()).filter { it.id !in pickedIds }, enforceArtistCap = false)
        }

        val diversified = interleaveByArtist(selected)
        rememberServedWaveBatch(diversified.take(14))
        return diversified
    }

    /**
     * Стратифицированная выборка сидов из лайков со сдвигом курсора:
     * каждый новый запуск «Моей волны» берёт ДРУГУЮ тройку любимых треков (свежий лайк + середина + старая классика)!
     */
    private fun pickRotatedStratifiedSeeds(pool: List<TrackItem>, count: Int = 3): List<TrackItem> {
        val clean = pool.filter { !it.isDemo }
        if (clean.size <= count) return clean.shuffled()
        val cursor = (waveSeedRotationCursor.getAndIncrement() and 0x7FFFFFFF)
        val out = ArrayList<TrackItem>(count)
        val bandSize = maxOf(1, clean.size / count)
        for (b in 0 until count) {
            val bandStart = (b * bandSize).coerceAtMost(clean.lastIndex)
            val bandEnd = if (b == count - 1) clean.size else minOf(clean.size, bandStart + bandSize)
            val span = maxOf(1, bandEnd - bandStart)
            val idx = bandStart + ((cursor * 7 + b * 13 + kotlin.random.Random.nextInt(span)) % span)
            val picked = clean[idx]
            if (out.none { it.id == picked.id }) out.add(picked)
        }
        return out
    }

    private val cyrillicWaveRegex = Regex("[а-яА-ЯёЁ]")
    private val instrumentalWaveRegex = Regex(
        "(?i)\\b(instrumental|beat|type beat|lofi|lo-fi|ambient|ost|soundtrack|piano|synthwave|drift phonk|orchestra|minus|минус|инструментал|мелодия|без слов)\\b"
    )

    private fun matchesWaveLanguageStrict(track: TrackItem, lang: WaveLanguage?): Boolean {
        if (lang == null) return true
        val hasCyr = cyrillicWaveRegex.containsMatchIn(track.artist) || cyrillicWaveRegex.containsMatchIn(track.title)
        return when (lang) {
            WaveLanguage.RUSSIAN -> hasCyr
            WaveLanguage.FOREIGN -> !hasCyr
            WaveLanguage.WITHOUT_WORDS ->
                instrumentalWaveRegex.containsMatchIn(track.title) || instrumentalWaveRegex.containsMatchIn(track.artist)
        }
    }

    internal fun matchesWaveMoodScore(track: TrackItem, mood: WaveMood?): Int {
        if (mood == null) return 0
        val hay = "${track.title} ${track.artist} ${track.albumTitle} ${track.sourceMeta}".lowercase()
        val (pos, neg) = when (mood) {
            WaveMood.DRIVE -> listOf("phonk", "фонк", "drift", "дрифт", "bass", "бас", "hard", "brazil", "slowed", "trap", "metal", "remix", "rage", "хард") to
                listOf("lullaby", "колыбель", "sleep", "ambient", "meditation", "piano solo")
            WaveMood.ACTIVE -> listOf("workout", "energy", "power", "club", "dance", "edm", "house", "techno", "upbeat", "gym", "энерг", "драйв", "хит", "танц") to
                listOf("sleep", "lullaby", "ambient", "meditation", "груст")
            WaveMood.FUN -> listOf("party", "summer", "happy", "funk", "disco", "pop", "vibe", "groove", "лето", "весел", "тусов", "вайб") to
                listOf("sad", "depress", "cry", "груст", "боль", "тоска")
            WaveMood.CALM -> listOf("chill", "lofi", "lo-fi", "ambient", "acoustic", "piano", "soft", "relax", "study", "спокой", "чилл", "акуст", "атмосф") to
                listOf("phonk", "hardstyle", "metal", "deathcore", "rage", "фонк", "хард")
            WaveMood.SAD -> listOf("sad", "cry", "tears", "alone", "broken", "night", "rain", "melanchol", "heartbreak", "груст", "боль", "ночь", "дождь", "лирик", "один", "слез") to
                listOf("party", "happy", "club", "весел", "тусов")
        }
        var score = 0
        if (pos.any { hay.contains(it) }) score += 36
        if (neg.any { hay.contains(it) }) score -= 32
        return score
    }

    internal fun buildTunedQuery(defaultMoodQuery: String, tuning: WaveTuningConfig?): String {
        val cleanDefault = defaultMoodQuery.trim()
        if (tuning == null) return cleanDefault
        val stationContext = cleanDefault
            .takeIf { it.isNotBlank() && !it.equals("popular music mix", ignoreCase = true) }
            .orEmpty()
        val lang = tuning.language
        val base = if (lang == WaveLanguage.WITHOUT_WORDS) {
            val moodInst = when (tuning.mood) {
                WaveMood.DRIVE, WaveMood.ACTIVE -> "drift phonk instrumental beat"
                WaveMood.CALM -> "chill ambient lofi instrumental"
                WaveMood.SAD -> "sad piano ambient instrumental"
                WaveMood.FUN -> "upbeat synthwave electronic instrumental"
                null -> "lofi ambient instrumental beat"
            }
            if (stationContext.isNotBlank() && !moodInst.contains(stationContext, ignoreCase = true)) {
                "$stationContext $moodInst"
            } else moodInst
        } else {
            val axisBase = when (lang) {
                WaveLanguage.RUSSIAN -> tuning.mood?.searchHintRu ?: "русские хиты тренды"
                WaveLanguage.FOREIGN -> tuning.mood?.searchHintEn ?: "global hits trending music"
                WaveLanguage.WITHOUT_WORDS -> ""
                null -> tuning.mood?.let { "${it.searchHintRu} ${it.searchHintEn}" } ?: ""
            }
            when {
                stationContext.isNotBlank() && axisBase.isNotBlank() ->
                    if (axisBase.contains(stationContext, ignoreCase = true)) axisBase else "$stationContext $axisBase"
                axisBase.isNotBlank() -> axisBase
                else -> cleanDefault
            }
        }
        return when (tuning.character) {
            WaveCharacter.POPULAR -> if (lang == WaveLanguage.RUSSIAN) "$base топ чарт" else "$base top hits"
            WaveCharacter.UNKNOWN -> if (lang == WaveLanguage.RUSSIAN) "$base новые релизы андеграунд" else "$base underground fresh"
            else -> base
        }.trim()
    }

    internal fun applyWaveTuningToPool(
        rawCandidates: List<TrackItem>,
        likedTracks: List<TrackItem>,
        likedIds: Set<String>,
        excludeIds: Set<String>,
        tuning: WaveTuningConfig?
    ): List<TrackItem> {
        val disliked = tuning?.dislikedIds.orEmpty()
        val cooldown = tuning?.cooldownArtists.orEmpty()
        var pool = rawCandidates.filter { tr ->
            !tr.isDemo &&
                tr.id !in disliked &&
                tr.id.substringBefore(":") !in disliked &&
                isReasonableSongDuration(tr.durationMs)
        }

        val lang = tuning?.language
        if (lang != null) {
            val langFiltered = pool.filter { matchesWaveLanguageStrict(it, lang) }
            if (lang == WaveLanguage.WITHOUT_WORDS) {
                pool = if (langFiltered.size >= 4) langFiltered else pool.sortedByDescending { matchesWaveLanguageStrict(it, lang) }
            } else if (langFiltered.isNotEmpty()) {
                pool = langFiltered
            }
        }

        val mood = tuning?.mood
        if (mood != null) {
            pool = pool.sortedByDescending { matchesWaveMoodScore(it, mood) }
        }

        when (tuning?.character) {
            WaveCharacter.UNKNOWN -> {
                val unknownOnly = pool.filter { tr ->
                    !tr.liked && tr.id.substringBefore(":") !in likedIds
                }
                if (unknownOnly.size >= 3) pool = unknownOnly
            }
            WaveCharacter.FAVORITE -> {
                val favMatching = likedTracks.filter { tr ->
                    !tr.isDemo &&
                        tr.id !in excludeIds &&
                        tr.id !in disliked &&
                        tr.id.substringBefore(":") !in disliked &&
                        matchesWaveLanguageStrict(tr, lang) &&
                        !isRecentlyServedInWave(tr)
                }.shuffled()
                    .let { list -> if (mood != null) list.sortedByDescending { matchesWaveMoodScore(it, mood) } else list }
                    .take(12)
                val combined = ArrayList<TrackItem>(favMatching.size + pool.size)
                var fi = 0
                var pi = 0
                while (fi < favMatching.size || pi < pool.size) {
                    if (fi < favMatching.size) combined.add(favMatching[fi++])
                    if (fi < favMatching.size) combined.add(favMatching[fi++])
                    if (pi < pool.size) combined.add(pool[pi++])
                }
                pool = combined
            }
            else -> {}
        }

        if (cooldown.isNotEmpty()) {
            val normal = ArrayList<TrackItem>()
            val cooled = ArrayList<TrackItem>()
            for (tr in pool) {
                val arts = splitArtistsLower(tr.artist)
                if (arts.any { it in cooldown }) cooled.add(tr) else normal.add(tr)
            }
            pool = normal + cooled
        }
        return pool
    }

    suspend fun fetchWaveOrRadio(
        source: MusicSource,
        stationId: String,
        seedTrack: TrackItem?,
        yandexToken: String,
        likedIds: Set<String>,
        queueLastTrackId: String = "",
        likedTracks: List<TrackItem> = emptyList(),
        excludeIds: Set<String> = emptySet(),
        tuning: WaveTuningConfig? = null,
        perSourceTimeoutMs: Long = 3200L
    ): WaveFetchResult = withContext(Dispatchers.IO) {
        val langMatchedLikes = if (tuning?.language != null) {
            likedTracks.filter { matchesWaveLanguageStrict(it, tuning.language) }.ifEmpty { likedTracks }
        } else likedTracks
        val rotatedLikes = pickRotatedStratifiedSeeds(langMatchedLikes, count = 3)
        val effectiveYmStation = when {
            stationId != "user:onyourwave" -> stationId
            tuning?.mood == WaveMood.DRIVE -> "genre:phonk"
            else -> "user:onyourwave"
        }

        if (source == MusicSource.YANDEX && yandexToken.isNotBlank()) {
            val (primary, extraRotor) = coroutineScope {
                val pDef = async {
                    withTimeoutOrNull(perSourceTimeoutMs) {
                        YandexMusicApi.fetchWaveTracksWithMeta(
                            token = yandexToken,
                            stationId = effectiveYmStation,
                            likedIds = likedIds,
                            queueLastTrackId = queueLastTrackId,
                            tuning = tuning
                        )
                    } ?: WaveFetchResult(emptyList())
                }
                val rDef = async {
                    if (effectiveYmStation != "user:onyourwave" && tuning != null) {
                        withTimeoutOrNull(perSourceTimeoutMs) {
                            YandexMusicApi.fetchWaveTracksWithMeta(yandexToken, "user:onyourwave", likedIds, queueLastTrackId, tuning).tracks
                        }.orEmpty()
                    } else emptyList()
                }
                pDef.await() to rDef.await()
            }
            val freshPrimaryCount = primary.tracks.count { it.id !in excludeIds && !isRecentlyServedInWave(it) }
            val extraSeedTracks = if (freshPrimaryCount < 5 && tuning?.character != WaveCharacter.POPULAR) {
                val ymSeed = rotatedLikes.firstOrNull { it.source == MusicSource.YANDEX }
                if (ymSeed != null) {
                    val pid = ymSeed.id.substringBefore(":")
                    withTimeoutOrNull(2200L) {
                        try {
                            YandexMusicApi.fetchWaveTracksWithMeta(yandexToken, "track:$pid", likedIds, pid, tuning = tuning).tracks
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                    }.orEmpty()
                } else emptyList()
            } else emptyList()

            val tunedCandidates = applyWaveTuningToPool(
                rawCandidates = primary.tracks + extraRotor + extraSeedTracks,
                likedTracks = likedTracks,
                likedIds = likedIds,
                excludeIds = excludeIds,
                tuning = tuning
            )

            val mergedYm = filterAndDiversifyWaveBatch(
                candidates = tunedCandidates,
                excludeIds = excludeIds,
                maxPerArtist = 1,
                targetSize = 22
            ).ifEmpty { tunedCandidates.take(20) }.ifEmpty { primary.tracks }

            return@withContext WaveFetchResult(
                tracks = mergedYm,
                batchId = primary.batchId,
                lastTrackId = mergedYm.lastOrNull()?.id ?: primary.lastTrackId
            )
        }

        val (rawMoodQuery, _) = stationToSearchMood(stationId)
        val moodQuery = buildTunedQuery(rawMoodQuery, tuning)
        val hasExplicitTuning = tuning != null && (tuning.mood != null || tuning.language != null || tuning.character != null)
        val effectiveSource = if (source == MusicSource.YANDEX) MusicSource.SOUNDCLOUD else source

        val (tracks, extraMoodPool) = coroutineScope {
            val moodJob = async {
                if (!hasExplicitTuning) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    when (effectiveSource) {
                        MusicSource.SOUNDCLOUD -> searchSoundCloud(moodQuery, likedIds, 22).filter { it.sourceMeta.isNotBlank() }
                        MusicSource.YOUTUBE -> searchYouTubeMusic(moodQuery, likedIds, 20)
                        MusicSource.SPOTIFY -> searchSpotify(moodQuery, likedIds, 18)
                        MusicSource.VK -> searchVk(moodQuery, likedIds, 18)
                        else -> emptyList()
                    }
                }.orEmpty()
            }

            val seedJob = async {
                when (effectiveSource) {
                    MusicSource.SOUNDCLOUD -> {
                        val scSeeds = buildList {
                            rotatedLikes.filter { it.source == MusicSource.SOUNDCLOUD }.forEach { add(it) }
                            if (isEmpty() && seedTrack?.source == MusicSource.SOUNDCLOUD && !seedTrack.isDemo) add(seedTrack)
                        }.take(2)

                        val out = ArrayList<TrackItem>()
                        coroutineScope {
                            val relJobs = scSeeds.map { s ->
                                async {
                                    withTimeoutOrNull(perSourceTimeoutMs) {
                                        fetchSoundCloudRelated(s.id, likedIds).filter { it.sourceMeta.isNotBlank() }
                                    }.orEmpty()
                                }
                            }
                            val artJobs = if (stationId == "user:onyourwave") {
                                rotatedLikes.take(2).map { lk ->
                                    async {
                                        withTimeoutOrNull(perSourceTimeoutMs) {
                                            val art = lk.artist.substringBefore(",").trim()
                                            if (art.length >= 2) {
                                                val found = searchSoundCloud(art, likedIds, 10).filter { it.sourceMeta.isNotBlank() }
                                                val rel = found.randomOrNull()?.let {
                                                    fetchSoundCloudRelated(it.id, likedIds).filter { r -> r.sourceMeta.isNotBlank() }
                                                }.orEmpty()
                                                rel + found.shuffled().take(5)
                                            } else emptyList()
                                        }.orEmpty()
                                    }
                                }
                            } else emptyList()
                            relJobs.awaitAll().forEach { out.addAll(it.shuffled()) }
                            artJobs.awaitAll().forEach { out.addAll(it) }
                        }
                        if (out.isEmpty()) {
                            out.addAll(
                                withTimeoutOrNull(perSourceTimeoutMs) {
                                    if (stationId == "user:onyourwave" && !hasExplicitTuning) fetchSoundCloudChart(likedIds).shuffled()
                                    else searchSoundCloud(moodQuery, likedIds, 28).shuffled()
                                }.orEmpty()
                            )
                        }
                        out
                    }
                    MusicSource.YOUTUBE -> {
                        val ytSeeds = buildList {
                            rotatedLikes.filter { it.source == MusicSource.YOUTUBE }.forEach { add(it) }
                            if (isEmpty() && seedTrack?.source == MusicSource.YOUTUBE && !seedTrack.isDemo) add(seedTrack)
                        }.take(2)

                        val out = ArrayList<TrackItem>()
                        coroutineScope {
                            val radioJobs = ytSeeds.map { s ->
                                async {
                                    withTimeoutOrNull(perSourceTimeoutMs) {
                                        fetchYouTubeRadio(s.sourceMeta.ifBlank { s.id }, likedIds)
                                    }.orEmpty()
                                }
                            }
                            val likedJobs = if (stationId == "user:onyourwave") {
                                rotatedLikes.take(2).map { lk ->
                                    async {
                                        withTimeoutOrNull(perSourceTimeoutMs) {
                                            val q = "${lk.artist.substringBefore(",").trim()} ${lk.title}".trim()
                                            val found = if (q.length >= 2) searchYouTubeMusic(q, likedIds, 5) else emptyList()
                                            val pick = found.firstOrNull()
                                            if (pick != null) fetchYouTubeRadio(pick.sourceMeta.ifBlank { pick.id }, likedIds) else emptyList()
                                        }.orEmpty()
                                    }
                                }
                            } else emptyList()
                            radioJobs.awaitAll().forEach { out.addAll(it.shuffled()) }
                            likedJobs.awaitAll().forEach { out.addAll(it.shuffled()) }
                        }
                        if (out.isEmpty()) {
                            out.addAll(
                                withTimeoutOrNull(perSourceTimeoutMs) {
                                    searchYouTubeMusic(moodQuery, likedIds, 28).shuffled()
                                }.orEmpty()
                            )
                        }
                        out
                    }
                    MusicSource.SPOTIFY -> {
                        val out = ArrayList<TrackItem>()
                        if (stationId == "user:onyourwave" && rotatedLikes.isNotEmpty()) {
                            coroutineScope {
                                rotatedLikes.map { lk ->
                                    async {
                                        withTimeoutOrNull(perSourceTimeoutMs) {
                                            val art = lk.artist.substringBefore(",").trim()
                                            if (art.length >= 2) searchSpotify(art, likedIds, 12).shuffled() else emptyList()
                                        }.orEmpty()
                                    }
                                }.awaitAll().forEach { out.addAll(it) }
                            }
                        }
                        if (out.size < 10) {
                            val extra = withTimeoutOrNull(perSourceTimeoutMs) {
                                if (stationId == "user:onyourwave" && !hasExplicitTuning) fetchSpotifyChart(likedIds)
                                else searchSpotify(moodQuery, likedIds, 25)
                            }.orEmpty()
                            out.addAll(extra.shuffled())
                        }
                        out
                    }
                    MusicSource.VK -> {
                        val out = ArrayList<TrackItem>()
                        if (stationId == "user:onyourwave" && rotatedLikes.isNotEmpty()) {
                            coroutineScope {
                                rotatedLikes.map { lk ->
                                    async {
                                        withTimeoutOrNull(perSourceTimeoutMs) {
                                            val art = lk.artist.substringBefore(",").trim()
                                            if (art.length >= 2) searchVk(art, likedIds, 12).shuffled() else emptyList()
                                        }.orEmpty()
                                    }
                                }.awaitAll().forEach { out.addAll(it) }
                            }
                        }
                        if (out.size < 10) {
                            val extra = withTimeoutOrNull(perSourceTimeoutMs) {
                                if (stationId == "user:onyourwave" && !hasExplicitTuning) fetchVkChart(likedIds)
                                else searchVk(moodQuery, likedIds, 25)
                            }.orEmpty()
                            out.addAll(extra.shuffled())
                        }
                        out
                    }
                    MusicSource.YANDEX, MusicSource.LOCAL -> emptyList<TrackItem>()
                }
            }

            seedJob.await() to moodJob.await()
        }

        val tunedPool = applyWaveTuningToPool(
            rawCandidates = (extraMoodPool + tracks).shuffled(),
            likedTracks = likedTracks,
            likedIds = likedIds,
            excludeIds = excludeIds,
            tuning = tuning
        )

        val diversified = filterAndDiversifyWaveBatch(
            candidates = tunedPool,
            excludeIds = excludeIds,
            maxPerArtist = 1,
            targetSize = 26
        ).ifEmpty {
            filterAndDiversifyWaveBatch(tracks.shuffled(), excludeIds, maxPerArtist = 2, targetSize = 22)
        }
        WaveFetchResult(
            tracks = diversified,
            lastTrackId = diversified.lastOrNull()?.id.orEmpty()
        )
    }

    /**
     * Разрешает прямой аудиопоток для трека из любого источника + Умный Fallback:
     * если родной источник не отдал поток (нет подписки/токена, трек изъят, DRM-поток или аудио-CDN недоступен без VPN) —
     * автоматически находит этот же трек на доступных площадках (Яндекс Музыка / SoundCloud / Audius / YouTube) и отдаёт рабочий поток!
     */
    suspend fun resolveStreamUrlWithFallback(
        track: TrackItem,
        quality: StreamQuality,
        yandexToken: String,
        forceFallback: Boolean = false,
        prewarm: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        if (!forceFallback) {
            peekCachedStreamUrl(track, quality)?.let { cached ->
                if (prewarm && track.source != MusicSource.YANDEX) {
                    com.zmusic.mobile.player.BypassChunkedDataSource.prewarmUrlAsync(cached)
                }
                return@withContext cached
            }

            // 1. Пробуем родной источник трека (для Spotify и VK сразу резолвим полный поток через Яндекс / YouTube / SoundCloud)
            val skipNativeDueToCooldown = (track.source == MusicSource.SOUNDCLOUD || track.source == MusicSource.YOUTUBE) &&
                isSourceInCooldown(track.source) && yandexToken.isNotBlank()
            val nativeUrl = if (skipNativeDueToCooldown) {
                null
            } else when (track.source) {
                MusicSource.YANDEX -> {
                    if (yandexToken.isNotBlank()) {
                        YandexMusicApi.resolveDirectStreamUrl(yandexToken, track.id, quality)
                    } else null
                }
                MusicSource.SOUNDCLOUD -> {
                    val isSnipOnly = track.sourceMeta.startsWith("SNIP::")
                    val u = withTimeoutOrNull(6_000L) { resolveSoundCloudStream(track, prewarm = prewarm) }
                    if (!isSnipOnly) {
                        recordSourceOutcome(MusicSource.SOUNDCLOUD, !u.isNullOrBlank())
                    }
                    u
                }
                MusicSource.YOUTUBE -> {
                    val u = withTimeoutOrNull(9_000L) {
                        resolveYouTubeStream(track.sourceMeta.ifBlank { track.id }, quality, prewarm = prewarm)
                    }
                    recordSourceOutcome(MusicSource.YOUTUBE, !u.isNullOrBlank())
                    u
                }
                MusicSource.LOCAL -> track.sourceMeta.takeIf {
                    it.startsWith("content://") || it.startsWith("file://") || it.startsWith("/")
                }
                MusicSource.SPOTIFY, MusicSource.VK -> null
            }
            if (!nativeUrl.isNullOrBlank()) {
                if (track.source != MusicSource.YANDEX) {
                    putCachedStreamUrl(track.id, quality, nativeUrl)
                }
                return@withContext nativeUrl
            }
        }

        // 2. Умный кросс-платформенный резолвер / Fallback (полные треки с проверкой совпадения длительности, без 30-сек SNIP и часовых DJ-сетов!)
        val mainArtist = track.artist.substringBefore(",").substringBefore(" feat").trim()
        val fallbackQuery = "$mainArtist ${track.title}".trim()
        if (fallbackQuery.length < 2) return@withContext null

        // 2. Параллельный 3-сторонний поиск: Яндекс Плюс + YouTube Music + SoundCloud стартуют одновременно!
        //    При совпадении в Яндексе (minScore = 135) отдаём его сразу и отменяем остальные; если нет — YT/SC уже готовы (0 мс ожидания!).
        val useYm = yandexToken.isNotBlank() && track.source != MusicSource.YANDEX
        val allowSc = (!forceFallback || track.source != MusicSource.SOUNDCLOUD) && !isSourceInCooldown(MusicSource.SOUNDCLOUD)
        val allowYt = (!forceFallback || track.source != MusicSource.YOUTUBE) && !isSourceInCooldown(MusicSource.YOUTUBE)
        val (ymHitUrl, ytCandidates, scCandidates) = coroutineScope {
            val ymJob = async(Dispatchers.IO) {
                if (useYm) YandexMusicApi.searchAll(yandexToken, fallbackQuery, emptySet()).tracks else emptyList()
            }
            val ytJob = async(Dispatchers.IO) {
                if (allowYt) withTimeoutOrNull(3_800L) {
                    searchYouTubeMusic(fallbackQuery, emptySet(), limit = 5)
                }.orEmpty() else emptyList()
            }
            val scJob = async(Dispatchers.IO) {
                if (allowSc) withTimeoutOrNull(3_800L) {
                    searchSoundCloud(fallbackQuery, emptySet(), limit = 6)
                        .filter { it.sourceMeta.isNotBlank() && !it.sourceMeta.startsWith("SNIP::") }
                }.orEmpty() else emptyList()
            }
            if (useYm) {
                val ymMatches = ymJob.await()
                val bestYm = pickBestMatchingCandidate(track, ymMatches, minScore = 135)
                if (bestYm != null) {
                    val ymUrl = YandexMusicApi.resolveDirectStreamUrl(yandexToken, bestYm.id, quality)
                    if (!ymUrl.isNullOrBlank()) {
                        ytJob.cancel()
                        scJob.cancel()
                        return@coroutineScope Triple(ymUrl, emptyList(), emptyList())
                    }
                }
            }
            Triple(null, ytJob.await(), scJob.await())
        }
        if (!ymHitUrl.isNullOrBlank()) {
            putCachedStreamUrl(track.id, quality, ymHitUrl)
            return@withContext ymHitUrl
        }

        val scoredOpen = (ytCandidates + scCandidates).map { it to scoreFallbackCandidate(track, it) }
        val strongOpen = scoredOpen.filter { it.second >= 115 }
        val bestOpenCandidates = (if (strongOpen.isNotEmpty()) strongOpen else scoredOpen.filter { it.second >= 70 })
            .sortedByDescending { it.second }
            .map { it.first }
            .take(3)

        if (bestOpenCandidates.size >= 2 && bestOpenCandidates[0].source != bestOpenCandidates[1].source) {
            val hedgedWinner = coroutineScope {
                val winner = CompletableDeferred<String?>()
                val remaining = AtomicInteger(2)
                val firstCand = bestOpenCandidates[0]
                val secondCand = bestOpenCandidates[1]
                val firstDoneNull = CompletableDeferred<Unit>()
                val firstJob = launch(Dispatchers.IO) {
                    val u = resolveOpenFallbackCandidate(firstCand, quality, prewarm)
                    if (!u.isNullOrBlank()) {
                        winner.complete(u)
                    } else {
                        firstDoneNull.complete(Unit)
                        if (remaining.decrementAndGet() == 0) {
                            winner.complete(null)
                        }
                    }
                }
                val secondJob = launch(Dispatchers.IO) {
                    withTimeoutOrNull(320L) { firstDoneNull.await() }
                    if (winner.isCompleted) return@launch
                    val u = resolveOpenFallbackCandidate(secondCand, quality, prewarm)
                    if (!u.isNullOrBlank()) {
                        winner.complete(u)
                    } else if (remaining.decrementAndGet() == 0) {
                        winner.complete(null)
                    }
                }
                val picked = winner.await()
                firstJob.cancel()
                secondJob.cancel()
                picked
            }
            if (!hedgedWinner.isNullOrBlank()) {
                putCachedStreamUrl(track.id, quality, hedgedWinner)
                return@withContext hedgedWinner
            }
            val thirdCand = bestOpenCandidates.getOrNull(2)
            if (thirdCand != null) {
                val thirdUrl = resolveOpenFallbackCandidate(thirdCand, quality, prewarm)
                if (!thirdUrl.isNullOrBlank()) {
                    putCachedStreamUrl(track.id, quality, thirdUrl)
                    return@withContext thirdUrl
                }
            }
        } else {
            for (cand in bestOpenCandidates) {
                val url = resolveOpenFallbackCandidate(cand, quality, prewarm)
                if (!url.isNullOrBlank()) {
                    putCachedStreamUrl(track.id, quality, url)
                    return@withContext url
                }
            }
        }

        // 3. Крайний резерв: если трек существует только в виде SoundCloud SNIP-превью — отдаём хотя бы его вместо тишины
        if (track.source == MusicSource.SOUNDCLOUD && track.sourceMeta.startsWith("SNIP::") && !forceFallback) {
            val snipUrl = resolveSoundCloudStream(track, prewarm = prewarm, allowSnippedStub = true)
            if (!snipUrl.isNullOrBlank()) {
                putCachedStreamUrl(track.id, quality, snipUrl)
                return@withContext snipUrl
            }
        }
        null
    }

    private suspend fun resolveOpenFallbackCandidate(
        cand: TrackItem,
        quality: StreamQuality,
        prewarm: Boolean
    ): String? = when (cand.source) {
        MusicSource.YOUTUBE -> {
            val u = withTimeoutOrNull(7_500L) {
                resolveYouTubeStream(cand.sourceMeta.ifBlank { cand.id }, quality, prewarm = prewarm)
            }
            recordSourceOutcome(MusicSource.YOUTUBE, !u.isNullOrBlank())
            u
        }
        MusicSource.SOUNDCLOUD -> {
            val u = withTimeoutOrNull(5_000L) {
                resolveSoundCloudStream(cand, prewarm = prewarm, allowSnippedStub = false)
            }
            recordSourceOutcome(MusicSource.SOUNDCLOUD, !u.isNullOrBlank())
            u
        }
        else -> null
    }

    internal fun pickBestMatchingCandidate(
        target: TrackItem,
        candidates: List<TrackItem>,
        minScore: Int = 135
    ): TrackItem? {
        if (candidates.isEmpty()) return null
        val best = candidates.map { it to scoreFallbackCandidate(target, it) }.maxByOrNull { it.second } ?: return null
        return if (best.second >= minScore) best.first else null
    }

    private fun scoreFallbackCandidate(target: TrackItem, cand: TrackItem): Int {
        var score = 100
        val tTitle = target.title.lowercase().trim()
        val cTitle = cand.title.lowercase().trim()
        val tArtist = target.artist.lowercase().substringBefore(",").trim()
        val cArtist = cand.artist.lowercase().trim()

        if (cTitle == tTitle) score += 45
        else if (cTitle.contains(tTitle) || tTitle.contains(cTitle)) score += 25

        if (tArtist.length >= 2 && (cArtist.contains(tArtist) || cTitle.contains(tArtist))) {
            score += 35
        }

        // Штрафуем нежелательные ремиксы/караоке/slowed, если пользователь не искал их явно
        for (noise in listOf("karaoke", "instrumental", "cover", "tribute", "8d audio", "nightcore")) {
            if (cTitle.contains(noise) && !tTitle.contains(noise)) score -= 45
        }
        for (mod in listOf("slowed", "sped up", "speed up", "live")) {
            if (cTitle.contains(mod) && !tTitle.contains(mod)) score -= 25
        }

        // Проверка совпадения длительности (отсекает 30-сек превью и часовые DJ-миксы!)
        if (target.durationMs > 35_000L && cand.durationMs > 0L) {
            val diffSec = kotlin.math.abs(target.durationMs - cand.durationMs) / 1000L
            score += when {
                diffSec <= 4L -> 45
                diffSec <= 12L -> 25
                diffSec <= 25L -> 5
                diffSec <= 55L -> -25
                else -> -90
            }
        } else if (cand.durationMs > 12 * 60_000L && target.durationMs in 1..480_000L) {
            score -= 120
        }
        if (cand.source == MusicSource.SOUNDCLOUD && cand.sourceMeta.startsWith("SNIP::")) {
            score -= 150
        }
        return score
    }

    // ============================================================================================
    // 4. КРОСС-ПЛАТФОРМЕННЫЙ ДВИЖОК РЕКОМЕНДАЦИЙ (Яндекс + SoundCloud + YouTube + Audius)
    // ============================================================================================

    private fun normalizeDedupKey(track: TrackItem): String {
        val cleanArtist = track.artist.lowercase()
            .substringBefore(",")
            .substringBefore(" feat")
            .substringBefore(" ft.")
            .replace(Regex("""[^a-zа-я0-9]"""), "")
        val cleanTitle = track.title.lowercase()
            .replace(Regex("""[\(\[].*?[\)\]]"""), "")
            .replace(Regex("""[^a-zа-я0-9]"""), "")
        return "$cleanArtist|$cleanTitle"
    }

    private fun splitArtistsLower(artistStr: String): List<String> {
        return artistStr
            .split(Regex("""[,&]|(?i)\s+(?:feat\.?|ft\.?|x|×)\s+"""))
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 && it != "soundcloud artist" && it != "youtube music" && it != "audius artist" }
    }

    private fun isReasonableSongDuration(durMs: Long): Boolean {
        // Отсеиваем короткие сниппеты/скиты (< 45с) и часовые миксы (> 10 мин); 0 = неизвестно (пропускаем)
        return durMs == 0L || durMs in 45_000L..600_000L
    }

    private fun interleaveByArtist(tracks: List<TrackItem>): List<TrackItem> {
        if (tracks.size <= 2) return tracks
        val remaining = ArrayList(tracks)
        val result = ArrayList<TrackItem>(tracks.size)
        var lastArtist = ""
        while (remaining.isNotEmpty()) {
            val pickIdx = remaining.indexOfFirst { tr ->
                val mainA = tr.artist.substringBefore(",").trim().lowercase()
                mainA.isBlank() || mainA != lastArtist
            }.let { if (it >= 0) it else 0 }
            val chosen = remaining.removeAt(pickIdx)
            result.add(chosen)
            lastArtist = chosen.artist.substringBefore(",").trim().lowercase()
        }
        return result
    }

    /**
     * Умная кросс-платформенная «Волна по треку»:
     * подбирает идеальное продолжение по вайбу трека одновременно из его родной площадки
     * и из SoundCloud / YouTube Music / Яндекса, без дублей и коротких превью.
     */
    suspend fun buildSmartTrackWave(
        seedTrack: TrackItem,
        yandexToken: String,
        likedIds: Set<String>,
        excludeIds: Set<String> = emptySet(),
        likedTracks: List<TrackItem> = emptyList(),
        tuning: WaveTuningConfig? = null,
        perSourceTimeoutMs: Long = 3200L
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val mainArtist = seedTrack.artist.substringBefore(",").trim()
        val query = "$mainArtist ${seedTrack.title}".trim()
        val hasTuning = tuning != null && (tuning.mood != null || tuning.language != null || tuning.character != null)
        val tunedQuery = if (hasTuning) buildTunedQuery(mainArtist, tuning) else ""
        val candidates = ArrayList<Pair<TrackItem, Int>>()

        coroutineScope {
            // 1. Яндекс Rotor по треку (с учётом 3-осевой настройки)
            val yandexJob = async {
                if (yandexToken.isBlank()) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    try {
                        if (seedTrack.source == MusicSource.YANDEX) {
                            val pureId = seedTrack.id.substringBefore(":")
                            YandexMusicApi.fetchWaveTracksWithMeta(yandexToken, "track:$pureId", likedIds, tuning = tuning).tracks
                        } else {
                            val found = YandexMusicApi.searchAll(yandexToken, query, likedIds).tracks.firstOrNull()
                            if (found != null) {
                                val pid = found.id.substringBefore(":")
                                YandexMusicApi.fetchWaveTracksWithMeta(yandexToken, "track:$pid", likedIds, tuning = tuning).tracks
                            } else emptyList()
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        emptyList()
                    }
                }.orEmpty()
            }

            // 2. SoundCloud Related по треку
            val scJob = async {
                if (isSourceInCooldown(MusicSource.SOUNDCLOUD)) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    try {
                        val scId = if (seedTrack.source == MusicSource.SOUNDCLOUD) {
                            seedTrack.id
                        } else {
                            searchSoundCloud(query, likedIds, limit = 4)
                                .firstOrNull { it.sourceMeta.isNotBlank() }?.id.orEmpty()
                        }
                        val related = if (scId.isNotBlank()) fetchSoundCloudRelated(scId, likedIds) else emptyList()
                        if (related.isNotEmpty()) related
                        else if (mainArtist.length >= 2) searchSoundCloud(mainArtist, likedIds, limit = 12)
                        else emptyList()
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        emptyList()
                    }
                }.orEmpty()
            }

            // 3. YouTube Music Radio RDAMVM
            val ytJob = async {
                if (isSourceInCooldown(MusicSource.YOUTUBE)) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    try {
                        val vid = if (seedTrack.source == MusicSource.YOUTUBE) {
                            seedTrack.sourceMeta.ifBlank { seedTrack.id.removePrefix("yt_") }
                        } else {
                            searchYouTubeMusic(query, likedIds, limit = 3).firstOrNull()?.sourceMeta.orEmpty()
                        }
                        if (vid.length == 11) fetchYouTubeRadio(vid, likedIds) else emptyList()
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        emptyList()
                    }
                }.orEmpty()
            }

            // 4. Spotify + VK (если исходный трек со Spotify или VK)
            val extraJob = async {
                withTimeoutOrNull(perSourceTimeoutMs) {
                    when (seedTrack.source) {
                        MusicSource.SPOTIFY -> searchSpotify(mainArtist.ifBlank { seedTrack.title }, likedIds, limit = 10)
                        MusicSource.VK -> searchVk(mainArtist.ifBlank { seedTrack.title }, likedIds, limit = 10)
                        else -> emptyList()
                    }
                }.orEmpty()
            }

            // 5. Параллельный тюнинг-запрос по активным осям настройки на родной площадке трека
            val tunedJob = async {
                if (!hasTuning || tunedQuery.isBlank()) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    when (seedTrack.source) {
                        MusicSource.YANDEX -> if (yandexToken.isNotBlank()) YandexMusicApi.searchAll(yandexToken, tunedQuery, likedIds).tracks.take(12) else emptyList()
                        MusicSource.SOUNDCLOUD -> searchSoundCloud(tunedQuery, likedIds, limit = 12).filter { it.sourceMeta.isNotBlank() }
                        MusicSource.YOUTUBE -> searchYouTubeMusic(tunedQuery, likedIds, limit = 12)
                        MusicSource.SPOTIFY -> searchSpotify(tunedQuery, likedIds, limit = 12)
                        MusicSource.VK -> searchVk(tunedQuery, likedIds, limit = 12)
                        MusicSource.LOCAL -> emptyList()
                    }
                }.orEmpty()
            }

            yandexJob.await().forEach { candidates.add(it to 85) }
            scJob.await().filter { it.sourceMeta.isNotBlank() }.forEach { candidates.add(it to 82) }
            ytJob.await().forEach { candidates.add(it to 76) }
            extraJob.await().forEach { candidates.add(it to 78) }
            tunedJob.await().forEach { candidates.add(it to 84) }
        }

        val seedArtists = splitArtistsLower(seedTrack.artist).toSet()
        val seenKeys = HashSet<String>().apply { add(normalizeDedupKey(seedTrack)) }
        val seenIds = HashSet<String>(excludeIds).apply { add(seedTrack.id) }

        val scored = ArrayList<Pair<TrackItem, Int>>()
        for ((tr, baseScore) in candidates) {
            if (tr.isDemo || !isReasonableSongDuration(tr.durationMs)) continue
            if (!seenIds.add(tr.id)) continue
            val dKey = normalizeDedupKey(tr)
            if (dKey.length > 3 && !seenKeys.add(dKey)) continue

            var score = baseScore + kotlin.random.Random.nextInt(0, 18)
            score += matchesWaveMoodScore(tr, tuning?.mood)
            val trArtists = splitArtistsLower(tr.artist)
            if (trArtists.any { it in seedArtists }) score += 22
            if (tr.source == seedTrack.source) score += 10
            if (tr.coverUrl.isNotBlank()) score += 5
            scored.add(tr to score)
        }

        val ranked = scored.sortedByDescending { it.second }.map { it.first }
        val tunedRanked = applyWaveTuningToPool(
            rawCandidates = ranked,
            likedTracks = likedTracks,
            likedIds = likedIds,
            excludeIds = excludeIds + seedTrack.id,
            tuning = tuning
        )
        filterAndDiversifyWaveBatch(tunedRanked, excludeIds + seedTrack.id, maxPerArtist = 2, targetSize = 28)
            .ifEmpty { filterAndDiversifyWaveBatch(ranked, excludeIds + seedTrack.id, maxPerArtist = 2, targetSize = 28) }
    }

    /**
     * Умная мультиплатформенная «Волна по коллекции»:
     * анализирует ВСЕ треки человека (лайки + перенесённые плейлисты из SoundCloud/Spotify/VK/YouTube + историю),
     * строит вкусовой профиль по артистам и подбирает ~70% идеальных новых открытий со всех площадок + ~30% любимых треков.
     */
    suspend fun buildPersonalizedCollectionWave(
        likedTracks: List<TrackItem>,
        playlistTracks: List<TrackItem>,
        historyTracks: List<TrackItem>,
        yandexToken: String,
        likedIds: Set<String>,
        excludeIds: Set<String> = emptySet(),
        tuning: WaveTuningConfig? = null,
        perSourceTimeoutMs: Long = 3500L
    ): List<TrackItem> = withContext(Dispatchers.IO) {
        val rawCollection = (likedTracks + playlistTracks + historyTracks)
            .filter { !it.isDemo && it.id !in (tuning?.dislikedIds ?: emptySet()) }
            .distinctBy { it.id }
        val allCollection = if (tuning?.language != null && tuning.language != WaveLanguage.WITHOUT_WORDS) {
            rawCollection.filter { matchesWaveLanguageStrict(it, tuning.language) }.ifEmpty { rawCollection }
        } else rawCollection

        if (allCollection.isEmpty()) {
            return@withContext fetchWaveOrRadio(
                source = if (yandexToken.isNotBlank()) MusicSource.YANDEX else MusicSource.SOUNDCLOUD,
                stationId = "user:onyourwave",
                seedTrack = null,
                yandexToken = yandexToken,
                likedIds = likedIds,
                tuning = tuning,
                perSourceTimeoutMs = perSourceTimeoutMs
            ).tracks
        }

        // 1. Вкусовой профиль: взвешиваем исполнителей из лайков (×3), плейлистов (×2.5) и истории (×1.5)
        val artistWeights = HashMap<String, Float>()
        fun addWeight(tracks: List<TrackItem>, weight: Float) {
            tracks.forEach { tr ->
                splitArtistsLower(tr.artist).forEach { a ->
                    artistWeights[a] = (artistWeights[a] ?: 0f) + weight
                }
            }
        }
        addWeight(likedTracks, 3.0f)
        addWeight(playlistTracks, 2.5f)
        addWeight(historyTracks.take(40), 1.5f)

        val topArtists = artistWeights.entries
            .sortedByDescending { it.value }
            .take(16)
            .map { it.key }
        val topArtistSet = topArtists.toSet()
        val pickedArtistsForDiscovery = topArtists.shuffled().take(4)

        val primaryPool = likedTracks.filter { !it.isDemo }.ifEmpty { allCollection }
        val pickedSeedTracks = pickRotatedStratifiedSeeds(primaryPool, count = 3)
        val hasTuning = tuning != null && (tuning.mood != null || tuning.language != null || tuning.character != null)
        val tunedQuery = if (hasTuning) buildTunedQuery("", tuning) else ""

        val yandexSeeds = primaryPool.filter { it.source == MusicSource.YANDEX }.shuffled().take(1)
        val scSeeds = primaryPool.filter { it.source == MusicSource.SOUNDCLOUD }.shuffled().take(2)
        val ytSeeds = primaryPool.filter { it.source == MusicSource.YOUTUBE }.shuffled().take(1)
        val spSeeds = primaryPool.filter { it.source == MusicSource.SPOTIFY }.shuffled().take(1)
        val vkSeeds = primaryPool.filter { it.source == MusicSource.VK }.shuffled().take(1)

        val bySource = LinkedHashMap<MusicSource, List<TrackItem>>()

        // 2. Быстрый параллельный сбор со ВСЕХ 5 площадок с жёстким per-source таймаутом (одна медленная не тормозит волну!)
        coroutineScope {
            // 1) Яндекс Музыка
            val yandexJob = async {
                if (yandexToken.isBlank()) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    val out = ArrayList<TrackItem>()
                    try {
                        coroutineScope {
                            val ymSt = if (tuning?.mood == WaveMood.DRIVE) "genre:phonk" else "user:onyourwave"
                            val waveDef = async {
                                YandexMusicApi.fetchWaveTracksWithMeta(yandexToken, ymSt, likedIds, tuning = tuning).tracks
                            }
                            val extraDef = async {
                                val seed = yandexSeeds.firstOrNull()
                                if (seed != null) {
                                    val pid = seed.id.substringBefore(":")
                                    YandexMusicApi.fetchWaveTracksWithMeta(yandexToken, "track:$pid", likedIds, tuning = tuning).tracks
                                } else {
                                    val q = if (hasTuning && tunedQuery.isNotBlank()) tunedQuery else pickedArtistsForDiscovery.firstOrNull().orEmpty()
                                    if (q.isNotBlank()) YandexMusicApi.searchAll(yandexToken, q, likedIds).tracks.take(10) else emptyList()
                                }
                            }
                            out.addAll(waveDef.await())
                            out.addAll(extraDef.await())
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    out
                }.orEmpty()
            }

            // 2) SoundCloud
            val scJob = async {
                if (isSourceInCooldown(MusicSource.SOUNDCLOUD)) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    val out = ArrayList<TrackItem>()
                    try {
                        coroutineScope {
                            val relDefs = scSeeds.map { seed ->
                                async { fetchSoundCloudRelated(seed.id, likedIds) }
                            }
                            val secondDef = async {
                                val q = if (hasTuning && tunedQuery.isNotBlank()) {
                                    tunedQuery
                                } else {
                                    pickedArtistsForDiscovery.firstOrNull()
                                        ?: pickedSeedTracks.firstOrNull()?.let { "${it.artist.substringBefore(",")} ${it.title}" }.orEmpty()
                                }
                                if (q.isNotBlank()) searchSoundCloud(q, likedIds, limit = 12).filter { it.sourceMeta.isNotBlank() }
                                else emptyList()
                            }
                            relDefs.awaitAll().forEach { out.addAll(it) }
                            out.addAll(secondDef.await())
                        }
                        if (out.isEmpty()) {
                            out.addAll(fetchSoundCloudChart(likedIds).shuffled().take(10))
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    out.filter { it.sourceMeta.isNotBlank() }
                }.orEmpty()
            }

            // 3) YouTube Music
            val ytJob = async {
                if (isSourceInCooldown(MusicSource.YOUTUBE)) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    val out = ArrayList<TrackItem>()
                    try {
                        coroutineScope {
                            val radioDef = async {
                                val vid = ytSeeds.firstOrNull()?.let { it.sourceMeta.ifBlank { it.id.removePrefix("yt_") } }.orEmpty()
                                if (vid.length == 11) {
                                    fetchYouTubeRadio(vid, likedIds).take(14)
                                } else {
                                    val fallbackSeed = pickedSeedTracks.firstOrNull()
                                    val q = fallbackSeed?.let { "${it.artist.substringBefore(",")} ${it.title}".trim() }.orEmpty()
                                    val hit = if (q.length >= 2) searchYouTubeMusic(q, likedIds, limit = 3).firstOrNull() else null
                                    val hVid = hit?.sourceMeta?.ifBlank { hit.id.removePrefix("yt_") }.orEmpty()
                                    if (hVid.length == 11) fetchYouTubeRadio(hVid, likedIds).take(14) else emptyList()
                                }
                            }
                            val tunedDef = async {
                                if (hasTuning && tunedQuery.isNotBlank()) {
                                    searchYouTubeMusic(tunedQuery, likedIds, limit = 12)
                                } else {
                                    pickedArtistsForDiscovery.lastOrNull()?.let { searchYouTubeMusic(it, likedIds, limit = 8) }.orEmpty()
                                }
                            }
                            out.addAll(radioDef.await())
                            out.addAll(tunedDef.await())
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    out
                }.orEmpty()
            }

            // 4) Spotify
            val spJob = async {
                if (isSourceInCooldown(MusicSource.SPOTIFY)) return@async emptyList<TrackItem>()
                withTimeoutOrNull(perSourceTimeoutMs) {
                    val out = ArrayList<TrackItem>()
                    try {
                        coroutineScope {
                            val artistQ = spSeeds.firstOrNull()?.artist?.substringBefore(",")
                                ?: pickedArtistsForDiscovery.firstOrNull().orEmpty()
                            val aDef = async {
                                if (artistQ.isNotBlank()) searchSpotify(artistQ, likedIds, limit = 10) else emptyList()
                            }
                            val tDef = async {
                                if (hasTuning && tunedQuery.isNotBlank()) {
                                    searchSpotify(tunedQuery, likedIds, limit = 12)
                                } else emptyList()
                            }
                            out.addAll(aDef.await())
                            out.addAll(tDef.await())
                        }
                        if (out.isEmpty()) {
                            out.addAll(fetchSpotifyChart(likedIds).shuffled().take(8))
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    out
                }.orEmpty()
            }

            // 5) VK Музыка
            val vkJob = async {
                withTimeoutOrNull(perSourceTimeoutMs) {
                    val out = ArrayList<TrackItem>()
                    try {
                        coroutineScope {
                            val artistQ = vkSeeds.firstOrNull()?.artist?.substringBefore(",")
                                ?: pickedArtistsForDiscovery.drop(1).firstOrNull()
                                ?: pickedArtistsForDiscovery.firstOrNull().orEmpty()
                            val aDef = async {
                                if (artistQ.isNotBlank()) searchVk(artistQ, likedIds, limit = 10) else emptyList()
                            }
                            val tDef = async {
                                if (hasTuning && tunedQuery.isNotBlank()) {
                                    searchVk(tunedQuery, likedIds, limit = 12)
                                } else emptyList()
                            }
                            out.addAll(aDef.await())
                            out.addAll(tDef.await())
                        }
                        if (out.isEmpty()) {
                            out.addAll(fetchVkChart(likedIds).shuffled().take(8))
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    out
                }.orEmpty()
            }

            bySource[MusicSource.YANDEX] = yandexJob.await()
            bySource[MusicSource.SOUNDCLOUD] = scJob.await()
            bySource[MusicSource.YOUTUBE] = ytJob.await()
            bySource[MusicSource.SPOTIFY] = spJob.await()
            bySource[MusicSource.VK] = vkJob.await()
        }

        val knownKeys = allCollection.map { normalizeDedupKey(it) }.toHashSet()
        val seenKeys = HashSet<String>()
        val seenIds = HashSet<String>(excludeIds)

        val dislikedSet = tuning?.dislikedIds.orEmpty()
        val cooldownSet = tuning?.cooldownArtists.orEmpty()
        val targetLang = tuning?.language
        val targetChar = tuning?.character
        val targetMood = tuning?.mood

        // 3. Оценка свежести и попадания во вкус/настроение отдельно по каждой из 5 площадок
        val rankedBuckets = LinkedHashMap<MusicSource, MutableList<TrackItem>>()
        for ((src, rawList) in bySource) {
            val scored = ArrayList<Pair<TrackItem, Int>>()
            for (tr in rawList) {
                if (tr.isDemo || !isReasonableSongDuration(tr.durationMs)) continue
                if (tr.id in dislikedSet || tr.id.substringBefore(":") in dislikedSet) continue
                if (targetLang != null && targetLang != WaveLanguage.WITHOUT_WORDS && !matchesWaveLanguageStrict(tr, targetLang)) continue
                if (targetChar == WaveCharacter.UNKNOWN && (tr.liked || tr.id.substringBefore(":") in likedIds)) continue
                if (!seenIds.add(tr.id)) continue
                val dKey = normalizeDedupKey(tr)
                if (dKey.length > 3 && !seenKeys.add(dKey)) continue

                val isAlreadyKnown = dKey in knownKeys || tr.id.substringBefore(":") in likedIds
                if (targetChar == WaveCharacter.UNKNOWN && isAlreadyKnown) continue
                val trArtists = splitArtistsLower(tr.artist)
                val artistMatchWeight = trArtists.maxOfOrNull { artistWeights[it] ?: 0f } ?: 0f

                var score = 80 + kotlin.random.Random.nextInt(0, 18)
                score += matchesWaveMoodScore(tr, targetMood)
                if (trArtists.any { it in topArtistSet }) {
                    score += (26 + (artistMatchWeight * 2.5f).toInt().coerceAtMost(30))
                }
                if (trArtists.any { it in cooldownSet }) score -= 55
                if (targetLang == WaveLanguage.WITHOUT_WORDS) {
                    if (matchesWaveLanguageStrict(tr, WaveLanguage.WITHOUT_WORDS)) score += 65 else score -= 35
                }
                when (targetChar) {
                    WaveCharacter.FAVORITE -> if (isAlreadyKnown) score += 38 else score += 6
                    WaveCharacter.POPULAR -> score += 16
                    WaveCharacter.UNKNOWN -> if (!isAlreadyKnown) score += 40 else score -= 45
                    null -> if (!isAlreadyKnown) score += 22 else score -= 18
                }
                if (isRecentlyServedInWave(tr)) score -= 75
                if (tr.coverUrl.isNotBlank()) score += 4
                scored.add(tr to score)
            }
            rankedBuckets[src] = interleaveByArtist(
                scored.sortedByDescending { it.second }.map { it.first }
            ).take(10).toMutableList()
        }

        // Равномерно чередуем треки со ВСЕХ 5 площадок
        val bestFresh = ArrayList<TrackItem>(30)
        val sourceCycle = listOf(
            MusicSource.YANDEX,
            MusicSource.SOUNDCLOUD,
            MusicSource.YOUTUBE,
            MusicSource.SPOTIFY,
            MusicSource.VK
        )
        var addedAny = true
        while (bestFresh.size < 26 && addedAny) {
            addedAny = false
            for (src in sourceCycle) {
                val bucket = rankedBuckets[src]
                if (!bucket.isNullOrEmpty() && bestFresh.size < 26) {
                    bestFresh.add(bucket.removeAt(0))
                    addedAny = true
                }
            }
        }

        // 4. Вплетаем любимые треки в зависимости от выбранного Характера и Мотива
        val familiarLimit = when (targetChar) {
            WaveCharacter.FAVORITE -> 16
            WaveCharacter.UNKNOWN -> 0
            WaveCharacter.POPULAR -> 3
            null -> 6
        }
        val familiarPool = if (familiarLimit > 0) {
            (likedTracks + playlistTracks)
                .filter { tr ->
                    !tr.isDemo &&
                        tr.id !in seenIds &&
                        tr.id !in dislikedSet &&
                        tr.id.substringBefore(":") !in dislikedSet &&
                        matchesWaveLanguageStrict(tr, targetLang) &&
                        !isRecentlyServedInWave(tr)
                }
                .distinctBy { normalizeDedupKey(it) }
                .shuffled()
                .let { list -> if (targetMood != null) list.sortedByDescending { matchesWaveMoodScore(it, targetMood) } else list }
                .take(familiarLimit)
        } else emptyList()

        val mixed = ArrayList<TrackItem>(bestFresh.size + familiarPool.size)
        var fi = 0
        var ki = 0
        val freshStep = if (targetChar == WaveCharacter.FAVORITE) 1 else 3
        while (fi < bestFresh.size || ki < familiarPool.size) {
            repeat(freshStep) {
                if (fi < bestFresh.size) mixed.add(bestFresh[fi++])
            }
            if (ki < familiarPool.size) {
                mixed.add(familiarPool[ki++])
            }
        }
        val finalWave = interleaveByArtist(mixed)
        rememberServedWaveBatch(finalWave.take(16))
        finalWave
    }

    /**
     * End-to-end диагностика реальной загрузки аудиопотока SoundCloud (client_id -> search -> transcoding -> m3u8 -> сегмент).
     */
    suspend fun debugTestSoundCloudAudio(): String = withContext(Dispatchers.IO) {
        try {
            val cid = ensureSoundCloudClientId()
            if (cid.isBlank()) return@withContext "SC Звук: FAIL нет client_id"
            val tracks = searchSoundCloud("phonk", emptySet(), 6)
            val tr = tracks.firstOrNull { it.sourceMeta.isNotBlank() }
                ?: return@withContext "SC Звук: FAIL найдено ${tracks.size}, нет открытых потоков"
            val streamUrl = resolveSoundCloudStream(tr)
                ?: return@withContext "SC Звук: FAIL transcoding не отдал URL"
            val (mCode, m3u8Body) = com.zmusic.mobile.player.BypassChunkedDataSource.fetchGzipText(streamUrl, WEB_UA)
            if (mCode !in 200..299) return@withContext "SC Звук: FAIL m3u8 HTTP $mCode"
            val segUrl = m3u8Body.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http") }
                ?: return@withContext "SC Звук: OK прогрессив (${m3u8Body.length} Б)"
            // Качаем 2 последовательных 12 КБ чанка на свежих TCP-сокетах (обход 16 КБ стены CloudFront!)
            val c1 = com.zmusic.mobile.player.BypassChunkedDataSource.fetchSingleRangeChunk(segUrl, WEB_UA, 0L, 12287L)
            val c2 = com.zmusic.mobile.player.BypassChunkedDataSource.fetchSingleRangeChunk(segUrl, WEB_UA, 12288L, 24575L)
            "SC Звук: OK анти-16КБ (${c1.bytes.size + c2.bytes.size} Б / ${c1.totalLength / 1024} КБ)"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "SC Звук: ОШИБКА ${e.javaClass.simpleName}: ${e.message?.take(60)}"
        }
    }

    /**
     * End-to-end диагностика реальной загрузки аудиопотока YouTube (player -> googlevideo.com -> байты звука).
     */
    suspend fun debugTestYouTubeAudio(): String = withContext(Dispatchers.IO) {
        try {
            val streamUrl = resolveYouTubeStream("dQw4w9WgXcQ", StreamQuality.BALANCED_192)
                ?: return@withContext "YT Звук: FAIL player не отдал рабочий URL"
            val ua = resolveUserAgentForStreamUrl(streamUrl)
            val host = try { java.net.URI(streamUrl).host } catch (_: Exception) { "googlevideo" }
            val req = Request.Builder().url(streamUrl).header("User-Agent", ua).header("Range", "bytes=0-16383").get().build()
            probeHttpClient.newCall(req).execute().use { r ->
                val len = r.body?.bytes()?.size ?: 0
                if (r.code == 200 || r.code == 206) "YT Звук: OK HTTP ${r.code} ($len Б, ${host?.take(22)})"
                else "YT Звук: FAIL HTTP ${r.code} (${host?.take(22)})"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "YT Звук: ОШИБКА ${e.javaClass.simpleName}: ${e.message?.take(60)}"
        }
    }
}
