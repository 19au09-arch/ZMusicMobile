@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.zmusic.mobile.player

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.media3.common.AudioAttributes as ExoAudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.zmusic.mobile.model.AudioOutputDevice
import com.zmusic.mobile.model.BrowseScreenMode
import com.zmusic.mobile.model.CurationCard
import com.zmusic.mobile.model.EqPreset
import com.zmusic.mobile.model.ListeningHistoryEntry
import com.zmusic.mobile.model.LyricLine
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.RepeatMode
import com.zmusic.mobile.model.SavedYandexAccount
import com.zmusic.mobile.model.SearchAlbumItem
import com.zmusic.mobile.model.SearchArtistItem
import com.zmusic.mobile.model.StreamQuality
import com.zmusic.mobile.model.StudioSoundMode
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.UserPlaylist
import com.zmusic.mobile.model.UserProfile
import com.zmusic.mobile.model.YearStatsSummary
import com.zmusic.mobile.model.WaveCharacter
import com.zmusic.mobile.model.WaveLanguage
import com.zmusic.mobile.model.WaveMood
import com.zmusic.mobile.model.WaveTuningConfig
import com.zmusic.mobile.model.ZVisualTheme
import com.zmusic.mobile.model.splitTrackArtists
import com.zmusic.mobile.network.ApkDownloadResult
import com.zmusic.mobile.network.DpiBypass
import com.zmusic.mobile.network.DpiBypassMode
import com.zmusic.mobile.network.GitHubReleaseInfo
import com.zmusic.mobile.network.GitHubUpdater
import com.zmusic.mobile.network.MusicSourceRouter
import com.zmusic.mobile.network.TelegramCloudVault
import com.zmusic.mobile.network.TgResult
import com.zmusic.mobile.network.UpdateCheckResult
import com.zmusic.mobile.network.YandexMusicApi
import com.zmusic.mobile.network.isValidBotTokenFormat
import com.zmusic.mobile.security.SecureTokenVault
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@Stable
class ZAudioController(context: Context) {
    val appContext: Context = context.applicationContext
    // Определяем класс устройства ДО создания ExoPlayer-дек (размер буфера зависит от облегчённого режима)
    @Suppress("unused")
    private val perfInitDone: Unit = com.zmusic.mobile.perf.DevicePerf.init(appContext)
    private val prefs = appContext.getSharedPreferences("zmusic_mobile_prefs", Context.MODE_PRIVATE)
    private val coroutineExceptionHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, err ->
        DpiBypass.lastPlaybackDebug = "CORO_ERR: ${err.javaClass.simpleName} ${err.message?.take(60).orEmpty()}"
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineExceptionHandler)
    @Volatile
    private var isAppendingWave = false

    private val offlineDir = File(appContext.filesDir, "offline_tracks")
    private val legacyAudioCacheDir = File(appContext.cacheDir, "audio_cache")
    private val snapshotFile = File(appContext.filesDir, "library_snapshot_v2.json")
    private val externalLikesFile = File(appContext.filesDir, "external_liked_tracks_v1.json")
    private val statsHistoryFile = File(appContext.filesDir, "history_stats_v1.json")
    private val libraryVaultFile = File(appContext.filesDir, "zmusic_library_vault_v3.json")
    private val likedCustomOrderFile = File(appContext.filesDir, "liked_custom_order_v1.json")
    private val tgAudioMapFile = File(appContext.filesDir, "tg_audio_map_v1.json")
    private val statsFileMutex = Mutex()
    private val externalLikesFileMutex = Mutex()
    private val snapshotFileMutex = Mutex()
    private val libraryVaultMutex = Mutex()
    private val likedCustomOrderMutex = Mutex()
    private val tgAudioMapMutex = Mutex()

    private suspend fun writeJsonFileAtomically(mutex: Mutex, dest: File, payload: String) {
        mutex.withLock {
            val parent = dest.parentFile ?: return
            if (!parent.exists()) parent.mkdirs()
            val tmp = File(parent, "${dest.name}.${System.nanoTime()}.tmp")
            try {
                tmp.writeText(payload, Charsets.UTF_8)
                if (!tmp.renameTo(dest)) {
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                }
            } catch (_: Exception) {
                try { tmp.delete() } catch (_: Exception) {}
            }
        }
    }
    private val initialHydrationDone = CompletableDeferred<Unit>()
    var isInitialHydrating by mutableStateOf(true)
        private set
    private var downloadedIndexRefreshJob: Job? = null

    private data class ExternalLikeRecord(
        val track: TrackItem,
        val likedAtMs: Long,
        val anchorYandexIds: List<String>
    )

    private data class ParsedHistoryStats(
        val listenedSec: Long,
        val tracksCount: Int,
        val artistCounts: Map<String, Int>,
        val history: List<ListeningHistoryEntry>,
        val recent: List<TrackItem>
    )

    private data class ParsedLibrarySnapshot(
        val profile: UserProfile,
        val liked: List<TrackItem>,
        val totalLikedCount: Int,
        val chart: List<TrackItem>,
        val curations: List<CurationCard>,
        val savedLastId: String
    )

    private data class StartupHydrationData(
        val downloadedIds: Set<String>,
        val playlists: List<UserPlaylist>,
        val savedAccounts: List<SavedYandexAccount>,
        val needsPersistAccounts: Boolean,
        val historyStats: ParsedHistoryStats?,
        val externalLikes: List<ExternalLikeRecord>,
        val snapshot: ParsedLibrarySnapshot?,
        val likedCustomOrder: List<String>,
        val autoRestoredBackup: FullBackupPayload?,
        val autoRestoreSourceLabel: String,
        val tgAudioMap: Map<String, String>
    )

    private val externalLikedRecords = ArrayList<ExternalLikeRecord>()
    private val likedCustomOrderIds = ArrayList<String>()
    var hasCustomLikedOrder by mutableStateOf(false)
        private set
    val pendingRedownloadTracks = mutableStateListOf<TrackItem>()
    var showFreshInstallBackupHint by mutableStateOf(false)
        private set
    var lastBackupStatusNote by mutableStateOf("")
        private set
    private var lastSavedVaultFingerprint: Int = 0

    // --- Telegram Cloud Vault (BYOB — личный бот из @BotFather, 0 серверов) ---
    private val telegramAudioFileIds = ConcurrentHashMap<String, String>()
    private var telegramBotToken: String = SecureTokenVault.decryptOrPlain(prefs.getString("tg_bot_token_enc", "") ?: "")
    var telegramChatId by mutableStateOf(prefs.getString("tg_chat_id", "") ?: "")
        private set
    var telegramBotUsername by mutableStateOf(prefs.getString("tg_bot_username", "") ?: "")
        private set
    var telegramChatTitle by mutableStateOf(prefs.getString("tg_chat_title", "") ?: "")
        private set
    var telegramAutoSync by mutableStateOf(prefs.getBoolean("tg_auto_sync", true))
        private set
    var telegramAutoUploadAudio by mutableStateOf(prefs.getBoolean("tg_auto_upload_audio", false))
        private set
    var telegramPendingBotUsername by mutableStateOf("")
        private set
    var telegramSyncBusy by mutableStateOf(false)
        private set
    var telegramSyncStatus by mutableStateOf("")
        private set
    var telegramAudioCount by mutableIntStateOf(0)
        private set
    val isTelegramConnected: Boolean
        get() = telegramBotToken.isNotBlank() && telegramChatId.isNotBlank()
    private var lastSyncedTelegramFingerprint: Int = 0
    private var telegramSyncJob: Job? = null
    private var telegramAudioUploadJob: Job? = null

    // --- Живой реактивный BPM-пульс баса напрямую из PCM-буфера ExoPlayer (0 разрешений микрофона, 0 аллокаций!) ---
    private val _bpmPulseFlow = MutableStateFlow(0f)
    val bpmPulseFlow: StateFlow<Float> = _bpmPulseFlow.asStateFlow()

    var bpmPulseEnabled by mutableStateOf(prefs.getBoolean("bpm_pulse_enabled", true))
        private set
    var motionCoverEnabled by mutableStateOf(prefs.getBoolean("motion_cover_enabled", true))
        private set
    var dynamicAccentEnabled by mutableStateOf(prefs.getBoolean("dynamic_accent_enabled", true))
        private set
    var arthasSecretUnlocked by mutableStateOf(prefs.getBoolean("arthas_secret_unlocked", false))
        private set
    var simpleSettingsMode by mutableStateOf(prefs.getBoolean("simple_settings_mode_v1", false))
        private set

    // --- Новые аудио-функции (#1 Gapless, #2 Loudness Norm, #4 Play/Pause Fade, #5 Ручное качество, #31 Гарнитура, #32 Fade-Out сна) ---
    var gaplessEnabled by mutableStateOf(prefs.getBoolean("gapless_enabled", true))
        private set
    var loudnessNormEnabled by mutableStateOf(prefs.getBoolean("loudness_norm", true))
        private set
    var playPauseFadeMs by mutableIntStateOf(prefs.getInt("play_pause_fade_ms", 260))
        private set
    var streamQuality by mutableStateOf(StreamQuality.fromId(prefs.getInt("stream_quality", StreamQuality.HIGH_320.id)))
        private set
    var activeMusicSource by mutableStateOf(MusicSource.fromId(prefs.getInt("music_source", MusicSource.YANDEX.id)))
        private set
    var autoResumeOnHeadset by mutableStateOf(prefs.getBoolean("auto_resume_headset", true))
    var autoDownloadFavorites by mutableStateOf(prefs.getBoolean("auto_download_favorites", false))
        private set
    var sleepFadeOutEnabled by mutableStateOf(prefs.getBoolean("sleep_fade_out", true))
        private set
    var dpiBypassMode by mutableStateOf(run { DpiBypass.init(appContext); DpiBypass.mode })
        private set
    var dpiDohEnabled by mutableStateOf(DpiBypass.dohEnabled)
        private set
    var dpiTestRunning by mutableStateOf(false)
        private set
    var dpiTestReport by mutableStateOf("")
        private set

    // --- Алгоритмический 32-bit студийный мастеринг (ZStudioDspAudioProcessor) ---
    var studioSoundMode by mutableStateOf(
        StudioSoundMode.fromId(prefs.getInt("studio_sound_mode", StudioSoundMode.HIFI_CRYSTAL.id))
    )
        private set
    var studioSoundIntensity by mutableFloatStateOf(prefs.getFloat("studio_sound_intensity", 0.72f))
        private set
    var studioStereoWidth by mutableFloatStateOf(prefs.getFloat("studio_stereo_width", 1.24f))
        private set
    private val studioDspProcessors = CopyOnWriteArrayList<ZStudioDspAudioProcessor>()

    private fun syncDspProcessor(proc: ZStudioDspAudioProcessor) {
        proc.mode = studioSoundMode
        proc.intensity = studioSoundIntensity
        proc.stereoWidth = studioStereoWidth
    }

    // --- Автообновления через GitHub Releases (19au09-arch/ZMusicMobile) ---
    var githubUpdateChecking by mutableStateOf(false)
        private set
    var githubUpdateDownloading by mutableStateOf(false)
        private set
    var githubUpdateProgress by mutableFloatStateOf(0f)
        private set
    var githubUpdateStatus by mutableStateOf("Текущая версия: v${GitHubUpdater.currentVersionName()}")
        private set
    var availableGithubRelease by mutableStateOf<GitHubReleaseInfo?>(null)
        private set
    var showUpdateSheet by mutableStateOf(false)
        private set
    var githubUpdateStage by mutableStateOf("")
        private set
    var githubUpdateSpeedText by mutableStateOf("")
        private set
    var githubUpdateError by mutableStateOf<String?>(null)
        private set
    var githubUpdateAwaitingPermission by mutableStateOf(false)
        private set
    var githubUpdateReadyApk by mutableStateOf<java.io.File?>(null)
        private set
    var hasReadyUpdateApk by mutableStateOf(false)
        private set
    private var githubUpdateReadyTag: String = ""
    private var lastTrackSwitchAtMs: Long = 0L
    private var githubUpdateReadySha256: String? = null
    private var githubUpdateJob: Job? = null
    private var githubUpdateDownloadJob: Job? = null

    val beatSyncEngine = BeatSyncEngine()
    @Volatile
    private var estimatedAudioOutputLatencyMs: Long = 155L

    private fun refreshEstimatedOutputLatency() {
        val hasBt = try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { d ->
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= 31 && (
                        d.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                        ))
            } == true
        } catch (_: Throwable) {
            false
        }
        estimatedAudioOutputLatencyMs = if (hasBt) 245L else 155L
    }

    private val pcmTapSink = object : TeeAudioProcessor.AudioBufferSink {
        private var encoding = C.ENCODING_PCM_16BIT

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            this.encoding = encoding
            beatSyncEngine.configure(
                sampleRateHz = sampleRateHz,
                channelCount = channelCount,
                isFloat = encoding == C.ENCODING_PCM_FLOAT
            )
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            if (!bpmPulseEnabled) return
            val rem = buffer.remaining()
            val is16Bit = encoding == C.ENCODING_PCM_16BIT
            val isFloat = encoding == C.ENCODING_PCM_FLOAT
            if ((!is16Bit && !isFloat) || rem < 64) return
            val latest = beatSyncEngine.processPcmBuffer(
                buffer = buffer,
                isFloat = isFloat,
                nowMs = android.os.SystemClock.elapsedRealtime(),
                outputLatencyMs = estimatedAudioOutputLatencyMs
            )
            if (abs(latest - _bpmPulseFlow.value) >= 0.02f || (latest == 0f && _bpmPulseFlow.value != 0f)) {
                _bpmPulseFlow.value = latest
            }
        }
    }

    private val renderersFactory = object : DefaultRenderersFactory(appContext) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): AudioSink {
            // Отдельный экземпляр ZStudioDspAudioProcessor на каждую деку (deckA / deckB) — безопасный одновременный DJ-кроссфейд!
            val studioDsp = ZStudioDspAudioProcessor().also {
                syncDspProcessor(it)
                studioDspProcessors.add(it)
            }
            return DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(studioDsp, TeeAudioProcessor(pcmTapSink)))
                .build()
        }
    }

    // --- Потоковый дисковый кэш Media3 (180 МБ, LRU) + выделенный быстрый HTTP-пул ExoPlayer ---
    private val streamCache: SimpleCache = getOrCreateSimpleCache(appContext)
    private val mediaStreamHttpClient = YandexMusicApi.okHttpClient.newBuilder()
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 12
        })
        .connectionPool(okhttp3.ConnectionPool(12, 5, TimeUnit.MINUTES))
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
    private val multiSourceCallFactory = Call.Factory { request ->
        val ua = MusicSourceRouter.resolveUserAgentForStreamUrl(request.url.toString())
        val adjusted = request.newBuilder()
            .header("User-Agent", ua)
            .build()
        mediaStreamHttpClient.newCall(adjusted)
    }
    private val okHttpDataSourceFactory = OkHttpDataSource.Factory(multiSourceCallFactory)
    private val chunkedUpstreamFactory = BypassChunkedDataSourceFactory(okHttpDataSourceFactory)
    private val upstreamFactory = DefaultDataSource.Factory(appContext, chunkedUpstreamFactory)
    private val hlsMediaSourceFactory = HlsMediaSource.Factory(upstreamFactory)
        .setAllowChunklessPreparation(true)
    private val cacheDataSourceFactory = CacheDataSource.Factory()
        .setCache(streamCache)
        .setUpstreamDataSourceFactory(upstreamFactory)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    // Включаем постоянный битрейт-сикинг для ВСЕХ MP3/ADTS (Яндекс, VK, SoundCloud progressive):
    // без этого треки без таблицы Xing/VBRI сбрасывались на 0:00 при перемотке в середину!
    private val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)
        .setConstantBitrateSeekingAlwaysEnabled(true)
    private val localDirectFactory = DefaultMediaSourceFactory(appContext, extractorsFactory)
        .setDataSourceFactory(upstreamFactory)
    private val cachedProgressiveFactory = DefaultMediaSourceFactory(appContext, extractorsFactory)
        .setDataSourceFactory(cacheDataSourceFactory)
    // Маршрутизатор источников Media3: локальные file:// и content:// идут напрямую мимо кэша (0 мс старт!),
    // HLS (.m3u8 / SoundCloud CDN) всегда идёт через BypassChunkedDataSource мимо SimpleCache.
    private val routingMediaSourceFactory = object : androidx.media3.exoplayer.source.MediaSource.Factory by cachedProgressiveFactory {
        override fun createMediaSource(mediaItem: MediaItem): androidx.media3.exoplayer.source.MediaSource {
            val cfg = mediaItem.localConfiguration
            val uriStr = cfg?.uri?.toString().orEmpty()
            if (uriStr.startsWith("file:", ignoreCase = true) || uriStr.startsWith("content:", ignoreCase = true)) {
                return localDirectFactory.createMediaSource(mediaItem)
            }
            val isHls = cfg?.mimeType == MimeTypes.APPLICATION_M3U8 || (uriStr.isNotBlank() && isHlsStreamUrl(uriStr))
            return if (isHls) {
                hlsMediaSourceFactory.createMediaSource(mediaItem)
            } else {
                cachedProgressiveFactory.createMediaSource(mediaItem)
            }
        }
    }

    // --- Две равноправные аудио-деки ExoPlayer для настоящего DJ-кроссфейда между ЛЮБЫМИ площадками ---
    // (WAKE_MODE_NETWORK держит CPU + Wi-Fi в фоне; единый AudioFocus в контроллере позволяет декам звучать одновременно!)
    private fun createAudioDeck(): ExoPlayer = ExoPlayer.Builder(appContext)
        .setRenderersFactory(renderersFactory)
        .setMediaSourceFactory(routingMediaSourceFactory)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ if (com.zmusic.mobile.perf.DevicePerf.liteModeFast) 18_000 else 28_000,
                    /* maxBufferMs = */ if (com.zmusic.mobile.perf.DevicePerf.liteModeFast) 50_000 else 90_000,
                    /* bufferForPlaybackMs = */ 350,
                    /* bufferForPlaybackAfterRebufferMs = */ 1_200
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        )
        .setAudioAttributes(
            ExoAudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            /* handleAudioFocus = */ false
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val deckA: ExoPlayer = createAudioDeck()
    private val deckB: ExoPlayer = createAudioDeck()
    private var activeDeck: ExoPlayer = deckA
    private val standbyDeck: ExoPlayer
        get() = if (activeDeck === deckA) deckB else deckA
    private val exoPlayer: ExoPlayer
        get() = activeDeck

    // --- Единый менеджер аудиофокуса Android (корректно работает с двумя одновременными деками) ---
    private var audioFocusGranted = false
    private var pausedByTransientFocusLoss = false
    val isPausedByTransientAudioFocus: Boolean
        get() = pausedByTransientFocusLoss
    private var audioFocusRequestObj: AudioFocusRequest? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        runOnMain {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    abandonAudioFocus()
                    pausedByTransientFocusLoss = false
                    if (isPlaying) pause(instant = true)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (isPlaying) {
                        pausedByTransientFocusLoss = true
                        pause(instant = true, fromTransientFocus = true)
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (isPlaying && !isCrossfading) {
                        activeDeck.volume = (computeTargetPlayerVolume() * 0.25f).coerceAtLeast(0.05f)
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    audioFocusGranted = true
                    if (pausedByTransientFocusLoss) {
                        pausedByTransientFocusLoss = false
                        resume()
                    } else if (isPlaying && !isCrossfading) {
                        activeDeck.volume = computeTargetPlayerVolume()
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun requestAudioFocusIfNeeded() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequestObj ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(audioFocusListener, Handler(Looper.getMainLooper()))
                    .build()
                    .also { audioFocusRequestObj = it }
                am.requestAudioFocus(req)
            } else {
                am.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
            audioFocusGranted = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun abandonAudioFocus() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequestObj
                if (req != null) {
                    am.abandonAudioFocusRequest(req)
                }
            } else if (audioFocusGranted) {
                am.abandonAudioFocus(audioFocusListener)
            }
        } catch (_: Exception) {}
        audioFocusGranted = false
    }

    // --- Состояние двухдекового Equal-Power кроссфейда ---
    private var crossfadePrepJob: Job? = null
    private var crossfadeMixJob: Job? = null
    private var crossfadePreparedForTrackId: String = ""
    private var crossfadePreparedNextIdx: Int = -1
    private var crossfadePreparedNextTrackId: String = ""
    private var crossfadeStandbyReady: Boolean = false
    private var crossfadeTriggeredForTrackId: String = ""
    private var isCrossfading: Boolean = false

    // --- Авторизация, профиль и мультиаккаунт (#28, зашифровано через AndroidKeyStore AES-256-GCM) ---
    var oauthToken by mutableStateOf(SecureTokenVault.decryptOrPlain(prefs.getString("oauth_token", "") ?: ""))
        private set
    var userProfile by mutableStateOf(UserProfile())
        private set
    val savedAccounts = mutableStateListOf<SavedYandexAccount>()
    var isSyncingLibrary by mutableStateOf(false)
        private set
    var toastMessage by mutableStateOf("")
        private set

    // --- Списки, подборки, плейлисты и удобное пакетное скачивание (#6) ---
    val likedTracks = mutableStateListOf<TrackItem>()
    var likedListVersion by mutableIntStateOf(0)
        private set
    private val likedIdsSet = HashSet<String>()
    private val recentPendingYandexLikes = HashMap<String, TrackItem>()
    private val recentPendingYandexUnlikes = HashMap<String, Long>()
    var totalLikedCount by mutableIntStateOf(0)
        private set
    val chartTracks = mutableStateListOf<TrackItem>()
    val curations = mutableStateListOf<CurationCard>()

    var batchDownloadTotal by mutableIntStateOf(0)
        private set
    var batchDownloadDone by mutableIntStateOf(0)
        private set
    var batchDownloadLabel by mutableStateOf("")
        private set
    var batchDownloadCurrentTitle by mutableStateOf("")
        private set
    var batchDownloadPaused by mutableStateOf(false)
        private set
    var batchDownloadFailedCount by mutableIntStateOf(0)
        private set
    var batchDownloadSpeedText by mutableStateOf("")
        private set
    val lastFailedDownloadTracks = mutableStateListOf<TrackItem>()
    val isBatchDownloading: Boolean
        get() = batchDownloadTotal > 0

    // --- Локальная музыка на телефоне + редактор тегов/обложки/обрезки ---
    val trackOverrideStore = TrackMetadataOverrideStore(appContext)
    val localDeviceTracks = mutableStateListOf<TrackItem>()
    var localDeviceVersion by mutableIntStateOf(0)
        private set
    var isScanningLocalTracks by mutableStateOf(false)
        private set
    var hasLocalAudioPermission by mutableStateOf(LocalDeviceMusicManager.hasAudioReadPermission(appContext))
        private set
    var filterLocalTracksMaxDuration by mutableStateOf(prefs.getBoolean("filter_local_max_330_v1", true))
        private set
    var devModeUnlocked by mutableStateOf(prefs.getBoolean("dev_mode_unlocked_v1", false))
        private set
    var devEditCloudTracksEnabled by mutableStateOf(prefs.getBoolean("dev_edit_cloud_tracks_v1", false))
        private set
    private var localMediaObserver: ContentObserver? = null
    private var localMediaRefreshJob: Job? = null
    private var pendingLocalMediaRescan: Boolean = false
    private var lastLocalAutoScanMs: Long = 0L

    // --- Мультикатегорийный поиск + Поиск по строчке текста песни (#30) ---
    var searchByLyricsMode by mutableStateOf(false)
        private set
    private var lastSearchQuery: String = ""
    var searchBestArtist by mutableStateOf<SearchArtistItem?>(null)
        private set
    val searchArtists = mutableStateListOf<SearchArtistItem>()
    val searchAlbums = mutableStateListOf<SearchAlbumItem>()
    val searchResults = mutableStateListOf<TrackItem>()

    // --- Динамический просмотр подборки / Яндекс-плейлиста / артиста / альбома ---
    var dynamicBrowseMode by mutableStateOf(BrowseScreenMode.GENERIC)
        private set
    var dynamicBrowseSource by mutableStateOf(MusicSource.YANDEX)
        private set
    var dynamicBrowseEntityId by mutableStateOf("")
        private set
    var dynamicBrowseTitle by mutableStateOf("")
        private set
    var dynamicBrowseSubtitle by mutableStateOf("")
        private set
    var dynamicBrowseStatsLabel by mutableStateOf("")
        private set
    var dynamicBrowseCoverUrl by mutableStateOf("")
        private set
    var dynamicBrowseMonthlyListeners by mutableLongStateOf(0L)
        private set
    var dynamicBrowseLikesCount by mutableIntStateOf(0)
        private set
    var dynamicBrowseYear by mutableIntStateOf(0)
        private set
    var dynamicBrowseArtistName by mutableStateOf("")
        private set
    var dynamicBrowseTopTrack by mutableStateOf<TrackItem?>(null)
        private set
    val dynamicBrowseTracks = mutableStateListOf<TrackItem>()
    var isLoadingBrowse by mutableStateOf(false)
        private set
    private val likedArtistIdsSet: MutableSet<String> = HashSet<String>().apply {
        prefs.getStringSet("liked_artist_ids_v1", emptySet())?.let { addAll(it) }
    }
    var likedArtistsVersion by mutableIntStateOf(0)
        private set
    private val likedAlbumIdsSet: MutableSet<String> = HashSet<String>().apply {
        prefs.getStringSet("liked_album_ids_v1", emptySet())?.let { addAll(it) }
    }
    var likedAlbumsVersion by mutableIntStateOf(0)
        private set
    private var dynamicBrowseJob: Job? = null

    val playQueue = mutableStateListOf<TrackItem>()
    val userPlaylists = mutableStateListOf<UserPlaylist>()
    val recentTracks = mutableStateListOf<TrackItem>()

    // --- Умная история с датами (#27) и статистика «Мой 2026» в реальном времени (#26) ---
    val listeningHistory = mutableStateListOf<ListeningHistoryEntry>()
    private var totalListenedSeconds: Long = 0L
    private var totalTracksPlayedCount: Int = 0
    private val artistPlayCounts = HashMap<String, Int>()
    var yearStats by mutableStateOf(YearStatsSummary())
        private set

    var downloadedTrackIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var downloadingTrackIds by mutableStateOf<Set<String>>(emptySet())
        private set

    // --- Визуальная тема, динамический акцент (#17) и аппаратный DSP ---
    var visualTheme by mutableStateOf(ZVisualTheme.fromId(prefs.getInt("visual_theme", ZVisualTheme.YANDEX_AURA.id)))
        private set
    var eqEnabled by mutableStateOf(prefs.getBoolean("eq_enabled", false))
        private set
    var eqPreset by mutableStateOf(EqPreset.fromId(prefs.getInt("eq_preset", EqPreset.FLAT.id)))
        private set
    val eqBandsDb = mutableStateListOf(
        prefs.getFloat("eq_b0", 0f),
        prefs.getFloat("eq_b1", 0f),
        prefs.getFloat("eq_b2", 0f),
        prefs.getFloat("eq_b3", 0f),
        prefs.getFloat("eq_b4", 0f)
    )
    var bassBoostLevel by mutableFloatStateOf(prefs.getFloat("bass_boost", 0f))
        private set

    // --- Состояние «Моей волны» (Rotor) ---
    var activeStationId by mutableStateOf("user:onyourwave")
        private set
    var activeSourceTitle by mutableStateOf("Моя волна")
        private set
    var activeChipLabel by mutableStateOf("Моя волна")
        private set
    var isWaveActive by mutableStateOf(false)
        private set
    private var waveBatchId: String = ""
    private var waveLastTrackId: String = ""

    var isSearching by mutableStateOf(false)
        private set

    // --- Состояние воспроизведения ---
    var currentIndex by mutableIntStateOf(-1)
        private set
    var queueVersion by mutableIntStateOf(0)
        private set
    private val playBackStack = ArrayDeque<Int>()
    private var uidSeed = 1L
    private fun stampQueueUid(track: TrackItem): TrackItem = track.copy(queueUid = uidSeed++)

    val currentTrack: TrackItem?
        get() = playQueue.getOrNull(currentIndex)

    var isPlaying by mutableStateOf(false)
        private set
    var isLoadingTrack by mutableStateOf(false)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set

    private val _positionMsFlow = MutableStateFlow(0L)
    val positionMsFlow: StateFlow<Long> = _positionMsFlow.asStateFlow()

    var repeatMode by mutableStateOf(RepeatMode.OFF)
        private set
    var shuffleEnabled by mutableStateOf(false)
        private set

    var playbackSpeed by mutableFloatStateOf(prefs.getFloat("playback_speed", 1.0f))
        private set
    var crossfadeSec by mutableFloatStateOf(prefs.getFloat("crossfade_sec", 3.5f))
        private set
    var sleepTimerSec by mutableIntStateOf(0)
        private set
    var sleepAfterTrack by mutableStateOf(false)
        private set

    // --- Обложка, цвет ауры и динамический акцент всего интерфейса (#17) ---
    var currentCoverImage by mutableStateOf<ImageBitmap?>(null)
        private set
    var currentCoverBitmapForNotif: Bitmap? = null
        private set
    var auraColor by mutableStateOf(Color(0xFF1435C8))
        private set

    val uiAccentColor: Color
        get() {
            if (!dynamicAccentEnabled) return Color(0xFFFFDB00)
            return when (visualTheme) {
                ZVisualTheme.CYBERPUNK -> Color(0xFF00F0FF)
                ZVisualTheme.ARTHAS_SECRET -> Color(0xFF3CEEFF)
                ZVisualTheme.BLACK_HOLE -> Color(0xFF42E8FF)
                ZVisualTheme.OLED_BLACK -> Color(0xFFFFDB00)
                ZVisualTheme.VINYL_SUNSET -> Color(0xFFFFAE52)
                ZVisualTheme.LIQUID_CHROME -> Color(0xFFE2C6FF)
                ZVisualTheme.YANDEX_AURA -> boostVividUiAccent(auraColor)
            }
        }

    // --- 3-осевой конструктор «Моей волны» (Мотив • Характер • Язык) + память дизлайков и скипов ---
    var waveMood by mutableStateOf(WaveMood.fromId(prefs.getString("wave_mood_v1", null)))
        private set
    var waveCharacter by mutableStateOf(WaveCharacter.fromId(prefs.getString("wave_char_v1", null)))
        private set
    var waveLanguage by mutableStateOf(WaveLanguage.fromId(prefs.getString("wave_lang_v1", null)))
        private set
    var waveAllPlatformsMix by mutableStateOf(prefs.getBoolean("wave_all_platforms_v1", false))
        private set
    private val dislikedTrackIdsSet: MutableSet<String> = HashSet<String>().apply {
        prefs.getStringSet("disliked_track_ids_v1", emptySet())?.let { addAll(it) }
    }
    private val sessionSkippedArtists = LinkedHashSet<String>()
    private var waveRetuneJob: Job? = null
    private var activeWaveLaunchJob: Job? = null
    private var appendWaveJob: Job? = null
    private var waveGeneration: Long = 0L

    private fun beginNewWaveGeneration(): Long {
        activeWaveLaunchJob?.cancel()
        appendWaveJob?.cancel()
        activeWaveLaunchJob = null
        appendWaveJob = null
        isAppendingWave = false
        return ++waveGeneration
    }

    private fun hasActiveWaveAxes(tuning: WaveTuningConfig): Boolean {
        return tuning.mood != null || tuning.character != null || tuning.language != null
    }

    fun currentWaveTuning(): WaveTuningConfig = WaveTuningConfig(
        mood = waveMood,
        character = waveCharacter,
        language = waveLanguage,
        dislikedIds = dislikedTrackIdsSet.toSet(),
        cooldownArtists = sessionSkippedArtists.toSet()
    )

    private fun boostVividUiAccent(src: Color): Color {
        val maxC = maxOf(src.red, src.green, src.blue)
        val minC = minOf(src.red, src.green, src.blue)
        if (maxC - minC < 0.12f) return Color(0xFFFFDB00)
        val boost = if (maxC < 0.88f) (0.94f / max(0.2f, maxC)) else 1.05f
        val r = (src.red * boost + 0.12f).coerceIn(0.28f, 1f)
        val g = (src.green * boost + 0.12f).coerceIn(0.28f, 1f)
        val b = (src.blue * boost + 0.12f).coerceIn(0.28f, 1f)
        return Color(r, g, b, 1f)
    }

    // --- Синхронное караоке (LRC) + ИИ-распознавание вокала из аудиопотока ---
    var rawLyricsText by mutableStateOf("Выберите трек, чтобы увидеть текст.")
        private set
    var isSearchingLyrics by mutableStateOf(false)
        private set
    var isGeneratingAiLyrics by mutableStateOf(false)
        private set
    var aiLyricsStatus by mutableStateOf("")
        private set
    var aiLyricsLangTag by mutableStateOf("ru-RU")
        private set
    private var aiLyricsJob: Job? = null
    var showLyricsTranslation by mutableStateOf(false)
        private set
    var isTranslatingLyrics by mutableStateOf(false)
        private set
    val translatedLyrics = mutableStateListOf<String>()
    private var lyricsTranslateJob: Job? = null
    val parsedLyrics = mutableStateListOf<LyricLine>()
    var lyricsAreSynced by mutableStateOf(false)
        private set
    var lyricsIsStatus by mutableStateOf(true)
        private set
    var lyricsOffsetSec by mutableFloatStateOf(0f)
        private set
    var isAutoAligningLyrics by mutableStateOf(false)
        private set
    private var autoAlignLyricsJob: Job? = null

    private var hardwareEq: Equalizer? = null
    private var hardwareBass: BassBoost? = null
    private var hardwareLoudness: LoudnessEnhancer? = null
    private var attachedDspSessionId: Int = 0
    private var attachedLoudnessSessionId: Int = 0

    private var demoSynthJob: Job? = null
    private var lyricsJob: Job? = null
    private var playJob: Job? = null
    private var prefetchJob: Job? = null
    private var searchJob: Job? = null
    private var syncJob: Job? = null
    private var batchDownloadJob: Job? = null
    private var volumeFadeJob: Job? = null
    private var toastJob: Job? = null
    private var progressJob: Job? = null
    private var playSessionToken = 0L
    private var retriedExpiredUrlForToken = -1L
    private var retryCountForCurrentTrack = 0
    private var consecutiveErrorSkips = 0
    private var errorRecoveryJob: Job? = null

    // --- Авто-пауза и авто-возобновление при отключении/подключении наушников и Bluetooth (#31) ---
    private var headsetCallbackRegistered = false
    private var headsetInitialCallbackDone = false
    private var pausedByHeadsetDisconnectAtMs = 0L
    private val headsetDeviceCallback = object : AudioDeviceCallback() {
        private fun isHeadsetOrBt(d: AudioDeviceInfo): Boolean {
            return d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                d.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                d.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                (android.os.Build.VERSION.SDK_INT >= 31 && (
                    d.type == AudioDeviceInfo.TYPE_BLE_HEADSET || d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    ))
        }

        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshEstimatedOutputLatency()
            if (!headsetInitialCallbackDone) {
                headsetInitialCallbackDone = true
                return
            }
            val hasExternal = addedDevices?.any { isHeadsetOrBt(it) } == true
            if (hasExternal && autoResumeOnHeadset && !isPlaying && pausedByHeadsetDisconnectAtMs > 0L) {
                val elapsedMin = (System.currentTimeMillis() - pausedByHeadsetDisconnectAtMs) / 60_000L
                pausedByHeadsetDisconnectAtMs = 0L
                if (elapsedMin <= 60L && currentTrack != null) {
                    resume()
                    showToast("🎧 Наушники подключены — продолжаем")
                }
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshEstimatedOutputLatency()
            val lostExternal = removedDevices?.any { isHeadsetOrBt(it) } == true
            if (lostExternal && isPlaying) {
                pausedByHeadsetDisconnectAtMs = System.currentTimeMillis()
                pause(instant = true)
                showToast("Наушники отключены — пауза")
            }
        }
    }

    private val demoTracks = listOf(
        TrackItem(
            id = "demo_1",
            title = "CAN'T STOP ME (Demo)",
            artist = "ZMusic Wave",
            albumTitle = "Night Drive",
            durationMs = 158_000L,
            liked = true,
            isDemo = true,
            demoFreqHz = 110f
        ),
        TrackItem(
            id = "demo_2",
            title = "Midnight Horizon (Demo)",
            artist = "ZMusic Studio",
            albumTitle = "Obsidian",
            durationMs = 142_000L,
            liked = true,
            isDemo = true,
            demoFreqHz = 130.81f
        ),
        TrackItem(
            id = "demo_3",
            title = "Icecrown Echoes (Demo)",
            artist = "ZMusic Citadel",
            albumTitle = "Frozen",
            durationMs = 134_000L,
            liked = true,
            isDemo = true,
            demoFreqHz = 146.83f
        ),
        TrackItem(
            id = "demo_4",
            title = "Neon Rush (Demo)",
            artist = "ZMusic Lab",
            albumTitle = "Pulse",
            durationMs = 128_000L,
            liked = false,
            isDemo = true,
            demoFreqHz = 98f
        )
    )

    init {
        if (visualTheme == ZVisualTheme.ARTHAS_SECRET && !arthasSecretUnlocked) {
            arthasSecretUnlocked = true
        }
        DpiBypass.onNetworkChangedCallback = {
            try { YandexMusicApi.okHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
            try { mediaStreamHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
            MusicSourceRouter.clearStreamUrlsOnNetworkSwitch()
        }
        setupExoPlayerListeners()
        registerHeadsetMonitor()
        BeatSyncEngine.active = beatSyncEngine
        refreshEstimatedOutputLatency()

        val tokenSnapshot = oauthToken
        if (tokenSnapshot.isBlank()) {
            seedDemoTracksIfNeeded()
        }

        // Тяжёлый дисковый I/O (кэши, JSON, миграция токена, офлайн-индекс, снапшот) вынесен в Dispatchers.IO
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val rawStoredTok = prefs.getString("oauth_token", "") ?: ""
                    if (rawStoredTok.isNotBlank() && !SecureTokenVault.isEncrypted(rawStoredTok) && tokenSnapshot.isNotBlank()) {
                        prefs.edit().putString("oauth_token", SecureTokenVault.encrypt(tokenSnapshot)).apply()
                    }
                    YandexMusicApi.initDiskCache(appContext.cacheDir, appContext)
                    trackOverrideStore.ensureLoaded()
                    MusicSourceRouter.init(appContext)
                    val (accounts, needsPersistAccounts) = parseSavedAccountsOnIo()
                    val loadedPlaylists = parseUserPlaylistsOnIo()
                    val loadedExtLikes = parseExternalLikesOnIo()
                    val loadedSnap = if (tokenSnapshot.isNotBlank()) parseLibrarySnapshotOnIo() else null
                    val loadedCustomOrder = parseLikedCustomOrderOnIo()
                    val loadedTgAudioMap = parseTelegramAudioMapOnIo()
                    val isLocalEmpty = loadedSnap == null &&
                        loadedExtLikes.isEmpty() &&
                        loadedPlaylists.all { it.tracks.isEmpty() }
                    val autoRestorePair = if (isLocalEmpty) tryReadSurvivingBackupOnIo() else null
                    StartupHydrationData(
                        downloadedIds = scanDownloadedTrackIds(),
                        playlists = loadedPlaylists,
                        savedAccounts = accounts,
                        needsPersistAccounts = needsPersistAccounts,
                        historyStats = parseHistoryAndStatsOnIo(),
                        externalLikes = loadedExtLikes,
                        snapshot = loadedSnap,
                        likedCustomOrder = loadedCustomOrder,
                        autoRestoredBackup = autoRestorePair?.first,
                        autoRestoreSourceLabel = autoRestorePair?.second.orEmpty(),
                        tgAudioMap = loadedTgAudioMap
                    )
                }

                downloadedTrackIds = data.downloadedIds
                if (data.tgAudioMap.isNotEmpty()) {
                    telegramAudioFileIds.putAll(data.tgAudioMap)
                    telegramAudioCount = telegramAudioFileIds.size
                }
                if (data.likedCustomOrder.isNotEmpty() && likedCustomOrderIds.isEmpty()) {
                    likedCustomOrderIds.addAll(data.likedCustomOrder)
                    hasCustomLikedOrder = true
                }

                if (userPlaylists.isEmpty()) {
                    userPlaylists.addAll(data.playlists)
                }
                if (savedAccounts.isEmpty() && data.savedAccounts.isNotEmpty()) {
                    savedAccounts.addAll(data.savedAccounts)
                    if (data.needsPersistAccounts) {
                        persistSavedAccounts()
                    }
                }
                val hs = data.historyStats
                if (hs != null && listeningHistory.isEmpty() && totalTracksPlayedCount == 0) {
                    totalListenedSeconds = hs.listenedSec
                    totalTracksPlayedCount = hs.tracksCount
                    artistPlayCounts.clear()
                    artistPlayCounts.putAll(hs.artistCounts)
                    listeningHistory.clear()
                    listeningHistory.addAll(hs.history)
                    recentTracks.clear()
                    recentTracks.addAll(hs.recent)
                    rebuildYearStatsSummary()
                }
                if (data.externalLikes.isNotEmpty()) {
                    val existingIds = externalLikedRecords.mapTo(HashSet()) { it.track.id }
                    for (rec in data.externalLikes) {
                        if (existingIds.add(rec.track.id)) {
                            externalLikedRecords.add(rec)
                        }
                    }
                }

                var restoredFromSnapshot = false
                val snap = data.snapshot
                if (snap != null && !isPlaying && (playQueue.isEmpty() || playQueue.all { it.isDemo })) {
                    userProfile = snap.profile
                    likedTracks.clear()
                    likedTracks.addAll(snap.liked)
                    likedIdsSet.clear()
                    snap.liked.forEach { likedIdsSet.add(it.id.substringBefore(":")) }
                    totalLikedCount = snap.totalLikedCount

                    chartTracks.clear()
                    chartTracks.addAll(snap.chart)

                    if (snap.curations.isNotEmpty()) {
                        curations.clear()
                        curations.addAll(snap.curations)
                    }

                    val startIdx = snap.liked.indexOfFirst { it.id == snap.savedLastId }.takeIf { it >= 0 } ?: 0
                    playQueue.clear()
                    playQueue.addAll(snap.liked.map { stampQueueUid(it) })
                    playBackStack.clear()
                    queueVersion++
                    currentIndex = startIdx
                    val firstTrack = snap.liked[startIdx]
                    durationMs = max(1000L, firstTrack.durationMs)
                    activeSourceTitle = "Плейлист «Мне нравится»"
                    activeChipLabel = "Мне нравится"
                    refreshCoverAndLyrics(firstTrack, countInHistory = false)
                    prefetchNeighbors(startIdx, prewarmAudio = false)
                    backfillMissingExternalAnchorsFromCurrentList()
                    restoredFromSnapshot = true
                }

                if (data.autoRestoredBackup != null) {
                    applyFullBackupPayload(
                        payload = data.autoRestoredBackup,
                        customPlaylistName = "",
                        alsoLikeTracks = false,
                        sourceLabel = data.autoRestoreSourceLabel,
                        onFinished = null
                    )
                } else {
                    if (!restoredFromSnapshot && externalLikedRecords.isEmpty() && userPlaylists.all { it.tracks.isEmpty() }) {
                        showFreshInstallBackupHint = true
                    }
                    if (!restoredFromSnapshot && playQueue.isEmpty()) {
                        seedDemoTracksIfNeeded()
                    }
                    mergeExternalLikesIntoLikedList()
                    if (likedCustomOrderIds.isNotEmpty() && likedTracks.isNotEmpty()) {
                        val reordered = applyCustomTrackOrder(likedTracks.toList(), likedCustomOrderIds)
                        likedTracks.clear()
                        likedTracks.addAll(reordered)
                    }
                    likedListVersion++
                }

                if (oauthToken.isNotBlank()) {
                    authenticateWithToken(oauthToken, silentIfRestored = restoredFromSnapshot || data.autoRestoredBackup != null)
                }
            } finally {
                isInitialHydrating = false
                initialHydrationDone.complete(Unit)
                registerLocalMediaObserver()
                refreshLocalDeviceTracks(showResultToast = false)
            }
        }
    }

    fun runAfterHydration(block: () -> Unit) {
        if (initialHydrationDone.isCompleted) {
            runOnMain(block)
        } else {
            scope.launch {
                initialHydrationDone.await()
                block()
            }
        }
    }

    private fun seedDemoTracksIfNeeded() {
        if (playQueue.isNotEmpty() || demoTracks.isEmpty()) return
        if (likedTracks.isEmpty()) {
            likedTracks.addAll(demoTracks.filter { it.liked })
            totalLikedCount = likedTracks.size
        }
        if (chartTracks.isEmpty()) {
            chartTracks.addAll(demoTracks)
        }
        playQueue.addAll(demoTracks.map { stampQueueUid(it) })
        playBackStack.clear()
        queueVersion++
        currentIndex = 0
        durationMs = demoTracks[0].durationMs
        activeSourceTitle = "Моя волна"
        activeChipLabel = "Моя волна"
        loadDemoLyrics(demoTracks[0])
    }

    private fun registerHeadsetMonitor() {
        if (headsetCallbackRegistered) return
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            am.registerAudioDeviceCallback(headsetDeviceCallback, Handler(Looper.getMainLooper()))
            headsetCallbackRegistered = true
        } catch (_: Exception) {}
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            scope.launch(Dispatchers.Main.immediate) { block() }
        }
    }

    /**
     * Вычисляет целевую громкость ExoPlayer с учётом нормализации LUFS R128 (#2).
     * Слишком громкие треки мягко приглушаются в 32-bit float без клиппинга, а тихие слегка поднимаются через LoudnessEnhancer.
     */
    private fun computeTargetPlayerVolume(track: TrackItem? = currentTrack): Float {
        if (!loudnessNormEnabled || track == null || track.isDemo) return 1.0f
        val gainDb = track.normGainDb
        return if (gainDb < -0.2f) {
            10f.pow(gainDb / 20f).coerceIn(0.42f, 1.0f)
        } else {
            1.0f
        }
    }

    private fun applyLoudnessNormalizationForTrack(track: TrackItem? = currentTrack) {
        val targetVol = computeTargetPlayerVolume(track)
        if (volumeFadeJob?.isActive != true && !isCrossfading) {
            exoPlayer.volume = targetVol
        }
        val sid = exoPlayer.audioSessionId
        val needBoostMb = if (loudnessNormEnabled && track != null && !track.isDemo && track.normGainDb > 0.6f) {
            (track.normGainDb * 80f).toInt().coerceIn(0, 400)
        } else 0

        if (needBoostMb <= 0 || sid <= 0) {
            try { hardwareLoudness?.enabled = false } catch (_: Throwable) {}
            return
        }
        try {
            if (hardwareLoudness == null || attachedLoudnessSessionId != sid) {
                try { hardwareLoudness?.release() } catch (_: Throwable) {}
                hardwareLoudness = LoudnessEnhancer(sid)
                attachedLoudnessSessionId = sid
            }
            hardwareLoudness?.setTargetGain(needBoostMb)
            hardwareLoudness?.enabled = true
        } catch (_: Throwable) {}
    }

    private fun setupExoPlayerListeners() {
        attachDeckListener(deckA)
        attachDeckListener(deckB)
    }

    private fun attachDeckListener(deck: ExoPlayer) {
        deck.playbackParameters = PlaybackParameters(playbackSpeed)
        deck.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (deck !== activeDeck) return
                // Бесшовный Gapless-переход (#1): ExoPlayer сам перешёл на следующий предзагруженный MediaItem с 0.00 мс паузы!
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem != null) {
                    val nextTagId = mediaItem.localConfiguration?.tag as? String ?: return
                    val finishedTrack = currentTrack
                    if (finishedTrack != null && !finishedTrack.isDemo && isWaveActive && userProfile.isAuthorized) {
                        val stId = activeStationId
                        val bId = waveBatchId
                        val sec = max(1f, durationMs / 1000f)
                        scope.launch(Dispatchers.IO) {
                            YandexMusicApi.sendRotorFeedback(oauthToken, stId, "trackFinished", finishedTrack.id, bId, sec)
                        }
                    }

                    val nextIdx = if (currentIndex + 1 in playQueue.indices && playQueue[currentIndex + 1].id == nextTagId) {
                        currentIndex + 1
                    } else {
                        playQueue.indexOfFirst { it.id == nextTagId }
                    }

                    if (nextIdx in playQueue.indices) {
                        if (deck.currentMediaItemIndex > 0) {
                            deck.removeMediaItems(0, deck.currentMediaItemIndex)
                        }
                        currentIndex = nextIdx
                        val newTrack = playQueue[nextIdx]
                        _positionMsFlow.value = 0L
                        durationMs = max(1000L, newTrack.durationMs)
                        applyLoudnessNormalizationForTrack(newTrack)
                        recordRecentTrack(newTrack)
                        refreshCoverAndLyrics(newTrack)
                        ZPlaybackService.notifyStateChanged(appContext, isPlaying = true, immediate = true)
                        if (isWaveActive && userProfile.isAuthorized) {
                            val stId = activeStationId
                            val bId = waveBatchId
                            scope.launch(Dispatchers.IO) {
                                YandexMusicApi.sendRotorFeedback(oauthToken, stId, "trackStarted", newTrack.id, bId)
                            }
                            if (nextIdx >= playQueue.size - 3) {
                                appendMoreWaveTracksInBackground()
                            }
                        }
                        prefetchNeighbors(nextIdx)
                        if (sleepAfterTrack) {
                            // Gapless уже перешёл на следующий трек — ставим на паузу в его начале.
                            sleepAfterTrack = false
                            dropPreloadedTail()
                            pause(instant = true)
                            seekToFraction(0f)
                            showToast("Пауза после трека")
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (deck !== activeDeck) return
                if (currentTrack?.isDemo == true) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (deck.playWhenReady) {
                            isLoadingTrack = true
                        }
                    }
                    Player.STATE_READY -> {
                        isLoadingTrack = false
                        retryCountForCurrentTrack = 0
                        consecutiveErrorSkips = 0
                        val dur = deck.duration
                        if (dur > 1000L && dur != C.TIME_UNSET) {
                            durationMs = dur
                            val cur = currentTrack
                            if (dur > 15_000L && cur != null && !cur.isDemo && cur.durationMs <= 15_000L) {
                                val updated = cur.copy(durationMs = dur)
                                if (currentIndex in playQueue.indices && playQueue[currentIndex].id == cur.id) {
                                    playQueue[currentIndex] = updated
                                }
                                if (!isGeneratingAiLyrics && trackOverrideStore.get(updated.id)?.customLyrics.isNullOrBlank()) {
                                    lyricsJob?.cancel()
                                    lyricsJob = scope.launch {
                                        val fetched = YandexMusicApi.fetchLyrics(updated, oauthToken)
                                        if (currentTrack?.id == updated.id) {
                                            isSearchingLyrics = false
                                            rawLyricsText = fetched
                                            parseLyricsString(fetched)
                                            launchAutoWaveformAlignmentIfNeeded(updated, fetched)
                                        }
                                    }
                                }
                            }
                        }
                        if (eqEnabled && deck.audioSessionId > 0) {
                            attachHardwareDspIfNeeded(deck.audioSessionId)
                        }
                        applyLoudnessNormalizationForTrack(currentTrack)
                        if (deck.playWhenReady) {
                            isPlaying = true
                            startProgressTicker()
                            ZPlaybackService.notifyStateChanged(appContext, isPlaying = true)
                            prefetchNeighbors(currentIndex)
                        }
                    }
                    Player.STATE_ENDED -> {
                        isLoadingTrack = false
                        _bpmPulseFlow.value = 0f
                        onTrackNaturallyCompleted()
                    }
                    Player.STATE_IDLE -> {
                        isLoadingTrack = false
                        _bpmPulseFlow.value = 0f
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (deck !== activeDeck) return
                if (currentTrack?.isDemo == true) return
                if (playing) {
                    isLoadingTrack = false
                    isPlaying = true
                    startProgressTicker()
                    ZPlaybackService.notifyStateChanged(appContext, isPlaying = true)
                } else if (!deck.playWhenReady && deck.playbackState != Player.STATE_BUFFERING) {
                    isPlaying = false
                    _bpmPulseFlow.value = 0f
                    stopProgressTicker()
                    ZPlaybackService.notifyStateChanged(appContext, isPlaying = false)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (deck !== activeDeck) return
                if (eqEnabled && audioSessionId > 0) {
                    attachHardwareDspIfNeeded(audioSessionId)
                }
                applyLoudnessNormalizationForTrack(currentTrack)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (deck !== activeDeck) {
                    crossfadeStandbyReady = false
                    crossfadePreparedForTrackId = ""
                    crossfadePreparedNextTrackId = ""
                    crossfadePreparedNextIdx = -1
                    return
                }
                val tr = currentTrack
                val rootCause = generateSequence<Throwable>(error.cause) { it.cause }.lastOrNull()
                DpiBypass.lastPlaybackDebug =
                    "ERR [${tr?.source?.shortBadge}] ${error.errorCodeName}: ${rootCause?.javaClass?.simpleName} ${rootCause?.message?.take(70).orEmpty()}"
                val activeToken = playSessionToken
                val resumePosMs = max(deck.currentPosition.coerceAtLeast(0L), _positionMsFlow.value)
                    .coerceAtMost(max(0L, durationMs - 2000L))

                // До 3 быстрых попыток бесшовного восстановления с ТОЙ ЖЕ секунды (`resumePosMs`, не с 0:00!):
                // 1-я (220 мс) — свежая проверенная ссылка CDN;
                // 2-я (480 мс) — перезапуск нативных профилей ByeDPI + сброс пула сокетов и битого кэша;
                // 3-я (550 мс) — автоматический кросс-платформенный Fallback этого же трека с другой площадки!
                if (tr != null && !tr.isDemo && retryCountForCurrentTrack < 3 && (tr.source != MusicSource.YANDEX || oauthToken.isNotBlank())) {
                    MusicSourceRouter.recordSourceOutcome(tr.source, success = false)
                    val attempt = ++retryCountForCurrentTrack
                    retriedExpiredUrlForToken = activeToken
                    MusicSourceRouter.invalidateCachedStreamUrl(tr.id)
                    if (attempt == 2) {
                        if (tr.source != MusicSource.YANDEX && tr.source != MusicSource.LOCAL) {
                            DpiBypass.refreshEngineAsync()
                        }
                        try { YandexMusicApi.okHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
                        try { mediaStreamHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
                    }
                    val cacheKeyToClean = if (attempt >= 2) streamCacheKeyFor(tr.id, streamQuality) else null
                    val targetIdx = currentIndex
                    errorRecoveryJob?.cancel()
                    isLoadingTrack = true
                    errorRecoveryJob = scope.launch {
                        if (cacheKeyToClean != null) {
                            withContext(Dispatchers.IO) {
                                try { streamCache.removeResource(cacheKeyToClean) } catch (_: Exception) {}
                            }
                        }
                        val backoffMs = when (attempt) {
                            1 -> 140L
                            2 -> 260L
                            else -> 380L
                        }
                        delay(backoffMs)
                        if (playSessionToken == activeToken && currentIndex == targetIdx) {
                            val needCrossPlatformFallback = attempt >= 2 && tr.source != MusicSource.YANDEX
                            playQueueIndex(
                                index = targetIdx,
                                startPositionMs = resumePosMs,
                                preserveRetryState = true,
                                forceFallbackSource = needCrossPlatformFallback
                            )
                        }
                    }
                    return
                }

                isLoadingTrack = false
                isPlaying = false
                _bpmPulseFlow.value = 0f
                stopProgressTicker()

                // Автоматически переключаем на следующий трек вместо вечной остановки (с защитой от цикла при отсутствии сети)
                if (consecutiveErrorSkips < 4 && playQueue.size > 1) {
                    consecutiveErrorSkips++
                    showToast("Поток недоступен, переключаем...")
                    errorRecoveryJob?.cancel()
                    errorRecoveryJob = scope.launch {
                        delay(700L)
                        if (playSessionToken == activeToken) {
                            playNext()
                        }
                    }
                } else {
                    consecutiveErrorSkips = 0
                    showToast("Нет соединения с сервером")
                }
            }
        })
    }

    private fun pureTrackId(id: String): String = fastPureTrackId(id)
    private fun streamCacheKeyFor(trackId: String, quality: StreamQuality = streamQuality): String =
        "ym_track_${pureTrackId(trackId)}_q${quality.id}"
    private fun offlineFileFor(trackId: String): File = File(offlineDir, "${pureTrackId(trackId)}.mp3")

    fun isTrackDownloaded(trackId: String): Boolean = downloadedTrackIds.contains(pureTrackId(trackId))
    fun isTrackDownloading(trackId: String): Boolean = downloadingTrackIds.contains(pureTrackId(trackId))

    fun isTrackCachedOnDisk(trackId: String, quality: StreamQuality = streamQuality): Boolean {
        val off = offlineFileFor(trackId)
        if (off.exists() && off.length() > 16 * 1024L) return true
        return try {
            streamCache.getCachedBytes(streamCacheKeyFor(trackId, quality), 0L, HEAD_PREWARM_BYTES) >= MIN_INSTANT_CACHE_BYTES
        } catch (_: Exception) {
            false
        }
    }

    private fun scanDownloadedTrackIds(): Set<String> {
        if (!offlineDir.exists()) offlineDir.mkdirs()
        if (!isBatchDownloading && downloadingTrackIds.isEmpty()) {
            OfflineDownloadHelper.cleanupOrphanPartFiles(offlineDir)
        }
        return offlineDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".mp3") && it.length() > OfflineDownloadHelper.MIN_VALID_AUDIO_BYTES }
            ?.map { it.name.removeSuffix(".mp3") }
            ?.toSet()
            ?: emptySet()
    }

    private fun refreshDownloadedIndex() {
        downloadedIndexRefreshJob?.cancel()
        downloadedIndexRefreshJob = scope.launch {
            val ids = withContext(Dispatchers.IO) { scanDownloadedTrackIds() }
            downloadedTrackIds = ids
        }
    }

    fun getOfflineFilesSizeMb(): Float {
        val offBytes = offlineDir.listFiles()?.sumOf { it.length() } ?: 0L
        return offBytes / (1024f * 1024f)
    }

    fun getAudioCacheSizeMb(): Float {
        val streamBytes = try { streamCache.cacheSpace } catch (_: Exception) { 0L }
        val offBytes = offlineDir.listFiles()?.sumOf { it.length() } ?: 0L
        val coverBytes = YandexMusicApi.getDiskCoverCacheBytes()
        return (streamBytes + offBytes + coverBytes) / (1024f * 1024f)
    }

    fun clearAudioCache() {
        scope.launch(Dispatchers.IO) {
            try {
                val keys = streamCache.keys.toList()
                for (k in keys) {
                    try { streamCache.removeResource(k) } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
            try {
                legacyAudioCacheDir.listFiles()?.forEach { it.delete() }
            } catch (_: Exception) {}
            YandexMusicApi.clearDiskCoverCache()
            withContext(Dispatchers.Main) {
                showToast("Потоковый кэш и кэш обложек очищены")
            }
        }
    }

    // --- Удобное одиночное и пакетное скачивание плейлистов/подборок (#6) ---
    fun toggleDownloadTrack(track: TrackItem) {
        val pid = pureTrackId(track.id)
        if (track.isDemo) {
            showToast("Демо-трек уже встроен в приложение")
            return
        }
        val dest = offlineFileFor(track.id)
        if (dest.exists()) {
            dest.delete()
            downloadedTrackIds = downloadedTrackIds - pid
            refreshDownloadedIndex()
            saveBackupToDownloadsAsync(showResultToast = false)
            showToast("Удалено из загрузок: ${track.title}")
            return
        }
        if (downloadingTrackIds.contains(pid)) return
        downloadingTrackIds = downloadingTrackIds + pid
        showToast("Скачивание: ${track.title}...")

        scope.launch(Dispatchers.IO) {
            val ok = downloadSingleTrackInternal(track)
            withContext(Dispatchers.Main) {
                downloadingTrackIds = downloadingTrackIds - pid
                refreshDownloadedIndex()
                if (ok) {
                    pendingRedownloadTracks.removeAll { pureTrackId(it.id) == pid }
                    saveBackupToDownloadsAsync(showResultToast = false)
                    if (isTelegramConnected && telegramAutoUploadAudio) {
                        uploadSingleTrackToTelegramAsync(track)
                    }
                }
                showToast(if (ok) "Скачано офлайн: ${track.title}" else "Не удалось скачать трек")
            }
        }
    }

    fun togglePauseBatchDownload() {
        if (!isBatchDownloading) return
        batchDownloadPaused = !batchDownloadPaused
        ZPlaybackService.notifyDownloadStateChanged(appContext)
        showToast(if (batchDownloadPaused) "Скачивание на паузе" else "Продолжаем скачивание...")
    }

    fun retryFailedDownloads() {
        val snapshot = lastFailedDownloadTracks.toList()
        if (snapshot.isEmpty()) return
        lastFailedDownloadTracks.clear()
        batchDownloadFailedCount = 0
        downloadTrackBatch(snapshot, label = "повтор ошибок")
    }

    fun dismissFailedDownloadsBanner() {
        lastFailedDownloadTracks.clear()
        batchDownloadFailedCount = 0
    }

    fun clearAllOfflineTracks() {
        if (isBatchDownloading) {
            cancelBatchDownload()
        }
        scope.launch(Dispatchers.IO) {
            var freedBytes = 0L
            offlineDir.listFiles()?.forEach { f ->
                if (f.isFile) {
                    val sz = f.length()
                    if (try { f.delete() } catch (_: Throwable) { false }) {
                        freedBytes += sz
                    }
                }
            }
            withContext(Dispatchers.Main) {
                downloadedTrackIds = emptySet()
                lastFailedDownloadTracks.clear()
                batchDownloadFailedCount = 0
                refreshDownloadedIndex()
                saveBackupToDownloadsAsync(showResultToast = false)
                val mb = freedBytes / (1024f * 1024f)
                showToast("Офлайн-загрузки очищены (%.1f МБ)".format(mb))
            }
        }
    }

    fun downloadTrackBatch(tracks: List<TrackItem>, label: String = "подборка") {
        val pending = tracks.filter { !it.isDemo && !isTrackDownloaded(it.id) }.distinctBy { pureTrackId(it.id) }
        if (pending.isEmpty()) {
            showToast("Все треки уже скачаны на телефон ✓")
            return
        }
        if (oauthToken.isBlank() && pending.all {
                it.source == MusicSource.YANDEX && (!isTelegramConnected || !telegramAudioFileIds.containsKey(pureTrackId(it.id)))
            }
        ) {
            showToast("Войдите в Яндекс Музыку для скачивания треков Яндекса")
            return
        }
        batchDownloadJob?.cancel()
        batchDownloadLabel = label
        batchDownloadTotal = pending.size
        batchDownloadDone = 0
        batchDownloadPaused = false
        batchDownloadFailedCount = 0
        batchDownloadSpeedText = ""
        batchDownloadCurrentTitle = pending.first().title
        lastFailedDownloadTracks.clear()
        ZPlaybackService.notifyDownloadStateChanged(appContext)
        showToast("Скачиваем $label (${pending.size} треков, 3 потока)...")

        val prefQuality = streamQuality
        batchDownloadJob = scope.launch(Dispatchers.IO) {
            val semaphore = Semaphore(3)
            val successCount = AtomicInteger(0)
            val doneCount = AtomicInteger(0)
            val failedTracks = CopyOnWriteArrayList<TrackItem>()
            val totalBytes = AtomicLong(0L)
            val startMs = System.currentTimeMillis()
            val lastCheckpoint = AtomicInteger(0)
            val lastNotifMs = AtomicLong(0L)

            try {
                coroutineScope {
                    pending.map { tr ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                while (batchDownloadPaused && isActive) {
                                    delay(250L)
                                }
                                if (!isActive) return@withPermit
                                val pid = pureTrackId(tr.id)
                                withContext(Dispatchers.Main) {
                                    downloadingTrackIds = downloadingTrackIds + pid
                                    batchDownloadCurrentTitle = tr.title
                                }
                                var ok = false
                                try {
                                    ok = downloadSingleTrackInternal(tr, prefQuality)
                                    if (!ok && isActive) {
                                        MusicSourceRouter.invalidateCachedStreamUrl(tr.id)
                                        delay(450L)
                                        if (isActive) {
                                            ok = downloadSingleTrackInternal(tr, prefQuality, allowQualityFallback = true)
                                        }
                                    }
                                } finally {
                                    val bytesAdded = if (ok) offlineFileFor(tr.id).length().coerceAtLeast(0L) else 0L
                                    val curBytes = totalBytes.addAndGet(bytesAdded)
                                    val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.4)
                                    val speedTxt = OfflineDownloadHelper.formatTransferSpeed(curBytes / elapsedSec)
                                    val doneNow = doneCount.incrementAndGet()
                                    if (ok) {
                                        successCount.incrementAndGet()
                                    } else if (isActive) {
                                        failedTracks.add(tr)
                                    }
                                    withContext(Dispatchers.Main) {
                                        downloadingTrackIds = downloadingTrackIds - pid
                                        if (ok) {
                                            downloadedTrackIds = downloadedTrackIds + pid
                                        } else if (isActive) {
                                            batchDownloadFailedCount = failedTracks.size
                                        }
                                        batchDownloadDone = doneNow
                                        if (speedTxt.isNotBlank()) {
                                            batchDownloadSpeedText = speedTxt
                                        }
                                        val nowNotif = System.currentTimeMillis()
                                        if (doneNow >= pending.size || nowNotif - lastNotifMs.get() >= 350L) {
                                            lastNotifMs.set(nowNotif)
                                            ZPlaybackService.notifyDownloadStateChanged(appContext)
                                        }
                                    }
                                    if (ok && (doneNow - lastCheckpoint.get()) >= 15 && lastCheckpoint.compareAndSet(lastCheckpoint.get(), doneNow)) {
                                        withContext(Dispatchers.Main) {
                                            saveBackupToDownloadsAsync(showResultToast = false)
                                        }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                OfflineDownloadHelper.cleanupOrphanPartFiles(offlineDir)
                val okTotal = successCount.get()
                val failedSnap = failedTracks.toList()
                withContext(Dispatchers.Main) {
                    batchDownloadTotal = 0
                    batchDownloadDone = 0
                    batchDownloadLabel = ""
                    batchDownloadCurrentTitle = ""
                    batchDownloadPaused = false
                    batchDownloadSpeedText = ""
                    ZPlaybackService.notifyDownloadStateChanged(appContext)
                    refreshDownloadedIndex()
                    lastFailedDownloadTracks.clear()
                    lastFailedDownloadTracks.addAll(failedSnap)
                    batchDownloadFailedCount = failedSnap.size
                    if (okTotal > 0) {
                        pendingRedownloadTracks.removeAll { isTrackDownloaded(it.id) }
                        saveBackupToDownloadsAsync(showResultToast = false)
                    }
                    val summary = when {
                        failedSnap.isEmpty() -> "Готово: скачано $okTotal из ${pending.size} треков ✓"
                        okTotal > 0 -> "Скачано $okTotal из ${pending.size} • ошибок: ${failedSnap.size}"
                        else -> "Не удалось скачать треки (ошибок: ${failedSnap.size})"
                    }
                    showToast(summary)
                }
            }
        }
    }

    fun cancelBatchDownload() {
        batchDownloadJob?.cancel()
        batchDownloadJob = null
        batchDownloadTotal = 0
        batchDownloadDone = 0
        batchDownloadLabel = ""
        batchDownloadCurrentTitle = ""
        batchDownloadPaused = false
        batchDownloadSpeedText = ""
        ZPlaybackService.notifyDownloadStateChanged(appContext)
        scope.launch(Dispatchers.IO) {
            OfflineDownloadHelper.cleanupOrphanPartFiles(offlineDir)
        }
        showToast("Пакетное скачивание остановлено")
    }

    private suspend fun downloadSingleTrackInternal(
        track: TrackItem,
        quality: StreamQuality = streamQuality,
        allowQualityFallback: Boolean = true
    ): Boolean {
        withContext(Dispatchers.IO) {
            if (!offlineDir.exists()) offlineDir.mkdirs()
        }
        val dest = offlineFileFor(track.id)
        if (dest.exists()) {
            if (OfflineDownloadHelper.isValidDownloadedAudioFile(dest)) return true
            try { dest.delete() } catch (_: Throwable) {}
        }

        // 0. Если трек уже забэкаплен в личном Telegram Облаке — качаем напрямую оттуда (работает без VPN и авторизации Яндекса!)
        val tgFileId = telegramAudioFileIds[pureTrackId(track.id)]
        if (isTelegramConnected && !tgFileId.isNullOrBlank()) {
            if (TelegramCloudVault.downloadFileById(telegramBotToken, tgFileId, dest) &&
                OfflineDownloadHelper.isValidDownloadedAudioFile(dest)
            ) {
                precacheOfflineCoverBestEffort(track)
                precacheOfflineLyricsBestEffort(track)
                return true
            }
            if (dest.exists()) try { dest.delete() } catch (_: Throwable) {}
        }

        suspend fun tryDownloadUrl(url: String, q: StreamQuality): Boolean {
            val ok = when {
                isHlsStreamUrl(url) -> downloadHlsStreamToFile(url, dest)
                url.contains("googlevideo.com", ignoreCase = true) ->
                    downloadDirectHttpToFile(url, dest, chunkedRanges = true) ||
                        downloadViaStreamCacheToFile(url, streamCacheKeyFor(track.id, q), dest)
                else ->
                    downloadViaStreamCacheToFile(url, streamCacheKeyFor(track.id, q), dest) ||
                        downloadDirectHttpToFile(url, dest, chunkedRanges = false)
            }
            if (ok && OfflineDownloadHelper.isValidDownloadedAudioFile(dest)) {
                return true
            }
            if (dest.exists()) try { dest.delete() } catch (_: Throwable) {}
            return false
        }

        val qualityOrder = if (allowQualityFallback) {
            OfflineDownloadHelper.computeDownloadQualityFallbackOrder(quality)
        } else {
            listOf(quality)
        }
        var lastUrl: String? = null
        for (q in qualityOrder) {
            val url = MusicSourceRouter.resolveStreamUrlWithFallback(track, q, oauthToken)
            if (!url.isNullOrBlank()) {
                lastUrl = url
                if (tryDownloadUrl(url, q)) {
                    precacheOfflineCoverBestEffort(track)
                    precacheOfflineLyricsBestEffort(track)
                    tagOfflineMp3BestEffort(offlineFileFor(track.id), track)
                    return true
                }
            }
        }

        // Если родной аудио-CDN SoundCloud/YouTube недоступен без VPN — пробуем скачать этот же трек с другой площадки (Яндекс/Audius)
        val fbUrl = MusicSourceRouter.resolveStreamUrlWithFallback(track, quality, oauthToken, forceFallback = true)
        if (!fbUrl.isNullOrBlank() && fbUrl != lastUrl && tryDownloadUrl(fbUrl, quality)) {
            precacheOfflineCoverBestEffort(track)
            precacheOfflineLyricsBestEffort(track)
            tagOfflineMp3BestEffort(offlineFileFor(track.id), track)
            return true
        }
        return false
    }

    private suspend fun precacheOfflineLyricsBestEffort(track: TrackItem) {
        if (track.isDemo) return
        try {
            kotlinx.coroutines.withTimeoutOrNull(3_500L) {
                YandexMusicApi.prefetchLyrics(track, oauthToken)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    private suspend fun tagOfflineMp3BestEffort(dest: File, track: TrackItem) {
        try {
            if (!dest.exists() || dest.length() < OfflineDownloadHelper.MIN_VALID_AUDIO_BYTES) return
            val coverUrl = track.coverUrl.ifBlank { track.thumbUrl }
            val coverBmp = if (coverUrl.isNotBlank()) YandexMusicApi.getCachedNotifBitmap(coverUrl) else null
            val jpegBytes = coverBmp?.takeIf { !it.isRecycled }?.let { bmp ->
                try {
                    java.io.ByteArrayOutputStream().use { bos ->
                        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, bos)
                        bos.toByteArray()
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            val effective = trackOverrideStore.applyTo(track)
            val lyrics = trackOverrideStore.get(track.id)?.customLyrics?.takeIf { it.isNotBlank() }
                ?: YandexMusicApi.readCachedLyrics(track.id).orEmpty()
            Id3TagAndAudioEditor.writeId3v23ToMp3File(
                mp3File = dest,
                title = effective.title,
                artist = effective.artist,
                album = effective.albumTitle.ifBlank { effective.source.title },
                lyrics = lyrics,
                coverBytes = jpegBytes
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    private suspend fun precacheOfflineCoverBestEffort(track: TrackItem) {
        val coverUrl = track.coverUrl.ifBlank { track.thumbUrl }
        if (coverUrl.isBlank()) return
        try {
            YandexMusicApi.loadCoverImage(coverUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    /**
     * Скачивает HLS-поток (.m3u8 SoundCloud AAC fMP4 или MP3/TS) в полноценный офлайн-файл на диске:
     * парсит манифест, скачивает #EXT-X-MAP init-сегмент и все медиа-сегменты параллельными пачками по 4.
     */
    private suspend fun downloadHlsStreamToFile(m3u8Url: String, destFile: File): Boolean = withContext(Dispatchers.IO) {
        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        try {
            destFile.parentFile?.mkdirs()
            val ua = MusicSourceRouter.resolveUserAgentForStreamUrl(m3u8Url)

            fun fetchText(u: String): String? {
                if (BypassChunkedDataSource.shouldIntercept(Uri.parse(u))) {
                    val (code, body) = BypassChunkedDataSource.fetchGzipText(u, ua)
                    return if (code in 200..299 && body.isNotBlank()) body else null
                }
                val req = Request.Builder().url(u).header("User-Agent", ua).get().build()
                mediaStreamHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    return resp.body?.string()
                }
            }

            fun fetchBytes(u: String): ByteArray? {
                if (BypassChunkedDataSource.shouldIntercept(Uri.parse(u))) {
                    return BypassChunkedDataSource.downloadBytesViaBypass(u)
                }
                val req = Request.Builder().url(u).header("User-Agent", ua).get().build()
                mediaStreamHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    return resp.body?.bytes()
                }
            }

            fun resolveRel(base: String, ref: String): String {
                val cleanRef = ref.trim()
                if (cleanRef.startsWith("http://") || cleanRef.startsWith("https://")) return cleanRef
                return base.toHttpUrlOrNull()?.resolve(cleanRef)?.toString() ?: cleanRef
            }

            var playlistUrl = m3u8Url
            var manifest = fetchText(playlistUrl) ?: return@withContext false

            // Если это master playlist (#EXT-X-STREAM-INF) — переходим к первому аудио-варианту
            if (manifest.contains("#EXT-X-STREAM-INF")) {
                val variantLine = manifest.lines()
                    .map { it.trim() }
                    .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (!variantLine.isNullOrBlank()) {
                    playlistUrl = resolveRel(playlistUrl, variantLine)
                    manifest = fetchText(playlistUrl) ?: return@withContext false
                }
            }

            // DRM-зашифрованный HLS (#EXT-X-KEY:METHOD=AES-128...) без расшифровки не собираем
            if (manifest.contains("#EXT-X-KEY") && !manifest.contains("METHOD=NONE", ignoreCase = true)) {
                return@withContext false
            }

            val segments = ArrayList<String>()
            val mapRegex = Regex("""URI="([^"]+)"""")
            for (rawLine in manifest.lines()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                if (line.startsWith("#EXT-X-MAP:")) {
                    val m = mapRegex.find(line)
                    val initRef = m?.groupValues?.getOrNull(1)
                    if (!initRef.isNullOrBlank()) {
                        segments.add(resolveRel(playlistUrl, initRef))
                    }
                } else if (!line.startsWith("#")) {
                    segments.add(resolveRel(playlistUrl, line))
                }
            }
            if (segments.isEmpty()) return@withContext false

            var okSegs = 0
            tmp.outputStream().buffered(64 * 1024).use { out ->
                for (batch in segments.chunked(4)) {
                    val downloadedBatch = coroutineScope {
                        batch.map { segUrl ->
                            async(Dispatchers.IO) {
                                fetchBytes(segUrl) ?: fetchBytes(segUrl)
                            }
                        }.awaitAll()
                    }
                    for (bytes in downloadedBatch) {
                        if (bytes != null && bytes.isNotEmpty()) {
                            out.write(bytes)
                            okSegs++
                        }
                    }
                }
                out.flush()
            }

            val enoughSegments = okSegs >= (segments.size * 0.9f).toInt().coerceAtLeast(1)
            if (enoughSegments && tmp.length() > 16 * 1024L) {
                if (destFile.exists()) destFile.delete()
                tmp.renameTo(destFile)
            } else {
                tmp.delete()
                false
            }
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    /**
     * Прямое HTTP-скачивание через mediaStreamHttpClient с точным User-Agent под каждый источник.
     * Для YouTube (googlevideo.com) поддерживает чанковые Range-запросы по 1 МБ (без 403 и обрывов).
     */
    private suspend fun downloadDirectHttpToFile(
        url: String,
        destFile: File,
        chunkedRanges: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        val ua = MusicSourceRouter.resolveUserAgentForStreamUrl(url)
        try {
            destFile.parentFile?.mkdirs()
            // Если хост режется ТСПУ на 16 КБ (SoundCloud CDN / YouTube googlevideo) — качаем 8×12 КБ чанками!
            if (BypassChunkedDataSource.shouldIntercept(Uri.parse(url))) {
                val written = tmp.outputStream().buffered(64 * 1024).use { out ->
                    val n = BypassChunkedDataSource.downloadToStreamViaBypass(url, out)
                    out.flush()
                    n
                }
                if (written > 16 * 1024L && tmp.length() > 16 * 1024L) {
                    if (destFile.exists()) destFile.delete()
                    return@withContext tmp.renameTo(destFile)
                }
                tmp.delete()
                return@withContext false
            }
            if (chunkedRanges) {
                // Скачиваем чанками по 1 МБ (обходит троттлинг googlevideo.com)
                val chunkSize = 1024L * 1024L
                var offset = 0L
                var totalBytes = -1L
                var usedRangeSuccess = false
                tmp.outputStream().buffered(64 * 1024).use { out ->
                    var safetyChunks = 0
                    while (safetyChunks < 64) {
                        safetyChunks++
                        val end = if (totalBytes > 0L) min(offset + chunkSize - 1L, totalBytes - 1L) else (offset + chunkSize - 1L)
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", ua)
                            .header("Range", "bytes=$offset-$end")
                            .get()
                            .build()
                        val chunkResult = mediaStreamHttpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful && resp.code != 206) {
                                return@use -1L
                            }
                            if (resp.code == 206) {
                                usedRangeSuccess = true
                                val cr = resp.header("Content-Range").orEmpty()
                                val slashIdx = cr.lastIndexOf('/')
                                if (slashIdx > 0) {
                                    totalBytes = cr.substring(slashIdx + 1).trim().toLongOrNull() ?: totalBytes
                                }
                            } else if (resp.code == 200) {
                                totalBytes = resp.body?.contentLength() ?: -1L
                            }
                            val body = resp.body ?: return@use -1L
                            val buf = ByteArray(32 * 1024)
                            var writtenHere = 0L
                            body.byteStream().use { inp ->
                                while (true) {
                                    val r = inp.read(buf)
                                    if (r <= 0) break
                                    out.write(buf, 0, r)
                                    writtenHere += r
                                }
                            }
                            if (resp.code == 200) {
                                // Сервер отдал весь файл целиком без 206
                                totalBytes = offset + writtenHere
                            }
                            writtenHere
                        }
                        if (chunkResult <= 0L) break
                        offset += chunkResult
                        if (totalBytes > 0L && offset >= totalBytes) break
                        if (!usedRangeSuccess) break
                    }
                    out.flush()
                }
                if (tmp.length() > 16 * 1024L && (totalBytes <= 0L || tmp.length() >= (totalBytes * 0.95f).toLong())) {
                    if (destFile.exists()) destFile.delete()
                    return@withContext tmp.renameTo(destFile)
                }
                tmp.delete()
            }

            // Обычный потоковый GET с точным User-Agent
            val req = Request.Builder().url(url).header("User-Agent", ua).get().build()
            mediaStreamHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val body = resp.body ?: return@withContext false
                tmp.outputStream().buffered(64 * 1024).use { out ->
                    body.byteStream().use { inp -> inp.copyTo(out, 32 * 1024) }
                }
            }
            if (tmp.length() > 16 * 1024L) {
                if (destFile.exists()) destFile.delete()
                tmp.renameTo(destFile)
            } else {
                tmp.delete()
                false
            }
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    private fun downloadViaStreamCacheToFile(url: String, cacheKey: String, destFile: File): Boolean {
        val tmp = File(destFile.parentFile, "${destFile.name}.part")
        val ds = cacheDataSourceFactory.createDataSource()
        return try {
            destFile.parentFile?.mkdirs()
            val spec = DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setKey(cacheKey)
                .build()
            ds.open(spec)
            tmp.outputStream().use { out ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = ds.read(buf, 0, buf.size)
                    if (read == C.RESULT_END_OF_INPUT || read < 0) break
                    if (read > 0) out.write(buf, 0, read)
                }
            }
            if (tmp.length() > 16 * 1024L) {
                if (destFile.exists()) destFile.delete()
                tmp.renameTo(destFile)
            } else {
                tmp.delete()
                false
            }
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (_: Exception) {
            tmp.delete()
            false
        } finally {
            try { ds.close() } catch (_: Exception) {}
        }
    }

    // --- Умная история с датами (#27) и статистика «Мой 2026» (#26) ---
    private fun rebuildYearStatsSummary() {
        val top = artistPlayCounts.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }
        yearStats = YearStatsSummary(
            listenedMinutes = (totalListenedSeconds / 60L).toInt(),
            tracksPlayedCount = totalTracksPlayedCount,
            topArtists = top
        )
    }

    private fun parseHistoryAndStatsOnIo(): ParsedHistoryStats? {
        if (!statsHistoryFile.exists()) return null
        return try {
            val root = JSONObject(statsHistoryFile.readText(Charsets.UTF_8))
            val listenedSec = root.optLong("listenedSec", 0L)
            val tracksCount = root.optInt("tracksCount", 0)
            val artistCounts = LinkedHashMap<String, Int>()
            val aObj = root.optJSONObject("artists")
            if (aObj != null) {
                for (k in aObj.keys()) {
                    artistCounts[k] = aObj.optInt(k, 0)
                }
            }
            val history = ArrayList<ListeningHistoryEntry>()
            val recent = ArrayList<TrackItem>()
            val hArr = root.optJSONArray("history")
            if (hArr != null) {
                for (i in 0 until hArr.length()) {
                    val item = hArr.optJSONObject(i) ?: continue
                    val tr = item.optJSONObject("track")?.let { jsonToTrack(it) } ?: continue
                    val ts = item.optLong("ts", System.currentTimeMillis())
                    history.add(ListeningHistoryEntry(tr, ts))
                    if (recent.size < 24 && recent.none { it.id == tr.id }) {
                        recent.add(tr)
                    }
                }
            }
            ParsedHistoryStats(
                listenedSec = listenedSec,
                tracksCount = tracksCount,
                artistCounts = artistCounts,
                history = history,
                recent = recent
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun saveHistoryAndStatsAsync() {
        val secSnap = totalListenedSeconds
        val cntSnap = totalTracksPlayedCount
        val artistsSnap = HashMap(artistPlayCounts)
        val histSnap = listeningHistory.take(180)
        scope.launch(Dispatchers.IO) {
            try {
                val root = JSONObject()
                root.put("listenedSec", secSnap)
                root.put("tracksCount", cntSnap)
                val aObj = JSONObject()
                artistsSnap.forEach { (k, v) -> aObj.put(k, v) }
                root.put("artists", aObj)
                val hArr = JSONArray()
                histSnap.forEach { entry ->
                    hArr.put(JSONObject().apply {
                        put("ts", entry.playedAtMs)
                        put("track", trackToJson(entry.track))
                    })
                }
                root.put("history", hArr)
                writeJsonFileAtomically(statsFileMutex, statsHistoryFile, root.toString())
            } catch (_: Exception) {}
        }
    }

    fun clearListeningHistory() {
        listeningHistory.clear()
        recentTracks.clear()
        saveHistoryAndStatsAsync()
        showToast("История прослушивания очищена")
    }

    // --- Мультиаккаунт / Быстрое переключение профилей Яндекс ID (#28) ---
    private fun parseSavedAccountsOnIo(): Pair<List<SavedYandexAccount>, Boolean> {
        val raw = prefs.getString("saved_accounts_v1", null) ?: return emptyList<SavedYandexAccount>() to false
        val wasPlain = !SecureTokenVault.isEncrypted(raw)
        val decrypted = SecureTokenVault.decryptOrPlain(raw)
        if (decrypted.isBlank()) return emptyList<SavedYandexAccount>() to false
        return try {
            val list = ArrayList<SavedYandexAccount>()
            val arr = JSONArray(decrypted)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uid = o.optString("uid")
                val tok = o.optString("token")
                if (uid.isNotBlank() && tok.isNotBlank()) {
                    list.add(
                        SavedYandexAccount(
                            uid = uid,
                            login = o.optString("login"),
                            displayName = o.optString("displayName", "Аккаунт Яндекс"),
                            avatarUrl = o.optString("avatarUrl"),
                            hasPlus = o.optBoolean("hasPlus", false),
                            oauthToken = tok
                        )
                    )
                }
            }
            list to (wasPlain && list.isNotEmpty())
        } catch (_: Exception) {
            emptyList<SavedYandexAccount>() to false
        }
    }

    private fun persistSavedAccounts() {
        val arr = JSONArray()
        savedAccounts.forEach { acc ->
            arr.put(JSONObject().apply {
                put("uid", acc.uid)
                put("login", acc.login)
                put("displayName", acc.displayName)
                put("avatarUrl", acc.avatarUrl)
                put("hasPlus", acc.hasPlus)
                put("token", acc.oauthToken)
            })
        }
        prefs.edit().putString("saved_accounts_v1", SecureTokenVault.encrypt(arr.toString())).apply()
    }

    private fun upsertSavedAccount(profile: UserProfile, token: String) {
        val entry = SavedYandexAccount(
            uid = profile.uid,
            login = profile.login,
            displayName = profile.displayName,
            avatarUrl = profile.avatarUrl,
            hasPlus = profile.hasPlus,
            oauthToken = token
        )
        val existingIdx = savedAccounts.indexOfFirst { it.uid == profile.uid }
        if (existingIdx >= 0) {
            savedAccounts[existingIdx] = entry
        } else {
            savedAccounts.add(0, entry)
        }
        persistSavedAccounts()
    }

    fun switchSavedAccount(account: SavedYandexAccount) {
        if (account.uid == userProfile.uid && userProfile.isAuthorized) {
            showToast("Аккаунт ${account.displayName} уже активен")
            return
        }
        pause(instant = true)
        try { snapshotFile.delete() } catch (_: Exception) {}
        authenticateWithToken(account.oauthToken, silentIfRestored = false)
    }

    fun removeSavedAccount(uid: String) {
        savedAccounts.removeAll { it.uid == uid }
        persistSavedAccounts()
        if (userProfile.uid == uid) {
            val nextAcc = savedAccounts.firstOrNull()
            if (nextAcc != null) {
                switchSavedAccount(nextAcc)
            } else {
                logout()
            }
        } else {
            showToast("Профиль удалён со смартфона")
        }
    }

    // --- Перенос музыки из SoundCloud / Spotify / YouTube / Яндекс / Apple / VK / CSV / JSON (#29) ---
    var isTransferringMusic by mutableStateOf(false)
        private set
    var musicTransferStatus by mutableStateOf("")
        private set
    var musicTransferProgress by mutableFloatStateOf(0f)
        private set
    private var musicTransferJob: Job? = null

    fun cancelMusicTransfer() {
        musicTransferJob?.cancel()
        musicTransferJob = null
        if (isTransferringMusic) {
            isTransferringMusic = false
            musicTransferProgress = 0f
            musicTransferStatus = "Перенос отменён"
            showToast("Перенос треков отменён")
        }
    }

    private fun exportPlaylistsOnlyJson(): String {
        val arr = JSONArray()
        userPlaylists.forEach { pl ->
            val o = JSONObject()
            o.put("id", pl.id)
            o.put("name", pl.name)
            val tArr = JSONArray()
            pl.tracks.forEach { t -> tArr.put(trackToJson(t)) }
            o.put("tracks", tArr)
            arr.put(o)
        }
        return arr.toString(2)
    }

    private fun buildFullBackupPayload(): FullBackupPayload {
        val currentSettings = BackupSettingsSnapshot(
            visualThemeId = visualTheme.id,
            arthasSecretUnlocked = arthasSecretUnlocked,
            dynamicAccentEnabled = dynamicAccentEnabled,
            bpmPulseEnabled = bpmPulseEnabled,
            motionCoverEnabled = motionCoverEnabled,
            simpleSettingsMode = simpleSettingsMode,
            gaplessEnabled = gaplessEnabled,
            loudnessNormEnabled = loudnessNormEnabled,
            playPauseFadeMs = playPauseFadeMs,
            streamQualityId = streamQuality.id,
            musicSourceId = activeMusicSource.id,
            autoResumeOnHeadset = autoResumeOnHeadset,
            autoDownloadFavorites = autoDownloadFavorites,
            sleepFadeOutEnabled = sleepFadeOutEnabled,
            studioSoundModeId = studioSoundMode.id,
            studioSoundIntensity = studioSoundIntensity,
            studioStereoWidth = studioStereoWidth,
            eqEnabled = eqEnabled,
            eqPresetId = eqPreset.id,
            eqBandsDb = eqBandsDb.toList(),
            bassBoostLevel = bassBoostLevel,
            playbackSpeed = playbackSpeed,
            crossfadeSec = crossfadeSec,
            waveMoodId = waveMood?.id,
            waveCharacterId = waveCharacter?.id,
            waveLanguageId = waveLanguage?.id,
            waveAllPlatformsMix = waveAllPlatformsMix
        )
        val extRecords = externalLikedRecords.map { rec ->
            BackupExternalLike(
                track = rec.track.copy(liked = true, likedAtMs = rec.likedAtMs),
                likedAtMs = rec.likedAtMs,
                anchorYandexIds = rec.anchorYandexIds.toList()
            )
        }
        val orderSnap = if (likedCustomOrderIds.isNotEmpty()) {
            likedCustomOrderIds.toList()
        } else {
            emptyList()
        }
        val dlSnap = (getDownloadedTracksList() + pendingRedownloadTracks)
            .filterNot { it.isDemo }
            .distinctBy { pureTrackId(it.id) }
        return FullBackupPayload(
            version = LibraryBackupCodec.CURRENT_VERSION,
            exportedAt = System.currentTimeMillis(),
            likedTracks = likedTracks.filterNot { it.isDemo },
            likedCustomOrder = orderSnap,
            externalLikes = extRecords,
            playlists = userPlaylists.toList(),
            downloadedTracks = dlSnap,
            dislikedTrackIds = dislikedTrackIdsSet.toList(),
            playQueue = playQueue.filterNot { it.isDemo }.take(150),
            currentIndex = currentIndex,
            activeSourceTitle = activeSourceTitle,
            activeChipLabel = activeChipLabel,
            lastTrackId = currentTrack?.takeIf { !it.isDemo }?.id.orEmpty(),
            listeningHistory = listeningHistory.take(180),
            stats = BackupStatsSnapshot(
                totalListenedSeconds = totalListenedSeconds,
                totalTracksPlayedCount = totalTracksPlayedCount,
                artistPlayCounts = HashMap(artistPlayCounts)
            ),
            settings = currentSettings,
            telegramAudioFileIds = HashMap(telegramAudioFileIds)
        )
    }

    /**
     * Полный JSON-бэкап ZMusic Vault v3: сохраняет все любимые треки и их точный порядок,
     * внешние лайки (SC / YT / Spotify / VK) с якорями, все плейлисты, список офлайн-треков,
     * историю/статистику, дизлайки и несекретные настройки. Токены и аккаунты НЕ сохраняются.
     */
    fun exportPlaylistsAsJson(): String {
        return LibraryBackupCodec.encodeV3(buildFullBackupPayload(), indentSpaces = 2)
    }

    fun exportPlaylistsAsReadableText(): String {
        return buildString {
            if (externalLikedRecords.isNotEmpty()) {
                append("# Любимые треки (SoundCloud / YouTube / Spotify / VK) (")
                    .append(externalLikedRecords.size).append(")\n")
                externalLikedRecords.forEachIndexed { idx, rec ->
                    append(idx + 1).append(". ")
                        .append(rec.track.artist).append(" — ").append(rec.track.title)
                        .append(" [").append(rec.track.source.shortBadge).append("]\n")
                }
                if (userPlaylists.isNotEmpty()) append("\n")
            }
            userPlaylists.forEachIndexed { pIdx, pl ->
                if (pIdx > 0) append("\n\n")
                append("# ").append(pl.name).append(" (").append(pl.tracks.size).append(")\n")
                pl.tracks.forEachIndexed { idx, t ->
                    append(idx + 1).append(". ").append(t.artist).append(" — ").append(t.title).append('\n')
                }
            }
        }.trim()
    }

    fun importPlaylistsFromTextOrJson(rawInput: String) {
        transferMusicFromExternal(rawInput = rawInput, customPlaylistName = "", alsoLikeTracks = false)
    }

    fun transferMusicFromExternal(
        rawInput: String,
        customPlaylistName: String = "",
        alsoLikeTracks: Boolean = false,
        targetSourceOverride: MusicSource? = null,
        onFinished: ((String?) -> Unit)? = null
    ) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            showToast("Вставьте ссылку или список треков")
            return
        }
        // Вариант 1: JSON-резервная копия ZMusic (v3 Vault, v2 внешние лайки + плейлисты, или legacy v1 массив)
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val decoded = LibraryBackupCodec.decode(trimmed)
            if (decoded != null) {
                applyFullBackupPayload(
                    payload = decoded,
                    customPlaylistName = customPlaylistName,
                    alsoLikeTracks = alsoLikeTracks,
                    sourceLabel = "",
                    onFinished = onFinished
                )
                return
            } else {
                showToast("Ошибка чтения JSON — пробуем текстовый разбор...")
            }
        }

        // Вариант 2: Ссылки SoundCloud / Spotify / YouTube / Яндекс / VK / Apple + CSV / M3U / Текст
        musicTransferJob?.cancel()
        isTransferringMusic = true
        musicTransferProgress = 0.06f
        musicTransferStatus = "Разбираем источник (SoundCloud / Spotify / YouTube / VK / список)..."

        val snapLikes = likedIdsSet.toSet()
        val tokenSnap = oauthToken

        musicTransferJob = scope.launch {
            try {
                // Быстрый прямой перенос одиночной ссылки SoundCloud (трек или сет) в нативные треки SoundCloud!
                val singleLineUrl = if (!trimmed.contains('\n') && trimmed.lowercase().contains("soundcloud.com")) {
                    Regex("""https?://[^\s<>"]+""").find(trimmed)?.value
                } else null
                if (singleLineUrl != null && (targetSourceOverride == null || targetSourceOverride == MusicSource.SOUNDCLOUD)) {
                    musicTransferStatus = "Загружаем треки напрямую из SoundCloud..."
                    val (scPlTitle, scTracks) = MusicSourceRouter.resolveSoundCloudPublicUrl(singleLineUrl, snapLikes)
                    if (scTracks.isNotEmpty()) {
                        val finalScName = customPlaylistName.trim().ifBlank { scPlTitle }
                        importDirectExternalTracks(finalScName, scTracks, alsoLikeTracks, onFinished)
                        return@launch
                    }
                }

                val parsed = YandexMusicApi.parseExternalMusicSource(trimmed, tokenSnap, snapLikes)
                val finalPlName = customPlaylistName.trim().ifBlank { parsed.playlistTitle.ifBlank { "Перенесённая музыка" } }

                // Если это прямая ссылка Яндекс Музыки или плейлист YouTube — треки уже готовы без поиска!
                val directSource = parsed.directTracks.firstOrNull()?.source
                if (parsed.directTracks.isNotEmpty() && (targetSourceOverride == null || targetSourceOverride == directSource)) {
                    importDirectExternalTracks(finalPlName, parsed.directTracks, alsoLikeTracks, onFinished)
                    return@launch
                }

                val queries = parsed.searchQueries
                if (queries.isEmpty()) {
                    isTransferringMusic = false
                    musicTransferStatus = "Не удалось извлечь треки. Проверьте публичность плейлиста или войдите в аккаунт выше."
                    showToast("Треки не найдены — проверьте ссылку или войдите в аккаунт")
                    return@launch
                }

                // Цепочка площадок: если пользователь выбрал конкретную — она первая, иначе «Авто (Все площадки)»!
                val searchOrder = buildList {
                    if (targetSourceOverride != null) {
                        add(targetSourceOverride)
                    } else {
                        when {
                            parsed.sourceLabel.contains("SoundCloud", ignoreCase = true) -> add(MusicSource.SOUNDCLOUD)
                            parsed.sourceLabel.contains("YouTube", ignoreCase = true) -> add(MusicSource.YOUTUBE)
                            parsed.sourceLabel.contains("Spotify", ignoreCase = true) -> add(MusicSource.SPOTIFY)
                            parsed.sourceLabel.contains("VK", ignoreCase = true) -> add(MusicSource.VK)
                        }
                        add(activeMusicSource)
                    }
                    if (userProfile.isAuthorized && tokenSnap.isNotBlank()) add(MusicSource.YANDEX)
                    add(MusicSource.SOUNDCLOUD)
                    add(MusicSource.YOUTUBE)
                    add(MusicSource.SPOTIFY)
                    add(MusicSource.VK)
                }.distinct().filter { it != MusicSource.YANDEX || (userProfile.isAuthorized && tokenSnap.isNotBlank()) }

                val targetLabel = targetSourceOverride?.title ?: "Все площадки"
                val capped = queries.take(100)
                val total = capped.size
                var done = 0
                val resolvedList = ArrayList<TrackItem>(total)
                musicTransferStatus = "${parsed.sourceLabel}: найдено $total треков, ищем ($targetLabel)..."
                showToast("Переносим $total треков → $targetLabel...")

                for (batch in capped.chunked(5)) {
                    val foundBatch = coroutineScope {
                        batch.map { q ->
                            async(Dispatchers.IO) {
                                MusicSourceRouter.findBestTrackAcrossSources(
                                    query = q,
                                    priorityOrder = searchOrder,
                                    yandexToken = tokenSnap,
                                    likedIds = snapLikes
                                )
                            }
                        }.awaitAll()
                    }
                    foundBatch.filterNotNull().forEach { tr ->
                        if (resolvedList.none { it.id == tr.id }) {
                            resolvedList.add(tr)
                        }
                    }
                    done += batch.size
                    musicTransferProgress = (0.12f + 0.88f * (done.toFloat() / total.toFloat())).coerceIn(0.1f, 1f)
                    musicTransferStatus = "${parsed.sourceLabel}: найдено ${resolvedList.size} ($done из $total)..."
                }

                if (resolvedList.isEmpty()) {
                    isTransferringMusic = false
                    musicTransferProgress = 0f
                    musicTransferStatus = "Не удалось найти треки ни на одной из доступных площадок (проверьте сеть/VPN)."
                    showToast("Треки не найдены — проверьте подключение")
                    return@launch
                }

                val pid = "pl_imp_${System.currentTimeMillis()}"
                userPlaylists.add(0, UserPlaylist(pid, finalPlName, resolvedList))
                saveUserPlaylists()
                if (alsoLikeTracks) {
                    likeTracksBatch(resolvedList)
                }

                val srcSummary = resolvedList.groupingBy { it.source.title }.eachCount()
                    .entries.joinToString(", ") { "${it.key}: ${it.value}" }
                isTransferringMusic = false
                musicTransferProgress = 1f
                musicTransferStatus = "Готово: ${resolvedList.size} из $total в «$finalPlName» ($srcSummary) ✓"
                showToast("Перенесён «$finalPlName» (${resolvedList.size} из $total) ✓")
                onFinished?.invoke(pid)
            } catch (_: Exception) {
                isTransferringMusic = false
                musicTransferStatus = "Ошибка сети при переносе"
                showToast("Ошибка при переносе музыки")
            }
        }
    }

    // --- Мгновенный локальный снимок медиатеки (0.00 с на холодном старте и без интернета!) ---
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

    private fun captureCurrentYandexAnchors(startAfterIndex: Int = -1): List<String> {
        val seq = if (startAfterIndex >= 0 && startAfterIndex + 1 < likedTracks.size) {
            likedTracks.subList(startAfterIndex + 1, likedTracks.size).asSequence()
        } else {
            likedTracks.asSequence()
        }
        return seq
            .filter { it.source == MusicSource.YANDEX && !it.isDemo }
            .map { it.id.substringBefore(":") }
            .distinct()
            .take(4)
            .toList()
    }

    /**
     * Авто-миграция уже сохранённых внешних лайков (из прошлых версий без поля anchors):
     * фиксирует их текущую позицию относительно соседних Яндекс-треков, чтобы они больше никогда не всплывали вверх!
     */
    private fun backfillMissingExternalAnchorsFromCurrentList() {
        if (externalLikedRecords.isEmpty() || likedTracks.none { it.source == MusicSource.YANDEX && !it.isDemo }) return
        var changed = false
        for (i in externalLikedRecords.indices) {
            val rec = externalLikedRecords[i]
            if (rec.anchorYandexIds.isNotEmpty()) continue
            val posInList = likedTracks.indexOfFirst { it.id == rec.track.id }
            val anchorsBelow = if (posInList >= 0) {
                captureCurrentYandexAnchors(startAfterIndex = posInList)
            } else {
                // Если старый трек ещё не был в списке — привязываем ниже текущих Яндекс-треков, чтобы не перекрывать новые
                likedTracks
                    .asSequence()
                    .filter { it.source == MusicSource.YANDEX && !it.isDemo }
                    .drop(1)
                    .map { it.id.substringBefore(":") }
                    .distinct()
                    .take(3)
                    .toList()
                    .ifEmpty { captureCurrentYandexAnchors() }
            }
            if (anchorsBelow.isNotEmpty()) {
                val anchorTrackTs = likedTracks
                    .firstOrNull { it.source == MusicSource.YANDEX && it.id.substringBefore(":") == anchorsBelow.first() }
                    ?.likedAtMs ?: 0L
                val migratedTs = when {
                    rec.likedAtMs > 0L -> rec.likedAtMs
                    anchorTrackTs > 0L -> anchorTrackTs + 500L
                    else -> 1L
                }
                externalLikedRecords[i] = rec.copy(
                    track = rec.track.copy(liked = true, likedAtMs = migratedTs),
                    likedAtMs = migratedTs,
                    anchorYandexIds = anchorsBelow
                )
                changed = true
            }
        }
        if (changed) {
            saveExternalLikesAsync()
        }
    }

    private fun parseExternalLikesOnIo(): List<ExternalLikeRecord> {
        if (!externalLikesFile.exists()) return emptyList()
        return try {
            val list = ArrayList<ExternalLikeRecord>()
            val arr = JSONArray(externalLikesFile.readText(Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tr = jsonToTrack(obj) ?: continue
                if (tr.source != MusicSource.YANDEX && list.none { it.track.id == tr.id }) {
                    // Для старых записей без likedAtMs оставляем 0L (чтобы не присваивать им "текущее время" при каждом запуске!)
                    val likedAt = obj.optLong("likedAtMs", obj.optLong("likedAt", 0L))
                    val anchorsArr = obj.optJSONArray("anchors")
                    val anchors = buildList {
                        if (anchorsArr != null) {
                            for (a in 0 until anchorsArr.length()) {
                                anchorsArr.optString(a).trim().takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                    }
                    list.add(
                        ExternalLikeRecord(
                            track = tr.copy(liked = true, likedAtMs = likedAt),
                            likedAtMs = likedAt,
                            anchorYandexIds = anchors
                        )
                    )
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseLikedCustomOrderOnIo(): List<String> {
        if (!likedCustomOrderFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(likedCustomOrderFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLikedCustomOrderAsync() {
        val snap = likedCustomOrderIds.toList()
        scope.launch(Dispatchers.IO) {
            try {
                val arr = JSONArray()
                snap.forEach { arr.put(it) }
                writeJsonFileAtomically(likedCustomOrderMutex, likedCustomOrderFile, arr.toString())
            } catch (_: Exception) {}
        }
    }

    private fun tryReadSurvivingBackupOnIo(): Pair<FullBackupPayload, String>? {
        // 1) Приватное хранилище Vault v3 (восстанавливается через Android Auto Backup)
        try {
            if (libraryVaultFile.exists() && libraryVaultFile.length() > 16L) {
                val decoded = LibraryBackupCodec.decode(libraryVaultFile.readText(Charsets.UTF_8))
                if (decoded != null && hasMeaningfulUserData(
                        decoded.likedTracks,
                        decoded.externalLikes.size,
                        decoded.playlists,
                        decoded.likedCustomOrder.size,
                        decoded.downloadedTracks.size
                    )
                ) {
                    return decoded to "Android Auto Backup"
                }
            }
        } catch (_: Throwable) {}

        // 2) Публичная папка Загрузки/ZMusic_backup.json через MediaStore (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = appContext.contentResolver
                val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                resolver.query(
                    collection,
                    arrayOf(android.provider.MediaStore.MediaColumns._ID),
                    "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                    arrayOf("ZMusic_backup.json"),
                    "${android.provider.MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(0)
                        val uri = android.content.ContentUris.withAppendedId(collection, id)
                        val raw = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                        val decoded = LibraryBackupCodec.decode(raw)
                        if (decoded != null && hasMeaningfulUserData(
                                decoded.likedTracks,
                                decoded.externalLikes.size,
                                decoded.playlists,
                                decoded.likedCustomOrder.size,
                                decoded.downloadedTracks.size
                            )
                        ) {
                            return decoded to "Загрузки/ZMusic_backup.json"
                        }
                    }
                }
            } catch (_: Throwable) {}
        }

        // 3) Публичный путь Downloads/ZMusic_backup.json (API 26–29 или доступное хранилище)
        try {
            @Suppress("DEPRECATION")
            val pubDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val pubFile = File(pubDir, "ZMusic_backup.json")
            if (pubFile.exists() && pubFile.canRead() && pubFile.length() > 16L) {
                val decoded = LibraryBackupCodec.decode(pubFile.readText(Charsets.UTF_8))
                if (decoded != null && hasMeaningfulUserData(
                        decoded.likedTracks,
                        decoded.externalLikes.size,
                        decoded.playlists,
                        decoded.likedCustomOrder.size,
                        decoded.downloadedTracks.size
                    )
                ) {
                    return decoded to "Загрузки/ZMusic_backup.json"
                }
            }
        } catch (_: Throwable) {}

        return null
    }

    private fun applyRestoredSettings(s: BackupSettingsSnapshot) {
        val editor = prefs.edit()
        s.arthasSecretUnlocked?.let {
            arthasSecretUnlocked = it
            editor.putBoolean("arthas_secret_unlocked", it)
        }
        s.visualThemeId?.let { id ->
            val theme = ZVisualTheme.fromId(id)
            if (theme != ZVisualTheme.ARTHAS_SECRET || arthasSecretUnlocked) {
                visualTheme = theme
                editor.putInt("visual_theme", theme.id)
            }
        }
        s.dynamicAccentEnabled?.let {
            dynamicAccentEnabled = it
            editor.putBoolean("dynamic_accent_enabled", it)
        }
        s.bpmPulseEnabled?.let {
            bpmPulseEnabled = it
            if (!it) _bpmPulseFlow.value = 0f
            editor.putBoolean("bpm_pulse_enabled", it)
        }
        s.motionCoverEnabled?.let {
            motionCoverEnabled = it
            editor.putBoolean("motion_cover_enabled", it)
        }
        s.simpleSettingsMode?.let {
            simpleSettingsMode = it
            editor.putBoolean("simple_settings_mode_v1", it)
        }
        s.gaplessEnabled?.let {
            gaplessEnabled = it
            editor.putBoolean("gapless_enabled", it)
        }
        s.loudnessNormEnabled?.let {
            loudnessNormEnabled = it
            editor.putBoolean("loudness_norm", it)
        }
        s.playPauseFadeMs?.let {
            val v = it.coerceIn(0, 1000)
            playPauseFadeMs = v
            editor.putInt("play_pause_fade_ms", v)
        }
        s.streamQualityId?.let { id ->
            val q = StreamQuality.fromId(id)
            streamQuality = q
            editor.putInt("stream_quality", q.id)
        }
        s.musicSourceId?.let { id ->
            val src = MusicSource.fromId(id)
            activeMusicSource = src
            editor.putInt("music_source", src.id)
        }
        s.autoResumeOnHeadset?.let {
            autoResumeOnHeadset = it
            editor.putBoolean("auto_resume_headset", it)
        }
        s.autoDownloadFavorites?.let {
            autoDownloadFavorites = it
            editor.putBoolean("auto_download_favorites", it)
        }
        s.sleepFadeOutEnabled?.let {
            sleepFadeOutEnabled = it
            editor.putBoolean("sleep_fade_out", it)
        }
        s.studioSoundModeId?.let { id ->
            val m = StudioSoundMode.fromId(id)
            studioSoundMode = m
            editor.putInt("studio_sound_mode", m.id)
        }
        s.studioSoundIntensity?.let {
            if (it.isFinite()) {
                val v = it.coerceIn(0f, 1f)
                studioSoundIntensity = v
                editor.putFloat("studio_sound_intensity", v)
            }
        }
        s.studioStereoWidth?.let {
            if (it.isFinite()) {
                val v = it.coerceIn(0.85f, 1.70f)
                studioStereoWidth = v
                editor.putFloat("studio_stereo_width", v)
            }
        }
        s.eqEnabled?.let {
            eqEnabled = it
            editor.putBoolean("eq_enabled", it)
        }
        s.eqPresetId?.let { id ->
            val p = EqPreset.fromId(id)
            eqPreset = p
            editor.putInt("eq_preset", p.id)
        }
        s.eqBandsDb?.let { bands ->
            for (i in 0 until minOf(5, bands.size)) {
                val v = if (bands[i].isFinite()) bands[i].coerceIn(-10f, 10f) else 0f
                eqBandsDb[i] = v
                editor.putFloat("eq_b$i", v)
            }
        }
        s.bassBoostLevel?.let {
            if (it.isFinite()) {
                val v = it.coerceIn(0f, 1f)
                bassBoostLevel = v
                editor.putFloat("bass_boost", v)
            }
        }
        s.playbackSpeed?.let {
            if (it.isFinite()) {
                val v = it.coerceIn(0.5f, 2.0f)
                playbackSpeed = v
                editor.putFloat("playback_speed", v)
            }
        }
        s.crossfadeSec?.let {
            if (it.isFinite()) {
                val v = it.coerceIn(0f, 12f)
                crossfadeSec = v
                editor.putFloat("crossfade_sec", v)
            }
        }
        s.waveMoodId?.let {
            waveMood = WaveMood.fromId(it)
            editor.putString("wave_mood_v1", waveMood?.id)
        }
        s.waveCharacterId?.let {
            waveCharacter = WaveCharacter.fromId(it)
            editor.putString("wave_char_v1", waveCharacter?.id)
        }
        s.waveLanguageId?.let {
            waveLanguage = WaveLanguage.fromId(it)
            editor.putString("wave_lang_v1", waveLanguage?.id)
        }
        s.waveAllPlatformsMix?.let {
            waveAllPlatformsMix = it
            editor.putBoolean("wave_all_platforms_v1", it)
        }
        editor.apply()
        studioDspProcessors.forEach { syncDspProcessor(it) }
        runOnMain { applyDspToCurrentSession() }
        com.zmusic.mobile.widget.ZMusicWidgetProvider.updateAllWidgets(appContext)
    }

    private fun applyFullBackupPayload(
        payload: FullBackupPayload,
        customPlaylistName: String,
        alsoLikeTracks: Boolean,
        sourceLabel: String,
        onFinished: ((String?) -> Unit)?
    ) {
        var restoredExtLikes = 0
        var restoredLikedCount = 0
        var restoredPlaylistsCount = 0
        var firstPlaylistId: String? = null

        if (payload.likedCustomOrder.isNotEmpty()) {
            likedCustomOrderIds.clear()
            likedCustomOrderIds.addAll(payload.likedCustomOrder.distinct())
            hasCustomLikedOrder = likedCustomOrderIds.isNotEmpty()
            saveLikedCustomOrderAsync()
        }

        if (payload.externalLikes.isNotEmpty()) {
            val extExisting = externalLikedRecords.mapTo(HashSet()) { it.track.id }
            for (rec in payload.externalLikes) {
                if (rec.track.source != MusicSource.YANDEX && extExisting.add(rec.track.id)) {
                    externalLikedRecords.add(
                        ExternalLikeRecord(
                            track = rec.track.copy(liked = true, likedAtMs = rec.likedAtMs),
                            likedAtMs = rec.likedAtMs,
                            anchorYandexIds = rec.anchorYandexIds
                        )
                    )
                    likedIdsSet.add(rec.track.id.substringBefore(":"))
                    restoredExtLikes++
                }
            }
            if (restoredExtLikes > 0) {
                val snapExt = externalLikedRecords.toList()
                scope.launch(Dispatchers.IO) {
                    try {
                        val arr = JSONArray()
                        snapExt.forEach { rec ->
                            val o = trackToJson(rec.track.copy(liked = true, likedAtMs = rec.likedAtMs))
                            o.put("likedAtMs", rec.likedAtMs)
                            val aArr = JSONArray()
                            rec.anchorYandexIds.forEach { aArr.put(it) }
                            o.put("anchors", aArr)
                            arr.put(o)
                        }
                        writeJsonFileAtomically(externalLikesFileMutex, externalLikesFile, arr.toString())
                    } catch (_: Exception) {}
                }
            }
        }

        if (payload.likedTracks.isNotEmpty()) {
            val existingKeys = likedTracks.filterNot { it.isDemo }.mapTo(HashSet()) { canonicalTrackKey(it) }
            val merged = ArrayList<TrackItem>(likedTracks.size + payload.likedTracks.size)
            likedTracks.filterNot { it.isDemo }.forEach { merged.add(it) }
            for (tr in payload.likedTracks) {
                if (tr.isDemo) continue
                val key = canonicalTrackKey(tr)
                if (existingKeys.add(key)) {
                    merged.add(tr.copy(liked = true))
                    likedIdsSet.add(tr.id.substringBefore(":"))
                    restoredLikedCount++
                }
            }
            val ordered = if (likedCustomOrderIds.isNotEmpty()) {
                applyCustomTrackOrder(merged, likedCustomOrderIds)
            } else {
                merged
            }
            likedTracks.clear()
            likedTracks.addAll(ordered)
            totalLikedCount = max(totalLikedCount, likedTracks.size)
        }

        mergeExternalLikesIntoLikedList(repositionExisting = true)
        if (likedCustomOrderIds.isNotEmpty() && likedTracks.isNotEmpty()) {
            val ordered = applyCustomTrackOrder(likedTracks.toList(), likedCustomOrderIds)
            likedTracks.clear()
            likedTracks.addAll(ordered)
        }
        likedListVersion++

        if (payload.playlists.isNotEmpty()) {
            val cleanCustomName = customPlaylistName.trim()
            val incomingPls = if (cleanCustomName.isNotBlank() && payload.playlists.size == 1) {
                listOf(payload.playlists[0].copy(id = "pl_imp_${System.currentTimeMillis()}_0", name = cleanCustomName))
            } else {
                payload.playlists.mapIndexed { idx, pl ->
                    val safeId = pl.id.ifBlank { "pl_imp_${System.currentTimeMillis()}_$idx" }
                    pl.copy(id = safeId)
                }
            }
            val mergedPls = mergePlaylistsPreservingOrder(userPlaylists.toList(), incomingPls)
            firstPlaylistId = incomingPls.firstOrNull()?.id
            restoredPlaylistsCount = incomingPls.size
            userPlaylists.clear()
            userPlaylists.addAll(mergedPls)
            prefs.edit().putString("user_playlists_v1", exportPlaylistsOnlyJson()).apply()
            if (alsoLikeTracks) {
                incomingPls.forEach { likeTracksBatch(it.tracks) }
            }
        }

        if (payload.dislikedTrackIds.isNotEmpty()) {
            dislikedTrackIdsSet.addAll(payload.dislikedTrackIds)
            val trimmedDislikes = dislikedTrackIdsSet.take(400).toSet()
            prefs.edit().putStringSet("disliked_track_ids_v1", trimmedDislikes).apply()
        }

        if (payload.listeningHistory.isNotEmpty() && listeningHistory.isEmpty()) {
            listeningHistory.addAll(payload.listeningHistory)
            recentTracks.clear()
            recentTracks.addAll(payload.listeningHistory.map { it.track }.distinctBy { it.id }.take(24))
        }
        payload.stats?.let { st ->
            if (totalTracksPlayedCount == 0 && totalListenedSeconds == 0L) {
                totalListenedSeconds = st.totalListenedSeconds
                totalTracksPlayedCount = st.totalTracksPlayedCount
                artistPlayCounts.clear()
                artistPlayCounts.putAll(st.artistPlayCounts)
                rebuildYearStatsSummary()
            }
        }
        if (payload.listeningHistory.isNotEmpty() || payload.stats != null) {
            saveHistoryAndStatsAsync()
        }

        payload.settings?.let { applyRestoredSettings(it) }

        if (payload.telegramAudioFileIds.isNotEmpty()) {
            telegramAudioFileIds.putAll(payload.telegramAudioFileIds)
            telegramAudioCount = telegramAudioFileIds.size
            saveTelegramAudioMapAsync()
        }

        val canRestoreQueue = !isPlaying && (playQueue.isEmpty() || playQueue.all { it.isDemo })
        if (canRestoreQueue) {
            val targetQueue = when {
                payload.playQueue.isNotEmpty() -> payload.playQueue
                likedTracks.isNotEmpty() -> likedTracks.toList()
                else -> emptyList()
            }
            if (targetQueue.isNotEmpty()) {
                playQueue.clear()
                playQueue.addAll(targetQueue.map { stampQueueUid(it) })
                playBackStack.clear()
                queueVersion++
                val idx = when {
                    payload.lastTrackId.isNotBlank() ->
                        targetQueue.indexOfFirst { it.id == payload.lastTrackId }.takeIf { it >= 0 }
                    payload.currentIndex in targetQueue.indices -> payload.currentIndex
                    else -> null
                } ?: 0
                currentIndex = idx
                val active = targetQueue[idx]
                durationMs = max(1000L, active.durationMs)
                if (payload.activeSourceTitle.isNotBlank()) activeSourceTitle = payload.activeSourceTitle
                if (payload.activeChipLabel.isNotBlank()) activeChipLabel = payload.activeChipLabel
                refreshCoverAndLyrics(active, countInHistory = false)
                prefetchNeighbors(idx, prewarmAudio = false)
            }
        }

        val missingOffline = payload.downloadedTracks
            .filter { !it.isDemo && !isTrackDownloaded(it.id) }
            .distinctBy { pureTrackId(it.id) }
        pendingRedownloadTracks.clear()
        if (missingOffline.isNotEmpty()) {
            pendingRedownloadTracks.addAll(missingOffline)
        }

        showFreshInstallBackupHint = false
        if (userProfile.isAuthorized) {
            saveLibrarySnapshotAsync()
        }
        saveBackupToDownloadsAsync(showResultToast = false)

        val summary = buildList {
            if (likedTracks.isNotEmpty() && (restoredLikedCount > 0 || restoredExtLikes > 0)) {
                add("треков: ${likedTracks.size}")
            }
            if (restoredPlaylistsCount > 0) add("плейлистов: $restoredPlaylistsCount")
            if (missingOffline.isNotEmpty()) add("офлайн к докачке: ${missingOffline.size}")
        }.joinToString(", ")

        val prefix = if (sourceLabel.isNotBlank()) "Восстановлено из $sourceLabel" else "Восстановлено"
        showToast(if (summary.isNotBlank()) "$prefix ($summary) ✓" else "$prefix ✓")
        onFinished?.invoke(firstPlaylistId)
    }

    fun redownloadRestoredOfflineTracks() {
        val list = pendingRedownloadTracks.toList()
        if (list.isEmpty()) return
        downloadTrackBatch(list, "восстановленные офлайн-треки")
    }

    fun dismissPendingRedownload() {
        pendingRedownloadTracks.clear()
    }

    fun dismissFreshInstallBackupHint() {
        showFreshInstallBackupHint = false
    }

    fun resetLikedCustomOrder() {
        likedCustomOrderIds.clear()
        hasCustomLikedOrder = false
        scope.launch(Dispatchers.IO) {
            likedCustomOrderMutex.withLock {
                try {
                    if (likedCustomOrderFile.exists()) likedCustomOrderFile.delete()
                } catch (_: Throwable) {}
            }
        }
        saveBackupToDownloadsAsync(showResultToast = false)
        if (oauthToken.isNotBlank()) {
            authenticateWithToken(oauthToken, silentIfRestored = true)
        } else {
            val sorted = likedTracks.sortedByDescending { it.likedAtMs }
            likedTracks.clear()
            likedTracks.addAll(sorted)
            likedListVersion++
        }
        showToast("Порядок «Мне нравится» сброшен к стандартному")
    }

    fun flushVaultOnBackground() {
        if (!hasMeaningfulUserData(
                likedTracks = likedTracks,
                externalLikesCount = externalLikedRecords.size,
                playlists = userPlaylists,
                customOrderCount = likedCustomOrderIds.size,
                downloadedCount = downloadedTrackIds.size
            )
        ) {
            return
        }
        saveBackupToDownloadsAsync(showResultToast = false, immediate = true)
    }

    fun exportBackupToUri(uri: android.net.Uri) {
        val jsonSnap = exportPlaylistsAsJson()
        val likedCnt = likedTracks.count { !it.isDemo }
        val plCnt = userPlaylists.size
        scope.launch(Dispatchers.IO) {
            val ok = try {
                appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(jsonSnap.toByteArray(Charsets.UTF_8))
                    out.flush()
                } != null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            runOnMain {
                showToast(
                    if (ok) "Бэкап сохранён (треков: $likedCnt, плейлистов: $plCnt) ✓"
                    else "Не удалось сохранить файл бэкапа"
                )
            }
        }
    }

    private var externalBackupJob: Job? = null

    /**
     * Автоматически сохраняет полную резервную копию Vault v3 в приватный файл для Android Auto Backup
     * и в общую папку Загрузки/ZMusic_backup.json (не удаляется при переустановке приложения).
     */
    fun saveBackupToDownloadsAsync(showResultToast: Boolean = false, immediate: Boolean = false) {
        if (!showResultToast && !hasMeaningfulUserData(
                likedTracks = likedTracks,
                externalLikesCount = externalLikedRecords.size,
                playlists = userPlaylists,
                customOrderCount = likedCustomOrderIds.size,
                downloadedCount = downloadedTrackIds.size
            )
        ) {
            return
        }
        val payload = buildFullBackupPayload()
        val likedCnt = likedTracks.count { !it.isDemo }
        val plCnt = userPlaylists.size
        externalBackupJob?.cancel()
        externalBackupJob = scope.launch(Dispatchers.IO) {
            if (!showResultToast && !immediate) delay(1_200L)
            val fp = computeStableBackupFingerprint(payload)
            if (!showResultToast && fp == lastSavedVaultFingerprint && libraryVaultFile.exists()) {
                return@launch
            }
            val jsonSnap = LibraryBackupCodec.encodeV3(payload, indentSpaces = 2)
            val dlCnt = getDownloadedTracksList().size
            try {
                writeJsonFileAtomically(libraryVaultMutex, libraryVaultFile, jsonSnap)
                lastSavedVaultFingerprint = fp
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {}

            val savedOk = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = appContext.contentResolver
                    val collection = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    val fileName = "ZMusic_backup.json"
                    var existingUri: android.net.Uri? = null
                    resolver.query(
                        collection,
                        arrayOf(android.provider.MediaStore.MediaColumns._ID),
                        "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                        arrayOf(fileName),
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(0)
                            existingUri = android.content.ContentUris.withAppendedId(collection, id)
                        }
                    }
                    val targetUri = existingUri ?: resolver.insert(
                        collection,
                        android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json")
                            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                        }
                    )
                    if (targetUri != null) {
                        resolver.openOutputStream(targetUri, "wt")?.use { out ->
                            out.write(jsonSnap.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                        true
                    } else false
                } else {
                    try {
                        @Suppress("DEPRECATION")
                        val pubDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                        if (!pubDir.exists()) pubDir.mkdirs()
                        File(pubDir, "ZMusic_backup.json").writeText(jsonSnap, Charsets.UTF_8)
                        true
                    } catch (_: Throwable) {
                        val dir = appContext.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir
                        if (!dir.exists()) dir.mkdirs()
                        File(dir, "ZMusic_backup.json").writeText(jsonSnap, Charsets.UTF_8)
                        true
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            val nowTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            runOnMain {
                lastBackupStatusNote = if (savedOk) {
                    "Последний бэкап: $nowTime (треков: $likedCnt, плейлистов: $plCnt, офлайн: $dlCnt)"
                } else {
                    "Локальный Vault обновлён в $nowTime (Загрузки недоступны)"
                }
                if (showResultToast) {
                    if (savedOk) {
                        showToast("Сохранено в Загрузки/ZMusic_backup.json (треков: $likedCnt, плейлистов: $plCnt, офлайн: $dlCnt) ✓")
                    } else {
                        showToast("Не удалось записать файл — используйте «Экспорт в файл…»")
                    }
                }
            }

            if (isTelegramConnected && telegramAutoSync && fp != lastSyncedTelegramFingerprint) {
                syncVaultToTelegramInternal(
                    jsonSnap = jsonSnap,
                    fp = fp,
                    likedCnt = likedCnt,
                    plCnt = plCnt,
                    dlCnt = dlCnt,
                    showToast = false
                )
            }
        }
    }

    // --- Telegram Cloud Vault (BYOB — личный @BotFather бот) ---
    private fun parseTelegramAudioMapOnIo(): Map<String, String> =
        TelegramVaultCoordinator.parseAudioMapFile(tgAudioMapFile)

    private fun saveTelegramAudioMapAsync() {
        val snap = HashMap(telegramAudioFileIds)
        scope.launch(Dispatchers.IO) {
            try {
                writeJsonFileAtomically(
                    tgAudioMapMutex,
                    tgAudioMapFile,
                    TelegramVaultCoordinator.serializeAudioMap(snap)
                )
            } catch (_: Exception) {}
        }
    }

    private suspend fun syncVaultToTelegramInternal(
        jsonSnap: String,
        fp: Int,
        likedCnt: Int,
        plCnt: Int,
        dlCnt: Int,
        showToast: Boolean
    ) {
        val token = telegramBotToken
        val chatId = telegramChatId
        if (token.isBlank() || chatId.isBlank()) return
        val nowTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        val caption = "ZMusic Vault v3 • $nowTime • треков: $likedCnt, плейлистов: $plCnt, офлайн: $dlCnt, MP3 в ТГ: ${telegramAudioFileIds.size}"
        when (val res = TelegramCloudVault.uploadAndPinVaultJson(token, chatId, jsonSnap, caption)) {
            is TgResult.Ok -> {
                lastSyncedTelegramFingerprint = fp
                runOnMain {
                    telegramSyncStatus = "Синхронизировано с Telegram в $nowTime ✓"
                    if (showToast) showToast("Vault сохранён и закреплён в Telegram ✓")
                }
            }
            is TgResult.Err -> {
                runOnMain {
                    telegramSyncStatus = "Ошибка ТГ: ${res.message}"
                    if (showToast) showToast(res.message)
                }
            }
        }
    }

    fun connectTelegramBot(rawToken: String, manualChatId: String = "") {
        val cleanToken = rawToken.trim().removeSurrounding("\"").removeSurrounding("'")
        if (!isValidBotTokenFormat(cleanToken)) {
            telegramSyncStatus = "Неверный формат токена (нужен вид 123456789:AAH...)"
            showToast("Неверный формат токена бота")
            return
        }
        if (telegramSyncBusy) return
        telegramSyncBusy = true
        telegramPendingBotUsername = ""
        telegramSyncStatus = "Проверяем токен в Telegram..."

        scope.launch(Dispatchers.IO) {
            try {
                val botRes = TelegramCloudVault.getMe(cleanToken)
                val bot = when (botRes) {
                    is TgResult.Ok -> botRes.data
                    is TgResult.Err -> {
                        withContext(Dispatchers.Main) {
                            telegramSyncBusy = false
                            telegramSyncStatus = botRes.message
                            showToast(botRes.message)
                        }
                        return@launch
                    }
                }

                val manualCid = manualChatId.trim()
                val resolvedChat = if (manualCid.isNotBlank()) {
                    TgResult.Ok(com.zmusic.mobile.network.TgResolvedChat(manualCid, "Чат $manualCid"))
                } else {
                    TelegramCloudVault.discoverLatestChat(cleanToken)
                }

                val chat = when (resolvedChat) {
                    is TgResult.Ok -> resolvedChat.data
                    is TgResult.Err -> {
                        withContext(Dispatchers.Main) {
                            telegramSyncBusy = false
                            telegramPendingBotUsername = bot.username
                            telegramSyncStatus = "Бот @${bot.username} найден! Нажмите /start в его чате в Telegram, затем снова «Привязать»."
                            showToast("Напишите /start боту @${bot.username}")
                        }
                        return@launch
                    }
                }

                val encToken = SecureTokenVault.encrypt(cleanToken)
                prefs.edit()
                    .putString("tg_bot_token_enc", encToken)
                    .putString("tg_chat_id", chat.chatId)
                    .putString("tg_bot_username", bot.username)
                    .putString("tg_chat_title", chat.title)
                    .apply()

                val remoteVaultRes = TelegramCloudVault.fetchLatestVaultJson(cleanToken, chat.chatId)
                withContext(Dispatchers.Main) {
                    telegramBotToken = cleanToken
                    telegramChatId = chat.chatId
                    telegramBotUsername = bot.username
                    telegramChatTitle = chat.title
                    telegramPendingBotUsername = ""
                    telegramSyncBusy = false

                    val localHasData = hasMeaningfulUserData(
                        likedTracks = likedTracks,
                        externalLikesCount = externalLikedRecords.size,
                        playlists = userPlaylists,
                        customOrderCount = likedCustomOrderIds.size,
                        downloadedCount = downloadedTrackIds.size
                    )
                    if (remoteVaultRes is TgResult.Ok) {
                        val decoded = LibraryBackupCodec.decode(remoteVaultRes.data)
                        if (decoded != null && !localHasData) {
                            applyFullBackupPayload(
                                payload = decoded,
                                customPlaylistName = "",
                                alsoLikeTracks = false,
                                sourceLabel = "Telegram @${bot.username}",
                                onFinished = null
                            )
                            telegramSyncStatus = "Бот @${bot.username} привязан • библиотека восстановлена ✓"
                            return@withContext
                        }
                    }
                    telegramSyncStatus = "Бот @${bot.username} привязан (${chat.title}) ✓"
                    showToast("Telegram-бот @${bot.username} привязан ✓")
                    if (localHasData) {
                        syncVaultToTelegramNow(silent = true)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                withContext(Dispatchers.Main) {
                    telegramSyncBusy = false
                    telegramSyncStatus = "Не удалось привязать Telegram-бота"
                    showToast("Ошибка подключения к Telegram")
                }
            }
        }
    }

    fun disconnectTelegramBot() {
        telegramSyncJob?.cancel()
        telegramAudioUploadJob?.cancel()
        telegramBotToken = ""
        telegramChatId = ""
        telegramBotUsername = ""
        telegramChatTitle = ""
        telegramPendingBotUsername = ""
        telegramSyncBusy = false
        telegramSyncStatus = ""
        lastSyncedTelegramFingerprint = 0
        prefs.edit()
            .remove("tg_bot_token_enc")
            .remove("tg_chat_id")
            .remove("tg_bot_username")
            .remove("tg_chat_title")
            .apply()
        showToast("Telegram-бот отвязан")
    }

    fun toggleTelegramAutoSync() {
        telegramAutoSync = !telegramAutoSync
        prefs.edit().putBoolean("tg_auto_sync", telegramAutoSync).apply()
        showToast(if (telegramAutoSync) "Авто-синк в Telegram включён" else "Авто-синк в Telegram выключен")
    }

    fun toggleTelegramAutoUploadAudio() {
        telegramAutoUploadAudio = !telegramAutoUploadAudio
        prefs.edit().putBoolean("tg_auto_upload_audio", telegramAutoUploadAudio).apply()
        showToast(if (telegramAutoUploadAudio) "Авто-загрузка скачанных MP3 в ТГ вкл" else "Авто-загрузка MP3 в ТГ выкл")
    }

    fun syncVaultToTelegramNow(silent: Boolean = false) {
        if (!isTelegramConnected) {
            if (!silent) showToast("Сначала привяжите Telegram-бота")
            return
        }
        val payload = buildFullBackupPayload()
        val fp = computeStableBackupFingerprint(payload)
        val jsonSnap = LibraryBackupCodec.encodeV3(payload, indentSpaces = 2)
        val likedCnt = likedTracks.count { !it.isDemo }
        val plCnt = userPlaylists.size
        val dlCnt = getDownloadedTracksList().size
        telegramSyncJob?.cancel()
        telegramSyncBusy = !silent
        if (!silent) telegramSyncStatus = "Отправляем Vault в Telegram..."
        telegramSyncJob = scope.launch(Dispatchers.IO) {
            try {
                syncVaultToTelegramInternal(
                    jsonSnap = jsonSnap,
                    fp = fp,
                    likedCnt = likedCnt,
                    plCnt = plCnt,
                    dlCnt = dlCnt,
                    showToast = !silent
                )
            } finally {
                if (!silent) {
                    withContext(Dispatchers.Main) {
                        telegramSyncBusy = false
                    }
                }
            }
        }
    }

    fun restoreVaultFromTelegramNow() {
        if (!isTelegramConnected) {
            showToast("Сначала привяжите Telegram-бота")
            return
        }
        if (telegramSyncBusy) return
        telegramSyncBusy = true
        telegramSyncStatus = "Ищем закреплённый бэкап в Telegram..."
        val token = telegramBotToken
        val chatId = telegramChatId
        scope.launch(Dispatchers.IO) {
            try {
                when (val res = TelegramCloudVault.fetchLatestVaultJson(token, chatId)) {
                    is TgResult.Ok -> {
                        val decoded = LibraryBackupCodec.decode(res.data)
                        withContext(Dispatchers.Main) {
                            telegramSyncBusy = false
                            if (decoded == null) {
                                telegramSyncStatus = "Бэкап в Telegram повреждён или пуст"
                                showToast("Не удалось разобрать JSON из Telegram")
                            } else {
                                applyFullBackupPayload(
                                    payload = decoded,
                                    customPlaylistName = "",
                                    alsoLikeTracks = false,
                                    sourceLabel = "Telegram Облако",
                                    onFinished = null
                                )
                                telegramSyncStatus = "Библиотека восстановлена из Telegram ✓"
                            }
                        }
                    }
                    is TgResult.Err -> {
                        withContext(Dispatchers.Main) {
                            telegramSyncBusy = false
                            telegramSyncStatus = res.message
                            showToast(res.message)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } finally {
                withContext(Dispatchers.Main) {
                    telegramSyncBusy = false
                }
            }
        }
    }

    private fun uploadSingleTrackToTelegramAsync(track: TrackItem) {
        val pid = pureTrackId(track.id)
        if (!isTelegramConnected || telegramAudioFileIds.containsKey(pid)) return
        val file = offlineFileFor(track.id)
        if (!file.exists() || file.length() > TelegramCloudVault.MAX_UPLOAD_AUDIO_BYTES) return
        val token = telegramBotToken
        val chatId = telegramChatId
        scope.launch(Dispatchers.IO) {
            val durSec = (track.durationMs / 1000L).toInt().coerceAtLeast(0)
            when (val res = TelegramCloudVault.uploadAudioTrack(token, chatId, file, track.artist, track.title, durSec)) {
                is TgResult.Ok -> {
                    telegramAudioFileIds[pid] = res.data
                    saveTelegramAudioMapAsync()
                    withContext(Dispatchers.Main) {
                        telegramAudioCount = telegramAudioFileIds.size
                        saveBackupToDownloadsAsync(showResultToast = false)
                    }
                }
                is TgResult.Err -> Unit
            }
        }
    }

    fun uploadAllOfflineTracksToTelegram() {
        if (!isTelegramConnected) {
            showToast("Сначала привяжите Telegram-бота")
            return
        }
        if (telegramSyncBusy) return
        val downloaded = getDownloadedTracksList()
        if (downloaded.isEmpty()) {
            showToast("Нет скачанных офлайн-треков")
            return
        }
        val toUpload = downloaded.filter { !it.isDemo && !telegramAudioFileIds.containsKey(pureTrackId(it.id)) }
        if (toUpload.isEmpty()) {
            showToast("Все скачанные треки уже загружены в Telegram ✓")
            return
        }
        telegramAudioUploadJob?.cancel()
        telegramSyncBusy = true
        val token = telegramBotToken
        val chatId = telegramChatId
        telegramAudioUploadJob = scope.launch(Dispatchers.IO) {
            var uploaded = 0
            var skippedTooBig = 0
            var over20Mb = 0
            try {
                for ((idx, tr) in toUpload.withIndex()) {
                    if (!isActive) break
                    val pid = pureTrackId(tr.id)
                    val file = offlineFileFor(tr.id)
                    if (!file.exists()) continue
                    if (file.length() > TelegramCloudVault.MAX_UPLOAD_AUDIO_BYTES) {
                        skippedTooBig++
                        continue
                    }
                    if (file.length() > TelegramCloudVault.MAX_BOT_API_DOWNLOAD_BYTES) {
                        over20Mb++
                    }
                    withContext(Dispatchers.Main) {
                        telegramSyncStatus = "Загрузка MP3 в ТГ: ${idx + 1}/${toUpload.size} — ${tr.title}"
                    }
                    val durSec = (tr.durationMs / 1000L).toInt().coerceAtLeast(0)
                    var res = TelegramCloudVault.uploadAudioTrack(token, chatId, file, tr.artist, tr.title, durSec)
                    if (res is TgResult.Err && res.retryAfterSec != null && res.retryAfterSec in 1..45) {
                        delay(res.retryAfterSec * 1000L + 500L)
                        res = TelegramCloudVault.uploadAudioTrack(token, chatId, file, tr.artist, tr.title, durSec)
                    }
                    if (res is TgResult.Ok) {
                        telegramAudioFileIds[pid] = res.data
                        uploaded++
                        saveTelegramAudioMapAsync()
                        withContext(Dispatchers.Main) {
                            telegramAudioCount = telegramAudioFileIds.size
                        }
                    }
                    delay(650L)
                }
                withContext(Dispatchers.Main) {
                    telegramSyncBusy = false
                    val note = buildList {
                        add("загружено MP3: $uploaded")
                        if (skippedTooBig > 0) add("пропущено >49 MB: $skippedTooBig")
                        if (over20Mb > 0) add(">20 MB (только ручное скачивание): $over20Mb")
                    }.joinToString(", ")
                    telegramSyncStatus = "Готово: $note ✓"
                    showToast("Telegram: $note ✓")
                    if (uploaded > 0) {
                        syncVaultToTelegramNow(silent = true)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(Dispatchers.Main) { telegramSyncBusy = false }
                throw e
            } finally {
                withContext(Dispatchers.Main) { telegramSyncBusy = false }
            }
        }
    }

    fun restoreBackupFromUri(uri: android.net.Uri) {
        scope.launch(Dispatchers.IO) {
            val content = try {
                appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            } catch (_: Throwable) {
                ""
            }
            runOnMain {
                if (content.isBlank()) {
                    showToast("Файл пустой или не удалось прочитать")
                } else {
                    transferMusicFromExternal(rawInput = content, alsoLikeTracks = false)
                }
            }
        }
    }

    private fun saveExternalLikesAsync() {
        val snap = externalLikedRecords.toList()
        scope.launch(Dispatchers.IO) {
            try {
                val arr = JSONArray()
                snap.forEach { rec ->
                    val o = trackToJson(rec.track.copy(liked = true, likedAtMs = rec.likedAtMs))
                    o.put("likedAtMs", rec.likedAtMs)
                    val aArr = JSONArray()
                    rec.anchorYandexIds.forEach { aArr.put(it) }
                    o.put("anchors", aArr)
                    arr.put(o)
                }
                writeJsonFileAtomically(externalLikesFileMutex, externalLikesFile, arr.toString())
            } catch (_: Exception) {}
        }
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    private fun mergeExternalLikesIntoLikedList(repositionExisting: Boolean = false) {
        if (externalLikedRecords.isEmpty()) {
            likedListVersion++
            return
        }
        externalLikedRecords.forEach { likedIdsSet.add(it.track.id.substringBefore(":")) }

        if (repositionExisting) {
            val extIdSet = externalLikedRecords.map { it.track.id }.toHashSet()
            likedTracks.removeAll { it.id in extIdSet }
        }

        val existingIds = likedTracks.map { it.id }.toHashSet()
        // Сортируем от старых к новым, чтобы более свежий лайк при том же якоре вставал строго выше более старого
        val toInsert = externalLikedRecords
            .filter { it.track.id !in existingIds }
            .sortedBy { it.likedAtMs }

        val placedAnchorByTrackId = HashMap<String, String>()
        for (rec in toInsert) {
            var matchedAnchor: String? = null
            var anchorIdx = -1
            for (aId in rec.anchorYandexIds) {
                val idx = likedTracks.indexOfFirst { it.source == MusicSource.YANDEX && it.id.substringBefore(":") == aId }
                if (idx >= 0) {
                    matchedAnchor = aId
                    anchorIdx = idx
                    break
                }
            }

            val insertIdx = when {
                anchorIdx >= 0 && matchedAnchor != null -> {
                    var pos = anchorIdx
                    // Сдвигаем вверх только над более старыми внешними треками с тем же якорем (НИКОГДА выше новых Яндекс-лайков!)
                    while (pos > 0 && placedAnchorByTrackId[likedTracks[pos - 1].id] == matchedAnchor) {
                        pos--
                    }
                    placedAnchorByTrackId[rec.track.id] = matchedAnchor
                    pos
                }
                likedTracks.none { it.source == MusicSource.YANDEX && !it.isDemo } -> 0
                rec.anchorYandexIds.isEmpty() && rec.likedAtMs > 1000L -> {
                    // Фолбэк по реальному времени лайка против серверного timestamp Яндекс-треков
                    val byTimeIdx = likedTracks.indexOfFirst {
                        it.source == MusicSource.YANDEX && it.likedAtMs in 1L..rec.likedAtMs
                    }
                    if (byTimeIdx >= 0) byTimeIdx else likedTracks.size
                }
                else -> {
                    // Якорь ещё не догружен (в следующих пачках) или старый трек без времени — ставим вниз, чтобы не всплывал вверх!
                    likedTracks.size
                }
            }
            likedTracks.add(insertIdx.coerceIn(0, likedTracks.size), rec.track.copy(liked = true, likedAtMs = rec.likedAtMs))
        }
        totalLikedCount = max(totalLikedCount, likedTracks.size)
        likedListVersion++
    }

    private fun likeTracksBatch(tracks: List<TrackItem>) {
        if (tracks.isEmpty()) return
        var externalAdded = false
        val yandexToSync = ArrayList<String>()
        val anchorsSnap = captureCurrentYandexAnchors()
        var ts = System.currentTimeMillis()
        tracks.asReversed().forEach { raw ->
            if (raw.isDemo) return@forEach
            val pureId = raw.id.substringBefore(":")
            if (likedIdsSet.add(pureId)) {
                val likedCopy = raw.copy(liked = true)
                if (likedTracks.none { it.id.substringBefore(":") == pureId }) {
                    likedTracks.add(0, likedCopy)
                    totalLikedCount++
                }
                if (raw.source != MusicSource.YANDEX) {
                    externalLikedRecords.removeAll { it.track.id == raw.id }
                    externalLikedRecords.add(0, ExternalLikeRecord(likedCopy, ts++, anchorsSnap))
                    externalAdded = true
                } else if (userProfile.isAuthorized && oauthToken.isNotBlank()) {
                    yandexToSync.add(raw.id)
                }
            }
        }
        if (externalAdded) {
            saveExternalLikesAsync()
        }
        if (yandexToSync.isNotEmpty()) {
            val tok = oauthToken
            val uid = userProfile.uid
            scope.launch(Dispatchers.IO) {
                yandexToSync.forEach { tid ->
                    try {
                        YandexMusicApi.setTrackLiked(tok, uid, tid, true)
                    } catch (_: Exception) {}
                }
            }
        }
    }

    fun importDirectExternalTracks(
        playlistName: String,
        tracks: List<TrackItem>,
        alsoLikeTracks: Boolean = false,
        onFinished: ((String?) -> Unit)? = null
    ) {
        val unique = tracks.distinctBy { it.id }
        if (unique.isEmpty()) {
            showToast("Не найдено треков для переноса")
            return
        }
        val finalName = playlistName.trim().ifBlank { "Перенесённая музыка" }
        val pid = "pl_imp_${System.currentTimeMillis()}"
        userPlaylists.add(0, UserPlaylist(pid, finalName, unique))
        saveUserPlaylists()
        if (alsoLikeTracks) {
            likeTracksBatch(unique)
        }
        musicTransferProgress = 1f
        musicTransferStatus = "Перенесено напрямую ${unique.size} треков в «$finalName» ✓"
        isTransferringMusic = false
        showToast("Перенесено ${unique.size} треков в «$finalName» ✓")
        onFinished?.invoke(pid)
    }

    private fun saveLibrarySnapshotAsync() {
        val prof = userProfile
        if (!prof.isAuthorized) return
        val likedCopy = likedTracks.take(1500)
        val chartCopy = chartTracks.take(40)
        val curCopy = curations.toList()
        val totLikes = totalLikedCount
        val lastTrackId = currentTrack?.takeIf { !it.isDemo }?.id.orEmpty()

        scope.launch(Dispatchers.IO) {
            try {
                val root = JSONObject()
                root.put("profile", JSONObject().apply {
                    put("uid", prof.uid)
                    put("login", prof.login)
                    put("displayName", prof.displayName)
                    put("avatarUrl", prof.avatarUrl)
                    put("hasPlus", prof.hasPlus)
                })
                root.put("totalLikedCount", totLikes)
                root.put("lastTrackId", lastTrackId)

                val lArr = JSONArray()
                likedCopy.forEach { lArr.put(trackToJson(it)) }
                root.put("liked", lArr)

                val cArr = JSONArray()
                chartCopy.forEach { cArr.put(trackToJson(it)) }
                root.put("chart", cArr)

                val curArr = JSONArray()
                curCopy.forEach { card ->
                    curArr.put(JSONObject().apply {
                        put("key", card.key)
                        put("title", card.title)
                        put("subtitle", card.subtitle)
                        put("coverUrl", card.coverUrl)
                        put("uid", card.uid)
                        put("kind", card.kind)
                        put("trackCount", card.trackCount)
                        put("personal", card.isPersonalCuration)
                    })
                }
                root.put("curations", curArr)

                writeJsonFileAtomically(snapshotFileMutex, snapshotFile, root.toString())
            } catch (_: Exception) {}
        }
    }

    private fun parseLibrarySnapshotOnIo(): ParsedLibrarySnapshot? {
        if (!snapshotFile.exists()) return null
        return try {
            val root = JSONObject(snapshotFile.readText(Charsets.UTF_8))
            val pObj = root.optJSONObject("profile") ?: return null
            val uid = pObj.optString("uid")
            if (uid.isBlank()) return null

            val profile = UserProfile(
                isAuthorized = true,
                uid = uid,
                login = pObj.optString("login"),
                displayName = pObj.optString("displayName", "Пользователь Яндекс"),
                avatarUrl = pObj.optString("avatarUrl"),
                hasPlus = pObj.optBoolean("hasPlus", false)
            )

            val lArr = root.optJSONArray("liked")
            val restoredLiked = buildList {
                if (lArr != null) {
                    for (i in 0 until lArr.length()) {
                        lArr.optJSONObject(i)?.let { jsonToTrack(it) }?.let { add(it) }
                    }
                }
            }
            if (restoredLiked.isEmpty()) return null

            val totalLiked = max(root.optInt("totalLikedCount", restoredLiked.size), restoredLiked.size)

            val cArr = root.optJSONArray("chart")
            val chart = if (cArr != null && cArr.length() > 0) {
                buildList {
                    for (i in 0 until cArr.length()) {
                        cArr.optJSONObject(i)?.let { jsonToTrack(it) }?.let { add(it) }
                    }
                }
            } else {
                restoredLiked.take(30)
            }

            val curArr = root.optJSONArray("curations")
            val parsedCurations = if (curArr != null && curArr.length() > 0) {
                buildList {
                    for (i in 0 until curArr.length()) {
                        val o = curArr.optJSONObject(i) ?: continue
                        add(
                            CurationCard(
                                key = o.optString("key"),
                                title = o.optString("title"),
                                subtitle = o.optString("subtitle"),
                                coverUrl = o.optString("coverUrl"),
                                uid = o.optString("uid"),
                                kind = o.optString("kind"),
                                trackCount = o.optInt("trackCount", 0),
                                isPersonalCuration = o.optBoolean("personal", true)
                            )
                        )
                    }
                }
            } else {
                emptyList()
            }

            val savedLastId = prefs.getString("last_track_id", null)
                ?: root.optString("lastTrackId")

            ParsedLibrarySnapshot(
                profile = profile,
                liked = restoredLiked,
                totalLikedCount = totalLiked,
                chart = chart,
                curations = parsedCurations,
                savedLastId = savedLastId
            )
        } catch (_: Exception) {
            null
        }
    }

    // --- Пользовательские плейлисты ---
    private fun parseUserPlaylistsOnIo(): List<UserPlaylist> {
        val raw = prefs.getString("user_playlists_v1", null)
        if (raw.isNullOrBlank()) {
            return listOf(
                UserPlaylist("pl_drive", "В дорогу", emptyList()),
                UserPlaylist("pl_chill", "Ночной вайб", emptyList())
            )
        }
        return try {
            val list = ArrayList<UserPlaylist>()
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name")
                val tArr = o.optJSONArray("tracks")
                val tracks = buildList {
                    if (tArr != null) {
                        for (j in 0 until tArr.length()) {
                            tArr.optJSONObject(j)?.let { jsonToTrack(it) }?.let { add(it) }
                        }
                    }
                }
                if (id.isNotBlank() && name.isNotBlank()) {
                    list.add(UserPlaylist(id, name, tracks))
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveUserPlaylists() {
        prefs.edit().putString("user_playlists_v1", exportPlaylistsOnlyJson()).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    fun createPlaylist(name: String, initialTrack: TrackItem? = null) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val pl = UserPlaylist(
            id = "pl_${System.currentTimeMillis()}",
            name = clean,
            tracks = if (initialTrack != null) listOf(initialTrack) else emptyList()
        )
        userPlaylists.add(0, pl)
        saveUserPlaylists()
        showToast(if (initialTrack != null) "Создан «$clean» и добавлен трек" else "Плейлист «$clean» создан")
    }

    fun toggleTrackInPlaylist(playlistId: String, track: TrackItem) {
        val idx = userPlaylists.indexOfFirst { it.id == playlistId }
        if (idx < 0) return
        val pl = userPlaylists[idx]
        val exists = pl.tracks.any { it.id == track.id }
        val updated = if (exists) {
            pl.copy(tracks = pl.tracks.filterNot { it.id == track.id })
        } else {
            pl.copy(tracks = listOf(track) + pl.tracks)
        }
        userPlaylists[idx] = updated
        saveUserPlaylists()
        showToast(if (exists) "Убрано из «${pl.name}»" else "Добавлено в «${pl.name}»")
    }

    fun moveTrackInUserPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        val pIdx = userPlaylists.indexOfFirst { it.id == playlistId }
        if (pIdx < 0) return
        val pl = userPlaylists[pIdx]
        if (fromIndex !in pl.tracks.indices || toIndex !in pl.tracks.indices || fromIndex == toIndex) return
        val mut = pl.tracks.toMutableList()
        val moved = mut.removeAt(fromIndex)
        mut.add(toIndex, moved)
        userPlaylists[pIdx] = pl.copy(tracks = mut)
        saveUserPlaylists()

        if (!isWaveActive && !shuffleEnabled && activeChipLabel == pl.name && playQueue.size == mut.size) {
            moveQueueItem(fromIndex, toIndex)
        }
    }

    fun moveLikedTrack(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in likedTracks.indices || toIndex !in likedTracks.indices || fromIndex == toIndex) return
        val moved = likedTracks.removeAt(fromIndex)
        likedTracks.add(toIndex, moved)
        likedListVersion++
        likedCustomOrderIds.clear()
        likedCustomOrderIds.addAll(updateCustomOrderOnMove(likedTracks))
        hasCustomLikedOrder = likedCustomOrderIds.isNotEmpty()
        saveLikedCustomOrderAsync()
        if (moved.source != MusicSource.YANDEX) {
            val anchorsBelow = likedTracks.drop(toIndex + 1)
                .asSequence()
                .filter { it.source == MusicSource.YANDEX && !it.isDemo }
                .map { it.id.substringBefore(":") }
                .distinct()
                .take(4)
                .toList()
            val recIdx = externalLikedRecords.indexOfFirst { it.track.id == moved.id }
            if (recIdx >= 0) {
                externalLikedRecords[recIdx] = externalLikedRecords[recIdx].copy(anchorYandexIds = anchorsBelow)
                saveExternalLikesAsync()
            }
        } else {
            saveBackupToDownloadsAsync(showResultToast = false)
        }
        saveLibrarySnapshotAsync()
        if (!isWaveActive && !shuffleEnabled && activeChipLabel == "Мне нравится" && playQueue.size == likedTracks.size) {
            moveQueueItem(fromIndex, toIndex)
        }
    }

    // --- Реальные устройства вывода звука Android ---
    fun queryAudioOutputDevices(): List<AudioOutputDevice> {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val list = ArrayList<AudioOutputDevice>()
        val rawDevices = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()

        val externalDevices = rawDevices.filter { d ->
            d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                d.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                d.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                d.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                (android.os.Build.VERSION.SDK_INT >= 31 && (
                    d.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    ))
        }.distinctBy { "${it.productName}_${it.type}" }

        val hasExternal = externalDevices.isNotEmpty()
        list.add(
            AudioOutputDevice(
                id = -1,
                name = "Этот телефон",
                isPhone = true,
                isBluetooth = false,
                isActive = !hasExternal
            )
        )
        externalDevices.forEachIndexed { i, d ->
            val label = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: when (d.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Проводные наушники"
                AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB-аудио"
                else -> "Bluetooth-устройство"
            }
            val isBt = d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (android.os.Build.VERSION.SDK_INT >= 31 && (
                    d.type == AudioDeviceInfo.TYPE_BLE_HEADSET || d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    ))
            list.add(
                AudioOutputDevice(
                    id = d.id,
                    name = label,
                    isPhone = false,
                    isBluetooth = isBt,
                    isActive = (i == 0)
                )
            )
        }
        return list
    }

    // --- Управление очередью ---
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in playQueue.indices || toIndex !in playQueue.indices || fromIndex == toIndex) return
        val item = playQueue.removeAt(fromIndex)
        playQueue.add(toIndex, item)
        currentIndex = remapIndexAfterMove(currentIndex, fromIndex, toIndex)
        if (playBackStack.isNotEmpty()) {
            val remapped = playBackStack.map { remapIndexAfterMove(it, fromIndex, toIndex) }
            playBackStack.clear()
            playBackStack.addAll(remapped)
        }
        prefetchNeighbors(currentIndex)
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    fun removeFromQueue(index: Int, showFeedback: Boolean = true) {
        if (index !in playQueue.indices) return
        val removed = playQueue.removeAt(index)
        if (playQueue.isEmpty()) {
            currentIndex = -1
            playBackStack.clear()
            stopAllPlayersSmoothly()
            showToast("Очередь очищена")
            return
        }
        if (playBackStack.isNotEmpty()) {
            val remapped = remapBackStackAfterRemove(playBackStack, index, playQueue.size)
            playBackStack.clear()
            playBackStack.addAll(remapped)
        }
        when {
            index == currentIndex -> {
                val nextIdx = index.coerceAtMost(playQueue.lastIndex)
                playQueueIndex(nextIdx, fromBackStack = true)
            }
            index < currentIndex -> {
                currentIndex -= 1
            }
        }
        if (showFeedback) {
            showToast("Удалено из очереди: ${removed.title}")
        }
        prefetchNeighbors(currentIndex)
    }

    // --- Двухдековый Equal-Power кроссфейд для ВСЕХ площадок (Яндекс, SoundCloud, YouTube, Audius, офлайн) ---
    private fun cancelActiveCrossfade(stopStandby: Boolean = true) {
        crossfadePrepJob?.cancel()
        crossfadePrepJob = null
        crossfadeMixJob?.cancel()
        crossfadeMixJob = null
        crossfadePreparedForTrackId = ""
        crossfadePreparedNextIdx = -1
        crossfadePreparedNextTrackId = ""
        crossfadeStandbyReady = false
        crossfadeTriggeredForTrackId = ""
        isCrossfading = false
        if (stopStandby) {
            try {
                standbyDeck.stop()
                standbyDeck.clearMediaItems()
                standbyDeck.volume = 1f
            } catch (_: Exception) {}
        }
    }

    private fun pickNextIndexForCrossfade(): Int {
        if (playQueue.size <= 1 || currentIndex !in playQueue.indices) return -1
        if (repeatMode == RepeatMode.ONE || sleepAfterTrack) return -1
        if (shuffleEnabled) {
            var r = Random.nextInt(playQueue.size)
            if (r == currentIndex) r = (r + 1) % playQueue.size
            return r
        }
        val next = currentIndex + 1
        return when {
            next in playQueue.indices -> next
            repeatMode == RepeatMode.ALL -> 0
            else -> -1
        }
    }

    private fun prepareStandbyDeckForCrossfade(curTrackId: String) {
        val nextIdx = pickNextIndexForCrossfade()
        if (nextIdx !in playQueue.indices) return
        val nextTrack = playQueue[nextIdx]
        if (nextTrack.isDemo || nextTrack.id == curTrackId) return

        crossfadePreparedForTrackId = curTrackId
        crossfadePreparedNextIdx = nextIdx
        crossfadePreparedNextTrackId = nextTrack.id
        crossfadeStandbyReady = false
        val qual = streamQuality
        val tok = oauthToken
        val expectedSession = playSessionToken

        crossfadePrepJob?.cancel()
        crossfadePrepJob = scope.launch {
            val offline = offlineFileFor(nextTrack.id).takeIf { it.exists() && it.length() > 16 * 1024L }
            val url = if (offline != null) null
            else MusicSourceRouter.peekCachedStreamUrl(nextTrack, qual)
                ?: MusicSourceRouter.resolveStreamUrlWithFallback(nextTrack, qual, tok)

            if (!isActive || playSessionToken != expectedSession || currentTrack?.id != curTrackId) return@launch
            val mediaItem = buildMediaItemForTrack(nextTrack, url, qual) ?: return@launch

            val deck = standbyDeck
            try {
                deck.stop()
                deck.clearMediaItems()
                deck.volume = 0.001f
                deck.playbackParameters = PlaybackParameters(playbackSpeed)
                deck.playWhenReady = false
                deck.setMediaItem(mediaItem)
                deck.prepare()
                crossfadeStandbyReady = true
            } catch (_: Exception) {
                crossfadeStandbyReady = false
            }
        }
    }

    private fun executeDualDeckCrossfade(nextIdx: Int, fadeDurationMs: Long) {
        if (nextIdx !in playQueue.indices) return
        val prevTrack = currentTrack
        val nextTrack = playQueue[nextIdx]
        if (nextTrack.isDemo || nextTrack.id != crossfadePreparedNextTrackId) return

        val outgoing = activeDeck
        val incoming = standbyDeck
        if (incoming.playbackState != Player.STATE_READY) {
            crossfadeStandbyReady = false
            return
        }
        val loadedTag = incoming.currentMediaItem?.localConfiguration?.tag as? String
        if (loadedTag != nextTrack.id) return

        isCrossfading = true
        crossfadeTriggeredForTrackId = prevTrack?.id.orEmpty()
        crossfadePrepJob?.cancel()
        crossfadePrepJob = null
        volumeFadeJob?.cancel()

        requestAudioFocusIfNeeded()

        // 1. Запускаем новый трек на второй деке с нулевой громкости ПОКА старый продолжает звучать!
        val startOutVol = outgoing.volume.coerceIn(0.05f, 1f)
        val targetInVol = computeTargetPlayerVolume(nextTrack)
        incoming.playbackParameters = PlaybackParameters(playbackSpeed)
        incoming.volume = 0.001f
        incoming.play()

        // 2. Переключаем активную деку и UI на новый трек
        activeDeck = incoming
        currentIndex = nextIdx
        _positionMsFlow.value = 0L
        durationMs = max(1000L, nextTrack.durationMs)
        isPlaying = true
        isLoadingTrack = incoming.playbackState == Player.STATE_BUFFERING
        crossfadePreparedForTrackId = ""
        crossfadePreparedNextIdx = -1
        crossfadePreparedNextTrackId = ""
        crossfadeStandbyReady = false

        recordRecentTrack(nextTrack)
        refreshCoverAndLyrics(nextTrack)
        if (eqEnabled && incoming.audioSessionId > 0) {
            attachHardwareDspIfNeeded(incoming.audioSessionId)
        }
        ZPlaybackService.notifyStateChanged(appContext, isPlaying = true, immediate = true)

        if (isWaveActive && userProfile.isAuthorized) {
            val stId = activeStationId
            val bId = waveBatchId
            if (prevTrack != null && !prevTrack.isDemo) {
                val sec = max(1f, (outgoing.duration.takeIf { it > 1000L } ?: durationMs) / 1000f)
                scope.launch(Dispatchers.IO) {
                    YandexMusicApi.sendRotorFeedback(oauthToken, stId, "trackFinished", prevTrack.id, bId, sec)
                }
            }
            scope.launch(Dispatchers.IO) {
                YandexMusicApi.sendRotorFeedback(oauthToken, stId, "trackStarted", nextTrack.id, bId)
            }
        }
        if (isWaveActive && nextIdx >= playQueue.size - 6) {
            appendMoreWaveTracksInBackground()
        }

        // 3. Equal-Power Crossfade (cos / sin) — профессиональная кривая равной мощности без провала громкости!
        val safeFadeMs = fadeDurationMs.coerceIn(450L, 10_000L)
        crossfadeMixJob?.cancel()
        crossfadeMixJob = scope.launch {
            val startAt = System.currentTimeMillis()
            while (isActive && isCrossfading) {
                val elapsed = System.currentTimeMillis() - startAt
                val frac = (elapsed.toFloat() / safeFadeMs.toFloat()).coerceIn(0f, 1f)
                val angle = frac * (PI.toFloat() * 0.5f)
                val outVol = (startOutVol * cos(angle)).coerceIn(0f, 1f)
                val inVol = (targetInVol * sin(angle)).coerceIn(0.001f, targetInVol)
                outgoing.volume = outVol
                incoming.volume = inVol
                if (frac >= 1f) break
                delay(33L)
            }
            try {
                outgoing.stop()
                outgoing.clearMediaItems()
                outgoing.volume = 1f
            } catch (_: Exception) {}
            isCrossfading = false
            incoming.volume = computeTargetPlayerVolume(currentTrack)
            applyLoudnessNormalizationForTrack(currentTrack)
            prefetchNeighbors(currentIndex)
        }
    }

    // --- Тикер прогресса + двухдековый кроссфейд + учёт статистики 2026 (#26) + затухание таймера сна (#32) ---
    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            var secAccumMs = 0L
            var statsSaveCounter = 0
            var lastObservedPosMs = -1L
            var lastObservedTrackId = ""
            var stallAccumMs = 0L
            while (isActive && isPlaying) {
                val cur = currentTrack
                if (cur != null && !cur.isDemo) {
                    val pos = exoPlayer.currentPosition
                    val dur = exoPlayer.duration
                    if (pos >= 0L) _positionMsFlow.value = pos
                    if (dur > 1000L && dur != C.TIME_UNSET && dur != durationMs) durationMs = dur

                    // Watchdog против зависаний трека в середине (мёртвый сокет CDN / вечный STATE_BUFFERING):
                    // если позиция замерла > 6.5с в буферизации или > 7.5с при playWhenReady — бесшовно подхватываем с ТОЙ ЖЕ секунды!
                    if (cur.id != lastObservedTrackId || isCrossfading) {
                        lastObservedTrackId = cur.id
                        lastObservedPosMs = pos
                        stallAccumMs = 0L
                    } else if (exoPlayer.playWhenReady) {
                        val pbState = exoPlayer.playbackState
                        val isStalled = (pbState == Player.STATE_BUFFERING) ||
                            (pbState == Player.STATE_IDLE && !exoPlayer.isLoading) ||
                            (pbState == Player.STATE_READY && pos == lastObservedPosMs)
                        if (isStalled) {
                            stallAccumMs += 200L
                            val thresholdMs = if (pbState == Player.STATE_BUFFERING) 6_500L else 7_500L
                            if (stallAccumMs >= thresholdMs && errorRecoveryJob?.isActive != true) {
                                stallAccumMs = 0L
                                val resumePos = max(pos.coerceAtLeast(0L), _positionMsFlow.value)
                                    .coerceAtMost(max(0L, durationMs - 2000L))
                                val targetIdx = currentIndex
                                val attempt = ++retryCountForCurrentTrack
                                DpiBypass.lastPlaybackDebug = "STALL_RECOVER [${cur.source.shortBadge}] #${attempt} @${resumePos / 1000}s"
                                if (attempt <= 3 && targetIdx in playQueue.indices) {
                                    MusicSourceRouter.invalidateCachedStreamUrl(cur.id)
                                    try { YandexMusicApi.okHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
                                    try { mediaStreamHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
                                    if (attempt == 2) DpiBypass.refreshEngineAsync()
                                    val useFallback = attempt >= 3 && cur.source != MusicSource.YANDEX
                                    playQueueIndex(
                                        index = targetIdx,
                                        startPositionMs = resumePos,
                                        preserveRetryState = true,
                                        forceFallbackSource = useFallback
                                    )
                                } else if (playQueue.size > 1) {
                                    showToast("Трек завис, переключаем на следующий...")
                                    playNext()
                                }
                            }
                        } else {
                            lastObservedPosMs = pos
                            stallAccumMs = 0L
                        }
                    }

                    // Двухдековый кроссфейд для ЛЮБЫХ площадок (Яндекс / SoundCloud / YouTube / Audius / Офлайн)
                    if (crossfadeSec >= 0.5f && !isCrossfading && repeatMode != RepeatMode.ONE &&
                        !sleepAfterTrack && dur > 8000L && dur != C.TIME_UNSET && pos > 2000L && playQueue.size > 1
                    ) {
                        val cfMs = (crossfadeSec * 1000f).toLong().coerceIn(500L, min(10_000L, dur / 3L))
                        val remainingMs = dur - pos
                        if (remainingMs in (cfMs + 250L)..(cfMs + 7500L) && crossfadePreparedForTrackId != cur.id) {
                            prepareStandbyDeckForCrossfade(cur.id)
                        } else if (remainingMs in 200L..(cfMs + 250L) && crossfadeTriggeredForTrackId != cur.id) {
                            if (crossfadePreparedForTrackId != cur.id) {
                                prepareStandbyDeckForCrossfade(cur.id)
                            } else if (crossfadeStandbyReady && crossfadePreparedNextIdx in playQueue.indices) {
                                val standbyState = standbyDeck.playbackState
                                if (standbyState == Player.STATE_READY) {
                                    executeDualDeckCrossfade(
                                        nextIdx = crossfadePreparedNextIdx,
                                        fadeDurationMs = min(cfMs, remainingMs.coerceAtLeast(450L))
                                    )
                                }
                            }
                        }
                    }
                }
                secAccumMs += 200L
                if (secAccumMs >= 1000L) {
                    secAccumMs -= 1000L
                    if (currentTrack?.isDemo != true) {
                        totalListenedSeconds += 1L
                        statsSaveCounter++
                        if (statsSaveCounter >= 15) {
                            statsSaveCounter = 0
                            rebuildYearStatsSummary()
                            saveHistoryAndStatsAsync()
                            // Мягко обновляем прогресс и плавный перелив градиента на виджете рабочего стола
                            com.zmusic.mobile.widget.ZMusicWidgetProvider.updateAllWidgets(appContext)
                        }
                    }
                    if (sleepTimerSec > 0) {
                        sleepTimerSec = max(0, sleepTimerSec - 1)
                        if (sleepTimerSec in 1..15 && sleepFadeOutEnabled && currentTrack?.isDemo != true) {
                            val fadeMul = (sleepTimerSec / 15f).coerceIn(0.04f, 1f)
                            exoPlayer.volume = computeTargetPlayerVolume() * fadeMul
                        }
                        if (sleepTimerSec == 0) {
                            pause(instant = true)
                            exoPlayer.volume = computeTargetPlayerVolume()
                            showToast("Таймер сна плавно остановил музыку")
                            break
                        }
                    }
                }
                delay(200L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    fun showToast(msg: String) {
        toastMessage = msg
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(2300L)
            toastMessage = ""
        }
    }

    fun cycleRepeatMode() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val label = when (repeatMode) {
            RepeatMode.OFF -> "Повтор выключен"
            RepeatMode.ALL -> "Повтор плейлиста"
            RepeatMode.ONE -> "Повтор трека"
        }
        // Хвост предзагруженной очереди зависит от режима повтора — сбрасываем и пересобираем.
        runOnMain { dropPreloadedTail() }
        if (repeatMode != RepeatMode.ONE) {
            prefetchNeighbors(currentIndex)
        }
        showToast(label)
    }

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        runOnMain {
            if (shuffleEnabled && exoPlayer.mediaItemCount > 1) {
                exoPlayer.removeMediaItems(1, exoPlayer.mediaItemCount)
            }
        }
        if (!shuffleEnabled) {
            prefetchNeighbors(currentIndex)
        }
        showToast(if (shuffleEnabled) "Перемешивание включено" else "Перемешивание выключено")
    }

    // --- Настройки новых аудио/визуальных функций ---
    fun toggleGapless() {
        gaplessEnabled = !gaplessEnabled
        prefs.edit().putBoolean("gapless_enabled", gaplessEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain {
            if (!gaplessEnabled && exoPlayer.mediaItemCount > 1) {
                exoPlayer.removeMediaItems(1, exoPlayer.mediaItemCount)
            }
        }
        if (gaplessEnabled) {
            prefetchNeighbors(currentIndex)
        }
        showToast(if (gaplessEnabled) "Gapless (бесшовные переходы) включён" else "Gapless выключен")
    }

    fun selectStudioSoundMode(newMode: StudioSoundMode) {
        studioSoundMode = newMode
        prefs.edit().putInt("studio_sound_mode", newMode.id).apply()
        studioDspProcessors.forEach { syncDspProcessor(it) }
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast("Мастеринг звука: ${newMode.title}")
    }

    fun updateStudioSoundIntensity(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        studioSoundIntensity = clamped
        prefs.edit().putFloat("studio_sound_intensity", clamped).apply()
        studioDspProcessors.forEach { syncDspProcessor(it) }
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    fun updateStudioStereoWidth(value: Float) {
        val clamped = value.coerceIn(0.85f, 1.70f)
        studioStereoWidth = clamped
        prefs.edit().putFloat("studio_stereo_width", clamped).apply()
        studioDspProcessors.forEach { syncDspProcessor(it) }
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    fun toggleLoudnessNorm() {
        loudnessNormEnabled = !loudnessNormEnabled
        prefs.edit().putBoolean("loudness_norm", loudnessNormEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain { applyLoudnessNormalizationForTrack(currentTrack) }
        showToast(if (loudnessNormEnabled) "Выравнивание громкости LUFS включено" else "Выравнивание громкости выключено")
    }

    fun updatePlayPauseFadeMs(ms: Int) {
        val clamped = ms.coerceIn(0, 1000)
        playPauseFadeMs = clamped
        prefs.edit().putInt("play_pause_fade_ms", clamped).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    private fun dropPreloadedTail() {
        if (exoPlayer.mediaItemCount > 1) {
            exoPlayer.removeMediaItems(1, exoPlayer.mediaItemCount)
        }
    }

    fun selectStreamQuality(quality: StreamQuality) {
        streamQuality = quality
        prefs.edit().putInt("stream_quality", quality.id).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast("Качество потока: ${quality.title}")
        // Предзагруженный хвост очереди собран со старым качеством/ключом кэша — сбрасываем.
        runOnMain { dropPreloadedTail() }
        prefetchNeighbors(currentIndex)
    }

    fun selectDpiBypassMode(mode: DpiBypassMode) {
        DpiBypass.setMode(mode)
        MusicSourceRouter.resetSourceHealth()
        dpiBypassMode = mode
        YandexMusicApi.okHttpClient.connectionPool.evictAll()
        showToast("Обход DPI: ${mode.title}")
    }

    fun toggleDpiDoh() {
        val next = !dpiDohEnabled
        DpiBypass.setDohEnabled(next)
        dpiDohEnabled = next
        YandexMusicApi.okHttpClient.connectionPool.evictAll()
        showToast(if (next) "DoH DNS включён (8.8.8.8 / AdGuard)" else "DoH DNS выключен")
    }

    fun runDpiSelfTest() {
        if (dpiTestRunning) return
        dpiTestRunning = true
        dpiTestReport = "Проверяю ByeDPI, DNS, SoundCloud, YouTube и Spotify..."
        scope.launch {
            val report = withContext(Dispatchers.IO) { DpiBypass.runSelfTest() }
            dpiTestReport = report
            dpiTestRunning = false
        }
    }

    fun checkForGitHubUpdate(silent: Boolean = false) {
        if (githubUpdateChecking || githubUpdateDownloading) return
        githubUpdateChecking = true
        if (!silent) {
            githubUpdateStatus = "Проверяем релизы ${GitHubUpdater.DEFAULT_REPO}..."
        }
        githubUpdateJob?.cancel()
        githubUpdateJob = scope.launch {
            when (val res = GitHubUpdater.checkLatestRelease(GitHubUpdater.DEFAULT_REPO)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    availableGithubRelease = res.release
                    githubUpdateError = null
                    if (githubUpdateReadyTag != res.release.versionTag) {
                        githubUpdateReadyApk = null
                        hasReadyUpdateApk = false
                        githubUpdateReadySha256 = null
                        githubUpdateReadyTag = ""
                    }
                    val mb = if (res.release.apkSizeBytes > 0) {
                        String.format(java.util.Locale.US, " (%.1f МБ)", res.release.apkSizeBytes / (1024f * 1024f))
                    } else ""
                    githubUpdateStatus = "Доступно обновление ${res.release.versionTag}$mb"
                    val dismissedTag = prefs.getString("dismissed_update_tag", "").orEmpty()
                    if (!silent || dismissedTag != res.release.versionTag) {
                        showUpdateSheet = true
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    availableGithubRelease = null
                    val detail = res.note.ifBlank { "Установлена актуальная версия" }
                    githubUpdateStatus = "v${res.currentVersion} • $detail"
                    if (!silent) showToast("Обновлений нет (v${res.currentVersion})")
                }
                is UpdateCheckResult.Error -> {
                    if (!silent) {
                        githubUpdateStatus = res.message
                        showToast(res.message)
                    }
                }
            }
            githubUpdateChecking = false
        }
    }

    fun openUpdateSheet() {
        if (availableGithubRelease != null) {
            showUpdateSheet = true
        }
    }

    fun dismissUpdateSheet(rememberLater: Boolean = false) {
        showUpdateSheet = false
        if (rememberLater) {
            val tag = availableGithubRelease?.versionTag.orEmpty()
            if (tag.isNotBlank()) {
                prefs.edit().putString("dismissed_update_tag", tag).apply()
            }
        }
    }

    fun cancelGitHubUpdateDownload() {
        githubUpdateDownloadJob?.cancel()
        githubUpdateDownloadJob = null
        githubUpdateDownloading = false
        githubUpdateProgress = 0f
        githubUpdateStage = ""
        githubUpdateSpeedText = ""
    }

    fun openGitHubReleaseInBrowserFallback() {
        val rel = availableGithubRelease ?: return
        val opened = GitHubUpdater.openReleaseDownloadInBrowser(appContext, rel)
        if (opened) {
            githubUpdateStatus = "Открыта загрузка ${rel.apkFileName} в браузере ✓"
            showToast("Скачайте ${rel.apkFileName} в браузере ✓")
        } else {
            githubUpdateStatus = "Не удалось открыть ссылку загрузки"
            showToast("Не удалось открыть браузер для загрузки APK")
        }
    }

    private fun proceedWithVerifiedApkInstall(apkFile: java.io.File, expectedSha256: String?) {
        if (!GitHubUpdater.canInstallPackages(appContext)) {
            githubUpdateAwaitingPermission = true
            githubUpdateStage = "Разрешите установку для ZMusic"
            githubUpdateStatus = "Включите разрешение и вернитесь назад — установка продолжится сама"
            if (!GitHubUpdater.openUnknownSourcesSettings(appContext)) {
                githubUpdateError = "Откройте настройки телефона и разрешите установку приложений для ZMusic"
            }
            return
        }
        githubUpdateAwaitingPermission = false
        githubUpdateStage = "Открываем установщик Android..."
        val launched = GitHubUpdater.launchApkInstaller(appContext, apkFile, expectedSha256)
        if (launched) {
            githubUpdateStatus = "Подтвердите обновление в окне Android ✓"
        } else {
            githubUpdateError = "Не удалось открыть системный установщик. Можно скачать APK через браузер."
            githubUpdateStatus = "Ошибка запуска установщика"
        }
    }

    fun onAppResumedForPendingUpdate() {
        val readyFile = githubUpdateReadyApk
        if (githubUpdateAwaitingPermission && readyFile != null && readyFile.exists() &&
            GitHubUpdater.canInstallPackages(appContext)
        ) {
            proceedWithVerifiedApkInstall(readyFile, githubUpdateReadySha256)
        }
    }

    fun downloadAndInstallGitHubUpdate() {
        val rel = availableGithubRelease ?: return
        if (githubUpdateDownloading) return
        githubUpdateError = null
        githubUpdateAwaitingPermission = false
        saveBackupToDownloadsAsync(showResultToast = false, immediate = true)

        val ready = githubUpdateReadyApk
        if (ready != null && ready.exists() && githubUpdateReadyTag == rel.versionTag) {
            proceedWithVerifiedApkInstall(ready, githubUpdateReadySha256)
            return
        }

        githubUpdateDownloadJob?.cancel()
        githubUpdateDownloading = true
        githubUpdateProgress = 0f
        githubUpdateStage = "Подключение к GitHub..."
        githubUpdateSpeedText = ""
        githubUpdateDownloadJob = scope.launch {
            val result = GitHubUpdater.downloadAndVerifyApk(
                context = appContext,
                release = rel
            ) { pct, stage, dlBytes, totBytes, bps ->
                scope.launch {
                    githubUpdateProgress = pct
                    githubUpdateStage = stage
                    val dlMb = dlBytes / (1024f * 1024f)
                    val totMb = if (totBytes > 0L) totBytes / (1024f * 1024f) else 0f
                    val speedMb = bps / (1024f * 1024f)
                    githubUpdateSpeedText = when {
                        totMb > 0f && bps > 0L -> String.format(java.util.Locale.US, "%.1f / %.1f МБ • %.1f МБ/с", dlMb, totMb, speedMb)
                        totMb > 0f -> String.format(java.util.Locale.US, "%.1f / %.1f МБ", dlMb, totMb)
                        dlBytes > 0L -> String.format(java.util.Locale.US, "%.1f МБ", dlMb)
                        else -> ""
                    }
                }
            }
            when (result) {
                is ApkDownloadResult.Ready -> {
                    githubUpdateReadyApk = result.apkFile
                    hasReadyUpdateApk = true
                    githubUpdateReadyTag = rel.versionTag
                    githubUpdateReadySha256 = result.sha256Hex
                    githubUpdateDownloading = false
                    githubUpdateProgress = 1f
                    githubUpdateStage = "SHA-256 и подпись подтверждены ✓"
                    proceedWithVerifiedApkInstall(result.apkFile, result.sha256Hex)
                }
                is ApkDownloadResult.Failed -> {
                    githubUpdateDownloading = false
                    githubUpdateProgress = 0f
                    githubUpdateStage = ""
                    githubUpdateSpeedText = ""
                    githubUpdateError = result.reason
                    githubUpdateStatus = result.reason
                }
            }
        }
    }

    fun toggleAutoResumeOnHeadset() {
        autoResumeOnHeadset = !autoResumeOnHeadset
        prefs.edit().putBoolean("auto_resume_headset", autoResumeOnHeadset).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast(if (autoResumeOnHeadset) "Авто-старт при подключении наушников вкл" else "Авто-старт наушников выкл")
    }

    fun toggleAutoDownloadFavorites() {
        autoDownloadFavorites = !autoDownloadFavorites
        prefs.edit().putBoolean("auto_download_favorites", autoDownloadFavorites).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        if (autoDownloadFavorites) {
            val missing = likedTracks.filter { !it.isDemo && !isTrackDownloaded(it.id) }
            if (missing.isNotEmpty()) {
                showToast("Автоскачивание вкл — загружаем ${missing.size} трек(ов)...")
                downloadTrackBatch(missing, "любимые треки")
            } else {
                showToast("Автоскачивание любимых треков вкл ✓")
            }
        } else {
            showToast("Автоскачивание любимых треков выкл")
        }
    }

    fun downloadAllFavoritesNow() {
        if (likedTracks.isEmpty()) {
            showToast("Список «Мне нравится» пока пуст")
            return
        }
        downloadTrackBatch(likedTracks.toList(), "любимые треки")
    }

    fun toggleSleepFadeOut() {
        sleepFadeOutEnabled = !sleepFadeOutEnabled
        prefs.edit().putBoolean("sleep_fade_out", sleepFadeOutEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
    }

    fun toggleBpmPulse() {
        bpmPulseEnabled = !bpmPulseEnabled
        if (!bpmPulseEnabled) {
            _bpmPulseFlow.value = 0f
            beatSyncEngine.reset()
        }
        prefs.edit().putBoolean("bpm_pulse_enabled", bpmPulseEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast(if (bpmPulseEnabled) "BPM-пульс обложки включён" else "BPM-пульс выключен")
    }

    fun toggleMotionCover() {
        motionCoverEnabled = !motionCoverEnabled
        prefs.edit().putBoolean("motion_cover_enabled", motionCoverEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast(if (motionCoverEnabled) "3D-гироскоп обложки включён" else "3D-гироскоп обложки выключен")
    }

    fun toggleDynamicAccent() {
        dynamicAccentEnabled = !dynamicAccentEnabled
        prefs.edit().putBoolean("dynamic_accent_enabled", dynamicAccentEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast(if (dynamicAccentEnabled) "Динамический акцент интерфейса вкл" else "Классический жёлтый акцент")
    }

    fun toggleSimpleSettingsMode() {
        simpleSettingsMode = !simpleSettingsMode
        prefs.edit().putBoolean("simple_settings_mode_v1", simpleSettingsMode).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast(
            if (simpleSettingsMode) "✦ Включён упрощённый вид настроек"
            else "Открыты все расширенные настройки"
        )
    }

    fun toggleSimpleVisualLife() {
        val next = !(bpmPulseEnabled || motionCoverEnabled)
        bpmPulseEnabled = next
        motionCoverEnabled = next
        if (!next) _bpmPulseFlow.value = 0f
        prefs.edit()
            .putBoolean("bpm_pulse_enabled", next)
            .putBoolean("motion_cover_enabled", next)
            .apply()
        showToast(if (next) "Живой пульс и 3D-обложка вкл" else "Живой пульс и 3D-обложка выкл")
    }

    fun toggleSimpleBypass() {
        val next = if (dpiBypassMode == DpiBypassMode.OFF) DpiBypassMode.AUTO_BYEDPI else DpiBypassMode.OFF
        selectDpiBypassMode(next)
    }

    fun toggleSimpleCrossfade() {
        val next = if (crossfadeSec >= 0.5f) 0f else 3.5f
        updateCrossfadeSec(next)
        showToast(if (next > 0f) "Плавный переход треков вкл (3.5 с)" else "Плавный переход треков выкл")
    }

    fun availableVisualThemes(): List<ZVisualTheme> {
        return ZVisualTheme.entries.filter { !it.isSecret || arthasSecretUnlocked }
    }

    fun unlockArthasSecret() {
        val wasLocked = !arthasSecretUnlocked
        arthasSecretUnlocked = true
        visualTheme = ZVisualTheme.ARTHAS_SECRET
        prefs.edit()
            .putBoolean("arthas_secret_unlocked", true)
            .putInt("visual_theme", ZVisualTheme.ARTHAS_SECRET.id)
            .apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        com.zmusic.mobile.widget.ZMusicWidgetProvider.updateAllWidgets(appContext)
        showToast(
            if (wasLocked) "⚔ Пробудился секретный стиль: Вихрь Скорби!"
            else "⚔ Активирован стиль: Вихрь Скорби!"
        )
    }

    fun selectVisualTheme(theme: ZVisualTheme) {
        if (theme == ZVisualTheme.ARTHAS_SECRET) {
            unlockArthasSecret()
            return
        }
        visualTheme = theme
        prefs.edit().putInt("visual_theme", theme.id).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        com.zmusic.mobile.widget.ZMusicWidgetProvider.updateAllWidgets(appContext)
        showToast("Стиль: ${theme.title}")
    }

    fun cycleNextVisualTheme() {
        val list = availableVisualThemes()
        if (list.isEmpty()) return
        val curIdx = list.indexOf(visualTheme).coerceAtLeast(0)
        val next = list[(curIdx + 1) % list.size]
        selectVisualTheme(next)
    }

    // --- Аппаратный 5-полосный эквалайзер и BassBoost ---
    fun toggleEqEnabled() {
        eqEnabled = !eqEnabled
        prefs.edit().putBoolean("eq_enabled", eqEnabled).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain { applyDspToCurrentSession() }
    }

    fun selectEqPreset(preset: EqPreset) {
        eqPreset = preset
        eqEnabled = preset != EqPreset.FLAT || bassBoostLevel > 0.02f
        for (i in 0 until minOf(5, preset.bandsDb.size)) {
            eqBandsDb[i] = preset.bandsDb[i]
        }
        prefs.edit()
            .putBoolean("eq_enabled", eqEnabled)
            .putInt("eq_preset", preset.id)
            .putFloat("eq_b0", eqBandsDb[0])
            .putFloat("eq_b1", eqBandsDb[1])
            .putFloat("eq_b2", eqBandsDb[2])
            .putFloat("eq_b3", eqBandsDb[3])
            .putFloat("eq_b4", eqBandsDb[4])
            .apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain { applyDspToCurrentSession() }
        showToast("Эквалайзер: ${preset.title}")
    }

    fun setEqBandDb(bandIdx: Int, db: Float) {
        if (bandIdx !in 0..4) return
        val clamped = db.coerceIn(-10f, 10f)
        eqBandsDb[bandIdx] = clamped
        eqEnabled = true
        prefs.edit()
            .putBoolean("eq_enabled", true)
            .putFloat("eq_b$bandIdx", clamped)
            .apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain { applyDspToCurrentSession() }
    }

    fun setBassBoost(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        bassBoostLevel = clamped
        if (clamped > 0.02f) eqEnabled = true
        prefs.edit()
            .putBoolean("eq_enabled", eqEnabled)
            .putFloat("bass_boost", clamped)
            .apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain { applyDspToCurrentSession() }
    }

    private fun releaseHardwareDsp() {
        try { hardwareEq?.release() } catch (_: Throwable) {}
        try { hardwareBass?.release() } catch (_: Throwable) {}
        hardwareEq = null
        hardwareBass = null
        attachedDspSessionId = 0
    }

    private fun attachHardwareDspIfNeeded(sessionId: Int) {
        if (!eqEnabled || sessionId <= 0) {
            releaseHardwareDsp()
            return
        }
        if (hardwareEq != null && attachedDspSessionId == sessionId) {
            applyDspToCurrentSession()
            return
        }
        releaseHardwareDsp()
        try {
            hardwareEq = Equalizer(0, sessionId)
            attachedDspSessionId = sessionId
        } catch (_: Throwable) {
            hardwareEq = null
        }
        try {
            hardwareBass = BassBoost(0, sessionId)
        } catch (_: Throwable) {
            hardwareBass = null
        }
        applyDspToCurrentSession()
    }

    private fun applyDspToCurrentSession() {
        if (!eqEnabled) {
            releaseHardwareDsp()
            return
        }
        val sid = exoPlayer.audioSessionId
        if ((hardwareEq == null || attachedDspSessionId != sid) && sid > 0) {
            attachHardwareDspIfNeeded(sid)
            return
        }
        try {
            hardwareEq?.let { eq ->
                eq.enabled = eqEnabled
                val bands = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val minMb = range[0].toInt()
                val maxMb = range[1].toInt()
                for (b in 0 until bands) {
                    val srcIdx = ((b * 5) / max(1, bands)).coerceIn(0, 4)
                    val targetMb = (eqBandsDb[srcIdx] * 100f).toInt().coerceIn(minMb, maxMb)
                    eq.setBandLevel(b.toShort(), targetMb.toShort())
                }
            }
        } catch (_: Exception) {}
        try {
            hardwareBass?.let { bb ->
                val active = eqEnabled && bassBoostLevel > 0.02f
                bb.enabled = active
                if (active) {
                    bb.setStrength((bassBoostLevel * 1000f).toInt().coerceIn(0, 1000).toShort())
                }
            }
        } catch (_: Exception) {}
    }

    fun deletePlaylist(playlistId: String) {
        val removed = userPlaylists.firstOrNull { it.id == playlistId } ?: return
        userPlaylists.removeAll { it.id == playlistId }
        saveUserPlaylists()
        showToast("Плейлист «${removed.name}» удалён")
    }

    fun getDownloadedTracksList(): List<TrackItem> {
        val allKnown = LinkedHashMap<String, TrackItem>()
        (likedTracks + playQueue + recentTracks + listeningHistory.map { it.track } + chartTracks + dynamicBrowseTracks + userPlaylists.flatMap { it.tracks }).forEach { tr ->
            val pid = pureTrackId(tr.id)
            if (downloadedTrackIds.contains(pid) && !allKnown.containsKey(pid)) {
                allKnown[pid] = trackOverrideStore.applyTo(tr)
            }
        }
        // Восстанавливаем «осиротевшие» офлайн-треки (например, скачанные из поиска) по ID3v2-тегам файла
        for (pid in downloadedTrackIds) {
            if (allKnown.containsKey(pid)) continue
            val f = offlineFileFor(pid)
            if (!f.exists() || f.length() < OfflineDownloadHelper.MIN_VALID_AUDIO_BYTES) continue
            val id3 = Id3TagAndAudioEditor.readId3v2Tags(f)
            val fallback = TrackItem(
                id = pid,
                title = id3?.title?.takeIf { it.isNotBlank() } ?: "Офлайн трек $pid",
                artist = id3?.artist?.takeIf { it.isNotBlank() } ?: "Скачано",
                albumTitle = id3?.album.orEmpty(),
                coverUrl = if (id3?.coverBytes != null) "id3cover://${f.absolutePath}" else "",
                thumbUrl = if (id3?.coverBytes != null) "id3cover://${f.absolutePath}" else "",
                source = MusicSource.YANDEX
            )
            allKnown[pid] = trackOverrideStore.applyTo(fallback)
        }
        return allKnown.values.toList()
    }

    // --- Локальная музыка на устройстве + Автосбор (ContentObserver) + Экспорт ID3v2 + Редактор ---
    private fun registerLocalMediaObserver() {
        if (localMediaObserver != null) return
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scheduleAutoLocalMediaRefresh(1100L)
            }
        }
        try {
            appContext.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                obs
            )
            localMediaObserver = obs
        } catch (_: Throwable) {}
    }

    private fun scheduleAutoLocalMediaRefresh(delayMs: Long = 1100L) {
        localMediaRefreshJob?.cancel()
        localMediaRefreshJob = scope.launch {
            delay(delayMs)
            refreshLocalDeviceTracks(showResultToast = false)
        }
    }

    fun onLocalAudioPermissionMaybeChanged() {
        val had = hasLocalAudioPermission
        val now = LocalDeviceMusicManager.hasAudioReadPermission(appContext)
        hasLocalAudioPermission = now
        if (now && (!had || localDeviceTracks.isEmpty())) {
            refreshLocalDeviceTracks(showResultToast = false)
        }
    }

    fun onAppResumedForLocalMusic() {
        val had = hasLocalAudioPermission
        val now = LocalDeviceMusicManager.hasAudioReadPermission(appContext)
        hasLocalAudioPermission = now
        val elapsed = System.currentTimeMillis() - lastLocalAutoScanMs
        if ((now && !had) || (now && localDeviceTracks.isEmpty()) || elapsed >= 8_000L) {
            refreshLocalDeviceTracks(showResultToast = false)
        }
    }

    fun canEditTrack(track: TrackItem): Boolean {
        return track.source == MusicSource.LOCAL || (devModeUnlocked && devEditCloudTracksEnabled)
    }

    fun canExportTrackToPublicMusic(track: TrackItem): Boolean {
        return devModeUnlocked && devEditCloudTracksEnabled &&
            (isTrackDownloaded(track.id) || track.source == MusicSource.LOCAL)
    }

    fun unlockDevMode() {
        val wasUnlocked = devModeUnlocked
        devModeUnlocked = true
        prefs.edit().putBoolean("dev_mode_unlocked_v1", true).apply()
        showToast(
            if (wasUnlocked) "Режим разработчика уже активен (Расширенные настройки)"
            else "Режим разработчика открыт — смотри Расширенные настройки"
        )
    }

    fun toggleDevEditCloudTracks() {
        if (!devModeUnlocked) return
        devEditCloudTracksEnabled = !devEditCloudTracksEnabled
        prefs.edit().putBoolean("dev_edit_cloud_tracks_v1", devEditCloudTracksEnabled).apply()
        showToast(
            if (devEditCloudTracksEnabled) "Редактирование треков с площадок включено"
            else "Редактирование только для треков с устройства"
        )
    }

    fun toggleFilterLocalTracksMaxDuration() {
        filterLocalTracksMaxDuration = !filterLocalTracksMaxDuration
        prefs.edit().putBoolean("filter_local_max_330_v1", filterLocalTracksMaxDuration).apply()
        showToast(
            if (filterLocalTracksMaxDuration) "Фильтр: скрываем локальные аудио > 3:30"
            else "Фильтр длительности отключён (все локальные аудио)"
        )
        refreshLocalDeviceTracks(showResultToast = false)
    }

    fun refreshLocalDeviceTracks(showResultToast: Boolean = false) {
        hasLocalAudioPermission = LocalDeviceMusicManager.hasAudioReadPermission(appContext)
        if (isScanningLocalTracks) {
            pendingLocalMediaRescan = true
            return
        }
        isScanningLocalTracks = true
        pendingLocalMediaRescan = false
        lastLocalAutoScanMs = System.currentTimeMillis()
        val likedSnap = likedIdsSet.toSet()
        val maxDurSnap = if (filterLocalTracksMaxDuration) 210_000L else 0L
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) {
                    LocalDeviceMusicManager.scanDeviceAudioTracks(appContext, likedSnap, trackOverrideStore, maxDurSnap)
                }
                localDeviceTracks.clear()
                localDeviceTracks.addAll(found)
                localDeviceVersion++
                if (showResultToast) {
                    showToast(
                        if (found.isNotEmpty()) "Найдено на устройстве: ${found.size}"
                        else "Локальные аудиофайлы не найдены"
                    )
                }
            } finally {
                isScanningLocalTracks = false
                if (pendingLocalMediaRescan) {
                    pendingLocalMediaRescan = false
                    scheduleAutoLocalMediaRefresh(450L)
                }
            }
        }
    }

    fun importLocalAudioFromUri(uri: Uri) {
        showToast("Импортируем аудиофайл...")
        val likedSnap = likedIdsSet.toSet()
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                LocalDeviceMusicManager.importAudioFileFromUri(appContext, uri, trackOverrideStore, likedSnap)
            }
            if (imported != null) {
                localDeviceTracks.removeAll { it.id == imported.id }
                localDeviceTracks.add(0, imported)
                localDeviceVersion++
                showToast("Импортировано: ${imported.title}")
            } else {
                showToast("Не удалось импортировать аудиофайл")
            }
        }
    }

    fun resolveEditableMp3File(track: TrackItem): File? {
        val off = offlineFileFor(track.id)
        if (off.exists() && off.length() > OfflineDownloadHelper.MIN_VALID_AUDIO_BYTES) return off
        if (track.source == MusicSource.LOCAL && track.sourceMeta.startsWith("file://")) {
            val path = Uri.parse(track.sourceMeta).path
            if (!path.isNullOrBlank()) {
                val f = File(path)
                if (f.exists() && f.isFile) return f
            }
        }
        return null
    }

    fun hasEditableLocalMp3File(track: TrackItem): Boolean {
        val f = resolveEditableMp3File(track) ?: return false
        return f.extension.equals("mp3", ignoreCase = true)
    }

    fun getEditableLyricsForTrack(track: TrackItem): String {
        val ov = trackOverrideStore.get(track.id)?.customLyrics
        if (!ov.isNullOrBlank()) return ov
        val cachedAi = AudioLyricsGenerator.readCachedGeneratedLyrics(appContext, track.id)
        if (!cachedAi.isNullOrBlank()) return cachedAi
        val cachedYm = YandexMusicApi.readCachedLyrics(track.id)
        if (!cachedYm.isNullOrBlank()) return cachedYm
        val f = resolveEditableMp3File(track)
        if (f != null && f.extension.equals("mp3", ignoreCase = true)) {
            val id3Lyr = Id3TagAndAudioEditor.readId3v2Tags(f)?.lyrics
            if (!id3Lyr.isNullOrBlank()) return id3Lyr
        }
        return if (currentTrack?.id == track.id && !lyricsIsStatus) rawLyricsText else ""
    }

    fun exportTrackToMusicFolder(track: TrackItem) {
        val srcFile = resolveEditableMp3File(track)
        if (srcFile == null) {
            showToast("Сначала скачайте трек офлайн или импортируйте файл")
            return
        }
        showToast("Экспорт в Music/ZMusic: ${track.title}...")
        scope.launch {
            val effective = trackOverrideStore.applyTo(track)
            val coverUrl = effective.coverUrl.ifBlank { effective.thumbUrl }
            val coverBmp = withContext(Dispatchers.IO) {
                YandexMusicApi.getCachedNotifBitmap(coverUrl)
                    ?: if (coverUrl.isNotBlank()) {
                        YandexMusicApi.loadCoverImage(coverUrl)
                        YandexMusicApi.getCachedNotifBitmap(coverUrl)
                    } else null
            }
            val lyrics = getEditableLyricsForTrack(track)
            val res = withContext(Dispatchers.IO) {
                LocalDeviceMusicManager.exportTrackToPublicMusic(appContext, effective, srcFile, coverBmp, lyrics)
            }
            res.onSuccess { relPath ->
                showToast("Сохранено в $relPath ✓")
            }.onFailure { err ->
                showToast("Ошибка экспорта: ${err.message?.take(48) ?: "неизвестно"}")
            }
        }
    }

    fun exportAllOfflineTracksToMusicFolder() {
        val list = getDownloadedTracksList()
        if (list.isEmpty()) {
            showToast("Нет скачанных треков для экспорта")
            return
        }
        showToast("Экспорт ${list.size} треков в Music/ZMusic...")
        scope.launch(Dispatchers.IO) {
            var okCnt = 0
            for (tr in list) {
                val f = offlineFileFor(tr.id)
                if (!f.exists() || f.length() < OfflineDownloadHelper.MIN_VALID_AUDIO_BYTES) continue
                val eff = trackOverrideStore.applyTo(tr)
                val coverUrl = eff.coverUrl.ifBlank { eff.thumbUrl }
                val bmp = YandexMusicApi.getCachedNotifBitmap(coverUrl)
                val lyr = trackOverrideStore.get(tr.id)?.customLyrics.orEmpty()
                if (LocalDeviceMusicManager.exportTrackToPublicMusic(appContext, eff, f, bmp, lyr).isSuccess) {
                    okCnt++
                }
            }
            withContext(Dispatchers.Main) {
                showToast("Экспортировано в Music/ZMusic: $okCnt из ${list.size} ✓")
            }
        }
    }

    private fun replaceTrackMetadataAcrossLists(updated: TrackItem) {
        val matchId = updated.id
        val pureId = pureTrackId(matchId)
        fun same(t: TrackItem) = t.id == matchId || pureTrackId(t.id) == pureId
        playQueue.forEachIndexed { i, t -> if (same(t)) playQueue[i] = updated.copy(queueUid = t.queueUid) }
        likedTracks.forEachIndexed { i, t -> if (same(t)) likedTracks[i] = updated.copy(liked = t.liked) }
        recentTracks.forEachIndexed { i, t -> if (same(t)) recentTracks[i] = updated }
        localDeviceTracks.forEachIndexed { i, t -> if (same(t)) localDeviceTracks[i] = updated }
        localDeviceVersion++
        userPlaylists.forEachIndexed { pi, pl ->
            var changed = false
            val newTracks = pl.tracks.map { t ->
                if (same(t)) {
                    changed = true
                    updated
                } else t
            }
            if (changed) userPlaylists[pi] = pl.copy(tracks = newTracks)
        }
        likedListVersion++
    }

    fun saveEditedTrack(
        track: TrackItem,
        newTitle: String,
        newArtist: String,
        newAlbum: String,
        newLyrics: String,
        newCoverUri: Uri?,
        resetCover: Boolean,
        trimStartFraction: Float,
        trimEndFraction: Float,
        alsoExportToMusic: Boolean
    ) {
        val cleanTitle = newTitle.trim().ifBlank { track.title }
        val cleanArtist = newArtist.trim().ifBlank { track.artist }
        val cleanAlbum = newAlbum.trim()
        val cleanLyrics = newLyrics.trim()
        showToast("Сохраняем изменения...")

        scope.launch {
            val prevOv = trackOverrideStore.get(track.id)
            var finalCoverPath = if (resetCover) "" else prevOv?.customCoverPath.orEmpty()
            var customCoverBytes: ByteArray? = null

            withContext(Dispatchers.IO) {
                if (newCoverUri != null) {
                    val savedPath = trackOverrideStore.saveCustomCoverFromUri(track.id, newCoverUri)
                    if (!savedPath.isNullOrBlank()) {
                        if (prevOv?.customCoverPath?.isNotBlank() == true && prevOv.customCoverPath != savedPath) {
                            YandexMusicApi.invalidateCachedCover(Uri.fromFile(File(prevOv.customCoverPath)).toString())
                            trackOverrideStore.deleteCustomCoverFile(prevOv.customCoverPath)
                        }
                        finalCoverPath = savedPath
                    }
                } else if (resetCover && prevOv?.customCoverPath?.isNotBlank() == true) {
                    YandexMusicApi.invalidateCachedCover(Uri.fromFile(File(prevOv.customCoverPath)).toString())
                    trackOverrideStore.deleteCustomCoverFile(prevOv.customCoverPath)
                }

                if (finalCoverPath.isNotBlank()) {
                    val cf = File(finalCoverPath)
                    if (cf.exists()) {
                        YandexMusicApi.invalidateCachedCover(Uri.fromFile(cf).toString())
                        customCoverBytes = try { cf.readBytes() } catch (_: Throwable) { null }
                    }
                }

                trackOverrideStore.put(
                    TrackMetadataOverrideStore.TrackMetadataOverride(
                        trackId = track.id,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = cleanAlbum,
                        customCoverPath = finalCoverPath,
                        customLyrics = cleanLyrics
                    )
                )

                val editableFile = resolveEditableMp3File(track)
                val needsTrim = editableFile != null &&
                    editableFile.extension.equals("mp3", ignoreCase = true) &&
                    (trimStartFraction > 0.005f || trimEndFraction < 0.995f)
                if (editableFile != null && editableFile.extension.equals("mp3", ignoreCase = true)) {
                    var bytes = editableFile.readBytes()
                    if (needsTrim) {
                        bytes = Id3TagAndAudioEditor.trimMp3AudioPayload(bytes, trimStartFraction, trimEndFraction)
                    }
                    val existingCover = customCoverBytes ?: Id3TagAndAudioEditor.readId3v2Tags(bytes)?.coverBytes
                    val tagged = Id3TagAndAudioEditor.writeId3v23ToMp3Bytes(
                        rawMp3Bytes = bytes,
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = cleanAlbum.ifBlank { track.source.title },
                        lyrics = cleanLyrics,
                        coverBytes = existingCover
                    )
                    val tmp = File(editableFile.parentFile ?: appContext.filesDir, "${editableFile.name}.edittmp")
                    try {
                        tmp.writeBytes(tagged)
                        if (!tmp.renameTo(editableFile)) {
                            editableFile.writeBytes(tagged)
                            tmp.delete()
                        }
                    } catch (_: Throwable) {
                        try { tmp.delete() } catch (_: Throwable) {}
                    }
                    YandexMusicApi.invalidateCachedCover("id3cover://${editableFile.absolutePath}")
                }
            }

            val updatedCoverUri = finalCoverPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }
            val updated = track.copy(
                title = cleanTitle,
                artist = cleanArtist,
                albumTitle = cleanAlbum,
                coverUrl = updatedCoverUri ?: if (resetCover) "" else track.coverUrl,
                thumbUrl = updatedCoverUri ?: if (resetCover) "" else track.thumbUrl
            )
            replaceTrackMetadataAcrossLists(updated)
            saveUserPlaylists()
            if (currentTrack?.id == track.id) {
                refreshCoverAndLyrics(updated, countInHistory = false)
                ZPlaybackService.notifyStateChanged(appContext, isPlaying = isPlaying, immediate = true)
            }
            if (alsoExportToMusic) {
                exportTrackToMusicFolder(updated)
            } else {
                showToast("Трек обновлён: ${updated.title} ✓")
            }
        }
    }

    private fun recordRecentTrack(track: TrackItem) {
        recentTracks.removeAll { it.id == track.id }
        recentTracks.add(0, track)
        if (recentTracks.size > 24) {
            recentTracks.removeAt(recentTracks.lastIndex)
        }
        if (!track.isDemo) {
            prefs.edit().putString("last_track_id", track.id).apply()
            val now = System.currentTimeMillis()
            val lastTop = listeningHistory.firstOrNull()
            if (lastTop == null || lastTop.track.id != track.id || (now - lastTop.playedAtMs) > 25_000L) {
                listeningHistory.add(0, ListeningHistoryEntry(track, now))
                if (listeningHistory.size > 200) {
                    listeningHistory.removeAt(listeningHistory.lastIndex)
                }
                totalTracksPlayedCount += 1
                val mainArtist = track.artist.substringBefore(",").trim()
                if (mainArtist.isNotBlank() && mainArtist != "Неизвестный исполнитель") {
                    artistPlayCounts[mainArtist] = (artistPlayCounts[mainArtist] ?: 0) + 1
                }
                rebuildYearStatsSummary()
                saveHistoryAndStatsAsync()
            }
        }
    }

    fun getActiveLyricLine(posMs: Long): String {
        if (!lyricsAreSynced || parsedLyrics.isEmpty()) return ""
        val effSec = effectiveLyricsTimeSec(posMs)
        val firstVocal = parsedLyrics.firstOrNull { !it.isInstrumental && it.timeSec >= 0f }
        if (firstVocal != null && firstVocal.timeSec >= 3.0f && effSec < firstVocal.timeSec - 0.08f) {
            return "• • •"
        }
        val active = parsedLyrics.lastOrNull { it.timeSec in 0f..(effSec + 0.08f) } ?: return ""
        return if (active.isInstrumental) "♪ • • •" else active.text
    }

    fun updatePlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.70f, 1.50f)
        playbackSpeed = clamped
        prefs.edit().putFloat("playback_speed", clamped).apply()
        runOnMain {
            exoPlayer.playbackParameters = PlaybackParameters(clamped)
        }
    }

    fun updateCrossfadeSec(sec: Float) {
        val clamped = sec.coerceIn(0f, 10.0f)
        crossfadeSec = clamped
        prefs.edit().putFloat("crossfade_sec", clamped).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        runOnMain {
            cancelActiveCrossfade(stopStandby = true)
            dropPreloadedTail()
        }
        prefetchNeighbors(currentIndex)
    }

    fun configureSleepTimer(minutes: Int, afterCurrentTrack: Boolean = false) {
        sleepAfterTrack = afterCurrentTrack
        sleepTimerSec = if (minutes > 0) minutes * 60 else 0
        runOnMain {
            exoPlayer.volume = computeTargetPlayerVolume()
            if (afterCurrentTrack) dropPreloadedTail()
        }
        if (!afterCurrentTrack) prefetchNeighbors(currentIndex)
        when {
            afterCurrentTrack -> showToast("Пауза после текущего трека")
            minutes > 0 -> showToast(
                if (sleepFadeOutEnabled) "Таймер сна: $minutes мин (с плавным затуханием)"
                else "Таймер сна: $minutes мин"
            )
            else -> showToast("Таймер сна выключен")
        }
    }

    // --- Авторизация и прогрессивная синхронизация медиатеки ---
    fun refreshLibrary() {
        if (oauthToken.isNotBlank()) {
            showToast("Обновляем медиатеку...")
            authenticateWithToken(oauthToken, silentIfRestored = true)
        } else {
            mergeExternalLikesIntoLikedList(repositionExisting = true)
            showToast("Медиатека обновлена ✓")
        }
    }

    fun authenticateWithToken(rawToken: String, silentIfRestored: Boolean = false) {
        val clean = rawToken.trim().removeSurrounding("\"")
        if (clean.isBlank()) return
        if (!silentIfRestored) {
            isSyncingLibrary = true
        }
        syncJob?.cancel()
        syncJob = scope.launch {
            val profile = YandexMusicApi.fetchUserProfile(clean)
            if (profile == null) {
                if (!silentIfRestored) {
                    showToast("Не удалось войти: проверьте подключение или токен")
                }
                isSyncingLibrary = false
                return@launch
            }

            oauthToken = clean
            userProfile = profile
            prefs.edit().putString("oauth_token", SecureTokenVault.encrypt(clean)).apply()
            upsertSavedAccount(profile, clean)

            if (!silentIfRestored) {
                showToast("Вход выполнен: ${profile.displayName}")
            }

            coroutineScope {
                val likesJob = launch {
                    YandexMusicApi.fetchLikedTracksProgressive(
                        token = clean,
                        uid = profile.uid,
                        onFirstBatch = { firstBatch, totalCnt, pureIds ->
                            withContext(Dispatchers.Main) {
                                val nowMs = System.currentTimeMillis()
                                recentPendingYandexLikes.entries.removeIf { nowMs - it.value.likedAtMs > 90_000L }
                                recentPendingYandexUnlikes.entries.removeIf { nowMs - it.value > 90_000L }

                                likedIdsSet.clear()
                                likedIdsSet.addAll(pureIds)
                                recentPendingYandexUnlikes.keys.forEach { likedIdsSet.remove(it) }
                                recentPendingYandexLikes.keys.forEach { likedIdsSet.add(it) }
                                externalLikedRecords.forEach { likedIdsSet.add(it.track.id.substringBefore(":")) }

                                val extIds = externalLikedRecords.map { it.track.id }.toHashSet()
                                val mergedYandex = ArrayList<TrackItem>(firstBatch.size + recentPendingYandexLikes.size)
                                // Свежие локальные Яндекс-лайки (за последние 90с, если CDN Яндекса ещё не обновился) остаются наверху!
                                recentPendingYandexLikes.values
                                    .sortedByDescending { it.likedAtMs }
                                    .forEach { pendingTr ->
                                        val pid = pendingTr.id.substringBefore(":")
                                        if (pid !in recentPendingYandexUnlikes) {
                                            mergedYandex.add(pendingTr.copy(liked = true))
                                        }
                                    }
                                val addedPure = mergedYandex.map { it.id.substringBefore(":") }.toHashSet()
                                firstBatch.forEach { tr ->
                                    val pid = tr.id.substringBefore(":")
                                    if (tr.id !in extIds && pid !in recentPendingYandexUnlikes && addedPure.add(pid)) {
                                        mergedYandex.add(tr)
                                    }
                                }

                                totalLikedCount = max(totalCnt + externalLikedRecords.size, mergedYandex.size + externalLikedRecords.size)
                                if (mergedYandex.isNotEmpty() || externalLikedRecords.isNotEmpty()) {
                                    // Перед перезаписью мигрируем старые внешние лайки без якорей по текущему списку
                                    backfillMissingExternalAnchorsFromCurrentList()
                                    likedTracks.clear()
                                    likedTracks.addAll(mergedYandex)
                                    backfillMissingExternalAnchorsFromCurrentList()
                                    // Вставляем внешние лайки строго на их хронологические позиции по якорям и времени!
                                    mergeExternalLikesIntoLikedList(repositionExisting = true)
                                    if (likedCustomOrderIds.isNotEmpty()) {
                                        val reordered = applyCustomTrackOrder(likedTracks.toList(), likedCustomOrderIds)
                                        likedTracks.clear()
                                        likedTracks.addAll(reordered)
                                    }
                                    likedListVersion++
                                    if (currentTrack == null || currentTrack?.isDemo == true || !silentIfRestored) {
                                        playQueue.clear()
                                        playQueue.addAll(likedTracks.map { stampQueueUid(it) })
                                        playBackStack.clear()
                                        queueVersion++
                                        currentIndex = 0
                                        if (likedTracks.isNotEmpty()) {
                                            durationMs = max(1000L, likedTracks[0].durationMs)
                                            activeSourceTitle = "Плейлист «Мне нравится»"
                                            activeChipLabel = "Мне нравится"
                                            refreshCoverAndLyrics(likedTracks[0], countInHistory = false)
                                            prefetchNeighbors(0, prewarmAudio = true)
                                        }
                                    }
                                }
                                isSyncingLibrary = false
                            }
                        },
                        onAppendBatch = { moreBatch ->
                            withContext(Dispatchers.Main) {
                                val existingPure = likedTracks.map { it.id.substringBefore(":") }.toHashSet()
                                val fresh = moreBatch.filter {
                                    val pid = it.id.substringBefore(":")
                                    pid !in existingPure && pid !in recentPendingYandexUnlikes
                                }
                                if (fresh.isNotEmpty()) {
                                    likedTracks.addAll(fresh)
                                    mergeExternalLikesIntoLikedList(repositionExisting = true)
                                    if (likedCustomOrderIds.isNotEmpty()) {
                                        val reordered = applyCustomTrackOrder(likedTracks.toList(), likedCustomOrderIds)
                                        likedTracks.clear()
                                        likedTracks.addAll(reordered)
                                    }
                                    totalLikedCount = max(totalLikedCount, likedTracks.size)
                                    likedListVersion++
                                    if (activeChipLabel == "Мне нравится" && !isWaveActive && playQueue.size < 2500) {
                                        val qIds = playQueue.map { it.id }.toHashSet()
                                        fresh.filter { it.id !in qIds }.forEach { playQueue.add(stampQueueUid(it)) }
                                    }
                                }
                            }
                        }
                    )
                }

                val curationsJob = launch {
                    val fetchedCurations = YandexMusicApi.fetchCurationsAndCloudPlaylists(clean, profile.uid, likedIdsSet.toSet())
                    if (fetchedCurations.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            curations.clear()
                            curations.addAll(fetchedCurations)
                        }
                    }
                }

                val chartJob = launch {
                    val chart = YandexMusicApi.fetchChartTracks(clean, likedIdsSet.toSet())
                    if (chart.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            chartTracks.clear()
                            chartTracks.addAll(chart)
                        }
                    }
                }

                likesJob.join()
                curationsJob.join()
                chartJob.join()
            }

            isSyncingLibrary = false
            saveLibrarySnapshotAsync()
        }
    }

    fun logout() {
        pause(instant = true)
        syncJob?.cancel()
        oauthToken = ""
        userProfile = UserProfile()
        prefs.edit().remove("oauth_token").remove("last_track_id").apply()
        try { snapshotFile.delete() } catch (_: Exception) {}
        likedTracks.clear()
        likedIdsSet.clear()
        curations.clear()
        likedTracks.addAll(demoTracks.filter { it.liked })
        totalLikedCount = likedTracks.size
        chartTracks.clear()
        chartTracks.addAll(demoTracks)
        playQueue.clear()
        playQueue.addAll(demoTracks.map { stampQueueUid(it) })
        playBackStack.clear()
        queueVersion++
        currentIndex = 0
        durationMs = demoTracks[0].durationMs
        activeSourceTitle = "Моя волна"
        activeChipLabel = "Моя волна"
        currentCoverImage = null
        auraColor = Color(0xFF1435C8)
        loadDemoLyrics(demoTracks[0])
        showToast("Вы вышли из аккаунта")
    }

    // --- Мультикатегорийный поиск + Поиск по строчке текста песни (#30) + Секретная пасхалка Артаса (#19) ---
    fun toggleSearchByLyricsMode(enabled: Boolean) {
        if (searchByLyricsMode == enabled) return
        searchByLyricsMode = enabled
        if (lastSearchQuery.isNotBlank()) {
            performSearch(lastSearchQuery)
        }
    }

    fun selectMusicSource(source: MusicSource, reloadChart: Boolean = true) {
        if (activeMusicSource == source) return
        activeMusicSource = source
        prefs.edit().putInt("music_source", source.id).apply()
        showToast("Источник: ${source.title}")
        if (lastSearchQuery.isNotBlank()) {
            performSearch(lastSearchQuery)
        }
        if (reloadChart) {
            val snapLikes = likedIdsSet.toSet()
            scope.launch {
                val fetched = MusicSourceRouter.fetchChart(source, oauthToken, snapLikes)
                if (fetched.isNotEmpty() && activeMusicSource == source) {
                    chartTracks.clear()
                    chartTracks.addAll(fetched)
                }
            }
        }
    }

    fun performSearch(query: String) {
        searchJob?.cancel()
        lastSearchQuery = query
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            isSearching = false
            searchBestArtist = null
            searchArtists.clear()
            searchAlbums.clear()
            searchResults.clear()
            return
        }

        // Пасхалка Короля-лича Артаса при вводе кодового имени в поиске (#19)
        val lower = trimmed.lowercase()
        if (lower in ARTHAS_SECRET_TRIGGERS) {
            unlockArthasSecret()
        }
        val normalizedSecret = lower.replace('ё', 'е').replace(Regex("\\s+"), " ")
        if (normalizedSecret == "кароля не убить" || normalizedSecret == "короля не убить") {
            unlockDevMode()
        }

        val src = activeMusicSource
        val effectiveSrc = if (src == MusicSource.YANDEX && !userProfile.isAuthorized) {
            MusicSource.SOUNDCLOUD
        } else src

        isSearching = true
        val snapLikes = likedIdsSet.toSet()
        val byLyrics = searchByLyricsMode && effectiveSrc == MusicSource.YANDEX
        searchJob = scope.launch {
            delay(220L)
            if (byLyrics) {
                val lyricMatches = YandexMusicApi.searchTracksByLyricLine(oauthToken, trimmed, snapLikes)
                searchBestArtist = null
                searchArtists.clear()
                searchAlbums.clear()
                searchResults.clear()
                searchResults.addAll(lyricMatches)
            } else {
                var all = MusicSourceRouter.search(effectiveSrc, trimmed, oauthToken, snapLikes)
                // Если SoundCloud / YT / Spotify на холодном/залипшем сокете ByeDPI вернули 0 — 1 тихий авто-ретрай без переключения вкладок!
                if (all.tracks.isEmpty() && effectiveSrc != MusicSource.YANDEX && DpiBypass.isEnabled()) {
                    try { YandexMusicApi.okHttpClient.connectionPool.evictAll() } catch (_: Exception) {}
                    delay(420L)
                    all = MusicSourceRouter.search(effectiveSrc, trimmed, oauthToken, snapLikes)
                }
                searchBestArtist = all.bestArtist
                searchArtists.clear()
                searchArtists.addAll(all.artists)
                searchAlbums.clear()
                searchAlbums.addAll(all.albums)
                searchResults.clear()
                searchResults.addAll(all.tracks)
            }
            isSearching = false
        }
    }

    // --- Открытие персональных подборок, Яндекс-плейлистов, Артистов и Альбомов ---
    fun isTrackLiked(trackId: String): Boolean {
        val _ver = likedListVersion
        if (_ver < 0) return false
        val pureId = pureTrackId(trackId)
        return likedIdsSet.contains(pureId) || likedIdsSet.contains(trackId)
    }

    fun isArtistLiked(artistKey: String): Boolean {
        val _ver = likedArtistsVersion
        if (_ver < 0 || artistKey.isBlank()) return false
        return likedArtistIdsSet.contains(artistKey)
    }

    fun isAlbumLiked(albumKey: String): Boolean {
        val _ver = likedAlbumsVersion
        if (_ver < 0 || albumKey.isBlank()) return false
        return likedAlbumIdsSet.contains(albumKey)
    }

    fun toggleLikeArtist(artistId: String, artistName: String) {
        val cleanName = artistName.trim()
        val key = artistId.trim().ifBlank { "name:${cleanName.lowercase()}" }
        if (key.isBlank()) return
        val nowLiked = if (likedArtistIdsSet.contains(key)) {
            likedArtistIdsSet.remove(key)
            false
        } else {
            likedArtistIdsSet.add(key)
            true
        }
        prefs.edit().putStringSet("liked_artist_ids_v1", likedArtistIdsSet.toSet()).apply()
        likedArtistsVersion++
        if (dynamicBrowseMode == BrowseScreenMode.ARTIST && dynamicBrowseEntityId == key) {
            dynamicBrowseLikesCount = (dynamicBrowseLikesCount + if (nowLiked) 1 else -1).coerceAtLeast(0)
        }
        showToast(if (nowLiked) "Исполнитель в любимых" else "Убрано из любимых")
        val realId = artistId.trim()
        if (oauthToken.isNotBlank() && userProfile.uid.isNotBlank() && realId.isNotBlank() && realId.all { it.isDigit() }) {
            val tok = oauthToken
            val uid = userProfile.uid
            scope.launch(Dispatchers.IO) {
                YandexMusicApi.setArtistLiked(tok, uid, realId, nowLiked)
            }
        }
    }

    fun toggleLikeAlbum(albumId: String, albumTitle: String) {
        val cleanTitle = albumTitle.trim()
        val key = albumId.trim().ifBlank { "alb:${cleanTitle.lowercase()}" }
        if (key.isBlank()) return
        val nowLiked = if (likedAlbumIdsSet.contains(key)) {
            likedAlbumIdsSet.remove(key)
            false
        } else {
            likedAlbumIdsSet.add(key)
            true
        }
        prefs.edit().putStringSet("liked_album_ids_v1", likedAlbumIdsSet.toSet()).apply()
        likedAlbumsVersion++
        if (dynamicBrowseMode == BrowseScreenMode.ALBUM && dynamicBrowseEntityId == key) {
            dynamicBrowseLikesCount = (dynamicBrowseLikesCount + if (nowLiked) 1 else -1).coerceAtLeast(0)
        }
        showToast(if (nowLiked) "Альбом в любимых" else "Убрано из любимых")
        val realId = albumId.trim()
        if (oauthToken.isNotBlank() && userProfile.uid.isNotBlank() && realId.isNotBlank() && realId.all { it.isDigit() }) {
            val tok = oauthToken
            val uid = userProfile.uid
            scope.launch(Dispatchers.IO) {
                YandexMusicApi.setAlbumLiked(tok, uid, realId, nowLiked)
            }
        }
    }

    private fun resetBrowseExtras(mode: BrowseScreenMode, entityId: String = "") {
        dynamicBrowseMode = mode
        dynamicBrowseSource = MusicSource.YANDEX
        dynamicBrowseEntityId = entityId
        dynamicBrowseStatsLabel = ""
        dynamicBrowseMonthlyListeners = 0L
        dynamicBrowseLikesCount = 0
        dynamicBrowseYear = 0
        dynamicBrowseArtistName = ""
        dynamicBrowseTopTrack = null
    }

    private fun inferArtistSource(artistId: String, explicitSource: MusicSource?): MusicSource {
        if (explicitSource != null) return explicitSource
        return when {
            artistId.startsWith("ext_soundcloud_") -> MusicSource.SOUNDCLOUD
            artistId.startsWith("ext_youtube_") -> MusicSource.YOUTUBE
            artistId.startsWith("ext_spotify_") -> MusicSource.SPOTIFY
            artistId.startsWith("ext_vk_") -> MusicSource.VK
            artistId.startsWith("ext_local_") -> MusicSource.LOCAL
            artistId.isNotBlank() && artistId.all { it.isDigit() } -> MusicSource.YANDEX
            else -> activeMusicSource
        }
    }

    fun openCurationOrCloudPlaylist(card: CurationCard, autoPlay: Boolean = false) {
        dynamicBrowseJob?.cancel()
        resetBrowseExtras(BrowseScreenMode.GENERIC)
        dynamicBrowseTitle = card.title
        dynamicBrowseSubtitle = card.subtitle
        dynamicBrowseCoverUrl = card.coverUrl
        dynamicBrowseTracks.clear()

        if (card.preloadedTracks.isNotEmpty()) {
            dynamicBrowseTracks.addAll(card.preloadedTracks)
            isLoadingBrowse = false
            if (autoPlay) {
                playTrackFromList(card.preloadedTracks, 0, sourceTitle = card.title, chipLabel = card.title)
            }
            return
        }

        val ownerUid = card.uid.ifBlank { userProfile.uid }
        if (ownerUid.isBlank() || card.kind.isBlank() || oauthToken.isBlank()) {
            isLoadingBrowse = false
            return
        }
        isLoadingBrowse = true
        val snapLikes = likedIdsSet.toSet()
        dynamicBrowseJob = scope.launch {
            val fetched = YandexMusicApi.fetchPlaylistTracks(oauthToken, ownerUid, card.kind, snapLikes)
            dynamicBrowseTracks.clear()
            dynamicBrowseTracks.addAll(fetched)
            isLoadingBrowse = false
            if (autoPlay && fetched.isNotEmpty()) {
                playTrackFromList(fetched, 0, sourceTitle = card.title, chipLabel = card.title)
            }
        }
    }

    fun openArtistByName(artistName: String, source: MusicSource? = null) {
        val clean = artistName.trim()
        if (clean.isBlank()) return
        openArtistTracks(SearchArtistItem(id = "", name = clean), autoPlay = false, sourceOverride = source)
    }

    fun openArtistTracks(
        artist: SearchArtistItem,
        autoPlay: Boolean = false,
        sourceOverride: MusicSource? = null
    ) {
        dynamicBrowseJob?.cancel()
        val effectiveSource = inferArtistSource(artist.id, sourceOverride)
        val initKey = artist.id.trim().ifBlank { "name:${effectiveSource.name.lowercase()}:${artist.name.trim().lowercase()}" }
        resetBrowseExtras(BrowseScreenMode.ARTIST, entityId = initKey)
        dynamicBrowseSource = effectiveSource
        dynamicBrowseTitle = artist.name
        dynamicBrowseSubtitle = artist.genres.ifBlank { effectiveSource.title }
        dynamicBrowseCoverUrl = artist.coverUrl
        dynamicBrowseTracks.clear()
        isLoadingBrowse = true
        val snapLikes = likedIdsSet.toSet()
        val tokSnap = oauthToken
        dynamicBrowseJob = scope.launch {
            when (effectiveSource) {
                MusicSource.YANDEX -> {
                    if (tokSnap.isNotBlank() && !artist.id.startsWith("ext_")) {
                        val brief = YandexMusicApi.fetchArtistBriefInfo(tokSnap, artist.id, artist.name, snapLikes)
                        val finalTracks = if (brief.topTracks.isNotEmpty()) {
                            brief.topTracks
                        } else {
                            MusicSourceRouter.fetchArtistTopTracks(MusicSource.YANDEX, artist, tokSnap, snapLikes)
                        }
                        if (brief.id.isNotBlank()) dynamicBrowseEntityId = brief.id
                        if (brief.name.isNotBlank()) dynamicBrowseTitle = brief.name
                        dynamicBrowseSubtitle = brief.genres.ifBlank { artist.genres }
                        dynamicBrowseStatsLabel = "слушателей в месяц"
                        dynamicBrowseCoverUrl = brief.coverUrl
                            .ifBlank { artist.coverUrl }
                            .ifBlank { finalTracks.firstOrNull()?.coverUrl.orEmpty() }
                        dynamicBrowseMonthlyListeners = brief.monthlyListeners
                        dynamicBrowseLikesCount = brief.likesCount
                        dynamicBrowseTopTrack = finalTracks.firstOrNull()
                        dynamicBrowseTracks.clear()
                        dynamicBrowseTracks.addAll(finalTracks)
                        isLoadingBrowse = false
                        if (autoPlay && finalTracks.isNotEmpty()) {
                            playTrackFromList(finalTracks, 0, sourceTitle = dynamicBrowseTitle, chipLabel = dynamicBrowseTitle)
                        }
                    } else {
                        val fetched = MusicSourceRouter.fetchArtistTopTracks(MusicSource.YANDEX, artist, tokSnap, snapLikes)
                        dynamicBrowseCoverUrl = artist.coverUrl.ifBlank { fetched.firstOrNull()?.coverUrl.orEmpty() }
                        dynamicBrowseTopTrack = fetched.firstOrNull()
                        dynamicBrowseTracks.clear()
                        dynamicBrowseTracks.addAll(fetched)
                        isLoadingBrowse = false
                        if (autoPlay && fetched.isNotEmpty()) {
                            playTrackFromList(fetched, 0, sourceTitle = artist.name, chipLabel = artist.name)
                        }
                    }
                }
                MusicSource.SOUNDCLOUD -> {
                    val brief = MusicSourceRouter.fetchSoundCloudArtistBrief(artist.name, snapLikes)
                    val finalTracks = brief?.topTracks?.takeIf { it.isNotEmpty() }
                        ?: MusicSourceRouter.fetchArtistTopTracks(MusicSource.SOUNDCLOUD, artist, "", snapLikes)
                    if (brief != null && brief.id.isNotBlank()) dynamicBrowseEntityId = brief.id
                    if (brief != null && brief.name.isNotBlank()) dynamicBrowseTitle = brief.name
                    dynamicBrowseSubtitle = "SoundCloud"
                    dynamicBrowseStatsLabel = "подписчиков в SoundCloud"
                    dynamicBrowseCoverUrl = brief?.coverUrl?.takeIf { it.isNotBlank() }
                        ?: artist.coverUrl.ifBlank { finalTracks.firstOrNull()?.coverUrl.orEmpty() }
                    dynamicBrowseMonthlyListeners = brief?.monthlyListeners ?: 0L
                    dynamicBrowseLikesCount = brief?.likesCount ?: 0
                    dynamicBrowseTopTrack = finalTracks.firstOrNull()
                    dynamicBrowseTracks.clear()
                    dynamicBrowseTracks.addAll(finalTracks)
                    isLoadingBrowse = false
                    if (autoPlay && finalTracks.isNotEmpty()) {
                        playTrackFromList(finalTracks, 0, sourceTitle = dynamicBrowseTitle, chipLabel = dynamicBrowseTitle)
                    }
                }
                MusicSource.LOCAL -> {
                    val targetLow = artist.name.trim().lowercase()
                    val found = localDeviceTracks.filter {
                        it.artist.lowercase().contains(targetLow)
                    }
                    dynamicBrowseSubtitle = "На устройстве"
                    dynamicBrowseCoverUrl = artist.coverUrl.ifBlank { found.firstOrNull()?.coverUrl.orEmpty() }
                    dynamicBrowseTopTrack = found.firstOrNull()
                    dynamicBrowseTracks.clear()
                    dynamicBrowseTracks.addAll(found)
                    isLoadingBrowse = false
                    if (autoPlay && found.isNotEmpty()) {
                        playTrackFromList(found, 0, sourceTitle = artist.name, chipLabel = artist.name)
                    }
                }
                MusicSource.YOUTUBE, MusicSource.SPOTIFY, MusicSource.VK -> {
                    val fetched = MusicSourceRouter.fetchArtistTopTracks(effectiveSource, artist, "", snapLikes)
                    dynamicBrowseSubtitle = effectiveSource.title
                    dynamicBrowseCoverUrl = artist.coverUrl.ifBlank { fetched.firstOrNull()?.coverUrl.orEmpty() }
                    dynamicBrowseTopTrack = fetched.firstOrNull()
                    dynamicBrowseTracks.clear()
                    dynamicBrowseTracks.addAll(fetched)
                    isLoadingBrowse = false
                    if (autoPlay && fetched.isNotEmpty()) {
                        playTrackFromList(fetched, 0, sourceTitle = artist.name, chipLabel = artist.name)
                    }
                }
            }
        }
    }

    fun openAlbumTracks(album: SearchAlbumItem, autoPlay: Boolean = false) {
        dynamicBrowseJob?.cancel()
        val initKey = album.id.trim().ifBlank { "alb:${album.title.trim().lowercase()}" }
        resetBrowseExtras(BrowseScreenMode.ALBUM, entityId = initKey)
        dynamicBrowseTitle = album.title
        dynamicBrowseArtistName = album.artist
        dynamicBrowseYear = album.year
        dynamicBrowseSubtitle = buildString {
            if (album.artist.isNotBlank()) append(album.artist)
            if (album.year > 0) {
                if (isNotEmpty()) append(" • ")
                append(album.year)
            }
        }.ifBlank { "Альбом" }
        dynamicBrowseCoverUrl = album.coverUrl
        dynamicBrowseTracks.clear()
        isLoadingBrowse = true
        val snapLikes = likedIdsSet.toSet()
        val tokSnap = oauthToken
        dynamicBrowseJob = scope.launch {
            val detail = YandexMusicApi.fetchAlbumDetail(tokSnap, album.id, snapLikes)
            if (detail != null) {
                if (detail.title.isNotBlank()) dynamicBrowseTitle = detail.title
                if (detail.artist.isNotBlank()) dynamicBrowseArtistName = detail.artist
                if (detail.year > 0) dynamicBrowseYear = detail.year
                if (detail.coverUrl.isNotBlank()) dynamicBrowseCoverUrl = detail.coverUrl
                dynamicBrowseLikesCount = detail.likesCount
                dynamicBrowseSubtitle = buildString {
                    if (dynamicBrowseArtistName.isNotBlank()) append(dynamicBrowseArtistName)
                    if (dynamicBrowseYear > 0) {
                        if (isNotEmpty()) append(" • ")
                        append(dynamicBrowseYear)
                    }
                    if (detail.genre.isNotBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append(detail.genre)
                    }
                }.ifBlank { "Альбом" }
                dynamicBrowseTracks.clear()
                dynamicBrowseTracks.addAll(detail.tracks)
                isLoadingBrowse = false
                if (autoPlay && detail.tracks.isNotEmpty()) {
                    playTrackFromList(detail.tracks, 0, sourceTitle = dynamicBrowseTitle, chipLabel = dynamicBrowseTitle)
                }
            } else {
                isLoadingBrowse = false
            }
        }
    }

    fun openTrackAlbum(track: TrackItem) {
        dynamicBrowseJob?.cancel()
        val initialTitle = track.albumTitle.ifBlank { track.title }
        val initKey = track.albumId.trim().ifBlank { "alb:${initialTitle.trim().lowercase()}" }
        resetBrowseExtras(BrowseScreenMode.ALBUM, entityId = initKey)
        dynamicBrowseSource = track.source
        dynamicBrowseTitle = initialTitle
        dynamicBrowseArtistName = splitTrackArtists(track.artist).firstOrNull().orEmpty()
        dynamicBrowseSubtitle = track.artist
        dynamicBrowseCoverUrl = track.coverUrl.ifBlank { track.thumbUrl }
        dynamicBrowseTracks.clear()
        dynamicBrowseTracks.add(track)
        isLoadingBrowse = track.source == MusicSource.YANDEX && oauthToken.isNotBlank()

        val snapLikes = likedIdsSet.toSet()
        val tokSnap = oauthToken
        dynamicBrowseJob = scope.launch {
            if (tokSnap.isNotBlank() && track.source == MusicSource.YANDEX) {
                var resolvedAlbumId = track.albumId.trim()
                if (resolvedAlbumId.isBlank()) {
                    resolvedAlbumId = YandexMusicApi.resolveTrackAlbumId(tokSnap, track.id)
                }
                if (resolvedAlbumId.isBlank()) {
                    val q = "${track.artist.substringBefore(",").trim()} ${track.albumTitle.ifBlank { track.title }}"
                    resolvedAlbumId = YandexMusicApi.searchAll(tokSnap, q, snapLikes).albums.firstOrNull()?.id.orEmpty()
                }
                if (resolvedAlbumId.isNotBlank()) {
                    val detail = YandexMusicApi.fetchAlbumDetail(tokSnap, resolvedAlbumId, snapLikes)
                    if (detail != null && detail.tracks.isNotEmpty()) {
                        dynamicBrowseEntityId = detail.id
                        if (detail.title.isNotBlank()) dynamicBrowseTitle = detail.title
                        if (detail.artist.isNotBlank()) dynamicBrowseArtistName = detail.artist
                        dynamicBrowseYear = detail.year
                        if (detail.coverUrl.isNotBlank()) dynamicBrowseCoverUrl = detail.coverUrl
                        dynamicBrowseLikesCount = detail.likesCount
                        dynamicBrowseSubtitle = buildString {
                            if (dynamicBrowseArtistName.isNotBlank()) append(dynamicBrowseArtistName)
                            if (detail.year > 0) {
                                if (isNotEmpty()) append(" • ")
                                append(detail.year)
                            }
                            if (detail.genre.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append(detail.genre)
                            }
                        }.ifBlank { "Альбом" }
                        dynamicBrowseTracks.clear()
                        dynamicBrowseTracks.addAll(detail.tracks)
                        isLoadingBrowse = false
                        return@launch
                    }
                }
            }
            // Fallback for offline / local / non-Yandex tracks or singles
            val albKey = track.albumTitle.trim()
            val artKey = track.artist.substringBefore(",").trim()
            val localMatches = if (albKey.isNotBlank()) {
                (likedTracks + localDeviceTracks + playQueue)
                    .filter {
                        it.albumTitle.equals(albKey, ignoreCase = true) &&
                            (artKey.isBlank() || it.artist.contains(artKey, ignoreCase = true))
                    }
                    .distinctBy { pureTrackId(it.id) }
            } else emptyList()
            val finalTracks = if (localMatches.isNotEmpty()) localMatches else listOf(track)
            dynamicBrowseTracks.clear()
            dynamicBrowseTracks.addAll(finalTracks)
            isLoadingBrowse = false
        }
    }

    // --- «Моя волна» с 3-осевым конструктором (Мотив • Характер • Язык) на всех 5 площадках ---
    fun selectWaveMood(mood: WaveMood?) {
        waveMood = if (waveMood == mood) null else mood
        prefs.edit().putString("wave_mood_v1", waveMood?.id).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        scheduleTunedWaveLaunch()
    }

    fun selectWaveCharacter(character: WaveCharacter?) {
        waveCharacter = if (waveCharacter == character) null else character
        prefs.edit().putString("wave_char_v1", waveCharacter?.id).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        scheduleTunedWaveLaunch()
    }

    fun selectWaveLanguage(language: WaveLanguage?) {
        waveLanguage = if (waveLanguage == language) null else language
        prefs.edit().putString("wave_lang_v1", waveLanguage?.id).apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        scheduleTunedWaveLaunch()
    }

    fun toggleWaveAllPlatformsMix(enabled: Boolean = !waveAllPlatformsMix) {
        waveRetuneJob?.cancel()
        beginNewWaveGeneration()
        waveAllPlatformsMix = enabled
        prefs.edit().putBoolean("wave_all_platforms_v1", enabled).apply()
        if (!enabled && activeStationId == "smart:collection") {
            activeStationId = "user:onyourwave"
        }
        saveBackupToDownloadsAsync(showResultToast = false)
        relaunchActiveWave()
    }

    fun selectWaveSingleSource(source: MusicSource) {
        waveRetuneJob?.cancel()
        beginNewWaveGeneration()
        waveAllPlatformsMix = false
        prefs.edit().putBoolean("wave_all_platforms_v1", false).apply()
        smartWaveSeedTrack = null
        if (activeStationId == "smart:collection" || activeStationId.startsWith("smart:track:")) {
            activeStationId = "user:onyourwave"
        }
        MusicSourceRouter.resetSourceHealth()
        val sourceChanged = activeMusicSource != source
        if (sourceChanged) {
            activeMusicSource = source
            prefs.edit().putInt("music_source", source.id).apply()
            if (lastSearchQuery.isNotBlank()) {
                performSearch(lastSearchQuery)
            }
            val snapLikes = likedIdsSet.toSet()
            scope.launch {
                val fetched = MusicSourceRouter.fetchChart(source, oauthToken, snapLikes)
                if (fetched.isNotEmpty() && activeMusicSource == source) {
                    chartTracks.clear()
                    chartTracks.addAll(fetched)
                }
            }
        }
        saveBackupToDownloadsAsync(showResultToast = false)
        showToast("Волна: ${source.title}")
        startWaveStation(activeStationId.ifBlank { "user:onyourwave" })
    }

    fun resetWaveTuningAndLaunch() {
        waveMood = null
        waveCharacter = null
        waveLanguage = null
        prefs.edit()
            .remove("wave_mood_v1")
            .remove("wave_char_v1")
            .remove("wave_lang_v1")
            .apply()
        saveBackupToDownloadsAsync(showResultToast = false)
        scheduleTunedWaveLaunch(immediate = true)
    }

    private fun scheduleTunedWaveLaunch(immediate: Boolean = false) {
        waveRetuneJob?.cancel()
        waveRetuneJob = scope.launch {
            if (!immediate) delay(200L)
            relaunchActiveWave()
        }
    }

    fun relaunchActiveWave() {
        val seedTrack = smartWaveSeedTrack
        val target = resolveWaveRelaunchStation(waveAllPlatformsMix, activeStationId)
        when {
            target == "smart:collection" -> startWaveByCollection()
            target.startsWith("smart:track:") && seedTrack != null -> startWaveByTrack(seedTrack)
            else -> {
                activeStationId = if (target.startsWith("smart:track:")) "user:onyourwave" else target
                startWaveStation(activeStationId)
            }
        }
    }

    fun startWaveStation(stationId: String, titleOverride: String? = null) {
        waveRetuneJob?.cancel()
        val gen = beginNewWaveGeneration()
        waveAllPlatformsMix = false
        prefs.edit().putBoolean("wave_all_platforms_v1", false).apply()
        smartWaveSeedTrack = null
        activeStationId = stationId
        isWaveActive = true
        waveBatchId = ""
        waveLastTrackId = ""
        val src = activeMusicSource
        val tuning = currentWaveTuning()
        val tunedSummary = if (hasActiveWaveAxes(tuning)) tuning.summaryChipLabel(allPlatforms = false) else null
        val stationName = titleOverride
            ?: YandexMusicApi.defaultStations.firstOrNull { it.id == stationId }?.title
            ?: "Моя волна"
        val baseTitle = when {
            stationId == "user:onyourwave" && titleOverride == null -> tuning.summaryChipLabel(allPlatforms = false)
            tunedSummary != null -> "$stationName • $tunedSummary"
            else -> stationName
        }
        val stTitle = if (src != MusicSource.YANDEX) "$baseTitle • ${src.shortBadge}" else baseTitle
        activeSourceTitle = stTitle
        activeChipLabel = stTitle

        isLoadingTrack = true
        val snapLikes = likedIdsSet.toSet()
        val snapLikedTracks = likedTracks.toList()
        val snapExclude = (playQueue.takeLast(16).map { it.id } + recentTracks.take(16).map { it.id }).toSet()
        val seed = currentTrack
        activeWaveLaunchJob = scope.launch {
            try {
                val res = MusicSourceRouter.fetchWaveOrRadio(
                    source = src,
                    stationId = stationId,
                    seedTrack = seed,
                    yandexToken = oauthToken,
                    likedIds = snapLikes,
                    queueLastTrackId = seed?.id.orEmpty(),
                    likedTracks = snapLikedTracks,
                    excludeIds = snapExclude,
                    tuning = tuning
                )
                if (gen != waveGeneration) return@launch
                if (res.tracks.isNotEmpty()) {
                    waveBatchId = res.batchId
                    waveLastTrackId = res.lastTrackId
                    playTrackFromList(res.tracks, 0, sourceTitle = stTitle, chipLabel = stTitle, keepWaveFlag = true)
                    if (src == MusicSource.YANDEX && userProfile.isAuthorized) {
                        scope.launch(Dispatchers.IO) {
                            YandexMusicApi.sendRotorFeedback(
                                token = oauthToken,
                                stationId = stationId,
                                feedbackType = "radioStarted",
                                batchId = res.batchId
                            )
                        }
                    }
                } else if (!userProfile.isAuthorized) {
                    playTrackFromList(demoTracks, 0, sourceTitle = stTitle, chipLabel = stTitle, keepWaveFlag = true)
                    showToast("Не удалось подключиться — включён демо-поток")
                } else {
                    showToast("Не удалось запустить поток")
                }
            } finally {
                if (gen == waveGeneration) {
                    isLoadingTrack = false
                }
            }
        }
    }

    private var smartWaveSeedTrack: TrackItem? = null

    fun startWaveByTrack(track: TrackItem) {
        if (track.isDemo) {
            startWaveStation("user:onyourwave", "Волна по треку «${track.title}»")
            return
        }
        waveRetuneJob?.cancel()
        val gen = beginNewWaveGeneration()
        smartWaveSeedTrack = track
        activeStationId = "smart:track:${track.id}"
        isWaveActive = true
        waveBatchId = ""
        waveLastTrackId = track.id
        val tuning = currentWaveTuning()
        val chipLbl = if (hasActiveWaveAxes(tuning)) "По треку • ${tuning.summaryChipLabel()}" else "По треку"
        val stTitle = if (hasActiveWaveAxes(tuning)) "Волна: ${track.title} • ${tuning.summaryChipLabel()}" else "Волна: ${track.title}"
        activeSourceTitle = stTitle
        activeChipLabel = chipLbl
        isLoadingTrack = true
        showToast("Подбираем волну по «${track.title}»...")

        val snapLikes = likedIdsSet.toSet()
        val snapLikedTracks = likedTracks.toList()
        activeWaveLaunchJob = scope.launch {
            try {
                val recs = MusicSourceRouter.buildSmartTrackWave(
                    seedTrack = track,
                    yandexToken = oauthToken,
                    likedIds = snapLikes,
                    likedTracks = snapLikedTracks,
                    tuning = tuning
                )
                if (gen != waveGeneration) return@launch
                if (recs.isNotEmpty()) {
                    val startWithRecs = listOf(track) + recs
                    val startIdx = if (currentTrack?.id == track.id && startWithRecs.size > 1) 1 else 0
                    playTrackFromList(
                        startWithRecs,
                        startIdx,
                        sourceTitle = stTitle,
                        chipLabel = chipLbl,
                        keepWaveFlag = true
                    )
                } else {
                    startWaveStation("user:onyourwave", stTitle)
                }
            } finally {
                if (gen == waveGeneration) {
                    isLoadingTrack = false
                }
            }
        }
    }

    fun startWaveByCollection() {
        waveRetuneJob?.cancel()
        val gen = beginNewWaveGeneration()
        smartWaveSeedTrack = null
        waveAllPlatformsMix = true
        prefs.edit().putBoolean("wave_all_platforms_v1", true).apply()
        activeStationId = "smart:collection"
        isWaveActive = true
        waveBatchId = ""
        waveLastTrackId = ""
        val tuning = currentWaveTuning()
        val chipLbl = tuning.summaryChipLabel(allPlatforms = true)
        activeSourceTitle = "Микс 5 площадок • $chipLbl"
        activeChipLabel = chipLbl
        isLoadingTrack = true
        showToast("Подбираем волну: $chipLbl...")

        val snapLikesList = likedTracks.toList()
        val snapPlaylistTracks = userPlaylists.flatMap { it.tracks }
        val snapHistory = listeningHistory.map { it.track }
        val snapLikesSet = likedIdsSet.toSet()

        activeWaveLaunchJob = scope.launch {
            try {
                val smartTracks = MusicSourceRouter.buildPersonalizedCollectionWave(
                    likedTracks = snapLikesList,
                    playlistTracks = snapPlaylistTracks,
                    historyTracks = snapHistory,
                    yandexToken = oauthToken,
                    likedIds = snapLikesSet,
                    tuning = tuning
                )
                if (gen != waveGeneration) return@launch
                if (smartTracks.isNotEmpty()) {
                    playTrackFromList(
                        smartTracks,
                        0,
                        sourceTitle = "Микс 5 площадок • $chipLbl",
                        chipLabel = chipLbl,
                        keepWaveFlag = true
                    )
                } else if (snapLikesList.isNotEmpty()) {
                    playTrackFromList(
                        snapLikesList.shuffled(),
                        0,
                        sourceTitle = "Микс 5 площадок • $chipLbl",
                        chipLabel = chipLbl,
                        keepWaveFlag = true
                    )
                } else {
                    startWaveStation("user:onyourwave", "Моя волна")
                }
            } finally {
                if (gen == waveGeneration) {
                    isLoadingTrack = false
                }
            }
        }
    }

    fun resetToDefaultWave() {
        waveAllPlatformsMix = false
        prefs.edit().putBoolean("wave_all_platforms_v1", false).apply()
        resetWaveTuningAndLaunch()
    }

    fun toggleLikeTrack(target: TrackItem) {
        val newLiked = !target.liked
        val pureId = target.id.substringBefore(":")
        val nowMs = max(
            System.currentTimeMillis(),
            (likedTracks.firstOrNull()?.likedAtMs ?: 0L) + 1000L
        )
        if (newLiked) likedIdsSet.add(pureId) else likedIdsSet.remove(pureId)

        // Захватываем якоря Яндекса ДО вставки нового трека в начало списка
        val anchorsBeforeInsert = captureCurrentYandexAnchors()

        val updated = target.copy(liked = newLiked, likedAtMs = if (newLiked) nowMs else 0L)
        playQueue.forEachIndexed { idx, item ->
            if (item.id == target.id) playQueue[idx] = updated.copy(queueUid = item.queueUid)
        }
        chartTracks.forEachIndexed { idx, item ->
            if (item.id == target.id) chartTracks[idx] = updated
        }
        searchResults.forEachIndexed { idx, item ->
            if (item.id == target.id) searchResults[idx] = updated
        }
        dynamicBrowseTracks.forEachIndexed { idx, item ->
            if (item.id == target.id) dynamicBrowseTracks[idx] = updated
        }

        val lIdx = likedTracks.indexOfFirst { it.id.substringBefore(":") == pureId }
        if (newLiked && lIdx < 0) {
            likedTracks.add(0, updated)
            totalLikedCount++
        } else if (!newLiked && lIdx >= 0) {
            likedTracks.removeAt(lIdx)
            totalLikedCount = max(0, totalLikedCount - 1)
        }
        likedListVersion++
        backfillMissingExternalAnchorsFromCurrentList()

        ZPlaybackService.notifyStateChanged(appContext, isPlaying = isPlaying, immediate = true)

        if (!target.isDemo && likedCustomOrderIds.isNotEmpty()) {
            val updatedOrder = updateCustomOrderOnLikeToggle(likedCustomOrderIds, updated, newLiked)
            likedCustomOrderIds.clear()
            likedCustomOrderIds.addAll(updatedOrder)
            saveLikedCustomOrderAsync()
        }

        if (!target.isDemo && target.source != MusicSource.YANDEX) {
            externalLikedRecords.removeAll { it.track.id == target.id }
            if (newLiked) {
                externalLikedRecords.add(0, ExternalLikeRecord(updated, nowMs, anchorsBeforeInsert))
            }
            saveExternalLikesAsync()
        } else if (!target.isDemo && target.source == MusicSource.YANDEX) {
            if (newLiked) {
                recentPendingYandexUnlikes.remove(pureId)
                recentPendingYandexLikes[pureId] = updated
            } else {
                recentPendingYandexLikes.remove(pureId)
                recentPendingYandexUnlikes[pureId] = System.currentTimeMillis()
            }
            saveBackupToDownloadsAsync(showResultToast = false)
        }

        if (userProfile.isAuthorized && !target.isDemo) {
            if (target.source == MusicSource.YANDEX) {
                val stId = activeStationId
                val bId = waveBatchId
                val waveOn = isWaveActive
                scope.launch(Dispatchers.IO) {
                    YandexMusicApi.setTrackLiked(oauthToken, userProfile.uid, target.id, newLiked)
                    if (waveOn) {
                        YandexMusicApi.sendRotorFeedback(
                            token = oauthToken,
                            stationId = stId,
                            feedbackType = if (newLiked) "like" else "unlike",
                            trackId = target.id,
                            batchId = bId
                        )
                    }
                }
            }
            saveLibrarySnapshotAsync()
        }
        showToast(if (newLiked) "Добавлено в «Мне нравится»" else "Убрано из «Мне нравится»")
        if (newLiked && autoDownloadFavorites && !target.isDemo && !isTrackDownloaded(target.id)) {
            val pid = pureTrackId(target.id)
            if (!downloadingTrackIds.contains(pid)) {
                downloadingTrackIds = downloadingTrackIds + pid
                scope.launch(Dispatchers.IO) {
                    val ok = downloadSingleTrackInternal(updated)
                    withContext(Dispatchers.Main) {
                        downloadingTrackIds = downloadingTrackIds - pid
                        refreshDownloadedIndex()
                        if (ok) showToast("Скачано офлайн: ${updated.title}")
                    }
                }
            }
        }
    }

    fun toggleLikeCurrent() {
        currentTrack?.let { toggleLikeTrack(it) }
    }

    fun dislikeTrack(target: TrackItem) {
        if (!target.isDemo) {
            dislikedTrackIdsSet.add(target.id)
            dislikedTrackIdsSet.add(target.id.substringBefore(":"))
            val mainArt = target.artist.substringBefore(",").trim().lowercase()
            if (mainArt.length >= 2) sessionSkippedArtists.add(mainArt)
            val trimmedDislikes = dislikedTrackIdsSet.take(400).toSet()
            prefs.edit().putStringSet("disliked_track_ids_v1", trimmedDislikes).apply()
            saveBackupToDownloadsAsync(showResultToast = false)
        }
        if (userProfile.isAuthorized && !target.isDemo && isWaveActive) {
            val stId = activeStationId
            val bId = waveBatchId
            val playedSec = _positionMsFlow.value / 1000f
            scope.launch(Dispatchers.IO) {
                YandexMusicApi.sendRotorFeedback(oauthToken, stId, "dislike", target.id, bId, playedSec)
            }
        }
        val idx = playQueue.indexOfFirst { it.id == target.id }
        if (idx >= 0) {
            removeFromQueue(idx, showFeedback = false)
        } else {
            playNext()
        }
        ZPlaybackService.notifyStateChanged(appContext, isPlaying = isPlaying, immediate = true)
        showToast("Больше не будем рекомендовать «${target.title}»")
    }

    fun dislikeCurrent() {
        currentTrack?.let { dislikeTrack(it) } ?: playNext()
    }

    fun reloadCurrentStream() {
        val idx = currentIndex
        if (idx in playQueue.indices) {
            val tr = playQueue[idx]
            YandexMusicApi.invalidateCachedStreamUrl(tr.id)
            scope.launch(Dispatchers.IO) {
                try { streamCache.removeResource(streamCacheKeyFor(tr.id)) } catch (_: Exception) {}
                withContext(Dispatchers.Main) {
                    playQueueIndex(idx)
                    showToast("Перезагружаем аудиопоток...")
                }
            }
        }
    }

    // --- Воспроизведение через единый ExoPlayer + SimpleCache + Gapless ---
    fun playTrackFromList(
        list: List<TrackItem>,
        index: Int,
        sourceTitle: String = "Плейлист «Мне нравится»",
        chipLabel: String = "Мне нравится",
        keepWaveFlag: Boolean = false,
        toggleIfSameTrack: Boolean = true
    ) {
        runOnMain {
            if (list.isEmpty() || index !in list.indices) return@runOnMain
            val target = list[index]
            val cur = currentTrack
            if (cur != null && (cur.id == target.id || pureTrackId(cur.id) == pureTrackId(target.id))) {
                if (toggleIfSameTrack) {
                    togglePlayPause()
                } else if (!isPlaying) {
                    resume()
                }
                return@runOnMain
            }
            if (!keepWaveFlag) {
                waveRetuneJob?.cancel()
                beginNewWaveGeneration()
            }
            prefetchJob?.cancel()
            autoAlignLyricsJob?.cancel()
            errorRecoveryJob?.cancel()
            isWaveActive = keepWaveFlag
            activeSourceTitle = sourceTitle
            activeChipLabel = chipLabel
            playQueue.clear()
            playQueue.addAll(list.map { stampQueueUid(it) })
            playBackStack.clear()
            queueVersion++
            playQueueIndex(index)
        }
    }

    private fun isHlsStreamUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains(".m3u8") || low.contains("/hls/") || low.contains("playlist.m3u8") || low.contains("soundcloud.cloud/")
    }

    private fun buildMediaItemForTrack(
        track: TrackItem,
        directUrlOrNull: String?,
        quality: StreamQuality = streamQuality
    ): MediaItem? {
        val offlineFile = offlineFileFor(track.id).takeIf { it.exists() && it.length() > 16 * 1024L }
        return if (offlineFile != null) {
            MediaItem.Builder()
                .setUri(Uri.fromFile(offlineFile))
                .setTag(track.id)
                .build()
        } else if (!directUrlOrNull.isNullOrBlank()) {
            val builder = MediaItem.Builder()
                .setUri(directUrlOrNull)
                .setTag(track.id)
            val isLocalUri = directUrlOrNull.startsWith("content://", ignoreCase = true) ||
                directUrlOrNull.startsWith("file://", ignoreCase = true)
            if (isLocalUri) {
                // Локальные файлы телефона играют напрямую без дублирования в SimpleCache
            } else if (isHlsStreamUrl(directUrlOrNull)) {
                // HLS (SoundCloud AAC 160k и др.): обязательно APPLICATION_M3U8 и без единого customCacheKey!
                builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            } else {
                builder.setCustomCacheKey(streamCacheKeyFor(track.id, quality))
            }
            builder.build()
        } else null
    }

    fun playQueueIndex(
        index: Int,
        @Suppress("UNUSED_PARAMETER") isNaturalCrossfade: Boolean = false,
        startPositionMs: Long = 0L,
        preserveRetryState: Boolean = false,
        forceFallbackSource: Boolean = false,
        fromBackStack: Boolean = false
    ) {
        runOnMain {
            if (index !in playQueue.indices) return@runOnMain
            pausedByHeadsetDisconnectAtMs = 0L
            pausedByTransientFocusLoss = false
            cancelActiveCrossfade(stopStandby = true)
            volumeFadeJob?.cancel()
            errorRecoveryJob?.cancel()
            if (!preserveRetryState) {
                retryCountForCurrentTrack = 0
                consecutiveErrorSkips = 0
            }

            val prevTrack = currentTrack
            val prevPlayedSec = _positionMsFlow.value / 1000f
            if (isWaveActive && prevTrack != null && !prevTrack.isDemo && prevTrack.id != playQueue[index].id) {
                if (prevPlayedSec in 1.8f..10.5f) {
                    val skippedArt = prevTrack.artist.substringBefore(",").trim().lowercase()
                    if (skippedArt.length >= 2) {
                        if (sessionSkippedArtists.size > 16) {
                            sessionSkippedArtists.firstOrNull()?.let { sessionSkippedArtists.remove(it) }
                        }
                        sessionSkippedArtists.add(skippedArt)
                    }
                }
                if (userProfile.isAuthorized && prevPlayedSec > 1.5f) {
                    val stId = activeStationId
                    val bId = waveBatchId
                    val fbType = if (prevPlayedSec >= (prevTrack.durationMs / 1000f) * 0.85f) "trackFinished" else "skip"
                    scope.launch(Dispatchers.IO) {
                        YandexMusicApi.sendRotorFeedback(oauthToken, stId, fbType, prevTrack.id, bId, prevPlayedSec)
                    }
                }
            }

            if (!fromBackStack && !preserveRetryState && currentIndex in playQueue.indices && currentIndex != index) {
                playBackStack.addLast(currentIndex)
                while (playBackStack.size > 64) {
                    playBackStack.removeFirst()
                }
            }
            currentIndex = index
            val track = playQueue[index]
            val myToken = ++playSessionToken
            val safeStartMs = startPositionMs.coerceAtLeast(0L)
            _positionMsFlow.value = safeStartMs
            _bpmPulseFlow.value = 0f
            beatSyncEngine.reset()
            durationMs = max(1000L, track.durationMs)
            // Сохраняем непрерывность анимации волны и кнопки Play при переключении треков без визуального стопа!
            isPlaying = true

            prefetchJob?.cancel()
            autoAlignLyricsJob?.cancel()
            playJob?.cancel()
            demoSynthJob?.cancel()
            demoSynthJob = null
            BypassChunkedDataSource.bumpPrewarmGeneration()

            if (!isNaturalCrossfade && !preserveRetryState && prevTrack != null && prevTrack.id != track.id) {
                exoPlayer.pause()
            }

            if (track.isDemo) {
                if (!preserveRetryState) {
                    recordRecentTrack(track)
                    refreshCoverAndLyrics(track)
                }
                exoPlayer.stop()
                startDemoSynthPlayback(track)
                return@runOnMain
            }

            val qual = streamQuality
            val knownOffline = isTrackDownloaded(track.id)
            val preResolvedUrl = if (!knownOffline && !preserveRetryState && !forceFallbackSource) {
                MusicSourceRouter.peekCachedStreamUrl(track, qual)
            } else null

            if (!preserveRetryState) {
                recordRecentTrack(track)
                refreshCoverAndLyrics(track)
            }

            isLoadingTrack = !knownOffline && preResolvedUrl == null

            val nowMs = System.currentTimeMillis()
            val prevSwitchAtMs = lastTrackSwitchAtMs
            lastTrackSwitchAtMs = nowMs

            playJob = scope.launch {
                val debounceMs = computeSkipDebounceMs(nowMs, prevSwitchAtMs, knownOffline || preResolvedUrl != null)
                if (debounceMs > 0L) delay(debounceMs)
                if (playSessionToken != myToken) return@launch

                val offlineFile = withContext(Dispatchers.IO) {
                    offlineFileFor(track.id).takeIf { it.exists() && it.length() > 16 * 1024L }?.also { f ->
                        Id3TagAndAudioEditor.healCorruptedNonMpegOfflineFile(f)
                    }
                }
                if (playSessionToken != myToken) return@launch

                if (offlineFile != null) {
                    isLoadingTrack = false
                } else if (!preResolvedUrl.isNullOrBlank()) {
                    BypassChunkedDataSource.prewarmUrlAsync(preResolvedUrl)
                }

                var directUrl = if (offlineFile != null) null
                else preResolvedUrl ?: MusicSourceRouter.resolveStreamUrlWithFallback(
                    track = track,
                    quality = qual,
                    yandexToken = oauthToken,
                    forceFallback = forceFallbackSource
                )
                if (playSessionToken != myToken) return@launch

                // Если в фоне кратковременно моргнула сеть — 1 быстрый повтор запроса URL (включая умный Fallback!)
                if (offlineFile == null && directUrl.isNullOrBlank()) {
                    delay(220L)
                    if (playSessionToken != myToken) return@launch
                    MusicSourceRouter.invalidateCachedStreamUrl(track.id)
                    directUrl = MusicSourceRouter.resolveStreamUrlWithFallback(
                        track = track,
                        quality = qual,
                        yandexToken = oauthToken,
                        forceFallback = true
                    )
                    if (playSessionToken != myToken) return@launch
                }

                val mediaItem = buildMediaItemForTrack(track, directUrl, qual)
                if (mediaItem == null) {
                    DpiBypass.lastPlaybackDebug = "NO_URL [${track.source.shortBadge}] ${track.title.take(24)}"
                    isLoadingTrack = false
                    if (consecutiveErrorSkips < 4 && playQueue.size > 1) {
                        consecutiveErrorSkips++
                        showToast("Поток недоступен, переключаем...")
                        delay(450L)
                        if (playSessionToken == myToken) playNext()
                    } else {
                        consecutiveErrorSkips = 0
                        showToast("Не удалось загрузить аудиопоток")
                    }
                    return@launch
                }

                val urlHost = directUrl?.let { u -> try { java.net.URI(u).host } catch (_: Exception) { "" } }.orEmpty()
                val isHls = !directUrl.isNullOrBlank() && isHlsStreamUrl(directUrl)
                DpiBypass.lastPlaybackDebug = "PLAY [${track.source.shortBadge}] ${if (isHls) "HLS" else "PROG"} $urlHost"

                requestAudioFocusIfNeeded()
                exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                applyLoudnessNormalizationForTrack(track)
                if (isHls) {
                    val hlsSource = hlsMediaSourceFactory.createMediaSource(mediaItem)
                    if (safeStartMs > 1500L) {
                        exoPlayer.setMediaSource(hlsSource, safeStartMs)
                    } else {
                        exoPlayer.setMediaSource(hlsSource)
                    }
                } else if (safeStartMs > 1500L) {
                    exoPlayer.setMediaItem(mediaItem, safeStartMs)
                } else {
                    exoPlayer.setMediaItem(mediaItem)
                }
                exoPlayer.prepare()
                exoPlayer.play()

                if (!preserveRetryState && isWaveActive && userProfile.isAuthorized) {
                    val stId = activeStationId
                    val bId = waveBatchId
                    scope.launch(Dispatchers.IO) {
                        YandexMusicApi.sendRotorFeedback(oauthToken, stId, "trackStarted", track.id, bId)
                    }
                }

                if (isWaveActive && index >= playQueue.size - 6) {
                    delay(400L)
                    if (playSessionToken == myToken) {
                        appendMoreWaveTracksInBackground()
                    }
                }
            }
        }
    }

    private suspend fun fetchNextWaveBatchForActiveStation(
        stId: String,
        src: MusicSource,
        seed: TrackItem?,
        snapLikes: Set<String>,
        lastTid: String
    ): com.zmusic.mobile.model.WaveFetchResult {
        val queuedIds = playQueue.map { it.id }.toSet()
        val tuning = currentWaveTuning()
        return when {
            stId == "smart:collection" -> {
                val tracks = MusicSourceRouter.buildPersonalizedCollectionWave(
                    likedTracks = likedTracks.toList(),
                    playlistTracks = userPlaylists.flatMap { it.tracks },
                    historyTracks = listeningHistory.map { it.track },
                    yandexToken = oauthToken,
                    likedIds = snapLikes,
                    excludeIds = queuedIds,
                    tuning = tuning,
                    perSourceTimeoutMs = 4200L
                )
                com.zmusic.mobile.model.WaveFetchResult(tracks = tracks, lastTrackId = tracks.lastOrNull()?.id.orEmpty())
            }
            stId.startsWith("smart:track:") -> {
                val targetSeed = smartWaveSeedTrack ?: seed
                val tracks = if (targetSeed != null) {
                    MusicSourceRouter.buildSmartTrackWave(
                        seedTrack = targetSeed,
                        yandexToken = oauthToken,
                        likedIds = snapLikes,
                        excludeIds = queuedIds,
                        likedTracks = likedTracks.toList(),
                        tuning = tuning,
                        perSourceTimeoutMs = 4200L
                    )
                } else emptyList()
                com.zmusic.mobile.model.WaveFetchResult(tracks = tracks, lastTrackId = tracks.lastOrNull()?.id.orEmpty())
            }
            else -> MusicSourceRouter.fetchWaveOrRadio(
                source = src,
                stationId = stId,
                seedTrack = seed,
                yandexToken = oauthToken,
                likedIds = snapLikes,
                queueLastTrackId = lastTid,
                likedTracks = likedTracks.toList(),
                excludeIds = queuedIds,
                tuning = tuning,
                perSourceTimeoutMs = 4200L
            )
        }
    }

    private fun appendMoreWaveTracksInBackground() {
        if (isAppendingWave) return
        isAppendingWave = true
        val gen = waveGeneration
        val snapLikes = likedIdsSet.toSet()
        val stId = activeStationId
        val lastTid = waveLastTrackId
        val src = activeMusicSource
        val seed = currentTrack
        appendWaveJob = scope.launch {
            try {
                val more = fetchNextWaveBatchForActiveStation(stId, src, seed, snapLikes, lastTid)
                if (gen != waveGeneration) return@launch
                if (more.tracks.isNotEmpty()) {
                    if (more.batchId.isNotBlank()) waveBatchId = more.batchId
                    if (more.lastTrackId.isNotBlank()) waveLastTrackId = more.lastTrackId
                    more.tracks.forEach { cand ->
                        if (playQueue.none { it.id == cand.id }) {
                            playQueue.add(stampQueueUid(cand))
                        }
                    }
                    // Не даём очереди расти бесконечно в длинных сессиях «Моей волны» (экономим ОЗУ)
                    if (playQueue.size > 240 && currentIndex > 60) {
                        val dropCount = (currentIndex - 20).coerceAtMost(playQueue.size - 80)
                        if (dropCount > 0) {
                            repeat(dropCount) { playQueue.removeAt(0) }
                            currentIndex = (currentIndex - dropCount).coerceIn(0, playQueue.lastIndex)
                            val shifted = playBackStack.mapNotNull { prev ->
                                val adj = prev - dropCount
                                adj.takeIf { it in playQueue.indices }
                            }
                            playBackStack.clear()
                            playBackStack.addAll(shifted)
                            queueVersion++
                        }
                    }
                    prefetchNeighbors(currentIndex)
                }
            } catch (_: Throwable) {
                // Сетевые и JSON-сбои догрузки волны никогда не должны крашить приложение
            } finally {
                if (gen == waveGeneration) {
                    isAppendingWave = false
                }
            }
        }
    }

    /**
     * Предзагрузка обложек, прямых CDN-ссылок, прогрев первых 96 КБ в SimpleCache
     * + постановка следующего трека в Gapless-очередь ExoPlayer (#1)!
     */
    private fun prefetchNeighbors(index: Int, prewarmAudio: Boolean = true) {
        if (playQueue.isEmpty() || index !in playQueue.indices) return
        val expectedCurrentId = playQueue[index].id
        val nextIdx = (index + 1) % playQueue.size
        val gaplessCandidate = if (gaplessEnabled && crossfadeSec < 0.5f && !shuffleEnabled && repeatMode != RepeatMode.ONE && !sleepAfterTrack &&
            (index + 1 in playQueue.indices || (repeatMode == RepeatMode.ALL && playQueue.size > 1))
        ) {
            playQueue.getOrNull(nextIdx)?.takeIf { !it.isDemo && it.id != expectedCurrentId }
        } else null

        val targetsCover = listOfNotNull(
            playQueue.getOrNull(index + 1),
            playQueue.getOrNull(index - 1),
            playQueue.getOrNull(index + 2)
        ).filter { !it.isDemo }

        val targetsUrl = (listOfNotNull(
            gaplessCandidate,
            playQueue.getOrNull(index + 1),
            playQueue.getOrNull(index + 2),
            playQueue.getOrNull(index - 1),
            playQueue.getOrNull(index + 3)
        )).filter { !it.isDemo }.distinctBy { it.id }

        val prewarmTargets = listOfNotNull(
            playQueue.getOrNull(index + 1),
            playQueue.getOrNull(index + 2)
        ).filter { !it.isDemo }

        val tokenSnap = oauthToken
        val qual = streamQuality
        val nextLyricsTrack = playQueue.getOrNull(index + 1)?.takeIf { !it.isDemo }

        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            // Даём активному треку 550 мс форы на заполнение начального аудиобуфера без конкуренции за сокеты
            delay(550L)
            if (!isActive) return@launch

            val hasPlayableRemote = tokenSnap.isNotBlank() || targetsUrl.any { it.source != MusicSource.YANDEX }
            val resolvedMap = HashMap<String, String>()
            val prewarmIdSet = prewarmTargets.map { it.id }.toHashSet()

            // Обложки и резолв ссылок соседей выполняем ПАРАЛЛЕЛЬНО (обложки больше не тормозят прогрев звука!)
            coroutineScope {
                targetsCover.forEach { tr ->
                    launch {
                        if (tr.coverUrl.isNotBlank() && YandexMusicApi.getCachedImage(tr.coverUrl) == null) {
                            YandexMusicApi.loadCoverImage(tr.coverUrl)
                        }
                    }
                }
                if (hasPlayableRemote || targetsUrl.any { offlineFileFor(it.id).exists() }) {
                    targetsUrl.forEach { tr ->
                        launch {
                            if (!offlineFileFor(tr.id).exists() && (tokenSnap.isNotBlank() || tr.source != MusicSource.YANDEX)) {
                                // Прогреваем байты звука сразу только для ближайших 2 треков (+1, +2), остальные — только URL
                                val shouldWarmBytes = prewarmAudio && tr.id in prewarmIdSet
                                val url = MusicSourceRouter.resolveStreamUrlWithFallback(
                                    track = tr,
                                    quality = qual,
                                    yandexToken = tokenSnap,
                                    prewarm = shouldWarmBytes
                                )
                                if (!url.isNullOrBlank()) {
                                    synchronized(resolvedMap) { resolvedMap[tr.id] = url }
                                }
                            }
                        }
                    }
                }
                // Тихий прогрев текста следующего трека: караоке открывается за 0 мс!
                nextLyricsTrack?.let { nextTrack ->
                    launch {
                        try {
                            YandexMusicApi.prefetchLyrics(nextTrack, tokenSnap)
                        } catch (_: Exception) {}
                    }
                }
            }

            if (!hasPlayableRemote && targetsUrl.none { offlineFileFor(it.id).exists() }) return@launch

            // Постановка следующего MediaItem в очередь ExoPlayer для идеального 0.00 мс Gapless-перехода (#1)
            if (gaplessCandidate != null && isActive) {
                val candUrl = synchronized(resolvedMap) { resolvedMap[gaplessCandidate.id] }
                    ?: MusicSourceRouter.peekCachedStreamUrl(gaplessCandidate, qual)
                val nextItem = buildMediaItemForTrack(gaplessCandidate, candUrl, qual)
                if (nextItem != null) {
                    withContext(Dispatchers.Main) {
                        if (currentTrack?.id == expectedCurrentId && currentTrack?.isDemo != true && gaplessEnabled && !shuffleEnabled && repeatMode != RepeatMode.ONE) {
                            val currentTag = if (exoPlayer.mediaItemCount > 1) {
                                exoPlayer.getMediaItemAt(1).localConfiguration?.tag as? String
                            } else null
                            if (currentTag != gaplessCandidate.id) {
                                if (exoPlayer.mediaItemCount > 1) {
                                    exoPlayer.replaceMediaItems(1, exoPlayer.mediaItemCount, listOf(nextItem))
                                } else if (exoPlayer.mediaItemCount == 1) {
                                    exoPlayer.addMediaItem(nextItem)
                                }
                            }
                        }
                    }
                }
            }

            if (!prewarmAudio || !isActive || !hasPlayableRemote) return@launch
            delay(300L)

            for (tr in prewarmTargets) {
                if (!isActive) return@launch
                if (offlineFileFor(tr.id).exists()) continue
                val cacheKey = streamCacheKeyFor(tr.id, qual)
                val alreadyCached = try {
                    streamCache.getCachedBytes(cacheKey, 0L, HEAD_PREWARM_BYTES)
                } catch (_: Exception) {
                    0L
                }
                if (alreadyCached >= MIN_INSTANT_CACHE_BYTES) continue

                val url = synchronized(resolvedMap) { resolvedMap[tr.id] }
                    ?: MusicSourceRouter.peekCachedStreamUrl(tr, qual)
                    ?: continue

                // Мгновенный RAM-прогрев для SoundCloud HLS (.m3u8 + init.mp4 + 48 КБ data000.m4s) и YouTube!
                if (BypassChunkedDataSource.shouldIntercept(Uri.parse(url))) {
                    BypassChunkedDataSource.prewarmUrlAsync(url)
                    continue
                }
                if (isHlsStreamUrl(url)) continue

                try {
                    val spec = DataSpec.Builder()
                        .setUri(Uri.parse(url))
                        .setKey(cacheKey)
                        .setPosition(0L)
                        .setLength(HEAD_PREWARM_BYTES)
                        .build()
                    val writer = CacheWriter(
                        cacheDataSourceFactory.createDataSource(),
                        spec,
                        ByteArray(16 * 1024),
                        CacheWriter.ProgressListener { _, _, _ ->
                            if (!isActive) throw kotlinx.coroutines.CancellationException()
                        }
                    )
                    writer.cache()
                } catch (_: Exception) {}
            }
        }
    }

    private fun startDemoSynthPlayback(track: TrackItem) {
        isLoadingTrack = false
        isPlaying = true
        startProgressTicker()
        ZPlaybackService.notifyStateChanged(appContext, isPlaying = true)
        val sampleRate = 22050
        val baseFreq = track.demoFreqHz
        demoSynthJob = scope.launch(Dispatchers.Default) {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)
            val audioTrack = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Exception) {
                null
            }
            audioTrack?.play()
            val chunk = ShortArray(1024)
            var phase1 = 0.0
            var phase2 = 0.0
            var subPhase = 0.0
            val chordRatios = doubleArrayOf(1.0, 1.1892, 1.4983, 1.3348)
            var localPosMs = _positionMsFlow.value
            try {
                while (isActive) {
                    if (!isPlaying) {
                        delay(60L)
                        localPosMs = _positionMsFlow.value
                        continue
                    }
                    val posSec = localPosMs / 1000.0
                    val bar = ((posSec * playbackSpeed * 0.5).toInt()) % chordRatios.size
                    val freq = baseFreq * chordRatios[bar] * playbackSpeed
                    val beatEnv = (1.0 - ((posSec * 2.0 * playbackSpeed) % 1.0)).coerceIn(0.0, 1.0)
                    if (bpmPulseEnabled) {
                        val v = (beatEnv * beatEnv * 0.85).toFloat()
                        _bpmPulseFlow.value = v
                        beatSyncEngine.injectSyntheticBeat(v, android.os.SystemClock.elapsedRealtime())
                    }
                    for (i in chunk.indices) {
                        phase1 += (2.0 * PI * freq) / sampleRate
                        phase2 += (2.0 * PI * freq * 1.5) / sampleRate
                        subPhase += (2.0 * PI * (baseFreq * 0.5 * playbackSpeed)) / sampleRate
                        val pad = sin(phase1) * 0.42 + sin(phase2) * 0.20
                        val pulse = sin(subPhase) * (0.30 * beatEnv * beatEnv)
                        chunk[i] = ((pad + pulse) * 6800.0).toInt().coerceIn(-32000, 32000).toShort()
                    }
                    audioTrack?.write(chunk, 0, chunk.size)
                    val advMs = ((chunk.size * 1000L) / sampleRate * playbackSpeed).toLong().coerceAtLeast(10L)
                    localPosMs += advMs
                    _positionMsFlow.value = localPosMs
                    if (localPosMs >= durationMs) {
                        withContext(Dispatchers.Main) { onTrackNaturallyCompleted() }
                        break
                    }
                }
            } finally {
                try {
                    audioTrack?.stop()
                    audioTrack?.release()
                } catch (_: Exception) {}
            }
        }
    }

    private fun onTrackNaturallyCompleted() {
        val finishedTrack = currentTrack
        if (isWaveActive && userProfile.isAuthorized && finishedTrack != null && !finishedTrack.isDemo) {
            val stId = activeStationId
            val bId = waveBatchId
            val sec = max(1f, durationMs / 1000f)
            scope.launch(Dispatchers.IO) {
                YandexMusicApi.sendRotorFeedback(oauthToken, stId, "trackFinished", finishedTrack.id, bId, sec)
            }
        }
        if (sleepAfterTrack) {
            sleepAfterTrack = false
            pause(instant = true)
            showToast("Пауза после трека")
            return
        }
        if (repeatMode == RepeatMode.ONE) {
            seekToFraction(0f)
            resume()
            return
        }
        // RepeatMode.OFF на последнем треке (без shuffle и без бесконечной волны): остановка, а не зацикливание.
        if (repeatMode == RepeatMode.OFF && !shuffleEnabled && !isWaveActive &&
            currentIndex >= playQueue.lastIndex
        ) {
            pause(instant = true)
            seekToFraction(0f)
            showToast("Конец очереди")
            return
        }
        playNext()
    }

    fun togglePlayPause() {
        runOnMain {
            if (currentTrack == null && playQueue.isNotEmpty()) {
                playQueueIndex(0)
                return@runOnMain
            }
            if (isPlaying) pause(instant = false) else resume()
        }
    }

    /**
     * Плавная пауза с настраиваемым Fade-Out (#4): UI реагирует мгновенно, а звук мягко затухает за `playPauseFadeMs`!
     */
    fun pause(instant: Boolean = false, fromTransientFocus: Boolean = false) {
        runOnMain {
            // Отменяем незавершённую загрузку трека и активный кроссфейд
            playJob?.cancel()
            errorRecoveryJob?.cancel()
            cancelActiveCrossfade(stopStandby = true)
            playSessionToken++
            val fadeToken = playSessionToken
            isLoadingTrack = false
            volumeFadeJob?.cancel()
            if (!fromTransientFocus) {
                pausedByTransientFocusLoss = false
            }
            val cur = currentTrack
            if (cur != null && !cur.isDemo) {
                val loadedTag = exoPlayer.currentMediaItem?.localConfiguration?.tag as? String
                if (loadedTag != null && loadedTag != cur.id) {
                    // В плеере остался MediaItem предыдущего трека — сбрасываем, resume() пересоберёт нужный.
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                }
            }
            isPlaying = false
            _bpmPulseFlow.value = 0f
            beatSyncEngine.reset()
            stopProgressTicker()
            ZPlaybackService.notifyStateChanged(appContext, isPlaying = false, immediate = true)

            val fadeMs = playPauseFadeMs
            if (!instant && fadeMs >= 30 && currentTrack?.isDemo != true && exoPlayer.isPlaying) {
                val startVol = exoPlayer.volume.coerceAtLeast(0.02f)
                val steps = (fadeMs / 18).coerceIn(3, 45)
                val stepDelay = max(12L, (fadeMs / steps).toLong())
                volumeFadeJob = scope.launch {
                    for (s in 1..steps) {
                        if (isPlaying || playSessionToken != fadeToken) return@launch
                        val frac = 1f - (s.toFloat() / steps.toFloat())
                        exoPlayer.volume = (startVol * frac).coerceAtLeast(0.01f)
                        delay(stepDelay)
                    }
                    if (!isPlaying && playSessionToken == fadeToken) {
                        exoPlayer.pause()
                        exoPlayer.volume = computeTargetPlayerVolume()
                        if (!fromTransientFocus) {
                            abandonAudioFocus()
                        }
                    }
                }
            } else {
                exoPlayer.pause()
                exoPlayer.volume = computeTargetPlayerVolume()
                if (!fromTransientFocus) {
                    abandonAudioFocus()
                }
            }
        }
    }

    /**
     * Плавное возобновление с настраиваемым Fade-In (#4)!
     */
    fun resume() {
        runOnMain {
            val tr = currentTrack ?: return@runOnMain
            pausedByHeadsetDisconnectAtMs = 0L
            pausedByTransientFocusLoss = false
            volumeFadeJob?.cancel()
            if (tr.isDemo) {
                isPlaying = true
                startProgressTicker()
                ZPlaybackService.notifyStateChanged(appContext, isPlaying = true)
                if (demoSynthJob?.isActive != true) startDemoSynthPlayback(tr)
                return@runOnMain
            }
            val loadedTag = exoPlayer.currentMediaItem?.localConfiguration?.tag as? String
            if (loadedTag == tr.id && exoPlayer.playbackState != Player.STATE_IDLE && exoPlayer.playbackState != Player.STATE_ENDED) {
                requestAudioFocusIfNeeded()
                val targetVol = computeTargetPlayerVolume(tr)
                val fadeMs = playPauseFadeMs
                isPlaying = true
                exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                if (fadeMs >= 30) {
                    exoPlayer.volume = (targetVol * 0.05f).coerceAtLeast(0.01f)
                    exoPlayer.play()
                    val steps = (fadeMs / 18).coerceIn(3, 45)
                    val stepDelay = max(12L, (fadeMs / steps).toLong())
                    volumeFadeJob = scope.launch {
                        for (s in 1..steps) {
                            val frac = s.toFloat() / steps.toFloat()
                            exoPlayer.volume = (targetVol * frac).coerceIn(0.01f, targetVol)
                            delay(stepDelay)
                        }
                        exoPlayer.volume = targetVol
                    }
                } else {
                    exoPlayer.volume = targetVol
                    exoPlayer.play()
                }
                startProgressTicker()
                ZPlaybackService.notifyStateChanged(appContext, isPlaying = true, immediate = true)
            } else {
                playQueueIndex(currentIndex)
            }
        }
    }

    fun seekToFraction(fraction: Float) {
        runOnMain {
            cancelActiveCrossfade(stopStandby = true)
            val liveDur = if (currentTrack?.isDemo != true) {
                exoPlayer.duration.takeIf { it > 1000L && it != C.TIME_UNSET } ?: durationMs
            } else durationMs
            if (liveDur <= 500L) return@runOnMain
            val targetMs = (fraction.coerceIn(0f, 0.992f) * liveDur).toLong()
                .coerceIn(0L, (liveDur - 350L).coerceAtLeast(0L))
            _positionMsFlow.value = targetMs
            beatSyncEngine.reset()
            if (currentTrack?.isDemo != true && exoPlayer.currentMediaItem != null) {
                exoPlayer.volume = computeTargetPlayerVolume()
                exoPlayer.seekTo(exoPlayer.currentMediaItemIndex, targetMs)
            }
            ZPlaybackService.notifyStateChanged(appContext, isPlaying = isPlaying, immediate = false)
        }
    }

    fun seekToSeconds(sec: Float) {
        if (durationMs <= 1000L) return
        val adjusted = max(0f, sec - lyricsOffsetSec)
        seekToFraction((adjusted * 1000f) / durationMs.toFloat())
    }

    fun playNext(isNaturalCrossfade: Boolean = false) {
        runOnMain {
            if (playQueue.isEmpty()) return@runOnMain
            if (isWaveActive && !shuffleEnabled && currentIndex >= playQueue.lastIndex) {
                val snapLikes = likedIdsSet.toSet()
                val stId = activeStationId
                val lastTid = waveLastTrackId
                val src = activeMusicSource
                val seed = currentTrack
                val myToken = ++playSessionToken
                isLoadingTrack = true
                playJob?.cancel()
                playJob = scope.launch {
                    val more = fetchNextWaveBatchForActiveStation(stId, src, seed, snapLikes, lastTid)
                    if (playSessionToken != myToken) return@launch
                    if (more.tracks.isNotEmpty()) {
                        if (more.batchId.isNotBlank()) waveBatchId = more.batchId
                        if (more.lastTrackId.isNotBlank()) waveLastTrackId = more.lastTrackId
                        val firstNewIdx = playQueue.size
                        var added = 0
                        more.tracks.forEach { cand ->
                            if (playQueue.none { it.id == cand.id }) {
                                playQueue.add(stampQueueUid(cand))
                                added++
                            }
                        }
                        if (added > 0 && firstNewIdx in playQueue.indices) {
                            playQueueIndex(firstNewIdx, isNaturalCrossfade = isNaturalCrossfade)
                            return@launch
                        }
                    }
                    if (playQueue.isEmpty()) return@launch
                    playQueueIndex((currentIndex + 1) % playQueue.size, isNaturalCrossfade = isNaturalCrossfade)
                }
                return@runOnMain
            }
            val next = if (shuffleEnabled && playQueue.size > 1) {
                var r = Random.nextInt(playQueue.size)
                if (r == currentIndex) r = (r + 1) % playQueue.size
                r
            } else {
                (currentIndex + 1) % playQueue.size
            }
            playQueueIndex(next, isNaturalCrossfade = isNaturalCrossfade)
        }
    }

    fun playPrev() {
        runOnMain {
            if (playQueue.isEmpty()) return@runOnMain
            if (_positionMsFlow.value > 3000L) {
                seekToFraction(0f)
                return@runOnMain
            }
            if (shuffleEnabled) {
                while (playBackStack.isNotEmpty()) {
                    val candidate = playBackStack.removeLast()
                    if (candidate in playQueue.indices && candidate != currentIndex) {
                        playQueueIndex(candidate, fromBackStack = true)
                        return@runOnMain
                    }
                }
            }
            val prev = if (currentIndex > 0) currentIndex - 1 else playQueue.lastIndex
            playQueueIndex(prev, fromBackStack = true)
        }
    }

    // --- Обложка и LRC-караоке ---
    private fun refreshCoverAndLyrics(track: TrackItem, @Suppress("UNUSED_PARAMETER") countInHistory: Boolean = true) {
        lyricsOffsetSec = 0f
        autoAlignLyricsJob?.cancel()
        isAutoAligningLyrics = false
        if (track.isDemo) {
            currentCoverImage = null
            currentCoverBitmapForNotif = null
            auraColor = when (track.id) {
                "demo_1" -> Color(0xFF1336C8)
                "demo_2" -> Color(0xFF3E189C)
                "demo_3" -> Color(0xFF0A4E8A)
                else -> Color(0xFF6B1878)
            }
            loadDemoLyrics(track)
            return
        }
        val cachedCover = YandexMusicApi.getCachedImage(track.coverUrl)
        if (cachedCover != null) {
            currentCoverImage = cachedCover
            currentCoverBitmapForNotif = YandexMusicApi.getCachedNotifBitmap(track.coverUrl)
                ?: YandexMusicApi.getCachedNotifBitmap(track.thumbUrl)
            YandexMusicApi.getCachedColor(track.coverUrl)?.let { auraColor = it }
        } else {
            val cachedThumb = YandexMusicApi.getCachedImage(track.thumbUrl)
            currentCoverImage = cachedThumb
            if (cachedThumb != null) {
                currentCoverBitmapForNotif = YandexMusicApi.getCachedNotifBitmap(track.thumbUrl)
                YandexMusicApi.getCachedColor(track.thumbUrl)?.let { auraColor = it }
            } else {
                currentCoverBitmapForNotif = null
            }
        }
        scope.launch {
            var usedUrl = track.coverUrl
            var (img, dom) = YandexMusicApi.loadCoverImage(track.coverUrl)
            if (img == null && track.thumbUrl.isNotBlank() && track.thumbUrl != track.coverUrl) {
                val thumbRes = YandexMusicApi.loadCoverImage(track.thumbUrl)
                if (thumbRes.first != null) {
                    usedUrl = track.thumbUrl
                    img = thumbRes.first
                    dom = thumbRes.second
                }
            }
            if (currentTrack?.id == track.id && img != null) {
                currentCoverImage = img
                val notifBmp = YandexMusicApi.getCachedNotifBitmap(usedUrl)
                    ?: YandexMusicApi.getCachedNotifBitmap(track.thumbUrl)
                currentCoverBitmapForNotif = notifBmp
                if (dom != null) auraColor = dom
                ZPlaybackService.notifyStateChanged(appContext, isPlaying = isPlaying)
                com.zmusic.mobile.widget.ZMusicWidgetProvider.updateAllWidgets(appContext, notifBmp)
            }
        }

        aiLyricsJob?.cancel()
        lyricsTranslateJob?.cancel()
        isTranslatingLyrics = false
        translatedLyrics.clear()
        isGeneratingAiLyrics = false
        aiLyricsStatus = ""
        aiLyricsLangTag = AudioLyricsGenerator.detectDefaultLangTag(track)

        val customLyr = trackOverrideStore.get(track.id)?.customLyrics
        if (!customLyr.isNullOrBlank()) {
            isSearchingLyrics = false
            rawLyricsText = customLyr
            parseLyricsString(customLyr)
            return
        }

        val cachedAiLrc = AudioLyricsGenerator.readCachedGeneratedLyrics(appContext, track.id)
        if (!cachedAiLrc.isNullOrBlank()) {
            isSearchingLyrics = false
            rawLyricsText = cachedAiLrc
            parseLyricsString(cachedAiLrc)
            return
        }

        val memLrc = if (track.durationMs > 15_000L) YandexMusicApi.peekMemoryCachedLyrics(track.id) else null
        if (!memLrc.isNullOrBlank()) {
            isSearchingLyrics = false
            rawLyricsText = memLrc
            parseLyricsString(memLrc)
            launchAutoWaveformAlignmentIfNeeded(track, memLrc)
            return
        }

        rawLyricsText = "Загрузка текста песни..."
        parseLyricsString(rawLyricsText)
        isSearchingLyrics = true
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            var fetched = YandexMusicApi.fetchLyrics(track, oauthToken)
            if (AudioWaveformLyricsAligner.isLyricsStatusText(fetched)) {
                val embedded = withContext(Dispatchers.IO) {
                    val candidateFile = offlineFileFor(track.id).takeIf { it.exists() }
                        ?: track.sourceMeta.takeIf { track.source == MusicSource.LOCAL && (it.startsWith("/") || it.startsWith("file://")) }
                            ?.let { File(it.removePrefix("file://")) }
                            ?.takeIf { it.exists() }
                    candidateFile?.let { Id3TagAndAudioEditor.readId3v2Tags(it)?.lyrics }?.trim()
                }
                if (!embedded.isNullOrBlank() && embedded.length >= 16) {
                    fetched = embedded
                }
            }
            if (currentTrack?.id == track.id) {
                isSearchingLyrics = false
                rawLyricsText = fetched
                parseLyricsString(fetched)
                launchAutoWaveformAlignmentIfNeeded(track, fetched)
            }
        }
    }

    private fun launchAutoWaveformAlignmentIfNeeded(track: TrackItem, baseLyrics: String) {
        if (track.isDemo || lyricsIsStatus || parsedLyrics.size < 4 || isGeneratingAiLyrics) return
        if (!AudioWaveformLyricsAligner.shouldAutoAlign(track, baseLyrics)) return
        val wasOriginallySynced = !baseLyrics.contains(AudioWaveformLyricsAligner.PLAIN_AUTOSYNC_TAG, ignoreCase = true)
        val snapshot = parsedLyrics.toList()
        val offline = offlineFileFor(track.id).takeIf { it.exists() && it.length() > 24 * 1024L }
        val tok = oauthToken
        autoAlignLyricsJob?.cancel()
        isAutoAligningLyrics = true
        autoAlignLyricsJob = scope.launch {
            try {
                val aligned = AudioWaveformLyricsAligner.autoAlignTrackLyrics(
                    context = appContext,
                    track = track,
                    rawLyrics = baseLyrics,
                    parsedSnapshot = snapshot,
                    wasOriginallySynced = wasOriginallySynced,
                    offlineFile = offline,
                    yandexToken = tok
                )
                if (!aligned.isNullOrBlank() && currentTrack?.id == track.id && !isGeneratingAiLyrics) {
                    YandexMusicApi.writeCachedLyrics(track.id, aligned)
                    rawLyricsText = aligned
                    parseLyricsString(aligned)
                    if (showLyricsTranslation) {
                        translateCurrentLyricsAsync()
                    }
                }
            } finally {
                if (currentTrack?.id == track.id) {
                    isAutoAligningLyrics = false
                }
            }
        }
    }

    fun toggleAiLyricsLanguage() {
        aiLyricsLangTag = when {
            aiLyricsLangTag.startsWith("ru") -> "en-US"
            aiLyricsLangTag.startsWith("en") -> "uk-UA"
            else -> "ru-RU"
        }
    }

    fun toggleLyricsTranslation() {
        showLyricsTranslation = !showLyricsTranslation
        if (showLyricsTranslation) {
            if (parsedLyrics.isNotEmpty() && !lyricsIsStatus && translatedLyrics.size != parsedLyrics.size) {
                translateCurrentLyricsAsync()
            }
        } else {
            lyricsTranslateJob?.cancel()
            isTranslatingLyrics = false
        }
    }

    private fun translateCurrentLyricsAsync() {
        val track = currentTrack ?: return
        if (lyricsIsStatus || parsedLyrics.isEmpty()) return
        val linesSnapshot = parsedLyrics.map { it.text }
        if (!LyricsTranslator.needsRussianTranslation(linesSnapshot)) {
            translatedLyrics.clear()
            translatedLyrics.addAll(List(linesSnapshot.size) { "" })
            isTranslatingLyrics = false
            return
        }
        lyricsTranslateJob?.cancel()
        isTranslatingLyrics = true
        val trackId = track.id
        lyricsTranslateJob = scope.launch {
            val res = LyricsTranslator.translateLyricsToRussian(appContext, trackId, linesSnapshot)
            if (currentTrack?.id == trackId && showLyricsTranslation) {
                isTranslatingLyrics = false
                res.onSuccess { list ->
                    if (list.size == parsedLyrics.size) {
                        translatedLyrics.clear()
                        translatedLyrics.addAll(list)
                    }
                }.onFailure { err ->
                    showToast(err.message ?: "Не удалось перевести текст")
                }
            }
        }
    }

    /**
     * Запускает ИИ-распознавание текста песни прямо из аудиопотока трека с живой подгрузкой строк и таймкодов!
     */
    fun generateAiLyricsForCurrentTrack() {
        val track = currentTrack ?: return
        if (track.isDemo || isGeneratingAiLyrics) return
        autoAlignLyricsJob?.cancel()
        isAutoAligningLyrics = false
        aiLyricsJob?.cancel()
        lyricsJob?.cancel()
        isSearchingLyrics = false
        isGeneratingAiLyrics = true
        aiLyricsStatus = "Подготовка аудиопотока..."
        val offline = offlineFileFor(track.id).takeIf { it.exists() && it.length() > 24 * 1024L }
        val lang = aiLyricsLangTag
        val tok = oauthToken

        aiLyricsJob = scope.launch {
            val result = AudioLyricsGenerator.generateSyncedLyricsFromAudio(
                context = appContext,
                track = track,
                offlineFile = offline,
                yandexToken = tok,
                langTag = lang,
                onProgress = { status, partialLrc ->
                    runOnMain {
                        if (currentTrack?.id == track.id) {
                            aiLyricsStatus = status
                            if (partialLrc.isNotBlank()) {
                                rawLyricsText = partialLrc
                                parseLyricsString(partialLrc)
                            }
                        }
                    }
                }
            )
            if (currentTrack?.id == track.id) {
                isGeneratingAiLyrics = false
                result.onSuccess { finalLrc ->
                    aiLyricsStatus = ""
                    rawLyricsText = finalLrc
                    parseLyricsString(finalLrc)
                    showToast("Текст песни распознан и синхронизирован ✦")
                }.onFailure { err ->
                    val msg = err.message ?: "Не удалось распознать вокал"
                    aiLyricsStatus = msg
                    if (parsedLyrics.isEmpty()) {
                        rawLyricsText = msg
                        parseLyricsString(rawLyricsText)
                    }
                    showToast(msg)
                }
            }
        }
    }

    private fun loadDemoLyrics(@Suppress("UNUSED_PARAMETER") track: TrackItem) {
        isSearchingLyrics = false
        val lrc = """
            [00:00.00] ♪
            [00:06.00] Войдите в аккаунт Яндекс во вкладке «Коллекция»
            [00:12.00] Чтобы загрузить ваши любимые треки и «Мою волну»
            [00:18.50] Синхронное караоке и живые обложки заработают сразу
            [00:25.00] ♪
            [00:32.00] Нажмите на любую строчку текста для мгновенной перемотки
        """.trimIndent()
        rawLyricsText = lrc
        parseLyricsString(lrc)
    }

    fun adjustLyricsOffset(deltaSec: Float) {
        lyricsOffsetSec = if (deltaSec == 0f) 0f else (lyricsOffsetSec + deltaSec).coerceIn(-60f, 60f)
    }

    fun effectiveLyricsTimeSec(posMs: Long): Float {
        return (posMs / 1000f) + lyricsOffsetSec
    }

    fun seekToLyricLine(lineTimeSec: Float) {
        seekToSeconds((lineTimeSec - lyricsOffsetSec).coerceAtLeast(0f))
    }

    private fun parseLyricsString(text: String) {
        parsedLyrics.clear()
        lyricsAreSynced = false
        lyricsIsStatus = false

        if (AudioWaveformLyricsAligner.isLyricsStatusText(text)) {
            lyricsIsStatus = true
            return
        }

        var globalOffsetSec = 0f
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<String>()
        val inlineWordRegex = Regex("""<\d{1,3}:\d{2}([.:]\d{1,3})?>""")
        val tagRegex = Regex("""^\[([^\]]+)]""")

        for (raw in text.lines()) {
            var rest = raw.trim()
            if (rest.isEmpty()) continue
            val times = ArrayList<Float>()
            var isMeta = false

            while (rest.startsWith("[")) {
                val m = tagRegex.find(rest) ?: break
                val tag = m.groupValues[1]
                rest = rest.substring(m.range.last + 1)
                if (tag.startsWith("offset:", ignoreCase = true)) {
                    globalOffsetSec = (tag.substring(7).trim().toIntOrNull() ?: 0) / 1000f
                    isMeta = true
                    continue
                }
                if (tag.firstOrNull()?.isLetter() == true && tag.contains(":")) {
                    isMeta = true
                    continue
                }
                val parts = tag.split(":", ".")
                if (parts.size >= 2 && parts[0].all { it.isDigit() } && parts[1].all { it.isDigit() }) {
                    val mins = parts[0].toIntOrNull() ?: 0
                    val secs = parts[1].toIntOrNull() ?: 0
                    val frac = if (parts.size >= 3) {
                        val d = parts[2].take(3)
                        val v = d.toFloatOrNull() ?: 0f
                        when (d.length) {
                            1 -> v * 0.1f
                            2 -> v * 0.01f
                            else -> v * 0.001f
                        }
                    } else 0f
                    times.add(mins * 60f + secs + frac)
                }
            }

            val cleanContent = rest.replace(inlineWordRegex, "").trim()
            val isInstr = cleanContent.isEmpty() ||
                cleanContent in setOf("♪", "♫", "...", "…", "~", "-") ||
                cleanContent.equals("instrumental", ignoreCase = true)

            if (times.isNotEmpty()) {
                val display = if (isInstr) "♪" else cleanContent
                for (ts in times) {
                    timed.add(LyricLine(max(0f, ts + globalOffsetSec), display, isInstr))
                }
            } else if (!isMeta && cleanContent.isNotEmpty()) {
                plain.add(cleanContent)
            }
        }

        if (timed.isNotEmpty()) {
            timed.sortBy { it.timeSec }
            parsedLyrics.addAll(timed)
            lyricsAreSynced = true
        } else if (plain.isNotEmpty()) {
            plain.forEach { parsedLyrics.add(LyricLine(-1f, it, false)) }
            lyricsAreSynced = false
        } else {
            lyricsIsStatus = true
        }

        lyricsTranslateJob?.cancel()
        isTranslatingLyrics = false
        translatedLyrics.clear()
        if (showLyricsTranslation && !lyricsIsStatus && !isGeneratingAiLyrics && parsedLyrics.isNotEmpty()) {
            val linesSnapshot = parsedLyrics.map { it.text }
            if (LyricsTranslator.needsRussianTranslation(linesSnapshot)) {
                translateCurrentLyricsAsync()
            }
        }
    }

    private fun stopAllPlayersSmoothly() {
        runOnMain {
            cancelActiveCrossfade(stopStandby = true)
            volumeFadeJob?.cancel()
            isPlaying = false
            _bpmPulseFlow.value = 0f
            beatSyncEngine.reset()
            stopProgressTicker()
            deckA.stop()
            deckB.stop()
            abandonAudioFocus()
        }
    }

    fun release() {
        runOnMain {
            cancelActiveCrossfade(stopStandby = true)
            volumeFadeJob?.cancel()
            isPlaying = false
            _bpmPulseFlow.value = 0f
            beatSyncEngine.reset()
            stopProgressTicker()
            playJob?.cancel()
            prefetchJob?.cancel()
            demoSynthJob?.cancel()
            lyricsJob?.cancel()
            autoAlignLyricsJob?.cancel()
            isAutoAligningLyrics = false
            aiLyricsJob?.cancel()
            lyricsTranslateJob?.cancel()
            searchJob?.cancel()
            syncJob?.cancel()
            waveRetuneJob?.cancel()
            activeWaveLaunchJob?.cancel()
            appendWaveJob?.cancel()
            errorRecoveryJob?.cancel()
            toastJob?.cancel()
            batchDownloadJob?.cancel()
            musicTransferJob?.cancel()
            telegramSyncJob?.cancel()
            telegramAudioUploadJob?.cancel()
            githubUpdateJob?.cancel()
            downloadedIndexRefreshJob?.cancel()
            externalBackupJob?.cancel()
            localMediaRefreshJob?.cancel()
            dynamicBrowseJob?.cancel()
            localMediaObserver?.let { obs ->
                try { appContext.contentResolver.unregisterContentObserver(obs) } catch (_: Throwable) {}
                localMediaObserver = null
            }
            abandonAudioFocus()
            if (headsetCallbackRegistered) {
                val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                try { am?.unregisterAudioDeviceCallback(headsetDeviceCallback) } catch (_: Exception) {}
                headsetCallbackRegistered = false
            }
            try { hardwareLoudness?.release() } catch (_: Exception) {}
            hardwareLoudness = null
            if (BeatSyncEngine.active === beatSyncEngine) {
                BeatSyncEngine.active = null
            }
            releaseHardwareDsp()
            deckA.release()
            deckB.release()
        }
    }

    companion object {
        private const val HEAD_PREWARM_BYTES = 96L * 1024L
        private const val MIN_INSTANT_CACHE_BYTES = 48L * 1024L

        internal fun resolveWaveRelaunchStation(
            waveAllPlatformsMix: Boolean,
            activeStationId: String
        ): String = when {
            waveAllPlatformsMix -> "smart:collection"
            activeStationId == "smart:collection" || activeStationId.isBlank() -> "user:onyourwave"
            else -> activeStationId
        }

        internal fun computeSkipDebounceMs(
            nowMs: Long,
            lastSwitchAtMs: Long,
            hasInstantSource: Boolean
        ): Long = when {
            hasInstantSource -> 0L
            lastSwitchAtMs > 0L && (nowMs - lastSwitchAtMs) in 0L..349L -> 90L
            else -> 10L
        }

        /**
         * Zero-allocation ASCII sanitizer matching `id.substringBefore(":").replace(Regex("[^a-zA-Z0-9_-]"), "_")`.
         */
        internal fun fastPureTrackId(id: String): String {
            val colonIdx = id.indexOf(':')
            val end = if (colonIdx >= 0) colonIdx else id.length
            var needsReplace = false
            for (i in 0 until end) {
                val c = id[i]
                val ok = (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_' || c == '-'
                if (!ok) {
                    needsReplace = true
                    break
                }
            }
            if (!needsReplace) {
                return if (colonIdx >= 0) id.substring(0, end) else id
            }
            val buf = CharArray(end)
            for (i in 0 until end) {
                val c = id[i]
                buf[i] = if ((c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_' || c == '-') c else '_'
            }
            return String(buf)
        }
        private const val MAX_STREAM_CACHE_BYTES = 180L * 1024L * 1024L

        internal fun remapIndexAfterMove(index: Int, fromIndex: Int, toIndex: Int): Int {
            return when {
                index == fromIndex -> toIndex
                fromIndex < index && toIndex >= index -> index - 1
                fromIndex > index && toIndex <= index -> index + 1
                else -> index
            }
        }

        internal fun remapBackStackAfterRemove(
            stack: List<Int>,
            removedIndex: Int,
            newQueueSize: Int
        ): List<Int> {
            if (newQueueSize <= 0 || stack.isEmpty()) return emptyList()
            val out = ArrayList<Int>(stack.size)
            for (idx in stack) {
                if (idx == removedIndex) continue
                val adjusted = if (idx > removedIndex) idx - 1 else idx
                if (adjusted in 0 until newQueueSize) {
                    out.add(adjusted)
                }
            }
            return out
        }

        private val ARTHAS_SECRET_TRIGGERS = setOf(
            "артас", "arthas", "король лич", "король-лич",
            "ледяная скорбь", "frostmourne", "lich king", "вихрь скорби"
        )

        @Volatile
        private var sharedSimpleCache: SimpleCache? = null

        @Synchronized
        private fun getOrCreateSimpleCache(context: Context): SimpleCache {
            sharedSimpleCache?.let { return it }
            val cacheDir = File(context.applicationContext.cacheDir, "exo_stream_cache").apply { mkdirs() }
            val created = SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(MAX_STREAM_CACHE_BYTES),
                StandaloneDatabaseProvider(context.applicationContext)
            )
            sharedSimpleCache = created
            return created
        }
    }
}
