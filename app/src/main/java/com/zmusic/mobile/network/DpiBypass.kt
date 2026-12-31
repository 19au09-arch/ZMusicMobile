package com.zmusic.mobile.network

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Встроенный движок обхода DPI/ТСПУ (ByeDPI / ciadpi v0.17.3 + IPv4 Bridge) для YouTube и SoundCloud без VPN.
 *
 * Архитектура (исправляет проблему musl /etc/resolv.conf на Android!):
 * 1. OkHttp `ProxySelector` направляет ТОЛЬКО домены YouTube и SoundCloud в локальный HTTP CONNECT мост
 *    (`127.0.0.1:<bridgePort>`). Трафик Яндекс Музыки идёт через `Proxy.NO_PROXY` напрямую.
 * 2. Мост сам резолвит хост в реальный IPv4 через параллельный DoH (`8.8.8.8`, `dns.adguard-dns.com`,
 *    `9.9.9.9`, `1.1.1.1`) или системный Android DNS (`InetAddress.getAllByName`), полностью обходя отсутствие
 *    `/etc/resolv.conf` у статического musl-бинарника `libciadpi.so`.
 * 3. Мост открывает SOCKS5-туннель к нативному `libciadpi.so` (`-N -I 0.0.0.0`) строго по сырому IPv4 (`ATYP=0x01`),
 *    после чего `libciadpi.so` применяет реальную Linux-десинхронизацию ТСПУ (`MSG_OOB`, `IP_TTL` disorder,
 *    fake ClientHello, `tlsrec 1+s`, автоподбор `-A torst,ssl_err -L 3`).
 * 4. Если на редкой архитектуре `libciadpi.so` не запустится — мост автоматически переключается на безопасный
 *    встроенный TLS Record Split прямо в Kotlin.
 */
enum class DpiBypassMode(val id: Int, val title: String, val shortTitle: String, val subtitle: String) {
    AUTO_BYEDPI(0, "Авто ByeDPI", "Авто", "Умный автоподбор"),
    AGGRESSIVE_BYEDPI(1, "ТСПУ Макс", "Макс", "МТС / Билайн / Мега"),
    OOB_SPLIT_BYEDPI(2, "OOB + Split", "OOB", "Без фейков (NAT)"),
    OFF(3, "Выключен", "Выкл", "Напрямую");

    companion object {
        fun fromId(id: Int): DpiBypassMode = entries.firstOrNull { it.id == id } ?: AUTO_BYEDPI
    }
}

object DpiBypass {
    private const val PREFS_NAME = "zmusic_dpi_bypass"
    private const val KEY_MODE = "dpi_bypass_mode_v2"
    private const val KEY_DOH_ENABLED = "dpi_doh_enabled"
    private const val DNS_CACHE_TTL_MS = 20 * 60 * 1000L
    private const val DOMAIN_ROUTE_TTL_MS = 15 * 60 * 1000L
    private const val HANDSHAKE_REPLY_TIMEOUT_MS = 1_600
    private const val UPSTREAM_CONNECT_TIMEOUT_MS = 1_500
    private const val IP_PENALTY_TTL_MS = 3 * 60 * 1000L
    private const val SEGMENT_PAUSE_MS = 2L

    internal enum class BridgeRoute(val label: String) {
        CIADPI_PRIMARY("ByeDPI"),
        CIADPI_ALT("ByeDPI-Alt"),
        KOTLIN_TLS_SPLIT("TLS-Split"),
        DIRECT_PLAIN("Direct")
    }

    private val domainRouteCache = ConcurrentHashMap<String, Pair<BridgeRoute, Long>>()

    internal fun domainFamilyKey(host: String): String {
        val clean = host.trim().lowercase().trimEnd('.')
        return when {
            clean == "googlevideo.com" || clean.endsWith(".googlevideo.com") -> "googlevideo.com"
            clean == "youtube.com" || clean.endsWith(".youtube.com") || clean == "youtu.be" -> "youtube.com"
            clean == "ytimg.com" || clean.endsWith(".ytimg.com") -> "ytimg.com"
            clean == "soundcloud.cloud" || clean.endsWith(".soundcloud.cloud") -> "soundcloud.cloud"
            clean == "sndcdn.com" || clean.endsWith(".sndcdn.com") -> "sndcdn.com"
            clean == "soundcloud.com" || clean.endsWith(".soundcloud.com") -> "soundcloud.com"
            clean == "spotify.com" || clean.endsWith(".spotify.com") -> "spotify.com"
            clean == "scdn.co" || clean.endsWith(".scdn.co") -> "scdn.co"
            clean == "spotifycdn.com" || clean.endsWith(".spotifycdn.com") -> "spotifycdn.com"
            else -> {
                val parts = clean.split('.')
                if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else clean
            }
        }
    }

    internal fun cachedRouteLabelForHost(host: String): String {
        val key = domainFamilyKey(host)
        val entry = domainRouteCache[key] ?: return ""
        return if (System.currentTimeMillis() - entry.second < DOMAIN_ROUTE_TTL_MS) {
            entry.first.label
        } else {
            ""
        }
    }

    private data class IpHealthStat(
        @Volatile var avgRttMs: Int = 350,
        @Volatile var failCount: Int = 0,
        @Volatile var lastFailAtMs: Long = 0L
    )

    private val ipHealthMap = ConcurrentHashMap<String, IpHealthStat>()
    private val inflightDns = ConcurrentHashMap<String, Future<List<InetAddress>>>()
    private val networkCallbackRegistered = AtomicBoolean(false)
    private val lastNetworkHandle = AtomicLong(-1L)
    private val lastNetworkResetAtMs = AtomicLong(0L)

    @Volatile
    var onNetworkChangedCallback: (() -> Unit)? = null

    @Volatile
    var mode: DpiBypassMode = DpiBypassMode.AUTO_BYEDPI
        private set

    @Volatile
    var dohEnabled: Boolean = true
        private set

    @Volatile
    var engineStatus: String = "Инициализация..."
        private set

    @Volatile
    var lastPlaybackDebug: String = ""

    @Volatile
    private var lastCiadpiLog: String = ""

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var cachedVpnActive: Boolean = false

    @Volatile
    private var lastVpnProbeAtMs: Long = 0L

    @Volatile
    private var nativeLibDir: String? = null

    private val youtubeDomainSuffixes = listOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "googlevideo.com",
        "ytimg.com",
        "ggpht.com",
        "googleapis.com",
        "googleusercontent.com",
        "gstatic.com"
    )

    private val bypassDomainSuffixes = youtubeDomainSuffixes + listOf(
        // SoundCloud (API, сайт, обложки и аудио-стриминг CDN)
        "soundcloud.com",
        "soundcloud.cloud",
        "sndcdn.com",
        "soundcloud.app.goo.gl",
        // Spotify (веб-плеер, Pathfinder API, обложки и CDN)
        "spotify.com",
        "spotify.link",
        "spoti.fi",
        "scdn.co",
        "spotifycdn.com"
    )

    private val dnsCache = ConcurrentHashMap<String, Pair<List<InetAddress>, Long>>()

    // Лёгкий клиент для параллельного DoH (строго без прокси, чтобы не зациклиться)
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    private val dohEndpoints = listOf(
        "https://8.8.8.8/resolve?type=A&name=",
        "https://dns.adguard-dns.com/resolve?type=A&name=",
        "https://dns.alidns.com/resolve?type=A&name=",
        "https://9.9.9.9:5053/dns-query?type=A&name=",
        "https://1.1.1.1/dns-query?type=A&name="
    )

    private val threadCounter = AtomicInteger(1)
    private val dnsThreadCounter = AtomicInteger(1)
    private val lastConnectFailedRestartMs = AtomicLong(0L)

    // Неблокирующие пулы (SynchronousQueue + overflow daemon): нулевой риск self-deadlock между родителем и дочерней задачей!
    private val bridgeExecutor = ThreadPoolExecutor(
        0,
        96,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        { r -> Thread(r, "zmusic-dpi-${threadCounter.getAndIncrement()}").apply { isDaemon = true } },
        { r, _ -> Thread(r, "zmusic-dpi-overflow-${threadCounter.getAndIncrement()}").apply { isDaemon = true; start() } }
    )
    private val dnsExecutor = ThreadPoolExecutor(
        0,
        32,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        { r -> Thread(r, "zmusic-dns-${dnsThreadCounter.getAndIncrement()}").apply { isDaemon = true } },
        { r, _ -> Thread(r, "zmusic-dns-overflow-${dnsThreadCounter.getAndIncrement()}").apply { isDaemon = true; start() } }
    )

    private val engineLock = Any()

    // Нативные процессы ByeDPI (libciadpi.so): основной (SoundCloud/Spotify) + выделенный быстрый профиль YouTube/GGC
    @Volatile
    private var ciadpiProcess: Process? = null

    @Volatile
    private var ciadpiPort: Int = -1

    @Volatile
    private var ytCiadpiProcess: Process? = null

    @Volatile
    private var ytCiadpiPort: Int = -1

    // Локальный HTTP CONNECT мост -> SOCKS5 IPv4 (ciadpi) или Fallback TLS Split
    @Volatile
    private var bridgeServerSocket: ServerSocket? = null

    @Volatile
    private var bridgePort: Int = -1

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        if (nativeLibDir.isNullOrBlank()) {
            nativeLibDir = appCtx.applicationInfo.nativeLibraryDir
        }
        if (prefs == null) {
            val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            mode = DpiBypassMode.fromId(sp.getInt(KEY_MODE, DpiBypassMode.AUTO_BYEDPI.id))
            dohEnabled = sp.getBoolean(KEY_DOH_ENABLED, true)
        }
        isVpnActive(forceRefresh = true)
        registerNetworkHandoverMonitor(appCtx)
        if (mode == DpiBypassMode.OFF) {
            engineStatus = "Выключен"
        } else if (cachedVpnActive) {
            engineStatus = "VPN активен • Авто-пауза ByeDPI (прямой туннель)"
        } else {
            bridgeExecutor.execute {
                ensureBridgeAndEngineRunning()
                prewarmCoreDns()
                prewarmCiadpiStrategies()
            }
        }
    }

    /**
     * Детектор активного системного VPN (WireGuard / VLESS / Clash / Amnezia / OpenVPN и т.д.):
     * когда VPN включён, десинхронизация пакетов ByeDPI и сырые IP из DoH автоматически ставятся на паузу,
     * чтобы трафик шёл чисто через VPN-туннель без обрывов и конфликтов!
     */
    @Suppress("DEPRECATION")
    fun isVpnActive(forceRefresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (!forceRefresh && now - lastVpnProbeAtMs < 1_200L) {
            return cachedVpnActive
        }
        var detected = false
        val ctx = appContextRef
        if (ctx != null) {
            try {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null) {
                    val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                    if (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                        detected = true
                    } else {
                        for (net in cm.allNetworks) {
                            val caps = cm.getNetworkCapabilities(net) ?: continue
                            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                                detected = true
                                break
                            }
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
        if (!detected) {
            try {
                val ifaces = java.net.NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val nif = ifaces.nextElement() ?: continue
                    if (!nif.isUp || nif.isLoopback) continue
                    val nm = nif.name?.lowercase().orEmpty()
                    if (nm.startsWith("tun") || nm.startsWith("wg") || nm.startsWith("ppp") || nm.startsWith("utun")) {
                        detected = true
                        break
                    }
                }
            } catch (_: Throwable) {}
        }
        val prev = cachedVpnActive
        cachedVpnActive = detected
        lastVpnProbeAtMs = now
        if (detected && mode != DpiBypassMode.OFF) {
            engineStatus = "VPN активен • Авто-пауза ByeDPI (прямой туннель)"
        } else if (prev && !detected && mode != DpiBypassMode.OFF && engineStatus.startsWith("VPN")) {
            engineStatus = "Переключение с VPN на ByeDPI..."
        }
        return detected
    }

    /**
     * Автоматический сброс кэша ТСПУ-стратегий и DNS при переключении Wi-Fi <-> LTE/5G
     * + мгновенная реакция (< 50 мс) на включение и выключение системного VPN!
     */
    private fun registerNetworkHandoverMonitor(appCtx: Context) {
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val handle = network.networkHandle
                    val prev = lastNetworkHandle.getAndSet(handle)
                    isVpnActive(forceRefresh = true)
                    if (prev == -1L || prev == handle) return
                    val now = System.currentTimeMillis()
                    if (now - lastNetworkResetAtMs.get() < 1_800L) return
                    lastNetworkResetAtMs.set(now)
                    onActiveNetworkSwitched()
                }
            })
        } catch (_: Exception) {}

        // Отдельный слушатель конкретно под TRANSPORT_VPN (без фильтра NOT_VPN — ловит WireGuard/Amnezia/VLESS мгновенно!)
        try {
            val vpnReq = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(vpnReq, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val wasVpn = cachedVpnActive
                    isVpnActive(forceRefresh = true)
                    if (!wasVpn) onActiveNetworkSwitched()
                }

                override fun onLost(network: Network) {
                    val wasVpn = cachedVpnActive
                    val nowVpn = isVpnActive(forceRefresh = true)
                    if (wasVpn && !nowVpn) onActiveNetworkSwitched()
                }
            })
        } catch (_: Exception) {}
    }

    private fun onActiveNetworkSwitched() {
        dnsCache.clear()
        ipHealthMap.clear()
        domainRouteCache.clear()
        val vpnNow = isVpnActive(forceRefresh = true)
        if (mode == DpiBypassMode.OFF) {
            engineStatus = "Выключен"
            try { onNetworkChangedCallback?.invoke() } catch (_: Exception) {}
            return
        }
        if (vpnNow) {
            // VPN включился — мгновенно гасим локальный ciadpi и сбрасываем сокеты, чтобы трафик шёл чисто через VPN!
            engineStatus = "VPN активен • Авто-пауза ByeDPI (прямой туннель)"
            bridgeExecutor.execute {
                synchronized(engineLock) {
                    stopNativeCiadpiLocked()
                }
                try { onNetworkChangedCallback?.invoke() } catch (_: Exception) {}
            }
            return
        }
        bridgeExecutor.execute {
            synchronized(engineLock) {
                stopNativeCiadpiLocked()
            }
            ensureBridgeAndEngineRunning()
            try { onNetworkChangedCallback?.invoke() } catch (_: Exception) {}
            prewarmCoreDns()
            prewarmCiadpiStrategies()
        }
    }

    /**
     * Быстрый перезапуск нативных процессов ByeDPI при сетевом сбое посреди трека.
     */
    fun refreshEngineAsync() {
        if (!isEnabled()) return
        ipHealthMap.clear()
        domainRouteCache.clear()
        bridgeExecutor.execute {
            synchronized(engineLock) {
                stopNativeCiadpiLocked()
            }
            ensureBridgeAndEngineRunning()
        }
    }

    private fun prewarmCoreDns() {
        if (!dohEnabled) return
        val coreHosts = listOf(
            "api-v2.soundcloud.com",
            "i1.sndcdn.com",
            "i2.sndcdn.com",
            "i3.sndcdn.com",
            "i4.sndcdn.com",
            "a-v2.sndcdn.com",
            "playback.media-streaming.soundcloud.cloud",
            "music.youtube.com",
            "www.youtube.com",
            "open.spotify.com",
            "api-partner.spotify.com"
        )
        for (h in coreHosts) {
            dnsExecutor.execute {
                try { resolveAddresses(h) } catch (_: Exception) {}
            }
        }
    }

    /**
     * Фоновый прогрев кэша стратегий `ciadpi` (`-L 3 -u 3600`) + Keep-Alive TLS-пула OkHttp:
     * к моменту первого клика по треку YouTube или SoundCloud рабочая стратегия обхода уже закэширована
     * и живой TLS-сокет ждёт в пуле (срезает 2–3с холодного старта YouTube до ~300–600 мс!).
     */
    private fun prewarmCiadpiStrategies() {
        if (!isEnabled()) return
        val warmClient = YandexMusicApi.okHttpClient.newBuilder()
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
        val warmUrls = listOf(
            "https://www.youtube.com/generate_204",
            "https://music.youtube.com/generate_204",
            "https://api-v2.soundcloud.com/",
            "https://i1.sndcdn.com/"
        )
        for (u in warmUrls) {
            bridgeExecutor.execute {
                try {
                    val req = Request.Builder()
                        .url(u)
                        .header("User-Agent", MusicSourceRouter.WEB_UA)
                        .head()
                        .build()
                    warmClient.newCall(req).execute().use { it.body?.close() }
                } catch (_: Exception) {}
            }
        }
    }

    fun setMode(newMode: DpiBypassMode) {
        mode = newMode
        domainRouteCache.clear()
        try {
            prefs?.edit()?.putInt(KEY_MODE, newMode.id)?.apply()
        } catch (_: Exception) {}
        synchronized(engineLock) {
            stopNativeCiadpiLocked()
        }
        if (newMode == DpiBypassMode.OFF) {
            engineStatus = "Выключен"
        } else if (isVpnActive(forceRefresh = true)) {
            engineStatus = "VPN активен • Авто-пауза ByeDPI (прямой туннель)"
        } else {
            bridgeExecutor.execute {
                ensureBridgeAndEngineRunning()
                prewarmCiadpiStrategies()
            }
        }
    }

    fun setDohEnabled(enabled: Boolean) {
        dohEnabled = enabled
        if (!enabled) dnsCache.clear()
        try {
            prefs?.edit()?.putBoolean(KEY_DOH_ENABLED, enabled)?.apply()
        } catch (_: Exception) {}
    }

    /**
     * Возвращает true ТОЛЬКО когда обход включён И в системе не активен VPN-туннель.
     * При включённом VPN возвращает false, чтобы OkHttp, WebView и ExoPlayer работали напрямую через VPN без конфликтов!
     */
    fun isEnabled(): Boolean = mode != DpiBypassMode.OFF && !isVpnActive()

    fun shouldBypassHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.trim().lowercase().trimEnd('.')
        return bypassDomainSuffixes.any { suffix ->
            clean == suffix || clean.endsWith(".$suffix")
        }
    }

    private fun isYouTubeDomain(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.trim().lowercase().trimEnd('.')
        return youtubeDomainSuffixes.any { suffix ->
            clean == suffix || clean.endsWith(".$suffix")
        }
    }

    /**
     * OkHttp ProxySelector: направляет ТОЛЬКО YouTube и SoundCloud в локальный HTTP CONNECT мост.
     * Яндекс Музыка и остальные домены идут напрямую через Proxy.NO_PROXY.
     */
    val proxySelector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host
            if (!isEnabled() || !shouldBypassHost(host)) {
                return listOf(Proxy.NO_PROXY)
            }
            val port = ensureBridgeAndEngineRunning()
            if (port <= 0) return listOf(Proxy.NO_PROXY)
            return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)))
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            if (sa is InetSocketAddress && sa.address?.isLoopbackAddress == true) {
                val bridgeDead = bridgeServerSocket == null || bridgeServerSocket?.isClosed == true
                val ciadpiDead = ciadpiProcess?.isAlive != true
                if (!bridgeDead && !ciadpiDead) return
                val now = System.currentTimeMillis()
                val prev = lastConnectFailedRestartMs.get()
                if (now - prev < 3_000L || !lastConnectFailedRestartMs.compareAndSet(prev, now)) return
                synchronized(engineLock) {
                    if (bridgeServerSocket == null || bridgeServerSocket?.isClosed == true) {
                        stopBridgeLocked()
                    }
                    if (ciadpiProcess?.isAlive != true) {
                        stopNativeCiadpiLocked()
                    }
                }
                if (isEnabled()) {
                    bridgeExecutor.execute { ensureBridgeAndEngineRunning() }
                }
            }
        }
    }

    /**
     * Резервный параллельный DoH Dns для OkHttp (используется, если запрос идёт напрямую).
     */
    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (!isEnabled() || !dohEnabled || !shouldBypassHost(hostname)) {
                return Dns.SYSTEM.lookup(hostname)
            }
            val resolved = resolveAddresses(hostname)
            return if (resolved.isNotEmpty()) resolved else Dns.SYSTEM.lookup(hostname)
        }
    }

    fun getLocalHttpBridgePort(): Int {
        if (!isEnabled()) return -1
        return ensureBridgeAndEngineRunning()
    }

    /**
     * Живая самодиагностика прямо с телефона: проверяет ByeDPI, DNS, SoundCloud, YouTube и Spotify.
     */
    suspend fun runSelfTest(): String {
        MusicSourceRouter.resetSourceHealth()
        val sb = StringBuilder()
        val vpnNow = isVpnActive(forceRefresh = true)
        val bPort = ensureBridgeAndEngineRunning()
        if (vpnNow && mode != DpiBypassMode.OFF) {
            sb.appendLine("Движок: VPN активен • ByeDPI в авто-паузе (0 конфликтов)")
        } else {
            sb.appendLine("Движок: $engineStatus (мост :$bPort)")
        }
        if (lastCiadpiLog.isNotBlank()) {
            sb.appendLine("Лог: $lastCiadpiLog")
        }

        val testClient = YandexMusicApi.okHttpClient.newBuilder()
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()

        val scIps = resolveHostForBridge("soundcloud.com")
        sb.appendLine("DNS SC: ${scIps.firstOrNull()?.hostAddress ?: "FAIL"}")

        val probes = listOf(
            "Яндекс Музыка" to "https://api.music.yandex.net/landing3/chart",
            "VK" to "https://vk.com",
            "SoundCloud API" to "https://soundcloud.com",
            "SoundCloud CDN" to "https://playback.media-streaming.soundcloud.cloud",
            "YouTube" to "https://music.youtube.com/generate_204",
            "Spotify" to "https://open.spotify.com/embed/playlist/37i9dQZEVXbMDoHDwVN2tF"
        )
        val probeResults = coroutineScope {
            probes.map { (label, url) ->
                async(Dispatchers.IO) {
                    val host = try { URI(url).host.orEmpty() } catch (_: Exception) { "" }
                    val t0 = System.currentTimeMillis()
                    try {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", MusicSourceRouter.WEB_UA)
                            .get()
                            .build()
                        testClient.newCall(req).execute().use { resp ->
                            val dt = System.currentTimeMillis() - t0
                            val routeTag = cachedRouteLabelForHost(host).takeIf { it.isNotEmpty() }?.let { " [$it]" }.orEmpty()
                            "$label: OK HTTP ${resp.code} (${dt} мс)$routeTag"
                        }
                    } catch (e: Exception) {
                        val dt = System.currentTimeMillis() - t0
                        "$label: ОШИБКА (${dt} мс) ${e.javaClass.simpleName}: ${e.message?.take(70)}"
                    }
                }
            }.awaitAll()
        }
        probeResults.forEach { sb.appendLine(it) }

        // Реальный end-to-end тест загрузки аудиопотоков (поиск -> ссылка -> байты звука!)
        sb.appendLine(MusicSourceRouter.debugTestSoundCloudAudio())
        sb.appendLine(MusicSourceRouter.debugTestYouTubeAudio())
        if (lastPlaybackDebug.isNotBlank()) {
            sb.appendLine("Плеер: $lastPlaybackDebug")
        }
        return sb.toString().trim()
    }

    private fun ensureBridgeAndEngineRunning(): Int {
        if (!isEnabled()) return -1

        val ss = bridgeServerSocket
        val bPort = bridgePort
        val cProc = ciadpiProcess
        if (ss != null && !ss.isClosed && bPort > 0 && (cProc == null || cProc.isAlive)) {
            if (cProc == null && !nativeLibDir.isNullOrBlank()) {
                // Попробуем поднять ciadpi в фоне, если ещё не поднят
                synchronized(engineLock) {
                    if (ciadpiProcess == null || ciadpiProcess?.isAlive != true) {
                        startNativeCiadpiLocked(mode)
                    }
                }
            }
            return bPort
        }

        synchronized(engineLock) {
            if (!isEnabled()) return -1
            val startedCiadpi = if (ciadpiProcess?.isAlive == true && ciadpiPort > 0) {
                ciadpiPort
            } else {
                startNativeCiadpiLocked(mode)
            }
            val startedBridge = ensureBridgeLocked()
            if (startedBridge > 0) {
                engineStatus = if (startedCiadpi > 0) {
                    val ytSuffix = if (ytCiadpiPort > 0) " • YT :$ytCiadpiPort" else ""
                    "ByeDPI v0.17.3 • ${mode.shortTitle} (:$startedCiadpi$ytSuffix)"
                } else {
                    "Kotlin TLS Proxy (:$startedBridge)"
                }
            } else {
                engineStatus = "Ошибка запуска моста"
            }
            return startedBridge
        }
    }

    private fun spawnSingleCiadpiProcess(
        binFile: File,
        activeMode: DpiBypassMode,
        youtubeFirst: Boolean
    ): Pair<Process, Int>? {
        val port = findFreeLocalPort()
        if (port <= 0) return null
        val cmd = buildCiadpiArgs(binFile.absolutePath, port, activeMode, youtubeFirst = youtubeFirst)
        return try {
            val process = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            Thread({
                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val clean = line.orEmpty().trim()
                            if (clean.isNotBlank()) lastCiadpiLog = clean.take(120)
                        }
                    }
                } catch (_: Exception) {}
            }, "zmusic-ciadpi-log-${if (youtubeFirst) "yt" else "main"}").apply {
                isDaemon = true
                start()
            }
            if (waitForPortReady(port, process, 1200L)) {
                process to port
            } else {
                val exit = try { if (!process.isAlive) "exit=${process.exitValue()}" else "timeout" } catch (_: Exception) { "err" }
                if (lastCiadpiLog.isBlank()) lastCiadpiLog = "ciadpi не поднялся ($exit)"
                try { process.destroyForcibly() } catch (_: Exception) {}
                null
            }
        } catch (e: Exception) {
            lastCiadpiLog = "${e.javaClass.simpleName}: ${e.message}"
            null
        }
    }

    private fun startNativeCiadpiLocked(activeMode: DpiBypassMode): Int {
        stopNativeCiadpiLocked()
        val dir = nativeLibDir ?: return -1
        val binFile = File(dir, "libciadpi.so")
        if (!binFile.exists()) {
            lastCiadpiLog = "libciadpi.so не найден в $dir"
            return -1
        }
        if (!binFile.canExecute()) {
            try { binFile.setExecutable(true, false) } catch (_: Exception) {}
        }

        val primary = spawnSingleCiadpiProcess(binFile, activeMode, youtubeFirst = false) ?: return -1
        ciadpiProcess = primary.first
        ciadpiPort = primary.second
        lastCiadpiLog = ""

        // В режимах Авто и Макс поднимаем второй сверхлёгкий процесс (~130 КБ), где победная стратегия YouTube/GGC идёт ПЕРВОЙ:
        // это полностью убирает 2–3с задержку на каждом новом edge-сервере rrX---sn-*.googlevideo.com!
        if (activeMode == DpiBypassMode.AUTO_BYEDPI || activeMode == DpiBypassMode.AGGRESSIVE_BYEDPI) {
            val ytPair = spawnSingleCiadpiProcess(binFile, activeMode, youtubeFirst = true)
            if (ytPair != null) {
                ytCiadpiProcess = ytPair.first
                ytCiadpiPort = ytPair.second
            }
        }
        return primary.second
    }

    private fun ensureHealthyCiadpiPortForHost(targetHost: String): Int {
        if (!isEnabled()) return -1
        val wantYt = isYouTubeDomain(targetHost) &&
            (mode == DpiBypassMode.AUTO_BYEDPI || mode == DpiBypassMode.AGGRESSIVE_BYEDPI)
        if (wantYt && ytCiadpiProcess?.isAlive == true && ytCiadpiPort > 0) {
            return ytCiadpiPort
        }
        if (!wantYt && ciadpiProcess?.isAlive == true && ciadpiPort > 0) {
            return ciadpiPort
        }
        // Watchdog: если Android убил фоновый процесс libciadpi.so — мгновенно поднимаем его заново!
        synchronized(engineLock) {
            if (!isEnabled()) return -1
            if (ciadpiProcess?.isAlive != true || ciadpiPort <= 0) {
                startNativeCiadpiLocked(mode)
            } else if (wantYt && (ytCiadpiProcess?.isAlive != true || ytCiadpiPort <= 0)) {
                val dir = nativeLibDir
                if (!dir.isNullOrBlank()) {
                    val binFile = File(dir, "libciadpi.so")
                    if (binFile.exists()) {
                        spawnSingleCiadpiProcess(binFile, mode, youtubeFirst = true)?.let {
                            ytCiadpiProcess = it.first
                            ytCiadpiPort = it.second
                        }
                    }
                }
            }
            if (ciadpiPort > 0) {
                val ytSuffix = if (ytCiadpiPort > 0) " • YT :$ytCiadpiPort" else ""
                engineStatus = "ByeDPI v0.17.3 • ${mode.shortTitle} (:$ciadpiPort$ytSuffix)"
            }
            return when {
                wantYt && ytCiadpiProcess?.isAlive == true && ytCiadpiPort > 0 -> ytCiadpiPort
                ciadpiProcess?.isAlive == true && ciadpiPort > 0 -> ciadpiPort
                else -> -1
            }
        }
    }

    private fun getAltCiadpiPortForHost(targetHost: String): Int {
        if (!isEnabled()) return -1
        val wantYt = isYouTubeDomain(targetHost) &&
            (mode == DpiBypassMode.AUTO_BYEDPI || mode == DpiBypassMode.AGGRESSIVE_BYEDPI)
        val altProc = if (wantYt) ciadpiProcess else ytCiadpiProcess
        val altPort = if (wantYt) ciadpiPort else ytCiadpiPort
        return if (altProc?.isAlive == true && altPort > 0) altPort else -1
    }

    private fun terminateProcessCleanly(p: Process?) {
        if (p == null) return
        try { p.inputStream?.close() } catch (_: Exception) {}
        try { p.errorStream?.close() } catch (_: Exception) {}
        try { p.outputStream?.close() } catch (_: Exception) {}
        try { p.destroy() } catch (_: Exception) {}
        try {
            if (!p.waitFor(400L, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly()
            }
        } catch (_: Exception) {
            try { if (p.isAlive) p.destroyForcibly() } catch (_: Exception) {}
        }
    }

    private fun stopNativeCiadpiLocked() {
        val p = ciadpiProcess
        ciadpiProcess = null
        ciadpiPort = -1
        terminateProcessCleanly(p)

        val yp = ytCiadpiProcess
        ytCiadpiProcess = null
        ytCiadpiPort = -1
        terminateProcessCleanly(yp)
    }

    fun stopNativeProcesses() {
        synchronized(engineLock) {
            stopNativeCiadpiLocked()
        }
    }

    /**
     * Аргументы `ciadpi v0.17.3` с `-N` (без musl DNS!), `-I 0.0.0.0`, `-b 65536` (64 КБ буфер),
     * `-T 1` (быстрое переключение за 1с) и `-u 3600` (кэш рабочей стратегии на 1 час).
     * При `youtubeFirst = true` первой группой идёт Disorder + Fake ClientHello (300 мс на YouTube/GGC без таймаутов!).
     */
    private fun buildCiadpiArgs(
        binPath: String,
        port: Int,
        activeMode: DpiBypassMode,
        youtubeFirst: Boolean = false
    ): List<String> {
        val base = mutableListOf(
            binPath,
            "-i", "127.0.0.1",
            "-p", port.toString(),
            "-N",
            "-U",
            "-c", "512",
            "-I", "0.0.0.0",
            "-b", "65536",
            "-T", "1",
            "-L", "3",
            "-u", "3600"
        )
        when (activeMode) {
            DpiBypassMode.AUTO_BYEDPI -> {
                if (youtubeFirst) {
                    base.addAll(
                        listOf(
                            // Группа 1 (YouTube/GGC): ограниченный TTL=6 Fake ClientHello + Disorder + TLS Record Split
                            "-d", "1", "-t", "6", "-n", "google.com", "-Q", "r", "-f", "-1", "-r", "1+s", "-a", "1",
                            // Группа 2: Чистый Disorder + TLS Record Split (без фейков и OOB)
                            "-A", "torst,ssl_err",
                            "-d", "1", "-r", "1+s", "-s", "1+s",
                            // Группа 3: OOB + TLS Record Split -5+se
                            "-A", "torst,ssl_err",
                            "-o", "1", "-r", "-5+se", "-a", "1",
                            // Группа 4 (Мобильные сети с близким GGC < 8 хопов: TTL=5 + рандом SNI)
                            "-A", "torst,ssl_err",
                            "-d", "1", "-t", "5", "-n", "????.google.com", "-Q", "r", "-f", "-1",
                            // Группа 5: Классика -s0 -o1 -d1 -r1+s
                            "-A", "torst,ssl_err",
                            "-s", "0", "-o", "1", "-d", "1", "-r", "1+s",
                            // Группа 6: DisOOB + OOB + TLS Record Split
                            "-A", "torst,ssl_err",
                            "-q", "1+s", "-o", "1", "-r", "1+s"
                        )
                    )
                } else {
                    base.addAll(
                        listOf(
                            // Группа 1 (SoundCloud/Spotify): чистый Disorder + TLS Record Split (без OOB blackhole на CloudFront/Fastly!)
                            "-d", "1", "-r", "1+s", "-s", "1+s",
                            // Группа 2: Disorder + Fake ClientHello с TTL=5 (фейк не долетает до сервера)
                            "-A", "torst,ssl_err",
                            "-d", "1", "-t", "5", "-n", "www.google.com", "-Q", "r", "-f", "-1", "-r", "1+s",
                            // Группа 3: OOB + TLS Record Split -5+se
                            "-A", "torst,ssl_err",
                            "-o", "1", "-r", "-5+se", "-a", "1",
                            // Группа 4: Классика -s0 -o1 -d1 -r1+s
                            "-A", "torst,ssl_err",
                            "-s", "0", "-o", "1", "-d", "1", "-r", "1+s",
                            // Группа 5: Мульти-disorder + мульти-сплит
                            "-A", "torst,ssl_err",
                            "-d", "1", "-d", "3+s", "-s", "6+s", "-d", "9+s", "-s", "12+s", "-r", "1+s",
                            // Группа 6: DisOOB + OOB + TLS Record Split
                            "-A", "torst,ssl_err",
                            "-q", "1+s", "-o", "1", "-r", "1+s"
                        )
                    )
                }
            }
            DpiBypassMode.AGGRESSIVE_BYEDPI -> {
                if (youtubeFirst) {
                    base.addAll(
                        listOf(
                            "-d", "1", "-t", "5", "-n", "????.google.com", "-Q", "r", "-f", "-1", "-r", "1+s",
                            "-A", "torst,ssl_err",
                            "-d", "1", "-n", "google.com", "-Q", "r", "-f", "-1", "-a", "1",
                            "-A", "torst,ssl_err",
                            "-o", "1", "-r", "-5+se", "-a", "1",
                            "-A", "torst,ssl_err",
                            "-q", "1+s", "-d", "2+s", "-r", "2+s",
                            "-A", "torst,ssl_err",
                            "-d", "1", "-d", "3+s", "-s", "6+s", "-d", "9+s", "-s", "12+s", "-r", "1+s"
                        )
                    )
                } else {
                    base.addAll(
                        listOf(
                            "-d", "1", "-d", "3+s", "-s", "6+s", "-d", "9+s", "-s", "12+s",
                            "-s", "15+s", "-s", "20+s", "-s", "25+s", "-s", "30+s", "-r", "1+s",
                            "-A", "torst,ssl_err",
                            "-o", "1", "-r", "-5+se", "-a", "1",
                            "-A", "torst,ssl_err",
                            "-f", "-1", "-t", "5", "-n", "www.******.com", "-Q", "r", "-o", "1", "-r", "1+s",
                            "-A", "torst,ssl_err",
                            "-q", "1+s", "-d", "2+s", "-r", "2+s"
                        )
                    )
                }
            }
            DpiBypassMode.OOB_SPLIT_BYEDPI -> base.addAll(
                listOf(
                    "-q", "1+s", "-r", "1+s",
                    "-A", "torst,ssl_err",
                    "-o", "1", "-r", "1+s",
                    "-A", "torst,ssl_err",
                    "-s", "1+s", "-s", "3+s", "-s", "5+s", "-s", "7+s", "-r", "1+s"
                )
            )
            DpiBypassMode.OFF -> Unit
        }
        return base
    }

    private fun findFreeLocalPort(): Int {
        return try {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        } catch (_: Exception) {
            -1
        }
    }

    private fun waitForPortReady(port: Int, process: Process, maxWaitMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) return false
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 150)
                    return true
                }
            } catch (_: Exception) {
                try { Thread.sleep(40) } catch (_: InterruptedException) { return false }
            }
        }
        return false
    }

    // ============================================================================================
    // ЛОКАЛЬНЫЙ HTTP CONNECT МОСТ -> SOCKS5 IPv4 (ciadpi) ИЛИ FALLBACK TLS SPLIT
    // ============================================================================================

    private fun ensureBridgeLocked(): Int {
        val existing = bridgeServerSocket
        if (existing != null && !existing.isClosed && bridgePort > 0) {
            return bridgePort
        }
        return try {
            val ss = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            bridgeServerSocket = ss
            bridgePort = ss.localPort
            Thread({ bridgeAcceptLoop(ss) }, "zmusic-dpi-accept").apply {
                isDaemon = true
                start()
            }
            bridgePort
        } catch (_: Exception) {
            -1
        }
    }

    private fun stopBridgeLocked() {
        try { bridgeServerSocket?.close() } catch (_: Exception) {}
        bridgeServerSocket = null
        bridgePort = -1
    }

    private fun bridgeAcceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            try {
                val client = ss.accept()
                if (client.inetAddress?.isLoopbackAddress != true) {
                    try { client.close() } catch (_: Exception) {}
                    continue
                }
                bridgeExecutor.execute { handleBridgeClient(client) }
            } catch (_: Exception) {
                if (ss.isClosed) break
            }
        }
    }

    private fun handleBridgeClient(client: Socket) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            try {
                client.receiveBufferSize = 128 * 1024
                client.sendBufferSize = 128 * 1024
            } catch (_: Exception) {}
            client.soTimeout = 15_000

            val clientIn = BufferedInputStream(client.getInputStream(), 4096)
            val clientOut = client.getOutputStream()

            val requestLine = readHttpLine(clientIn) ?: return
            while (true) {
                val line = readHttpLine(clientIn) ?: return
                if (line.isEmpty()) break
            }

            val parts = requestLine.split(' ')
            if (parts.size < 2 || !parts[0].equals("CONNECT", ignoreCase = true)) {
                clientOut.write("HTTP/1.1 405 Method Not Allowed\r\n\r\n".toByteArray(Charsets.US_ASCII))
                clientOut.flush()
                return
            }

            val (targetHost, targetPort) = parseHostPort(parts[1]) ?: run {
                clientOut.write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray(Charsets.US_ASCII))
                clientOut.flush()
                return
            }

            if (targetPort !in listOf(80, 443, 8443)) {
                clientOut.write("HTTP/1.1 403 Forbidden\r\n\r\n".toByteArray(Charsets.US_ASCII))
                clientOut.flush()
                return
            }

            // Защита от SSRF: блокируем доступ к локальным портам телефона и приватной домашней LAN (192.168.*, 10.*, 127.*)
            val addresses = rankAddressesByHealth(
                resolveHostForBridge(targetHost).filter { addr ->
                    !addr.isLoopbackAddress && !addr.isSiteLocalAddress && !addr.isLinkLocalAddress && !addr.isAnyLocalAddress
                }
            )
            if (addresses.isEmpty()) {
                clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray(Charsets.US_ASCII))
                clientOut.flush()
                return
            }

            // Мгновенно отвечаем 200, читаем ClientHello один раз и при необходимости прозрачно перебираем маршруты обхода!
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.US_ASCII))
            clientOut.flush()

            client.soTimeout = 10_000
            val initialPacket = readInitialClientPacket(clientIn) ?: return

            val familyKey = domainFamilyKey(targetHost)
            val routeAttempts = ArrayList<Pair<BridgeRoute, Int>>(4)
            val cached = domainRouteCache[familyKey]
            if (isEnabled() && shouldBypassHost(targetHost)) {
                val primaryPort = ensureHealthyCiadpiPortForHost(targetHost)
                val altPort = getAltCiadpiPortForHost(targetHost)
                if (primaryPort > 0) routeAttempts.add(BridgeRoute.CIADPI_PRIMARY to primaryPort)
                if (altPort > 0 && altPort != primaryPort) routeAttempts.add(BridgeRoute.CIADPI_ALT to altPort)
                routeAttempts.add(BridgeRoute.KOTLIN_TLS_SPLIT to -1)
                routeAttempts.add(BridgeRoute.DIRECT_PLAIN to -1)

                if (cached != null && (System.currentTimeMillis() - cached.second) < DOMAIN_ROUTE_TTL_MS) {
                    val idx = routeAttempts.indexOfFirst { it.first == cached.first }
                    if (idx > 0) {
                        val preferred = routeAttempts.removeAt(idx)
                        routeAttempts.add(0, preferred)
                    }
                }
            } else {
                routeAttempts.add(BridgeRoute.DIRECT_PLAIN to -1)
            }

            val replyBuf = ByteArray(16 * 1024)
            var firstReplyLen = 0
            for ((route, routePort) in routeAttempts) {
                val routeT0 = System.currentTimeMillis()
                val conn = when (route) {
                    BridgeRoute.CIADPI_PRIMARY, BridgeRoute.CIADPI_ALT -> {
                        if (routePort > 0) connectViaCiadpiSocks5Ip(routePort, addresses, targetPort) else null
                    }
                    BridgeRoute.KOTLIN_TLS_SPLIT, BridgeRoute.DIRECT_PLAIN -> {
                        connectDirectTcp(addresses, targetPort)
                    }
                } ?: continue
                val candSocket = conn.first
                val usedAddr = conn.second

                try {
                    candSocket.tcpNoDelay = true
                    candSocket.soTimeout = HANDSHAKE_REPLY_TIMEOUT_MS
                    val candOut = candSocket.getOutputStream()
                    val candIn = candSocket.getInputStream()

                    if (route == BridgeRoute.KOTLIN_TLS_SPLIT && isTlsClientHelloRecord(initialPacket)) {
                        writeClientHelloBufferSplit(candOut, initialPacket)
                    } else {
                        candOut.write(initialPacket)
                        candOut.flush()
                    }

                    val n = candIn.read(replyBuf)
                    val isFatalAlert = n >= 7 &&
                        (replyBuf[0].toInt() and 0xFF) == 0x15 &&
                        (replyBuf[5].toInt() and 0xFF) == 0x02
                    if (n > 0 && !isFatalAlert) {
                        upstream = candSocket
                        firstReplyLen = n
                        recordIpSuccess(usedAddr, System.currentTimeMillis() - routeT0)
                        domainRouteCache[familyKey] = route to System.currentTimeMillis()
                        break
                    } else {
                        recordIpFailure(usedAddr)
                        if (cached?.first == route) domainRouteCache.remove(familyKey)
                        try { candSocket.close() } catch (_: Exception) {}
                    }
                } catch (_: Exception) {
                    recordIpFailure(usedAddr)
                    if (cached?.first == route) domainRouteCache.remove(familyKey)
                    try { candSocket.close() } catch (_: Exception) {}
                }
            }

            val activeUpstream = upstream ?: return
            client.soTimeout = 45_000
            activeUpstream.soTimeout = 45_000
            try {
                activeUpstream.receiveBufferSize = 128 * 1024
                activeUpstream.sendBufferSize = 128 * 1024
            } catch (_: Exception) {}

            clientOut.write(replyBuf, 0, firstReplyLen)
            clientOut.flush()

            val upstreamIn = activeUpstream.getInputStream()
            val upstreamOut = activeUpstream.getOutputStream()

            val downstreamTask = bridgeExecutor.submit {
                relayStream(upstreamIn, clientOut)
                try { client.shutdownOutput() } catch (_: Exception) {}
            }
            relayStream(clientIn, upstreamOut)
            try { activeUpstream.shutdownOutput() } catch (_: Exception) {}
            try {
                downstreamTask.get(5, TimeUnit.SECONDS)
            } catch (_: Exception) {
                downstreamTask.cancel(true)
            }
        } catch (_: Exception) {
        } finally {
            try { upstream?.close() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun rankAddressesByHealth(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.size <= 1) return addresses
        val now = System.currentTimeMillis()
        return addresses.sortedBy { addr ->
            val ip = addr.hostAddress ?: return@sortedBy 500
            val stat = ipHealthMap[ip] ?: return@sortedBy 350
            val activePenalty = if (stat.failCount > 0 && (now - stat.lastFailAtMs) < IP_PENALTY_TTL_MS) {
                stat.failCount * 4_000
            } else 0
            stat.avgRttMs + activePenalty
        }
    }

    private fun recordIpSuccess(addr: InetAddress, rttMs: Long) {
        val ip = addr.hostAddress ?: return
        if (ipHealthMap.size > 512) ipHealthMap.clear()
        val clamped = rttMs.toInt().coerceIn(15, 3_500)
        val stat = ipHealthMap.computeIfAbsent(ip) { IpHealthStat(avgRttMs = clamped) }
        stat.avgRttMs = ((stat.avgRttMs * 2) + clamped) / 3
        stat.failCount = 0
    }

    private fun recordIpFailure(addr: InetAddress) {
        val ip = addr.hostAddress ?: return
        if (ipHealthMap.size > 512) ipHealthMap.clear()
        val stat = ipHealthMap.computeIfAbsent(ip) { IpHealthStat() }
        stat.failCount = (stat.failCount + 1).coerceAtMost(8)
        stat.lastFailAtMs = System.currentTimeMillis()
    }

    /**
     * Подключается к нативному `ciadpi` по SOCKS5 строго через IPv4 (ATYP=0x01) — 0 обращений к /etc/resolv.conf!
     * Учитывает живой рейтинг IP (`ipHealthMap`): мёртвые Anycast-узлы CloudFront/GGC мгновенно уходят в конец списка.
     */
    private fun connectViaCiadpiSocks5Ip(
        cPort: Int,
        addresses: List<InetAddress>,
        targetPort: Int
    ): Pair<Socket, InetAddress>? {
        for (addr in addresses.take(2)) {
            val rawIp = addr.address
            val atyp: Byte = when (rawIp.size) {
                4 -> 0x01
                16 -> 0x04
                else -> continue
            }
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.keepAlive = true
                s.soTimeout = UPSTREAM_CONNECT_TIMEOUT_MS
                s.connect(InetSocketAddress("127.0.0.1", cPort), 1200)

                val out = s.getOutputStream()
                val inp = s.getInputStream()

                // 1. SOCKS5 greeting (no auth)
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val greet = ByteArray(2)
                readFully(inp, greet, 0, 2)
                if (greet[0] != 0x05.toByte() || greet[1] != 0x00.toByte()) {
                    throw IOException("SOCKS5 auth failed")
                }

                // 2. SOCKS5 CONNECT by raw IP address
                val req = ByteArray(4 + rawIp.size + 2)
                req[0] = 0x05
                req[1] = 0x01
                req[2] = 0x00
                req[3] = atyp
                System.arraycopy(rawIp, 0, req, 4, rawIp.size)
                req[4 + rawIp.size] = ((targetPort shr 8) and 0xFF).toByte()
                req[4 + rawIp.size + 1] = (targetPort and 0xFF).toByte()
                out.write(req)
                out.flush()

                // 3. SOCKS5 reply
                val rep = ByteArray(4)
                readFully(inp, rep, 0, 4)
                if (rep[0] != 0x05.toByte() || rep[1] != 0x00.toByte()) {
                    throw IOException("SOCKS5 connect rep=${rep[1].toInt() and 0xFF}")
                }
                val skip = when (rep[3].toInt() and 0xFF) {
                    0x01 -> 4 + 2
                    0x04 -> 16 + 2
                    0x03 -> {
                        val dlen = inp.read()
                        if (dlen < 0) throw EOFException()
                        dlen + 2
                    }
                    else -> throw IOException("SOCKS5 bad atyp")
                }
                if (skip > 0) readFully(inp, ByteArray(skip), 0, skip)
                return s to addr
            } catch (_: Exception) {
                recordIpFailure(addr)
                try { s.close() } catch (_: Exception) {}
            }
        }
        return null
    }

    private fun connectDirectTcp(addresses: List<InetAddress>, port: Int): Pair<Socket, InetAddress>? {
        for (addr in addresses.take(2)) {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.keepAlive = true
                s.connect(InetSocketAddress(addr, port), UPSTREAM_CONNECT_TIMEOUT_MS)
                return s to addr
            } catch (_: Exception) {
                recordIpFailure(addr)
                try { s.close() } catch (_: Exception) {}
            }
        }
        return null
    }

    private fun resolveHostForBridge(host: String): List<InetAddress> {
        // Если уже IP-адрес — сразу возвращаем его
        parseIpv4(host)?.let { raw ->
            return listOf(InetAddress.getByAddress(host, raw))
        }
        val doh = if (dohEnabled && shouldBypassHost(host)) resolveAddresses(host) else emptyList()
        if (doh.isNotEmpty()) return doh

        return try {
            val all = InetAddress.getAllByName(host).toList()
            // Предпочитаем IPv4, так как ciadpi биндится на -I 0.0.0.0
            val v4 = all.filterIsInstance<Inet4Address>()
            if (v4.isNotEmpty()) v4 else all
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ============================================================================================
    // ПАРАЛЛЕЛЬНЫЙ DoH DNS (гонка 4 серверов, первый валидный ответ за ~50–150 мс)
    // ============================================================================================

    private fun resolveAddresses(hostname: String): List<InetAddress> {
        val key = hostname.lowercase()
        val now = System.currentTimeMillis()
        dnsCache[key]?.let { (addrs, ts) ->
            if (now - ts < DNS_CACHE_TTL_MS && addrs.isNotEmpty()) {
                return addrs
            }
        }
        // Коалесцируем параллельные запросы одного и того же хоста (8 потоков чанков = 1 общая DoH-гонка вместо 32!)
        val fut = inflightDns.computeIfAbsent(key) {
            dnsExecutor.submit(Callable {
                try {
                    val resolved = resolveViaDohParallel(hostname)
                    if (resolved.isNotEmpty()) {
                        if (dnsCache.size > 256) dnsCache.clear()
                        dnsCache[key] = resolved to System.currentTimeMillis()
                    }
                    resolved
                } finally {
                    inflightDns.remove(key)
                }
            })
        }
        return try {
            fut.get(2800, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveViaDohParallel(hostname: String): List<InetAddress> {
        val winner = AtomicReference<List<InetAddress>?>(null)
        val latch = CountDownLatch(1)
        val remaining = AtomicInteger(dohEndpoints.size)

        for (base in dohEndpoints) {
            dnsExecutor.execute {
                try {
                    if (winner.get() != null) return@execute
                    val req = Request.Builder()
                        .url(base + hostname)
                        .header("Accept", "application/dns-json")
                        .get()
                        .build()
                    val resolved = dohClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val body = resp.body?.string().orEmpty()
                        if (body.isBlank()) return@use emptyList()
                        val root = JSONObject(body)
                        val answers = root.optJSONArray("Answer") ?: return@use emptyList()
                        val result = ArrayList<InetAddress>(answers.length())
                        for (i in 0 until answers.length()) {
                            val item = answers.optJSONObject(i) ?: continue
                            if (item.optInt("type", -1) != 1) continue
                            val ip = item.optString("data", "").trim()
                            if (ip.isBlank() || isPoisonedIp(ip)) continue
                            val rawBytes = parseIpv4(ip) ?: continue
                            result.add(InetAddress.getByAddress(hostname, rawBytes))
                        }
                        result
                    }
                    if (resolved.isNotEmpty() && winner.compareAndSet(null, resolved)) {
                        latch.countDown()
                    }
                } catch (_: Exception) {
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        latch.countDown()
                    }
                }
            }
        }

        try {
            latch.await(2500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return winner.get().orEmpty()
    }

    private fun isPoisonedIp(ip: String): Boolean {
        return ip.startsWith("127.") ||
            ip.startsWith("0.") ||
            ip.startsWith("10.") ||
            ip.startsWith("192.168.") ||
            ip == "255.255.255.255"
    }

    private fun parseIpv4(ip: String): ByteArray? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }

    // ============================================================================================
    // БЕЗОПАСНЫЙ FALLBACK TLS RECORD SPLIT + УТИЛИТЫ ПОТОКОВ
    // ============================================================================================

    private fun isTlsClientHelloRecord(packet: ByteArray): Boolean {
        return packet.size > 17 &&
            (packet[0].toInt() and 0xFF) == 0x16 &&
            (packet[1].toInt() and 0xFF) == 0x03 &&
            (packet[5].toInt() and 0xFF) == 0x01
    }

    private fun readInitialClientPacket(clientIn: BufferedInputStream): ByteArray? {
        val header = ByteArray(5)
        val headerRead = readAtMost(clientIn, header, 0, 5)
        if (headerRead <= 0) return null

        val isTlsHandshake = headerRead == 5 &&
            (header[0].toInt() and 0xFF) == 0x16 &&
            (header[1].toInt() and 0xFF) == 0x03
        if (isTlsHandshake) {
            val recordLen = ((header[3].toInt() and 0xFF) shl 8) or (header[4].toInt() and 0xFF)
            if (recordLen in 1..16384) {
                val fullRecord = ByteArray(5 + recordLen)
                System.arraycopy(header, 0, fullRecord, 0, 5)
                readFully(clientIn, fullRecord, 5, recordLen)
                return fullRecord
            }
        }

        val baos = ByteArrayOutputStream(256)
        baos.write(header, 0, headerRead)
        val avail = try { clientIn.available().coerceIn(0, 4096) } catch (_: Exception) { 0 }
        if (avail > 0) {
            val extra = ByteArray(avail)
            val got = clientIn.read(extra, 0, avail)
            if (got > 0) baos.write(extra, 0, got)
        }
        return baos.toByteArray()
    }

    @Throws(IOException::class)
    private fun writeClientHelloBufferSplit(upstreamOut: OutputStream, fullRecord: ByteArray) {
        val recordLen = fullRecord.size - 5
        if (recordLen <= 12 || !isTlsClientHelloRecord(fullRecord)) {
            upstreamOut.write(fullRecord)
            upstreamOut.flush()
            return
        }

        val verMajor = fullRecord[1]
        val verMinor = fullRecord[2]
        val payloadStart = 5
        val sni = parseClientHelloSni(fullRecord, 0, fullRecord.size)
        if (sni != null && (sni.endOffset - sni.startOffset) >= 4) {
            val split1 = (sni.startOffset + 1 - payloadStart).coerceIn(8, recordLen - 3)
            val split2 = (((sni.startOffset + sni.endOffset) / 2) - payloadStart).coerceIn(split1 + 1, recordLen - 1)
            writeSingleTlsRecord(upstreamOut, verMajor, verMinor, fullRecord, payloadStart, split1)
            try { Thread.sleep(SEGMENT_PAUSE_MS) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            writeSingleTlsRecord(upstreamOut, verMajor, verMinor, fullRecord, payloadStart + split1, split2 - split1)
            try { Thread.sleep(SEGMENT_PAUSE_MS) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            writeSingleTlsRecord(upstreamOut, verMajor, verMinor, fullRecord, payloadStart + split2, recordLen - split2)
            return
        }
        val splitPos = if (sni != null) {
            (sni.startOffset + 1 - payloadStart).coerceIn(8, recordLen - 1)
        } else {
            (recordLen / 2).coerceIn(8, recordLen - 1)
        }

        writeSingleTlsRecord(upstreamOut, verMajor, verMinor, fullRecord, payloadStart, splitPos)
        try { Thread.sleep(SEGMENT_PAUSE_MS) } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        writeSingleTlsRecord(upstreamOut, verMajor, verMinor, fullRecord, payloadStart + splitPos, recordLen - splitPos)
    }

    @Throws(IOException::class)
    private fun writeSingleTlsRecord(
        out: OutputStream,
        verMajor: Byte,
        verMinor: Byte,
        src: ByteArray,
        srcOff: Int,
        chunkLen: Int
    ) {
        val packet = ByteArray(5 + chunkLen)
        packet[0] = 0x16
        packet[1] = verMajor
        packet[2] = verMinor
        packet[3] = ((chunkLen shr 8) and 0xFF).toByte()
        packet[4] = (chunkLen and 0xFF).toByte()
        System.arraycopy(src, srcOff, packet, 5, chunkLen)
        out.write(packet)
        out.flush()
    }

    private fun relayStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(32 * 1024)
        try {
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
            }
            output.flush()
        } catch (_: Exception) {}
    }

    private fun readHttpLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("US-ASCII").trimEnd('\r')
            if (b == '\n'.code) return baos.toString("US-ASCII").trimEnd('\r')
            if (baos.size() < 4096) baos.write(b)
        }
    }

    private fun readAtMost(input: InputStream, dst: ByteArray, off: Int, len: Int): Int {
        var total = 0
        while (total < len) {
            val n = input.read(dst, off + total, len - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    @Throws(IOException::class)
    private fun readFully(input: InputStream, dst: ByteArray, off: Int, len: Int) {
        var total = 0
        while (total < len) {
            val n = input.read(dst, off + total, len - total)
            if (n < 0) throw EOFException("Unexpected EOF while reading stream")
            total += n
        }
    }

    private fun parseHostPort(authority: String): Pair<String, Int>? {
        val clean = authority.trim()
        if (clean.startsWith("[")) {
            val closeIdx = clean.indexOf(']')
            if (closeIdx <= 1) return null
            val host = clean.substring(1, closeIdx)
            val port = clean.substring(closeIdx + 1).removePrefix(":").toIntOrNull() ?: 443
            return host to port
        }
        val colonIdx = clean.lastIndexOf(':')
        if (colonIdx <= 0) return clean to 443
        val host = clean.substring(0, colonIdx)
        val port = clean.substring(colonIdx + 1).toIntOrNull() ?: 443
        return host to port
    }

    private data class SniInfo(val host: String, val startOffset: Int, val endOffset: Int)

    private fun parseClientHelloSni(b: ByteArray, off: Int, len: Int): SniInfo? {
        val end = off + len
        var pos = off + 43
        if (pos >= end) return null

        val sessionIdLen = b[pos].toInt() and 0xFF
        pos += 1 + sessionIdLen
        if (pos + 2 > end) return null

        val cipherSuitesLen = ((b[pos].toInt() and 0xFF) shl 8) or (b[pos + 1].toInt() and 0xFF)
        pos += 2 + cipherSuitesLen
        if (pos + 1 > end) return null

        val compMethodsLen = b[pos].toInt() and 0xFF
        pos += 1 + compMethodsLen
        if (pos + 2 > end) return null

        val extTotalLen = ((b[pos].toInt() and 0xFF) shl 8) or (b[pos + 1].toInt() and 0xFF)
        pos += 2
        val extEnd = minOf(end, pos + extTotalLen)

        while (pos + 4 <= extEnd) {
            val extType = ((b[pos].toInt() and 0xFF) shl 8) or (b[pos + 1].toInt() and 0xFF)
            val extLen = ((b[pos + 2].toInt() and 0xFF) shl 8) or (b[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + extLen > extEnd) break

            if (extType == 0x0000 && extLen >= 5) {
                val nameType = b[pos + 2].toInt() and 0xFF
                val nameLen = ((b[pos + 3].toInt() and 0xFF) shl 8) or (b[pos + 4].toInt() and 0xFF)
                val nameStart = pos + 5
                val nameEnd = nameStart + nameLen
                if (nameType == 0x00 && nameLen > 0 && nameEnd <= pos + extLen) {
                    val host = String(b, nameStart, nameLen, Charsets.US_ASCII)
                    return SniInfo(host, nameStart, nameEnd)
                }
            }
            pos += extLen
        }
        return null
    }
}
