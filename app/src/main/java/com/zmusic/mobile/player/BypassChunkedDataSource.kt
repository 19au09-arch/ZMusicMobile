@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.zmusic.mobile.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.zmusic.mobile.network.DpiBypass
import com.zmusic.mobile.network.MusicSourceRouter
import com.zmusic.mobile.network.YandexMusicApi
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.ArrayDeque
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Сверхбыстрый анти-16КБ потоковый DataSource для Media3 ExoPlayer:
 *
 * Оптимизации старта (< 0.5–0.9 с на холодном клике и < 0.1 с на следующем треке в очереди):
 * 1. RAM-предзагрузка HLS + YouTube (`prewarmUrlAsync`): сразу при получении `.m3u8` параллельно качает
 *    `playlist.m3u8` (gzip ~1.3 КБ) -> `init.mp4` + первые 48 КБ `data000.m4s` в RAM-кэш.
 *    Когда ExoPlayer открывает трек — манифест, init.mp4 и первые 2.5 секунды звука уже лежат в памяти (0 мс)!
 * 2. Спекулятивный параллельный старт: на холодном клике чанки 0, 1, 2, 3 (48 КБ) стартуют ОДНОВРЕМЕННО
 *    за 1 RTT (~300–400 мс) вместо 2 последовательных RTT, и сразу по 12 КБ (без 1.5-сек зависания YouTube на 48 КБ!).
 * 3. 8 параллельных потоков `HTTP/1.1` + `Connection: close` по 12 КБ -> каждый сокет < 14 КБ
 *    (100% иммунитет к российскому блоку ТСПУ 16 КБ на AWS CloudFront и googlevideo.com) со скоростью ~250–350 КБ/с.
 */
class BypassChunkedDataSourceFactory(
    private val fallbackFactory: DataSource.Factory
) : DataSource.Factory {
    override fun createDataSource(): DataSource = BypassChunkedDataSource(fallbackFactory.createDataSource())
}

class BypassChunkedDataSource(
    private val fallbackDelegate: DataSource
) : BaseDataSource(/* isNetwork = */ true) {

    companion object {
        // 12 КБ на чанк: вместе с TLS/HTTP-заголовками всегда < 14 КБ (строго ниже порога 16 КБ ТСПУ!)
        private const val SAFE_CHUNK_BYTES = 12 * 1024
        private const val PREFETCH_CONCURRENCY = 8
        private const val SPECULATIVE_START_CHUNKS = 4
        private const val HLS_FIRST_SEG_PREWARM_CHUNKS = 6
        private const val HLS_NEXT_SEG_PREWARM_CHUNKS = 3
        private const val MAX_CHUNK_RETRIES = 3
        private const val HEDGE_DELAY_MS = 850L
        private const val RAM_CACHE_TTL_MS = 4 * 60 * 1000L
        private const val MAX_CACHED_CHUNKS = 256 // ~3 МБ RAM — мгновенные перемотки назад и нулевые стыки HLS!

        private data class CachedBytes(val bytes: ByteArray, val ts: Long)
        private data class CachedChunk(val result: ChunkResult, val ts: Long)

        // Быстрые RAM-кэши (.m3u8, init.mp4, аудиочанки и карта следующего HLS-сегмента для бесшовных стыков)
        private val smallFileCache = ConcurrentHashMap<String, CachedBytes>()
        private val inflightSmallFiles = ConcurrentHashMap<String, Future<ByteArray>>()
        private val firstChunkCache = ConcurrentHashMap<String, CachedChunk>()
        private val inflightChunks = ConcurrentHashMap<String, Future<ChunkResult>>()
        private val nextSegmentMap = ConcurrentHashMap<String, String>()

        private val workerId = AtomicInteger(1)
        private val prewarmWorkerId = AtomicInteger(1)
        private val prewarmGeneration = AtomicLong(0L)

        fun bumpPrewarmGeneration(): Long = prewarmGeneration.incrementAndGet()

        // Основной пул строго для активного воспроизведения ExoPlayer (никогда не блокирует Main thread!)
        private val prefetchPool = ThreadPoolExecutor(
            12,
            24,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(128),
            { r -> Thread(r, "zmusic-chunk-${workerId.getAndIncrement()}").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        // Отдельный fire-and-forget пул для спекулятивного прогрева (устаревшие задачи тихо вытесняются)
        private val prewarmPool = ThreadPoolExecutor(
            4,
            6,
            20L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(32),
            { r -> Thread(r, "zmusic-prewarm-${prewarmWorkerId.getAndIncrement()}").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardOldestPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        // Отдельный пул для обложек SoundCloud CDN, чтобы не тормозить и не голодать аудио-пул ExoPlayer!
        private val coverWorkerId = AtomicInteger(1)
        private val coverChunkPool = ThreadPoolExecutor(
            6,
            12,
            20L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(64),
            { r -> Thread(r, "zmusic-cover-${coverWorkerId.getAndIncrement()}").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardOldestPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        // Свежие TCP-сокеты HTTP/1.1 без Keep-Alive (выделенный Dispatcher: 8 параллельных чанков не ждут лимит 5/host!)
        private val freshConnHttpClient: OkHttpClient by lazy {
            val disp = Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 16
            }
            YandexMusicApi.okHttpClient.newBuilder()
                .dispatcher(disp)
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
                .connectTimeout(3500, TimeUnit.MILLISECONDS)
                .readTimeout(4500, TimeUnit.MILLISECONDS)
                .writeTimeout(3000, TimeUnit.MILLISECONDS)
                .callTimeout(6000, TimeUnit.MILLISECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun shouldIntercept(uri: Uri?): Boolean {
            if (!DpiBypass.isEnabled() || uri == null) return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            return host.endsWith("soundcloud.cloud") ||
                host.endsWith("sndcdn.com") ||
                host.endsWith("googlevideo.com")
        }

        private fun chunkKey(url: String, start: Long, end: Long): String = "$url|$start-$end"

        private fun trimCachesIfNeeded() {
            val cutoff = System.currentTimeMillis() - RAM_CACHE_TTL_MS
            if (smallFileCache.size > 48) {
                smallFileCache.entries.removeIf { it.value.ts < cutoff }
                if (smallFileCache.size > 48) {
                    val medianTs = smallFileCache.values.map { it.ts }.sorted().getOrElse(smallFileCache.size / 2) { cutoff }
                    smallFileCache.entries.removeIf { it.value.ts <= medianTs }
                }
            }
            if (firstChunkCache.size > MAX_CACHED_CHUNKS) {
                firstChunkCache.entries.removeIf { it.value.ts < cutoff }
                if (firstChunkCache.size > MAX_CACHED_CHUNKS) {
                    val medianTs = firstChunkCache.values.map { it.ts }.sorted().getOrElse(firstChunkCache.size / 2) { cutoff }
                    firstChunkCache.entries.removeIf { it.value.ts <= medianTs }
                }
            }
            if (nextSegmentMap.size > 600) {
                nextSegmentMap.clear()
            }
        }

        /**
         * Асинхронный прогрев трека в RAM (вызывается при резолве URL и в `prefetchNeighbors`!):
         * - Для SoundCloud HLS: качает `.m3u8` (gzip) -> сразу параллельно качает `init.mp4` + первые 48 КБ `data000.m4s`!
         * - Для YouTube (`googlevideo.com`): сразу параллельно качает первые 48 КБ (`4 × 12 КБ`)!
         */
        fun prewarmUrlAsync(url: String) {
            if (!DpiBypass.isEnabled() || !url.startsWith("http")) return
            val uri = try { Uri.parse(url) } catch (_: Exception) { return }
            if (!shouldIntercept(uri)) return

            val expectedGen = prewarmGeneration.get()
            val ua = MusicSourceRouter.resolveUserAgentForStreamUrl(url)
            if (url.contains(".m3u8", ignoreCase = true)) {
                prewarmPool.execute {
                    if (prewarmGeneration.get() != expectedGen) return@execute
                    try {
                        val manifestBytes = getOrFetchSmallFile(url, ua)
                        if (prewarmGeneration.get() != expectedGen) return@execute
                        prewarmHlsHeadFromManifest(url, String(manifestBytes, Charsets.UTF_8), ua, expectedGen)
                    } catch (_: Exception) {}
                }
            } else {
                // YouTube / progressive: прогреваем первые 4 чанка по 12 КБ (48 КБ) параллельно в prewarmPool!
                for (i in 0 until SPECULATIVE_START_CHUNKS) {
                    val s = i.toLong() * SAFE_CHUNK_BYTES
                    val e = s + SAFE_CHUNK_BYTES - 1L
                    schedulePrewarmChunk(url, ua, s, e, expectedGen)
                }
            }
        }

        private fun resolveRelativeUrl(baseUrl: String, ref: String): String {
            val clean = ref.trim()
            if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
            return baseUrl.toHttpUrlOrNull()?.resolve(clean)?.toString() ?: clean
        }

        private fun prewarmHlsHeadFromManifest(
            manifestUrl: String,
            m3u8Text: String,
            ua: String,
            expectedGen: Long = prewarmGeneration.get()
        ) {
            if (prewarmGeneration.get() != expectedGen) return
            // 1. #EXT-X-MAP:URI="...init.mp4..." (поддерживаем и относительные пути!)
            val initRef = Regex("""#EXT-X-MAP:URI="([^"]+)"""").find(m3u8Text)?.groupValues?.getOrNull(1)
            if (!initRef.isNullOrBlank()) {
                val initUrl = resolveRelativeUrl(manifestUrl, initRef)
                if (initUrl.startsWith("http")) {
                    prewarmPool.execute {
                        if (prewarmGeneration.get() != expectedGen) return@execute
                        try { getOrFetchSmallFile(initUrl, ua) } catch (_: Exception) {}
                    }
                }
            }
            // 2. Собираем цепочку всех аудиосегментов (`seg[i] -> seg[i+1]`), чтобы каждый следующий `.m4s`
            //    начинал качаться в RAM ДО окончания предыдущего (0.00 мс пауз на стыках сегментов!)
            val segUrls = m3u8Text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { resolveRelativeUrl(manifestUrl, it) }
                .filter { it.startsWith("http") }
                .toList()
            if (segUrls.size > 1) {
                trimCachesIfNeeded()
                for (idx in 0 until segUrls.size - 1) {
                    nextSegmentMap[segUrls[idx]] = segUrls[idx + 1]
                }
            }
            val firstSeg = segUrls.firstOrNull()
            if (!firstSeg.isNullOrBlank()) {
                for (i in 0 until HLS_FIRST_SEG_PREWARM_CHUNKS) {
                    val s = i.toLong() * SAFE_CHUNK_BYTES
                    val e = s + SAFE_CHUNK_BYTES - 1L
                    schedulePrewarmChunk(firstSeg, ua, s, e, expectedGen)
                }
            }
            val secondSeg = segUrls.getOrNull(1)
            if (!secondSeg.isNullOrBlank()) {
                for (i in 0 until 2) {
                    val s = i.toLong() * SAFE_CHUNK_BYTES
                    val e = s + SAFE_CHUNK_BYTES - 1L
                    schedulePrewarmChunk(secondSeg, ua, s, e, expectedGen)
                }
            }
        }

        private fun prewarmHeadChunks(
            url: String,
            ua: String,
            chunkCount: Int,
            expectedGen: Long = prewarmGeneration.get()
        ) {
            for (i in 0 until chunkCount) {
                val s = i.toLong() * SAFE_CHUNK_BYTES
                val e = s + SAFE_CHUNK_BYTES - 1L
                schedulePrewarmChunk(url, ua, s, e, expectedGen)
            }
        }

        private fun schedulePrewarmChunk(
            url: String,
            ua: String,
            start: Long,
            endInclusive: Long,
            expectedGen: Long
        ) {
            val key = chunkKey(url, start, endInclusive)
            val now = System.currentTimeMillis()
            if (firstChunkCache[key]?.let { now - it.ts < RAM_CACHE_TTL_MS } == true) return
            if (inflightChunks[key]?.let { !it.isCancelled } == true) return
            prewarmPool.execute {
                if (prewarmGeneration.get() != expectedGen) return@execute
                val innerNow = System.currentTimeMillis()
                if (firstChunkCache[key]?.let { innerNow - it.ts < RAM_CACHE_TTL_MS } == true) return@execute
                try {
                    val res = fetchRangeChunkWithRetries(url, ua, start, endInclusive)
                    if (prewarmGeneration.get() == expectedGen) {
                        trimCachesIfNeeded()
                        firstChunkCache[key] = CachedChunk(res, System.currentTimeMillis())
                    }
                } catch (_: Exception) {}
            }
        }

        /**
         * Hedged-гонка («Happy Eyeballs для аудиочанков»): если сокет #1 застрял > 1050 мс из-за потери SYN
         * или тормозного узла CloudFront/GGC, параллельно запускается дублирующий запрос по второму свежему сокету.
         * Кто прилетел первым — тот мгновенно отдаёт звук плееру (0 заиканий при потерях пакетов на LTE/Wi-Fi!).
         */
        @Throws(IOException::class)
        private fun awaitChunkWithHedge(
            primaryFut: Future<ChunkResult>,
            url: String,
            ua: String,
            start: Long,
            endInclusive: Long,
            pool: ThreadPoolExecutor = prefetchPool
        ): ChunkResult {
            try {
                return primaryFut.get(HEDGE_DELAY_MS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // Основной сокет задумался > 1.05с — запускаем параллельный hedged-сокет!
            } catch (e: Exception) {
                val c = e.cause
                if (c is NonRetryableHttpException) throw c
                // Если первый сразу упал — hedged-запрос ниже подхватит
            }

            val key = chunkKey(url, start, endInclusive)
            val hedgeFut = pool.submit(Callable {
                val res = fetchRangeChunkWithRetries(url, ua, start, endInclusive)
                trimCachesIfNeeded()
                firstChunkCache[key] = CachedChunk(res, System.currentTimeMillis())
                res
            })

            val deadline = System.currentTimeMillis() + 6_200L
            var primaryError: Throwable? = null
            while (System.currentTimeMillis() < deadline) {
                if (primaryFut.isDone && primaryError == null) {
                    try {
                        val res = primaryFut.get()
                        hedgeFut.cancel(true)
                        return res
                    } catch (e: Exception) {
                        primaryError = e.cause ?: e
                        if (primaryError is NonRetryableHttpException) {
                            hedgeFut.cancel(true)
                            throw primaryError as IOException
                        }
                    }
                }
                if (hedgeFut.isDone) {
                    return try {
                        hedgeFut.get()
                    } catch (e: Exception) {
                        if (primaryError != null || primaryFut.isDone) {
                            val c = e.cause ?: primaryError
                            if (c is IOException) throw c
                            throw IOException("Hedged chunk failed at $start", e)
                        }
                        // Иначе дождёмся ещё живой primaryFut на оставшемся времени
                        try {
                            primaryFut.get(maxOf(100L, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
                        } catch (pe: Exception) {
                            val pc = pe.cause
                            if (pc is IOException) throw pc
                            throw IOException("Both primary and hedged chunk failed at $start", pe)
                        }
                    }
                }
                try {
                    Thread.sleep(30L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            hedgeFut.cancel(true)
            throw IOException("Chunk timed out after hedged race at $start-$endInclusive")
        }

        private class NonRetryableHttpException(val code: Int, message: String) : IOException(message)

        private fun scheduleCachedChunk(url: String, ua: String, start: Long, endInclusive: Long): Future<ChunkResult> {
            val key = chunkKey(url, start, endInclusive)
            val now = System.currentTimeMillis()
            firstChunkCache[key]?.takeIf { now - it.ts < RAM_CACHE_TTL_MS }?.let { cached ->
                return java.util.concurrent.CompletableFuture.completedFuture(cached.result)
            }
            // Если по какой-то причине в карте оказалась отменённая задача — убираем её до повторного запуска
            inflightChunks[key]?.let { existing ->
                if (!existing.isCancelled) return existing
                inflightChunks.remove(key, existing)
            }
            return inflightChunks.computeIfAbsent(key) {
                prefetchPool.submit(Callable {
                    try {
                        val res = fetchRangeChunkWithRetries(url, ua, start, endInclusive)
                        trimCachesIfNeeded()
                        firstChunkCache[key] = CachedChunk(res, System.currentTimeMillis())
                        res
                    } finally {
                        inflightChunks.remove(key)
                    }
                })
            }
        }

        private fun getOrFetchSmallFile(url: String, ua: String): ByteArray {
            val now = System.currentTimeMillis()
            smallFileCache[url]?.takeIf { now - it.ts < RAM_CACHE_TTL_MS }?.let { return it.bytes }
            inflightSmallFiles[url]?.let { existing ->
                if (existing.isCancelled) inflightSmallFiles.remove(url, existing)
            }
            val fut = inflightSmallFiles.computeIfAbsent(url) {
                prefetchPool.submit(Callable {
                    try {
                        val bytes = fetchFullWithGzipRetries(url, ua)
                        trimCachesIfNeeded()
                        smallFileCache[url] = CachedBytes(bytes, System.currentTimeMillis())
                        bytes
                    } finally {
                        inflightSmallFiles.remove(url)
                    }
                })
            }
            return try {
                fut.get()
            } catch (e: Exception) {
                val c = e.cause
                if (c is IOException) throw c
                throw IOException("Failed to fetch $url", e)
            }
        }

        fun fetchGzipText(url: String, userAgent: String): Pair<Int, String> {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Connection", "close")
                .get()
                .build()
            freshConnHttpClient.newCall(req).execute().use { resp ->
                return resp.code to resp.body?.string().orEmpty()
            }
        }

        @Throws(IOException::class)
        private fun fetchFullWithGzipRetries(url: String, ua: String): ByteArray {
            var lastErr: Exception? = null
            repeat(MAX_CHUNK_RETRIES) { attempt ->
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", ua)
                        .header("Connection", "close")
                        .get()
                        .build()
                    freshConnHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} fetching $url")
                        return resp.body?.bytes() ?: ByteArray(0)
                    }
                } catch (e: Exception) {
                    lastErr = e
                    if (attempt < MAX_CHUNK_RETRIES - 1) {
                        try { Thread.sleep(100L * (attempt + 1)) } catch (_: InterruptedException) {}
                    }
                }
            }
            throw (lastErr as? IOException) ?: IOException("Failed to fetch small file", lastErr)
        }

        @Throws(IOException::class)
        private fun fetchRangeChunkWithRetries(url: String, ua: String, start: Long, endInclusive: Long): ChunkResult {
            var lastErr: Exception? = null
            repeat(MAX_CHUNK_RETRIES) { attempt ->
                try {
                    return fetchSingleRangeChunk(url, ua, start, endInclusive)
                } catch (e: NonRetryableHttpException) {
                    throw e
                } catch (e: Exception) {
                    lastErr = e
                    if (attempt < MAX_CHUNK_RETRIES - 1) {
                        try { Thread.sleep(90L * (attempt + 1)) } catch (_: InterruptedException) {}
                    }
                }
            }
            throw (lastErr as? IOException) ?: IOException("Failed chunk $start-$endInclusive", lastErr)
        }

        @Throws(IOException::class)
        fun fetchSingleRangeChunk(url: String, userAgent: String, start: Long, endInclusive: Long): ChunkResult {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=$start-$endInclusive")
                .header("Connection", "close")
                .get()
                .build()
            freshConnHttpClient.newCall(req).execute().use { resp ->
                val code = resp.code
                if (code != 200 && code != 206) {
                    if (code == 403 || code == 404 || code == 410 || code == 416) {
                        throw NonRetryableHttpException(code, "HTTP $code on range $start-$endInclusive")
                    }
                    throw IOException("HTTP $code on range $start-$endInclusive")
                }
                val data = resp.body?.bytes() ?: ByteArray(0)
                val expectedMax = (endInclusive - start + 1).toInt()
                val contentRange = resp.header("Content-Range")
                val totalLen = parseTotalLengthFromContentRange(contentRange)
                    ?: if (code == 200) data.size.toLong() else -1L

                if (code == 206 && totalLen > 0) {
                    val expectedExact = min(expectedMax.toLong(), totalLen - start).toInt()
                    if (data.size < expectedExact) {
                        throw IOException("Truncated chunk: got ${data.size} of $expectedExact bytes")
                    }
                }
                return ChunkResult(
                    code = code,
                    bytes = data,
                    totalLength = totalLen
                )
            }
        }

        /**
         * Анти-16КБ потоковый загрузчик для офлайн-скачивания SoundCloud HLS-сегментов и YouTube-треков:
         * качает файл параллельными чанками по 12 КБ через `BypassChunkedDataSource`, не упираясь в блок ТСПУ 16 КБ!
         */
        fun downloadToStreamViaBypass(url: String, out: OutputStream): Long {
            val ds = BypassChunkedDataSource(fallbackDelegate = DummyNoOpDataSource)
            var totalWritten = 0L
            try {
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(url))
                    .setPosition(0L)
                    .setLength(C.LENGTH_UNSET.toLong())
                    .build()
                ds.open(spec)
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = ds.read(buf, 0, buf.size)
                    if (r == C.RESULT_END_OF_INPUT || r <= 0) break
                    out.write(buf, 0, r)
                    totalWritten += r
                }
            } finally {
                try { ds.close() } catch (_: Exception) {}
            }
            return totalWritten
        }

        fun downloadBytesViaBypass(url: String): ByteArray? {
            return try {
                val baos = ByteArrayOutputStream(32 * 1024)
                val n = downloadToStreamViaBypass(url, baos)
                if (n > 0L) baos.toByteArray() else null
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Быстрый анти-16КБ загрузчик для обложек SoundCloud (`i1..i4.sndcdn.com`) и внешних CDN:
         *  - Не загрязняет аудио-кэш `firstChunkCache` и не кидает лишних спекулятивных Range-запросов на мелкие превью;
         *  - Чанк 0..12287 (12 КБ) с `HTTP/1.1` + `Connection: close` и hedged-дублированием;
         *  - Если обложка > 12 КБ (например `-t500x500` на 40–250 КБ), докачивает оставшиеся 12 КБ-чанки параллельно,
         *    полностью обходя 16 КБ троттлинг/обрывы ТСПУ на SoundCloud CDN!
         */
        fun downloadCoverViaBypass(url: String): ByteArray? {
            if (!url.startsWith("http")) return null
            val ua = MusicSourceRouter.WEB_UA
            return try {
                val firstFut = coverChunkPool.submit(Callable {
                    fetchSingleRangeChunk(url, ua, 0L, SAFE_CHUNK_BYTES - 1L)
                })
                val firstRes = awaitChunkWithHedge(firstFut, url, ua, 0L, SAFE_CHUNK_BYTES - 1L, pool = coverChunkPool)
                if (firstRes.code == 200) {
                    return firstRes.bytes.takeIf { it.size > 256 }
                }
                val totalLen = firstRes.totalLength
                if (totalLen <= 0L) {
                    return fetchFullWithGzipRetries(url, ua).takeIf { it.size > 256 }
                }
                if (firstRes.bytes.size >= totalLen || totalLen > 12L * 1024L * 1024L) {
                    return firstRes.bytes.takeIf { it.size > 256 && totalLen <= 12L * 1024L * 1024L }
                }
                val totalInt = totalLen.toInt()
                val out = ByteArray(totalInt)
                val firstCopy = min(firstRes.bytes.size, totalInt)
                System.arraycopy(firstRes.bytes, 0, out, 0, firstCopy)
                var pos = firstCopy.toLong()
                val partFutures = ArrayList<Triple<Int, Int, Future<ChunkResult>>>()
                while (pos < totalLen) {
                    val start = pos
                    val end = min(pos + SAFE_CHUNK_BYTES - 1L, totalLen - 1L)
                    val len = (end - start + 1L).toInt()
                    val fut = coverChunkPool.submit(Callable {
                        fetchRangeChunkWithRetries(url, ua, start, end)
                    })
                    partFutures.add(Triple(start.toInt(), len, fut))
                    pos = end + 1L
                }
                for ((off, len, fut) in partFutures) {
                    val res = fut.get(7_000L, TimeUnit.MILLISECONDS)
                    val copyLen = min(res.bytes.size, min(len, totalInt - off))
                    if (copyLen > 0) System.arraycopy(res.bytes, 0, out, off, copyLen)
                }
                out.takeIf { it.size > 256 }
            } catch (_: NonRetryableHttpException) {
                null
            } catch (_: Exception) {
                try {
                    fetchFullWithGzipRetries(url, ua).takeIf { it.size > 256 }
                } catch (_: Exception) {
                    null
                }
            }
        }

        internal fun computeHeadAndTailRanges(
            totalLength: Long,
            chunkBytes: Int = SAFE_CHUNK_BYTES,
            headBytes: Int = 240 * 1024,
            tailBytes: Int = 192 * 1024,
            firstChunkRead: Int = SAFE_CHUNK_BYTES
        ): List<LongRange> {
            if (totalLength <= firstChunkRead.toLong() || chunkBytes <= 0) return emptyList()
            val ranges = ArrayList<LongRange>()
            fun appendSlice(from: Long, toInclusive: Long) {
                if (toInclusive < from) return
                var pos = from
                while (pos <= toInclusive) {
                    val end = min(pos + chunkBytes.toLong() - 1L, toInclusive)
                    ranges.add(pos..end)
                    pos = end + 1L
                }
            }
            val startAfterFirst = firstChunkRead.toLong()
            if (totalLength <= headBytes.toLong() + tailBytes.toLong()) {
                appendSlice(startAfterFirst, totalLength - 1L)
            } else {
                val headEnd = min(headBytes.toLong(), totalLength) - 1L
                if (headEnd >= startAfterFirst) {
                    appendSlice(startAfterFirst, headEnd)
                }
                val tailStart = kotlin.math.max(headBytes.toLong(), totalLength - tailBytes.toLong())
                if (tailStart < totalLength) {
                    appendSlice(tailStart, totalLength - 1L)
                }
            }
            return ranges
        }

        /**
         * Быстрый ограниченный загрузчик начала и конца крупных JS-бандлов SoundCloud (anti-16KB через ByeDPI):
         * экономит 3–5× TCP-соединений на холодном старте при извлечении `client_id`.
         */
        fun downloadHeadAndTailTextViaBypass(
            url: String,
            headBytes: Int = 240 * 1024,
            tailBytes: Int = 192 * 1024
        ): String? {
            if (!url.startsWith("http")) return null
            val ua = MusicSourceRouter.WEB_UA
            val partFutures = ArrayList<Pair<LongRange, Future<ChunkResult>>>()
            return try {
                val firstFut = coverChunkPool.submit(Callable {
                    fetchSingleRangeChunk(url, ua, 0L, SAFE_CHUNK_BYTES - 1L)
                })
                val firstRes = awaitChunkWithHedge(firstFut, url, ua, 0L, SAFE_CHUNK_BYTES - 1L, pool = coverChunkPool)
                if (firstRes.code == 200 || firstRes.totalLength <= 0L) {
                    return firstRes.bytes.takeIf { it.isNotEmpty() }?.toString(Charsets.UTF_8)
                }
                val totalLen = firstRes.totalLength
                if (totalLen > 6L * 1024L * 1024L) return null
                if (firstRes.bytes.size >= totalLen) {
                    return firstRes.bytes.toString(Charsets.UTF_8)
                }
                val ranges = computeHeadAndTailRanges(
                    totalLength = totalLen,
                    chunkBytes = SAFE_CHUNK_BYTES,
                    headBytes = headBytes,
                    tailBytes = tailBytes,
                    firstChunkRead = firstRes.bytes.size
                )
                for (range in ranges) {
                    val fut = coverChunkPool.submit(Callable {
                        fetchRangeChunkWithRetries(url, ua, range.first, range.last)
                    })
                    partFutures.add(range to fut)
                }
                val baos = ByteArrayOutputStream(min(totalLen.toInt(), headBytes + tailBytes + 64))
                baos.write(firstRes.bytes)
                var prevEnd = firstRes.bytes.size.toLong() - 1L
                for ((range, fut) in partFutures) {
                    if (range.first > prevEnd + 1L) {
                        baos.write('\n'.code)
                    }
                    val res = fut.get(5_000L, TimeUnit.MILLISECONDS)
                    if (res.bytes.isNotEmpty()) {
                        baos.write(res.bytes)
                    }
                    prevEnd = range.last
                }
                baos.toByteArray().takeIf { it.isNotEmpty() }?.toString(Charsets.UTF_8)
            } catch (_: Exception) {
                for ((_, fut) in partFutures) {
                    try { fut.cancel(true) } catch (_: Exception) {}
                }
                null
            }
        }

        private object DummyNoOpDataSource : BaseDataSource(false) {
            override fun open(dataSpec: DataSpec): Long = throw IOException("Not bypassed")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
            override fun getUri(): Uri? = null
            override fun close() {}
        }

        private fun parseTotalLengthFromContentRange(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val slash = header.lastIndexOf('/')
            if (slash < 0 || slash + 1 >= header.length) return null
            val tail = header.substring(slash + 1).trim()
            if (tail == "*") return null
            return tail.toLongOrNull()
        }
    }

    data class ChunkResult(
        val code: Int,
        val bytes: ByteArray,
        val totalLength: Long
    )

    private data class ScheduledChunk(
        val startPos: Long,
        val endPos: Long,
        val future: Future<ChunkResult>,
        val isShared: Boolean = false
    )

    private var delegated = false
    private var opened = false
    private var prewarmedSuccessor = false
    private var currentUri: Uri? = null
    private var currentUrl: String = ""
    private var currentUa: String = MusicSourceRouter.WEB_UA

    // Режим одиночного буфера (.m3u8 / init.mp4)
    private var singleBuffer: ByteArray? = null
    private var singleOffset = 0
    private var singleEnd = 0

    // Режим параллельного чанкованного Range-стриминга
    private var streamReadPos = 0L
    private var streamEndExclusive = C.LENGTH_UNSET.toLong()
    private var nextSchedulePos = 0L
    private var activeChunkBytes: ByteArray? = null
    private var activeChunkOffset = 0
    private val prefetchQueue = ArrayDeque<ScheduledChunk>()

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        if (!shouldIntercept(dataSpec.uri)) {
            delegated = true
            return fallbackDelegate.open(dataSpec)
        }

        delegated = false
        prewarmedSuccessor = false
        transferInitializing(dataSpec)
        currentUri = dataSpec.uri
        currentUrl = dataSpec.uri.toString()
        currentUa = MusicSourceRouter.resolveUserAgentForStreamUrl(currentUrl)

        // 1. Для HLS-манифеста (.m3u8), init.mp4 или уже прогретого в smallFileCache файла: берём из RAM-кэша или качаем с gzip (~1.3 КБ!)
        val isManifest = currentUrl.contains(".m3u8", ignoreCase = true)
        val isInitOrCachedSmall = currentUrl.contains("init.mp4", ignoreCase = true) ||
            smallFileCache.containsKey(currentUrl) ||
            inflightSmallFiles.containsKey(currentUrl)
        if (isManifest || isInitOrCachedSmall) {
            val bytes = getOrFetchSmallFile(currentUrl, currentUa)
            if (isManifest) {
                // Сразу в фоне запускаем параллельную загрузку init.mp4 + первых 48 КБ data000.m4s,
                // пока ExoPlayer только начинает парсить текст .m3u8!
                prewarmHlsHeadFromManifest(currentUrl, String(bytes, Charsets.UTF_8), currentUa)
            }
            val start = dataSpec.position.toInt().coerceIn(0, bytes.size)
            val end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                min(bytes.size.toLong(), dataSpec.position + dataSpec.length).toInt()
            } else {
                bytes.size
            }
            singleBuffer = bytes
            singleOffset = start
            singleEnd = end
            opened = true
            transferStarted(dataSpec)
            return (end - start).toLong()
        }

        // 2. Бинарные аудиопотоки (.m4s, googlevideo.com):
        //    Спекулятивный параллельный старт — запускаем чанки 0, 1, 2, 3 (48 КБ) ОДНОВРЕМЕННО за 1 RTT!
        val startPos = dataSpec.position.coerceAtLeast(0L)
        val requestedLen = dataSpec.length
        val cappedEnd = if (requestedLen != C.LENGTH_UNSET.toLong()) startPos + requestedLen else -1L

        val firstEnd = if (cappedEnd > 0) min(startPos + SAFE_CHUNK_BYTES - 1L, cappedEnd - 1L) else startPos + SAFE_CHUNK_BYTES - 1L
        val firstFut = scheduleCachedChunk(currentUrl, currentUa, startPos, firstEnd)

        // Пока чанк 0 летит по сети, сразу спекулятивно запускаем чанки 1, 2, 3!
        val speculativeFuts = ArrayList<ScheduledChunk>(SPECULATIVE_START_CHUNKS)
        var specPos = firstEnd + 1L
        for (i in 1 until SPECULATIVE_START_CHUNKS) {
            if (cappedEnd > 0 && specPos >= cappedEnd) break
            val sEnd = if (cappedEnd > 0) min(specPos + SAFE_CHUNK_BYTES - 1L, cappedEnd - 1L) else specPos + SAFE_CHUNK_BYTES - 1L
            val fut = scheduleCachedChunk(currentUrl, currentUa, specPos, sEnd)
            speculativeFuts.add(ScheduledChunk(specPos, sEnd, fut, isShared = true))
            specPos = sEnd + 1L
        }

        val firstRes = awaitChunkWithHedge(firstFut, currentUrl, currentUa, startPos, firstEnd)

        if (firstRes.code == 200) {
            prewarmSuccessorSegmentIfNeeded()
            val raw = firstRes.bytes
            // Критично для перемотки: если сервер проигнорировал Range и прислал 200 с начала файла,
            // но данных меньше startPos — НЕ подсовываем байт 0 (иначе трек сбрасывается на начало!).
            if (startPos > 0L && startPos >= raw.size.toLong()) {
                throw IOException("CDN ignored Range at $startPos (got HTTP 200 with ${raw.size} bytes)")
            }
            val off = startPos.toInt().coerceIn(0, raw.size)
            val end = if (requestedLen != C.LENGTH_UNSET.toLong()) {
                min(raw.size.toLong(), off.toLong() + requestedLen).toInt()
            } else {
                raw.size
            }
            singleBuffer = raw
            singleOffset = off
            singleEnd = end
            opened = true
            transferStarted(dataSpec)
            return (end - off).toLong()
        }

        val totalLen = firstRes.totalLength
        streamReadPos = startPos
        streamEndExclusive = when {
            cappedEnd > 0 && totalLen > 0 -> min(totalLen, cappedEnd)
            cappedEnd > 0 -> cappedEnd
            totalLen > 0 -> totalLen
            else -> startPos + firstRes.bytes.size
        }

        activeChunkBytes = firstRes.bytes
        activeChunkOffset = 0
        singleBuffer = null

        // Подключаем спекулятивные чанки, которые попадают в пределы файла (общие кэш-future не отменяем!)
        nextSchedulePos = startPos + firstRes.bytes.size
        for (sc in speculativeFuts) {
            if (sc.startPos < streamEndExclusive && sc.startPos == nextSchedulePos) {
                prefetchQueue.addLast(sc)
                nextSchedulePos = min(sc.startPos + SAFE_CHUNK_BYTES, streamEndExclusive)
            } else if (!sc.isShared) {
                sc.future.cancel(true)
            }
        }

        // Добиваем окно параллельной предзагрузки до 8 потоков!
        fillPrefetchWindow()

        opened = true
        transferStarted(dataSpec)
        return (streamEndExclusive - streamReadPos).coerceAtLeast(0L)
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (delegated) return fallbackDelegate.read(buffer, offset, length)
        if (length == 0) return 0

        singleBuffer?.let { sb ->
            val rem = singleEnd - singleOffset
            if (rem <= 0) return C.RESULT_END_OF_INPUT
            val toCopy = min(length, rem)
            System.arraycopy(sb, singleOffset, buffer, offset, toCopy)
            singleOffset += toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        if (streamEndExclusive >= 0 && streamReadPos >= streamEndExclusive) {
            return C.RESULT_END_OF_INPUT
        }

        var cur = activeChunkBytes
        if (cur == null || activeChunkOffset >= cur.size) {
            fillPrefetchWindow()
            val next = prefetchQueue.pollFirst() ?: return C.RESULT_END_OF_INPUT
            cur = awaitChunkWithHedge(next.future, currentUrl, currentUa, next.startPos, next.endPos).bytes
            if (cur.isEmpty()) return C.RESULT_END_OF_INPUT
            activeChunkBytes = cur
            activeChunkOffset = 0
            fillPrefetchWindow()
        }

        val avail = cur.size - activeChunkOffset
        val limitByEnd = if (streamEndExclusive >= 0) {
            (streamEndExclusive - streamReadPos).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        } else {
            Int.MAX_VALUE
        }
        val toCopy = min(length, min(avail, limitByEnd))
        if (toCopy <= 0) return C.RESULT_END_OF_INPUT

        System.arraycopy(cur, activeChunkOffset, buffer, offset, toCopy)
        activeChunkOffset += toCopy
        streamReadPos += toCopy
        bytesTransferred(toCopy)
        return toCopy
    }

    override fun getUri(): Uri? = if (delegated) fallbackDelegate.uri else currentUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (delegated) fallbackDelegate.responseHeaders else emptyMap()

    @Throws(IOException::class)
    override fun close() {
        if (delegated) {
            delegated = false
            fallbackDelegate.close()
            return
        }
        cancelPrefetches()
        singleBuffer = null
        activeChunkBytes = null
        currentUri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun fillPrefetchWindow() {
        val urlSnap = currentUrl
        val uaSnap = currentUa
        while (prefetchQueue.size < PREFETCH_CONCURRENCY && streamEndExclusive > 0 && nextSchedulePos < streamEndExclusive) {
            val start = nextSchedulePos
            val end = min(start + SAFE_CHUNK_BYTES - 1L, streamEndExclusive - 1L)
            nextSchedulePos = end + 1L
            val fut = scheduleCachedChunk(urlSnap, uaSnap, start, end)
            prefetchQueue.addLast(ScheduledChunk(start, end, fut, isShared = true))
        }
        // Как только все чанки текущего HLS-сегмента поставлены в очередь — заранее греем следующий `.m4s` сегмент!
        if (streamEndExclusive > 0 && nextSchedulePos >= streamEndExclusive) {
            prewarmSuccessorSegmentIfNeeded()
        }
    }

    private fun prewarmSuccessorSegmentIfNeeded() {
        if (prewarmedSuccessor) return
        prewarmedSuccessor = true
        val nextSegUrl = nextSegmentMap[currentUrl] ?: return
        prewarmHeadChunks(nextSegUrl, currentUa, HLS_NEXT_SEG_PREWARM_CHUNKS)
    }

    private fun cancelPrefetches() {
        while (prefetchQueue.isNotEmpty()) {
            try {
                val sc = prefetchQueue.pollFirst()
                if (sc != null && !sc.future.isDone) {
                    sc.future.cancel(true)
                }
            } catch (_: Exception) {}
        }
    }
}
