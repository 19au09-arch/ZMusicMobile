package com.zmusic.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.WaveCharacter
import com.zmusic.mobile.model.WaveLanguage
import com.zmusic.mobile.model.WaveMood
import com.zmusic.mobile.model.ZVisualTheme
import com.zmusic.mobile.network.YandexMusicApi
import com.zmusic.mobile.player.ZAudioController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.hypot
import kotlin.math.max

private fun Modifier.keepTabWarm(visible: Boolean): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (visible) {
        layout(placeable.width, placeable.height) {
            placeable.placeRelative(0, 0)
        }
    } else {
        // Measured once during idle prewarm, then unplaced:
        // Compose skips 100% of Draw, GraphicsLayer recording, and pointer hit-testing!
        layout(0, 0) {}
    }
}

private fun Modifier.tabTransitionLayer(
    tabIndex: Int,
    activeTab: Int,
    outgoingTab: Int,
    dir: Int,
    progressProvider: () -> Float
): Modifier = this
    .keepTabWarm(visible = (tabIndex == activeTab) || (tabIndex == outgoingTab))
    .graphicsLayer {
        when {
            tabIndex == activeTab && outgoingTab >= 0 -> {
                val p = progressProvider()
                alpha = (p * 1.12f).coerceIn(0f, 1f)
                translationX = (1f - p) * size.width * 0.065f * dir
                val sc = 0.982f + 0.018f * p
                scaleX = sc
                scaleY = sc
            }
            tabIndex == outgoingTab -> {
                val p = progressProvider()
                alpha = (1f - p * 1.25f).coerceIn(0f, 1f)
                translationX = -p * size.width * 0.055f * dir
                val sc = 1f - 0.018f * p
                scaleX = sc
                scaleY = sc
            }
            else -> {
                alpha = 1f
                translationX = 0f
                scaleX = 1f
                scaleY = 1f
            }
        }
    }

private data class MiniTrackSnapshot(
    val id: String,
    val title: String,
    val artist: String,
    val coverUrl: String,
    val sourceBadge: String,
    val sourceColor: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZMusicApp(ctrl: ZAudioController) {
    // 0 = Главная (Моя волна), 1 = Чарт/Тренды, 2 = Студия ZMusic, 3 = Коллекция
    var activeTab by remember { mutableIntStateOf(0) }
    var playerExpanded by remember { mutableStateOf(false) }
    var playerClosing by remember { mutableStateOf(false) }
    var playerFullyOccludesHome by remember { mutableStateOf(false) }
    LaunchedEffect(playerExpanded) {
        if (playerExpanded) {
            playerClosing = false
            delay(360L)
            playerFullyOccludesHome = true
        } else {
            playerClosing = false
            playerFullyOccludesHome = false
        }
    }
    var showSearch by remember { mutableStateOf(false) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var showLikedAll by remember { mutableStateOf(false) }
    var showOfflineTracks by remember { mutableStateOf(false) }
    var showLocalTracks by remember { mutableStateOf(false) }
    var showHistoryScreen by remember { mutableStateOf(false) }
    var showDynamicBrowse by remember { mutableStateOf(false) }
    var openedPlaylistId by remember { mutableStateOf<String?>(null) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showFxSheet by remember { mutableStateOf(false) }
    var showWaveSettingsSheet by remember { mutableStateOf(false) }
    var showYearRecapSheet by remember { mutableStateOf(false) }
    var newYearSnowEnabled by remember { mutableStateOf(false) }
    var activeHolidayGreeting by remember { mutableStateOf(HolidayThemeEngine.currentHolidayOrWinterFallback()) }
    var newYearGreetingTrigger by remember { mutableIntStateOf(0) }
    var showNewYearGreeting by remember { mutableStateOf(false) }
    val holidayCtx = LocalContext.current
    LaunchedEffect(Unit) {
        val holiday = HolidayThemeEngine.currentHoliday() ?: return@LaunchedEffect
        val prefs = holidayCtx.getSharedPreferences("zmusic_prefs", android.content.Context.MODE_PRIVATE)
        if (prefs.getString("last_shown_holiday_id_v1", "") != holiday.id) {
            prefs.edit().putString("last_shown_holiday_id_v1", holiday.id).apply()
            activeHolidayGreeting = holiday
            if (holiday.showSnow) {
                newYearSnowEnabled = true
            }
            delay(650L)
            newYearGreetingTrigger++
        }
    }
    LaunchedEffect(newYearGreetingTrigger) {
        if (newYearGreetingTrigger > 0) {
            showNewYearGreeting = true
            delay(3800L)
            showNewYearGreeting = false
        }
    }
    LaunchedEffect(newYearSnowEnabled) {
        if (!newYearSnowEnabled && activeHolidayGreeting.showSnow) {
            showNewYearGreeting = false
        }
    }
    var menuTrack by remember { mutableStateOf<TrackItem?>(null) }
    var shareTrack by remember { mutableStateOf<TrackItem?>(null) }
    var showDevicePickerGlobal by remember { mutableStateOf(false) }

    fun openArtistPage(artistName: String, source: com.zmusic.mobile.model.MusicSource? = null) {
        val clean = artistName.trim()
        if (clean.isBlank()) return
        ctrl.openArtistByName(clean, source)
        showSearch = false
        showLikedAll = false
        showOfflineTracks = false
        showLocalTracks = false
        showHistoryScreen = false
        openedPlaylistId = null
        showDynamicBrowse = true
    }

    fun openTrackAlbumPage(track: TrackItem) {
        ctrl.openTrackAlbum(track)
        showSearch = false
        showLikedAll = false
        showOfflineTracks = false
        showLocalTracks = false
        showHistoryScreen = false
        openedPlaylistId = null
        showDynamicBrowse = true
    }

    fun openArtistSearch(artistName: String) {
        openArtistPage(artistName)
    }

    val uiScope = rememberCoroutineScope()
    val tabAnim = remember { Animatable(1f) }
    var outgoingTab by remember { mutableIntStateOf(-1) }
    var tabSlideDir by remember { mutableIntStateOf(1) }
    var tabAnimJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun switchMainTab(targetTab: Int) {
        showDynamicBrowse = false
        showHistoryScreen = false
        showSearch = false
        showLikedAll = false
        showOfflineTracks = false
        showLocalTracks = false
        openedPlaylistId = null
        if (targetTab == activeTab) return
        outgoingTab = activeTab
        tabSlideDir = if (targetTab >= activeTab) 1 else -1
        activeTab = targetTab
        tabAnimJob?.cancel()
        tabAnimJob = uiScope.launch {
            tabAnim.snapTo(0f)
            tabAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 290, easing = SilkEase)
            )
            outgoingTab = -1
        }
    }

    BackHandler(
        enabled = showYearRecapSheet || (!playerExpanded && (
            showDynamicBrowse || showHistoryScreen || showSearch ||
                showLikedAll || showOfflineTracks || showLocalTracks || openedPlaylistId != null || activeTab != 0
            ))
    ) {
        when {
            showYearRecapSheet -> showYearRecapSheet = false
            showDynamicBrowse -> showDynamicBrowse = false
            showHistoryScreen -> showHistoryScreen = false
            showSearch -> showSearch = false
            showLikedAll -> showLikedAll = false
            showOfflineTracks -> showOfflineTracks = false
            showLocalTracks -> showLocalTracks = false
            openedPlaylistId != null -> openedPlaylistId = null
            else -> switchMainTab(0)
        }
    }

    val routeKey = when {
        showDynamicBrowse -> "dynamic"
        showHistoryScreen -> "history"
        showSearch -> "search"
        showLikedAll -> "liked"
        showOfflineTracks -> "offline"
        showLocalTracks -> "local_music"
        openedPlaylistId != null -> "playlist_$openedPlaylistId"
        else -> "tab_$activeTab"
    }

    val bgDepthScale by animateFloatAsState(
        targetValue = if (playerExpanded && !playerClosing) 0.935f else 1f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 200f),
        label = "bgDepthScale"
    )
    val bgDepthShape = remember { RoundedCornerShape(24.dp) }

    val rootBackdrop = rememberLiquidGlassBackdropState()
    val globalTilt = rememberDeviceTiltOffset(ctrl.motionCoverEnabled && !com.zmusic.mobile.perf.DevicePerf.liteMode)
    val globalBeat = rememberSmoothedVisualBeatState(ctrl, enabled = !com.zmusic.mobile.perf.DevicePerf.liteMode)

    ZMusicTheme(accentColor = ctrl.uiAccentColor) {
        CompositionLocalProvider(
            LocalLiquidGlassTilt provides globalTilt,
            LocalLiquidGlassBeat provides globalBeat
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(YandexColors.OledBlack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = bgDepthScale
                        scaleY = bgDepthScale
                        alpha = if (bgDepthScale < 0.999f) 0.55f + 0.45f * ((bgDepthScale - 0.935f) / 0.065f).coerceIn(0f, 1f) else 1f
                        if (bgDepthScale < 0.998f) {
                            shape = bgDepthShape
                            clip = true
                        }
                    }
            ) {
            val isMainTabRoute = routeKey.startsWith("tab_")
            var collectionPrewarmed by remember { mutableStateOf(false) }
            var chartMounted by remember { mutableStateOf(false) }
            var studioMounted by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(450L)
                collectionPrewarmed = true
                delay(450L)
                chartMounted = true
                studioMounted = true
            }
            LaunchedEffect(activeTab) {
                when (activeTab) {
                    1 -> chartMounted = true
                    2 -> studioMounted = true
                    3 -> collectionPrewarmed = true
                }
            }
            val targetDetailRoute = if (isMainTabRoute) "" else routeKey
            var lastTapOrigin by remember { mutableStateOf<Offset?>(null) }
            var lockedRevealOrigin by remember { mutableStateOf<Offset?>(null) }
            var activeDetailRoute by remember { mutableStateOf("") }
            var isDetailTransitioning by remember { mutableStateOf(false) }
            val detailRevealProgress = remember { Animatable(0f) }
            val revealPath = remember { Path() }

            LaunchedEffect(targetDetailRoute) {
                when {
                    targetDetailRoute.isNotEmpty() && activeDetailRoute.isEmpty() -> {
                        lockedRevealOrigin = lastTapOrigin
                        activeDetailRoute = targetDetailRoute
                        isDetailTransitioning = true
                        detailRevealProgress.snapTo(0f)
                        try {
                            detailRevealProgress.animateTo(1f, tween(durationMillis = 520, easing = VelvetOpenEase))
                        } finally {
                            isDetailTransitioning = false
                        }
                    }
                    targetDetailRoute.isNotEmpty() -> {
                        activeDetailRoute = targetDetailRoute
                        if (detailRevealProgress.value < 0.995f) {
                            isDetailTransitioning = true
                            try {
                                detailRevealProgress.animateTo(1f, tween(durationMillis = 380, easing = VelvetOpenEase))
                            } finally {
                                isDetailTransitioning = false
                            }
                        }
                    }
                    activeDetailRoute.isNotEmpty() -> {
                        isDetailTransitioning = true
                        try {
                            detailRevealProgress.animateTo(0f, tween(durationMillis = 440, easing = VelvetCloseEase))
                            activeDetailRoute = ""
                        } finally {
                            isDetailTransitioning = false
                        }
                    }
                }
            }

            val tabFadeProgress by animateFloatAsState(
                targetValue = if (isMainTabRoute) 1f else 0.92f,
                animationSpec = tween(280, easing = SilkEase),
                label = "mainTabFade"
            )

            // --- Постоянные предзагруженные вкладки + плавный направленный slide/crossfade 144 Гц (0 фризов!) ---
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            lastTapOrigin = down.position
                        }
                    }
                    .recordLiquidGlassBackdrop(rootBackdrop)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .keepTabWarm(visible = isMainTabRoute || isDetailTransitioning || activeDetailRoute != targetDetailRoute)
                        .graphicsLayer {
                            alpha = tabFadeProgress
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .tabTransitionLayer(
                                tabIndex = 0,
                                activeTab = activeTab,
                                outgoingTab = outgoingTab,
                                dir = tabSlideDir,
                                progressProvider = { tabAnim.value }
                            )
                    ) {
                        HomeWaveScreen(
                            ctrl = ctrl,
                            isInteractive = (routeKey == "tab_0") && !playerExpanded,
                            waveBackgroundPaused = playerFullyOccludesHome || (routeKey != "tab_0"),
                            snowEnabled = newYearSnowEnabled,
                            onToggleSnow = { enabled ->
                                newYearSnowEnabled = enabled
                                if (enabled) {
                                    activeHolidayGreeting = HolidayThemeEngine.currentHolidayOrWinterFallback()
                                    newYearGreetingTrigger++
                                }
                            },
                            onOpenAccount = { showAccountSheet = true },
                            onOpenYearRecap = { showYearRecapSheet = true },
                            onOpenSearch = {
                                searchInitialQuery = ""
                                showSearch = true
                            },
                            onOpenPlayer = { playerExpanded = true },
                            onOpenWaveTune = { showWaveSettingsSheet = true }
                        )
                    }
                    if (chartMounted || routeKey == "tab_1" || outgoingTab == 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .tabTransitionLayer(
                                    tabIndex = 1,
                                    activeTab = activeTab,
                                    outgoingTab = outgoingTab,
                                    dir = tabSlideDir,
                                    progressProvider = { tabAnim.value }
                                )
                        ) {
                            ChartTrendsTabScreen(
                                ctrl = ctrl,
                                onOpenSearch = {
                                    searchInitialQuery = ""
                                    showSearch = true
                                },
                                onOpenPlayer = { playerExpanded = true },
                                onTrackMenu = { menuTrack = it }
                            )
                        }
                    }
                    if (studioMounted || routeKey == "tab_2" || outgoingTab == 2) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .tabTransitionLayer(
                                    tabIndex = 2,
                                    activeTab = activeTab,
                                    outgoingTab = outgoingTab,
                                    dir = tabSlideDir,
                                    progressProvider = { tabAnim.value }
                                )
                        ) {
                            StudioWidgetsTabScreen(
                                ctrl = ctrl,
                                onOpenPlayer = { playerExpanded = true }
                            )
                        }
                    }
                    if (collectionPrewarmed || routeKey == "tab_3" || outgoingTab == 3) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .tabTransitionLayer(
                                    tabIndex = 3,
                                    activeTab = activeTab,
                                    outgoingTab = outgoingTab,
                                    dir = tabSlideDir,
                                    progressProvider = { tabAnim.value }
                                )
                        ) {
                            CollectionTabScreen(
                                ctrl = ctrl,
                                onOpenAccount = { showAccountSheet = true },
                                onOpenFx = { showFxSheet = true },
                                onOpenSearch = {
                                    searchInitialQuery = ""
                                    showSearch = true
                                },
                                onOpenLikedAll = { showLikedAll = true },
                                onOpenOffline = { showOfflineTracks = true },
                                onOpenLocalMusic = { showLocalTracks = true },
                                onOpenPlaylist = { pid -> openedPlaylistId = pid },
                                onOpenPlayer = { playerExpanded = true },
                                onTrackMenu = { menuTrack = it },
                                onOpenDynamicBrowse = { showDynamicBrowse = true },
                                onOpenHistory = { showHistoryScreen = true },
                                onSearchArtist = { artist -> openArtistSearch(artist) },
                                onOpenYearRecap = { showYearRecapSheet = true },
                                isTabVisible = (routeKey == "tab_3")
                            )
                        }
                    }
                }

                if (activeDetailRoute.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                val p = detailRevealProgress.value
                                if (p >= 0.999f) {
                                    drawContent()
                                } else if (p > 0.001f) {
                                    val rawOrigin = lockedRevealOrigin ?: Offset(size.width * 0.5f, size.height * 0.45f)
                                    val origin = Offset(
                                        rawOrigin.x.coerceIn(0f, size.width),
                                        rawOrigin.y.coerceIn(0f, size.height)
                                    )
                                    val maxR = hypot(
                                        max(origin.x, size.width - origin.x),
                                        max(origin.y, size.height - origin.y)
                                    )
                                    val r = lerp(16.dp.toPx(), maxR + 24.dp.toPx(), p)
                                    val featherScale = 1f - p * 0.30f
                                    val veilAlpha = (p * 4.5f).coerceIn(0f, 1f)
                                    val veilBase = Color(0xFF06070B)
                                    drawCircle(
                                        color = veilBase.copy(alpha = 0.18f * veilAlpha),
                                        radius = r + 42.dp.toPx() * featherScale,
                                        center = origin
                                    )
                                    drawCircle(
                                        color = veilBase.copy(alpha = 0.34f * veilAlpha),
                                        radius = r + 24.dp.toPx() * featherScale,
                                        center = origin
                                    )
                                    drawCircle(
                                        color = veilBase.copy(alpha = 0.56f * veilAlpha),
                                        radius = r + 9.dp.toPx() * featherScale,
                                        center = origin
                                    )
                                    revealPath.reset()
                                    revealPath.addOval(Rect(center = origin, radius = r))
                                    clipPath(revealPath) {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val p = detailRevealProgress.value
                                    val t = ((p - 0.04f) / 0.56f).coerceIn(0f, 1f)
                                    alpha = t * t * (3f - 2f * t)
                                    val sc = lerp(0.955f, 1f, p)
                                    scaleX = sc
                                    scaleY = sc
                                    val rawO = lockedRevealOrigin
                                    if (rawO != null && size.width > 1f && size.height > 1f) {
                                        transformOrigin = TransformOrigin(
                                            (rawO.x / size.width).coerceIn(0f, 1f),
                                            (rawO.y / size.height).coerceIn(0f, 1f)
                                        )
                                    }
                                }
                        ) {
                            Crossfade(
                                targetState = activeDetailRoute,
                                animationSpec = tween(durationMillis = 200, easing = SilkEase),
                                label = "detailRouteCrossfade"
                            ) { route ->
                                when {
                                    route == "dynamic" -> DynamicBrowseTracksScreen(
                                        ctrl = ctrl,
                                        onBack = { showDynamicBrowse = false },
                                        onTrackMenu = { menuTrack = it },
                                        onOpenArtist = { artist, src -> openArtistPage(artist, src) }
                                    )
                                    route == "history" -> ListeningHistoryScreen(
                                        ctrl = ctrl,
                                        onBack = { showHistoryScreen = false },
                                        onTrackMenu = { menuTrack = it }
                                    )
                                    route == "search" -> SearchOverlayScreen(
                                        ctrl = ctrl,
                                        initialQuery = searchInitialQuery,
                                        onClose = {
                                            showSearch = false
                                            searchInitialQuery = ""
                                        },
                                        onTrackMenu = { menuTrack = it },
                                        onOpenDynamicBrowse = { showDynamicBrowse = true }
                                    )
                                    route == "liked" -> LikedAllPlaylistScreen(
                                        ctrl = ctrl,
                                        onBack = { showLikedAll = false },
                                        onTrackMenu = { menuTrack = it }
                                    )
                                    route == "offline" -> OfflineTracksScreen(
                                        ctrl = ctrl,
                                        onBack = { showOfflineTracks = false },
                                        onTrackMenu = { menuTrack = it }
                                    )
                                    route == "local_music" -> LocalDeviceTracksScreen(
                                        ctrl = ctrl,
                                        onBack = { showLocalTracks = false },
                                        onTrackMenu = { menuTrack = it }
                                    )
                                    route.startsWith("playlist_") -> CustomPlaylistDetailScreen(
                                        ctrl = ctrl,
                                        playlistId = route.removePrefix("playlist_"),
                                        onBack = { openedPlaylistId = null },
                                        onTrackMenu = { menuTrack = it }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // --- Нижняя парящая панель Liquid Glass: мини-плеер (держится тёплым без сброса шейдера!) + NavBar ---
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides rootBackdrop) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.50f to Color(0x1E000000),
                                1.0f to Color(0x4C000000)
                            )
                        )
                    )
            ) {
                val showMiniPlayer = (routeKey != "tab_0") && ctrl.currentTrack != null
                val miniAlpha by animateFloatAsState(
                    targetValue = if (showMiniPlayer) 1f else 0f,
                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                    label = "miniPlayerAlpha"
                )
                val miniSlideY by animateFloatAsState(
                    targetValue = if (showMiniPlayer) 0f else 1f,
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
                    label = "miniPlayerSlideY"
                )
                if (ctrl.currentTrack != null) {
                    Box(
                        modifier = Modifier
                            .keepTabWarm(visible = showMiniPlayer || miniAlpha > 0.02f)
                            .graphicsLayer {
                                alpha = miniAlpha
                                translationY = miniSlideY * 26.dp.toPx()
                            }
                    ) {
                        YandexDockedMiniPlayer(
                            ctrl = ctrl,
                            isForegroundVisible = !playerExpanded && showMiniPlayer,
                            onOpenPlayer = { playerExpanded = true }
                        )
                    }
                }
                YandexBottomNavBar(
                    activeTab = activeTab,
                    accentColor = ctrl.uiAccentColor,
                    isFrostGlass = ctrl.visualTheme == ZVisualTheme.ARTHAS_SECRET,
                    onSelectTab = { tab -> switchMainTab(tab) }
                )
            }
            }
            } // end depth-scaled background layer

            // --- Полноэкранный плеер ---
            if (playerExpanded) {
                FullScreenPlayerSheet(
                    ctrl = ctrl,
                    onClosingStart = {
                        playerClosing = true
                        playerFullyOccludesHome = false
                    },
                    onClose = {
                        playerClosing = false
                        playerFullyOccludesHome = false
                        playerExpanded = false
                    },
                    onSearchArtist = { artist, src -> openArtistPage(artist, src) },
                    onOpenAlbum = { tr -> openTrackAlbumPage(tr) }
                )
            }

            // --- Новогодние «Мои итоги 2026» (кнопка справа от аватарки) ---
            AnimatedVisibility(
                visible = showYearRecapSheet,
                enter = fadeIn(tween(durationMillis = 420, easing = VelvetOpenEase)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(durationMillis = 440, easing = VelvetOpenEase)),
                exit = fadeOut(tween(durationMillis = 340, easing = VelvetCloseEase)) +
                    scaleOut(targetScale = 0.96f, animationSpec = tween(durationMillis = 340, easing = VelvetCloseEase))
            ) {
                NewYearRecapModal(
                    ctrl = ctrl,
                    onClose = { showYearRecapSheet = false },
                    onOpenPlayer = {
                        showYearRecapSheet = false
                        playerExpanded = true
                    },
                    onSearchArtist = { artist ->
                        showYearRecapSheet = false
                        openArtistSearch(artist)
                    }
                )
            }

            // --- Стеклянная шторка обновления ZMusic (OTA внутри приложения) ---
            val pendingUpdateRelease = ctrl.availableGithubRelease
            AnimatedVisibility(
                visible = ctrl.showUpdateSheet && pendingUpdateRelease != null,
                enter = fadeIn(tween(durationMillis = 320, easing = VelvetOpenEase)) +
                    slideInVertically(tween(durationMillis = 380, easing = VelvetOpenEase)) { it / 3 },
                exit = fadeOut(tween(durationMillis = 260, easing = VelvetCloseEase)) +
                    slideOutVertically(tween(durationMillis = 280, easing = VelvetCloseEase)) { it / 3 }
            ) {
                if (pendingUpdateRelease != null) {
                    UpdateAvailableModal(
                        ctrl = ctrl,
                        release = pendingUpdateRelease
                    )
                }
            }

            // --- Неинтерактивный снегопад поверх всего интерфейса ---
            NewYearSnowfallOverlay(
                visible = newYearSnowEnabled,
                modifier = Modifier.fillMaxSize()
            )

            // --- Тематическое поздравление с праздником (по дате или по свайпу снежинки) ---
            HolidayGreetingOverlay(
                visible = showNewYearGreeting,
                greeting = activeHolidayGreeting,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 62.dp, start = 24.dp, end = 24.dp)
            )

            // --- Пружинный тост-уведомление (чистая тёмная матовая капсула без искажений фона!) ---
            val toastAccent = rememberSmoothAccent(ctrl.uiAccentColor, durationMs = 600)
            AnimatedVisibility(
                visible = ctrl.toastMessage.isNotEmpty(),
                enter = slideInVertically(
                    tween(durationMillis = 240, easing = SilkEase)
                ) { -it / 2 } + scaleIn(initialScale = 0.94f, animationSpec = tween(220, easing = SilkEase)) + fadeIn(tween(180)),
                exit = slideOutVertically(tween(190, easing = SilkEase)) { -it / 2 } + fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp, start = 24.dp, end = 24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .figmaDropShadow(
                            color = Color.Black,
                            tintAlpha = 0.42f,
                            cornerRadius = 24.dp,
                            offsetY = 6.dp,
                            spread = 10.dp
                        )
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xF21B1F2D), Color(0xEE10131D))
                            )
                        )
                        .border(
                            width = 0.85.dp,
                            brush = Brush.linearGradient(
                                listOf(Color(0x36FFFFFF), toastAccent.copy(alpha = 0.30f))
                            ),
                            shape = RoundedCornerShape(50)
                        )
                ) {
                    Text(
                        text = ctrl.toastMessage,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
        }
        }

        if (showAccountSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAccountSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF12141C),
                contentColor = Color.White
            ) {
                YandexAccountSheetContent(ctrl = ctrl, onClose = { showAccountSheet = false })
            }
        }

        if (showFxSheet) {
            ModalBottomSheet(
                onDismissRequest = { showFxSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF12141C),
                contentColor = Color.White
            ) {
                SoundAndFxSheetContent(ctrl = ctrl, onClose = { showFxSheet = false })
            }
        }

        if (showWaveSettingsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showWaveSettingsSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF0C1018),
                contentColor = Color.White,
                dragHandle = {
                    Box(
                        modifier = Modifier
                            .padding(top = 12.dp, bottom = 6.dp)
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x38FFFFFF))
                    )
                }
            ) {
                WaveMoodSheetContent(
                    ctrl = ctrl,
                    onSelected = { showWaveSettingsSheet = false }
                )
            }
        }

        FastTrackOptionsOverlay(
            visible = menuTrack != null,
            track = menuTrack,
            ctrl = ctrl,
            onDismiss = { menuTrack = null },
            onOpenShare = {
                val tr = menuTrack
                if (tr != null) shareTrack = tr
            },
            onOpenDevices = { showDevicePickerGlobal = true },
            onSearchArtist = { artist, src -> openArtistPage(artist, src) },
            onOpenAlbum = { tr -> openTrackAlbumPage(tr) }
        )

        shareTrack?.let { tr ->
            ModalBottomSheet(
                onDismissRequest = { shareTrack = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF121319),
                contentColor = Color.White
            ) {
                ShareTrackSheetContent(
                    ctrl = ctrl,
                    track = tr,
                    onDismiss = { shareTrack = null }
                )
            }
        }

        if (showDevicePickerGlobal) {
            ModalBottomSheet(
                onDismissRequest = { showDevicePickerGlobal = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF121319),
                contentColor = Color.White
            ) {
                DevicePickerSheetContent(
                    ctrl = ctrl,
                    onDismiss = { showDevicePickerGlobal = false },
                    onOpenSoundFx = { showFxSheet = true }
                )
            }
        }
    }
}

/**
 * Главный экран «Моя волна» с живой каруселью обложек 1:1 за пальцем,
 * атмосферными обоями Liquid Aura + Halftone Matrix и стеклянными элементами управления.
 */
@Composable
fun HomeWaveScreen(
    ctrl: ZAudioController,
    isInteractive: Boolean,
    waveBackgroundPaused: Boolean = false,
    snowEnabled: Boolean = false,
    onToggleSnow: (Boolean) -> Unit = {},
    onOpenAccount: () -> Unit,
    onOpenYearRecap: () -> Unit = {},
    onOpenSearch: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenWaveTune: () -> Unit
) {
    val track = ctrl.currentTrack
    val isArthasSecret = ctrl.visualTheme == ZVisualTheme.ARTHAS_SECRET
    val haptic = LocalHapticFeedback.current
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(durationMillis = 850, easing = SilkEase), label = "homeAccent")
    val onAccent = contentColorOnAccent(accent)
    val bpmPulseState = rememberSmoothBeatPulse(
        bpmPulseFlow = ctrl.bpmPulseFlow,
        enabled = !waveBackgroundPaused && ctrl.isPlaying && ctrl.bpmPulseEnabled
    )
    val tiltState = LocalLiquidGlassTilt.current ?: rememberDeviceTiltOffset(ctrl.motionCoverEnabled && isInteractive)
    val homeBackdrop = rememberLiquidGlassBackdropState()
    var crownTapStreak by remember { mutableIntStateOf(0) }
    var verticalPullAccum by remember { mutableFloatStateOf(0f) }

    val liked = track?.liked == true
    val likeScale by animateFloatAsState(
        targetValue = if (liked) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium),
        label = "homeLikeScale"
    )
    val likeTint by animateColorAsState(
        targetValue = if (liked) YandexColors.CoralHeart else Color(0xE6FFFFFF),
        animationSpec = tween(220),
        label = "homeLikeTint"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        HomeWaveAuraBackground(
            auraColor = ctrl.auraColor,
            isPlaying = ctrl.isPlaying || ctrl.isLoadingTrack,
            visualTheme = ctrl.visualTheme,
            paused = waveBackgroundPaused,
            bpmPulseFlow = ctrl.bpmPulseFlow,
            modifier = Modifier
                .fillMaxSize()
                .recordLiquidGlassBackdrop(homeBackdrop)
        )

        CompositionLocalProvider(LocalLiquidGlassBackdrop provides homeBackdrop) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = 86.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- Верхняя панель: Аватар | Новогодние итоги 2026 | Стеклянная пилюля потока | Поиск ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.bounceClick(pressedScale = 0.90f, onClick = onOpenAccount)
                ) {
                    if (ctrl.userProfile.isAuthorized && ctrl.userProfile.avatarUrl.isNotBlank()) {
                        TrackCoverImage(
                            url = ctrl.userProfile.avatarUrl,
                            size = 38.dp,
                            cornerRadius = 19.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFFF6D3F), Color(0xFFB83A1E))
                                    )
                                )
                                .border(1.dp, Color(0x44FFFFFF), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "Профиль",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(7.dp))

                NewYearSnowTogglePill(
                    snowEnabled = snowEnabled,
                    onOpenYearRecap = onOpenYearRecap,
                    onToggleSnow = onToggleSnow
                )

                Spacer(Modifier.weight(1f))

                Box(
                    modifier = Modifier
                        .height(42.dp)
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = if (isArthasSecret) Color(0xFF07162B) else Color(0xFF18141C),
                            alphaTop = if (isArthasSecret) 0.54f else 0.62f,
                            alphaBottom = if (isArthasSecret) 0.34f else 0.44f,
                            borderAlphaTop = if (isArthasSecret) 0.48f else 0.34f,
                            borderAlphaBottom = if (isArthasSecret) 0.16f else 0.10f,
                            accentGlow = if (isArthasSecret) Color(0xFF3CEEFF) else Color.Transparent
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.padding(start = 18.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedContent(
                            targetState = ctrl.activeChipLabel,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                            label = "chipLabel"
                        ) { lbl ->
                            Text(
                                text = lbl,
                                color = accent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(accent)
                                .bounceClick(pressedScale = 0.85f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.resetToDefaultWave()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Сбросить на Мою волну",
                                tint = onAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .liquidGlass(
                            shape = CircleShape,
                            tint = Color(0xFF1C1720),
                            alphaTop = 0.56f,
                            alphaBottom = 0.38f,
                            borderAlphaTop = 0.30f,
                            borderAlphaBottom = 0.08f
                        )
                        .bounceClick(pressedScale = 0.90f, onClick = onOpenSearch),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Поиск",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.weight(0.42f))

            // --- Огромный жирный заголовок артиста с плавной сменой ---
            AnimatedContent(
                targetState = track?.artist ?: "Моя волна",
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 6 }) togetherWith
                        (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 6 })
                },
                label = "homeArtistTitle"
            ) { artistName ->
                Text(
                    text = artistName,
                    color = Color.White,
                    fontSize = 35.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.8).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                )
            }

            Spacer(Modifier.height(6.dp))

            // --- Интерактивная карусель обложек 1:1 за пальцем (увеличенная высота 184.dp — корона не срезается!) ---
            key(ctrl.queueVersion) {
                val queueSize = max(1, ctrl.playQueue.size)
                val safeIdx = ctrl.currentIndex.coerceIn(0, queueSize - 1)
                val homePager = rememberPagerState(initialPage = safeIdx) { queueSize }
                var isUserDragging by remember { mutableStateOf(false) }
                var pendingUserSwipe by remember { mutableStateOf(false) }

                LaunchedEffect(homePager) {
                    homePager.interactionSource.interactions.collect { interaction ->
                        when (interaction) {
                            is DragInteraction.Start -> {
                                isUserDragging = true
                                pendingUserSwipe = true
                            }
                            is DragInteraction.Stop,
                            is DragInteraction.Cancel -> {
                                isUserDragging = false
                            }
                        }
                    }
                }

                LaunchedEffect(homePager, isInteractive) {
                    if (!isInteractive) return@LaunchedEffect
                    snapshotFlow { homePager.isScrollInProgress to homePager.settledPage }
                        .distinctUntilChanged()
                        .collect { (inProgress, settled) ->
                            if (!inProgress && pendingUserSwipe) {
                                pendingUserSwipe = false
                                if (isInteractive && settled != ctrl.currentIndex && settled in ctrl.playQueue.indices) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.playQueueIndex(settled)
                                }
                            }
                        }
                }
                LaunchedEffect(ctrl.currentIndex, queueSize, isInteractive) {
                    val target = ctrl.currentIndex.coerceIn(0, queueSize - 1)
                    if (!isUserDragging &&
                        (homePager.currentPage != target || abs(homePager.currentPageOffsetFraction) > 0.005f)
                    ) {
                        pendingUserSwipe = false
                        if (!isInteractive || abs(target - homePager.currentPage) > 2) {
                            homePager.scrollToPage(target)
                        } else {
                            homePager.animateScrollToPage(
                                page = target,
                                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                            )
                        }
                    }
                }
                LaunchedEffect(isUserDragging, homePager.isScrollInProgress, ctrl.currentIndex, queueSize) {
                    if (!isUserDragging && !homePager.isScrollInProgress && !pendingUserSwipe) {
                        val target = ctrl.currentIndex.coerceIn(0, queueSize - 1)
                        if (homePager.currentPage != target || abs(homePager.currentPageOffsetFraction) > 0.01f) {
                            homePager.scrollToPage(target)
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(202.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { verticalPullAccum = 0f },
                                onVerticalDrag = { _, dragAmount -> verticalPullAccum += dragAmount },
                                onDragEnd = {
                                    if (verticalPullAccum < -70f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenPlayer()
                                    }
                                }
                            )
                        }
                ) {
                    val coverSize = 138.dp
                    val pageSlotW = if (isArthasSecret) coverSize + 40.dp else coverSize
                    val sidePad = ((maxWidth - pageSlotW) / 2f).coerceAtLeast(8.dp)
                    HorizontalPager(
                        state = homePager,
                        contentPadding = PaddingValues(horizontal = sidePad),
                        pageSpacing = if (isArthasSecret) 4.dp else 28.dp,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val item = ctrl.playQueue.getOrNull(page)
                        val isCurrent = page == ctrl.currentIndex
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val off = ((homePager.currentPage - page) + homePager.currentPageOffsetFraction)
                                        .absoluteValue
                                        .coerceIn(0f, 1f)
                                    val focus = 1f - off
                                    val rawP = if (ctrl.isPlaying && ctrl.bpmPulseEnabled) {
                                        val v = bpmPulseState.value
                                        if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
                                    } else 0f
                                    val pulseBoost = rawP * 0.018f * focus * focus
                                    val sc = lerp(0.78f, 1f + pulseBoost, focus)
                                    scaleX = sc
                                    scaleY = sc
                                    val tiltWeight = if (ctrl.motionCoverEnabled) focus * focus else 0f
                                    if (tiltWeight > 0.001f) {
                                        val tilt = tiltState.value
                                        cameraDistance = 15f * density
                                        rotationX = tilt.y * 5.5f * tiltWeight
                                        rotationY = -tilt.x * 5.5f * tiltWeight
                                        translationX = tilt.x * 3.5f * tiltWeight
                                        translationY = tilt.y * 3.5f * tiltWeight
                                    } else {
                                        rotationX = 0f
                                        rotationY = 0f
                                        translationX = 0f
                                        translationY = 0f
                                    }
                                    alpha = lerp(0.28f, 1f, focus)
                                }
                                .padding(top = 34.dp, bottom = 8.dp)
                                .bounceClick(pressedScale = 0.95f) {
                                    if (isCurrent) onOpenPlayer()
                                    else if (page in ctrl.playQueue.indices) ctrl.playQueueIndex(page)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(contentAlignment = Alignment.TopCenter) {
                                Box(
                                    modifier = Modifier
                                        .size(coverSize)
                                        .drawBehind {
                                            if (isArthasSecret && isCurrent) {
                                                val haloR = size.minDimension * (0.78f + (bpmPulseState.value * 0.08f))
                                                drawCircle(
                                                    brush = Brush.radialGradient(
                                                        colorStops = arrayOf(
                                                            0.00f to Color(0x523CEEFF),
                                                            0.48f to Color(0x2A1886EB),
                                                            1.00f to Color.Transparent
                                                        ),
                                                        radius = haloR
                                                    )
                                                )
                                            }
                                        }
                                        .border(
                                            width = if (isArthasSecret) 1.25.dp else 1.dp,
                                            brush = if (isArthasSecret) {
                                                Brush.linearGradient(
                                                    listOf(Color(0xCCD6FAFF), Color(0x6628C8FF), Color(0xAA9EEFFF))
                                                )
                                            } else {
                                                Brush.verticalGradient(
                                                    listOf(Color(0x4DFFFFFF), Color(0x10FFFFFF))
                                                )
                                            },
                                            shape = RoundedCornerShape(20.dp)
                                        )
                                ) {
                                    TrackCoverImage(
                                        url = item?.coverUrl.orEmpty(),
                                        size = coverSize,
                                        cornerRadius = 20.dp,
                                        preloaded = if (isCurrent) ctrl.currentCoverImage else null
                                    )
                                }
                                if (isArthasSecret) {
                                    ArthasHelmCrownOverlay(
                                        secretMode = true,
                                        bpmPulseFlow = ctrl.bpmPulseFlow,
                                        animate = isCurrent && !waveBackgroundPaused && !com.zmusic.mobile.perf.DevicePerf.liteMode,
                                        alphaProvider = {
                                            val o = ((homePager.currentPage - page) + homePager.currentPageOffsetFraction)
                                                .absoluteValue
                                                .coerceIn(0f, 1f)
                                            (1f - o * 1.75f).coerceIn(0f, 1f)
                                        },
                                        modifier = Modifier
                                            .width(coverSize * 0.96f)
                                            .height(coverSize * 0.30f)
                                            .offset(y = -(coverSize * 0.16f))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // --- Фирменная 3-частная стеклянная капсула: (||) [ Название с живым прогрессом ] (♡) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .drawBehind {
                            val glowCol = if (isArthasSecret) Color(0xFF3CEEFF) else accent
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(glowCol.copy(alpha = if (ctrl.isPlaying) (if (isArthasSecret) 0.56f else 0.42f) else 0.24f), Color.Transparent),
                                    radius = size.minDimension * if (isArthasSecret) 0.88f else 0.78f
                                )
                            )
                        }
                        .clip(CircleShape)
                        .background(
                            if (isArthasSecret) {
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFFECFFFF), Color(0xFF6CE8FF), Color(0xFF1A90E8))
                                )
                            } else {
                                Brush.linearGradient(
                                    colors = listOf(Color.White, blendDark(Color.White, vividGlossColor(accent), 0.26f))
                                )
                            }
                        )
                        .border(1.dp, if (isArthasSecret) Color(0xB8E0FAFF) else Color(0x80FFFFFF), CircleShape)
                        .bounceClick(pressedScale = 0.88f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.togglePlayPause()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (ctrl.isLoadingTrack) {
                        CircularProgressIndicator(
                            color = Color(0xFF0A0C12),
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        AnimatedContent(
                            targetState = ctrl.isPlaying,
                            transitionSpec = {
                                (scaleIn(spring(dampingRatio = 0.58f)) + fadeIn(tween(140))) togetherWith
                                    (scaleOut(tween(100)) + fadeOut(tween(100)))
                            },
                            label = "homePlayMorph"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Пауза / Играть",
                                tint = Color(0xFF0A0C12),
                                modifier = Modifier.size(29.dp)
                            )
                        }
                    }
                }

                IsolatedHomeTitleProgressPill(
                    ctrl = ctrl,
                    title = track?.title ?: "Нажмите Play",
                    accent = accent,
                    isFrostGlass = isArthasSecret,
                    onClick = onOpenPlayer,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                )

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .liquidGlass(
                            shape = CircleShape,
                            tint = when {
                                liked -> blendDark(Color(0xFF281520), YandexColors.CoralHeart, 0.28f)
                                isArthasSecret -> Color(0xFF07162B)
                                else -> Color(0xFF1A1824)
                            },
                            alphaTop = if (isArthasSecret && !liked) 0.50f else 0.68f,
                            alphaBottom = if (isArthasSecret && !liked) 0.32f else 0.46f,
                            borderAlphaTop = if (isArthasSecret && !liked) 0.36f else 0.42f,
                            borderAlphaBottom = 0.12f,
                            accentGlow = if (liked) YandexColors.CoralHeart else accent
                        )
                        .bounceClick(pressedScale = 0.88f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.toggleLikeCurrent()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Мне нравится",
                        tint = likeTint,
                        modifier = Modifier
                            .size(25.dp)
                            .graphicsLayer {
                                scaleX = likeScale
                                scaleY = likeScale
                            }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // --- Три эстетичные стеклянные капсулы: «Настроить» | «По треку ✦» | «Стиль» ---
            val themeSwatch = remember(ctrl.visualTheme, ctrl.auraColor) {
                themePreviewColors(ctrl.visualTheme, ctrl.auraColor)
            }
            val pillTint = if (isArthasSecret) Color(0xFF07162B) else Color(0xFF1A1B26)
            val pillAlphaTop = if (isArthasSecret) 0.50f else 0.66f
            val pillAlphaBottom = if (isArthasSecret) 0.32f else 0.44f
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = pillTint,
                            alphaTop = pillAlphaTop,
                            alphaBottom = pillAlphaBottom,
                            borderAlphaTop = 0.36f,
                            borderAlphaBottom = 0.10f
                        )
                        .bounceClick(pressedScale = 0.92f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenWaveTune()
                        }
                        .padding(horizontal = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Настроить волну",
                            tint = Color(0xEEFFFFFF),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Настроить",
                            color = Color(0xF5FFFFFF),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = if (isArthasSecret) blendDark(Color(0xFF071830), accent, 0.22f) else blendDark(Color(0xFF1A1E2E), accent, 0.28f),
                            alphaTop = if (isArthasSecret) 0.56f else 0.70f,
                            alphaBottom = if (isArthasSecret) 0.36f else 0.48f,
                            borderAlphaTop = 0.46f,
                            borderAlphaBottom = 0.14f,
                            accentGlow = accent
                        )
                        .bounceClick(pressedScale = 0.92f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            track?.let { ctrl.startWaveByTrack(it) } ?: ctrl.startWaveByCollection()
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Волна по треку",
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "По треку",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = if (isArthasSecret) Color(0xFF07162B) else Color(0xFF1C1928),
                            alphaTop = pillAlphaTop,
                            alphaBottom = pillAlphaBottom,
                            borderAlphaTop = 0.38f,
                            borderAlphaBottom = 0.12f,
                            accentGlow = ctrl.visualTheme.accent
                        )
                        .bounceClick(pressedScale = 0.92f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.cycleNextVisualTheme()
                        }
                        .padding(horizontal = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(themeSwatch))
                                .border(1.dp, Color(0x88FFFFFF), CircleShape)
                        )
                        Text(
                            text = "Стиль",
                            color = Color(0xF5FFFFFF),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))
        }
        }
    }
}

@Composable
private fun IsolatedHomeTitleProgressPill(
    ctrl: ZAudioController,
    title: String,
    accent: Color,
    isFrostGlass: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val durMs = max(1000L, ctrl.durationMs)
    val targetFrac = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
    val smoothFrac by animateFloatAsState(targetFrac, tween(180), label = "homePillProg")

    Box(
        modifier = modifier
            .liquidGlass(
                shape = RoundedCornerShape(27.dp),
                tint = if (isFrostGlass) Color(0xFF07162B) else Color(0xFF1A1824),
                alphaTop = if (isFrostGlass) 0.46f else 0.54f,
                alphaBottom = if (isFrostGlass) 0.28f else 0.36f,
                borderAlphaTop = if (isFrostGlass) 0.48f else 0.52f,
                borderAlphaBottom = 0.18f,
                accentGlow = accent
            )
            .drawWithContent {
                if (smoothFrac > 0.002f) {
                    val pad = 1.5.dp.toPx()
                    val innerW = (size.width - pad * 2f).coerceAtLeast(1f)
                    val innerH = (size.height - pad * 2f).coerceAtLeast(1f)
                    val fillW = innerW * smoothFrac
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(accent.copy(alpha = 0.18f), accent.copy(alpha = 0.32f)),
                            startX = pad,
                            endX = (pad + fillW).coerceAtLeast(pad + 1f)
                        ),
                        topLeft = Offset(pad, pad),
                        size = Size(fillW, innerH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(innerH * 0.5f, innerH * 0.5f)
                    )
                }
                drawContent()
            }
            .bounceClick(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = title,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
            label = "homeTitleSwap"
        ) { currentTitle ->
            Text(
                text = currentTitle.uppercase(),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
            )
        }
    }
}

/**
 * Полоса прогресса мини-плеера: positionMsFlow читается только здесь,
 * поэтому каждые 200 мс перерисовывается лишь эта полоса, а не весь мини-плеер.
 */
@Composable
private fun MiniProgressBar(
    ctrl: ZAudioController,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val posState = ctrl.positionMsFlow.collectAsStateWithLifecycle()
    // Чтение posState.value происходит СТРОГО внутри drawBehind — 0 рекомпозиций каждые 200 мс!
    Box(
        modifier = modifier.drawBehind {
            val frac = (posState.value.toFloat() / max(1000L, ctrl.durationMs).toFloat()).coerceIn(0f, 1f)
            drawRect(Color(0x22FFFFFF))
            val w = size.width * frac
            if (w > 1f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.72f),
                            accent.copy(alpha = 0.90f),
                            androidx.compose.ui.graphics.lerp(accent, Color.White, 0.35f)
                        ),
                        startX = 0f,
                        endX = w.coerceAtLeast(1f)
                    ),
                    size = Size(w, size.height)
                )
            }
        }
    )
}

/**
 * Парящий Liquid Glass мини-плеер над нижней панелью:
 * - Капсульная форма с матовым стеклом, верхним световым бликом и виниловой обложкой;
 * - Свайп влево/вправо переключает трек, свайп вверх или тап открывает плеер.
 */
@Composable
fun YandexDockedMiniPlayer(
    ctrl: ZAudioController,
    isForegroundVisible: Boolean = true,
    onOpenPlayer: () -> Unit
) {
    val track = ctrl.currentTrack ?: return
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val tintBg by animateColorAsState(
        targetValue = blendDark(Color(0xFF151722), ctrl.auraColor, 0.28f),
        animationSpec = tween(durationMillis = 1050, easing = SilkEase),
        label = "miniBg"
    )
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(durationMillis = 820, easing = SilkEase), label = "miniAccent")
    val onAccent = contentColorOnAccent(accent)
    val likeScale by animateFloatAsState(
        targetValue = if (track.liked) 1.16f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium),
        label = "miniLikeScale"
    )
    val likeTint by animateColorAsState(
        targetValue = if (track.liked) YandexColors.CoralHeart else Color(0xCCFFFFFF),
        animationSpec = tween(durationMillis = 320, easing = SilkEase),
        label = "miniLikeTint"
    )

    var swipeX by remember { mutableFloatStateOf(0f) }
    var upAccum by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(track.id) {
        swipeX = 0f
    }

    val snapshot = MiniTrackSnapshot(
        id = track.id,
        title = track.title,
        artist = track.artist,
        coverUrl = track.thumbUrl.ifBlank { track.coverUrl },
        sourceBadge = track.source.shortBadge,
        sourceColor = track.source.accentColor
    )

    val discSpinState = if (ctrl.isPlaying && isForegroundVisible) {
        val tr = rememberInfiniteTransition(label = "miniDiscSpin")
        tr.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing)),
            label = "miniDiscDeg"
        )
    } else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .height(62.dp)
            .figmaDropShadow(color = Color.Black, tintAlpha = 0.34f, cornerRadius = 31.dp, offsetY = 10.dp, spread = 12.dp)
            .liquidGlass(
                shape = RoundedCornerShape(31.dp),
                tint = tintBg,
                alphaTop = 0.62f,
                alphaBottom = 0.48f,
                borderAlphaTop = 0.52f,
                borderAlphaBottom = 0.20f,
                accentGlow = accent
            )
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, dragAmount ->
                        swipeX = (swipeX + dragAmount).coerceIn(-160f, 160f)
                    },
                    onDragEnd = {
                        val v = swipeX
                        if (v < -70f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.playNext()
                        } else if (v > 70f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.playPrev()
                        }
                        val startX = swipeX
                        scope.launch {
                            animate(
                                initialValue = startX,
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                            ) { value, _ -> swipeX = value }
                        }
                    },
                    onDragCancel = {
                        val startX = swipeX
                        scope.launch {
                            animate(
                                initialValue = startX,
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                            ) { value, _ -> swipeX = value }
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { upAccum = 0f },
                    onVerticalDrag = { _, dragAmount -> upAccum += dragAmount },
                    onDragEnd = {
                        if (upAccum < -36f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenPlayer()
                        }
                    }
                )
            }
            .bounceClick(pressedScale = 0.985f, onClick = onOpenPlayer)
    ) {
        MiniProgressBar(
            ctrl = ctrl,
            accent = accent,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(50))
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                targetState = snapshot,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                        (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 })
                },
                label = "miniTrackSwap",
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        translationX = swipeX
                        alpha = 1f - (swipeX.absoluteValue / 240f).coerceIn(0f, 0.45f)
                    }
            ) { meta ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .drawBehind {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(accent.copy(alpha = 0.42f), Color.Transparent),
                                        radius = size.minDimension * 0.72f
                                    )
                                )
                            }
                            .graphicsLayer {
                                rotationZ = discSpinState?.value ?: 0f
                            }
                            .border(1.2.dp, accent.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        TrackCoverImage(
                            url = meta.coverUrl,
                            size = 44.dp,
                            cornerRadius = 22.dp
                        )
                        if (ctrl.isPlaying) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xDD0B0D14))
                                    .border(1.dp, Color(0x88FFFFFF), CircleShape)
                            )
                        }
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = meta.title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(meta.sourceColor)
                            )
                            Text(
                                text = meta.artist,
                                color = Color(0xFFB8BED0),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    ctrl.toggleLikeCurrent()
                },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (track.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Нравится",
                    tint = likeTint,
                    modifier = Modifier
                        .size(21.dp)
                        .graphicsLayer {
                            scaleX = likeScale
                            scaleY = likeScale
                        }
                )
            }
            val vividPlayAccent = remember(accent) { vividGlossColor(accent) }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(vividPlayAccent.copy(alpha = 0.36f), Color.Transparent),
                                radius = size.minDimension * 0.72f
                            )
                        )
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to blendDark(Color.White, vividPlayAccent, 0.56f),
                                0.46f to vividPlayAccent,
                                1.00f to blendDark(vividPlayAccent, Color.Black, 0.16f)
                            )
                        )
                    )
                    .border(0.9.dp, Color(0x72FFFFFF), CircleShape)
                    .bounceClick(pressedScale = 0.88f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ctrl.togglePlayPause()
                    },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = ctrl.isPlaying,
                    transitionSpec = {
                        (scaleIn(spring(dampingRatio = 0.58f)) + fadeIn(tween(140))) togetherWith
                            (scaleOut(tween(100)) + fadeOut(tween(100)))
                    },
                    label = "miniPlayMorph"
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Пауза / Играть",
                        tint = onAccent,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .bounceClick(pressedScale = 0.88f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ctrl.playNext()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Следующий трек",
                    tint = Color(0xE6FFFFFF),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

/**
 * Парящая Liquid Glass панель навигации с живой скользящей стеклянной капсулой активной вкладки.
 */
@Composable
fun YandexBottomNavBar(
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    accentColor: Color = YandexColors.Yellow,
    isFrostGlass: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val smoothAccent by animateColorAsState(accentColor, tween(durationMillis = 820, easing = SilkEase), label = "navAccent")
    val labels = remember { arrayOf("Волна", "Чарт", "Студия", "Медиатека") }
    val slideIndex by animateFloatAsState(
        targetValue = activeTab.coerceIn(0, 3).toFloat(),
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 380f),
        label = "navSlideCapsule"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        val pillShape = RoundedCornerShape(25.5.dp)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .figmaDropShadow(color = Color.Black, tintAlpha = 0.38f, cornerRadius = 31.dp, offsetY = 10.dp, spread = 14.dp)
                .liquidGlass(
                    shape = RoundedCornerShape(31.dp),
                    tint = if (isFrostGlass) Color(0xFF071528) else Color(0xFF10131D),
                    alphaTop = if (isFrostGlass) 0.56f else 0.66f,
                    alphaBottom = if (isFrostGlass) 0.40f else 0.52f,
                    borderAlphaTop = 0.44f,
                    borderAlphaBottom = 0.16f,
                    accentGlow = smoothAccent
                )
                .padding(horizontal = 5.dp, vertical = 5.dp)
        ) {
            val tabWidth = maxWidth / 4f

            // Концентрическая Liquid Glass капсула с оптическими бликами, мягкой аурой под иконкой и «жидким» растяжением при скольжении
            Box(
                modifier = Modifier
                    .width(tabWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val s = slideIndex
                        translationX = s * tabWidth.toPx()
                        val slideDelta = abs(s - activeTab.coerceIn(0, 3).toFloat()).coerceIn(0f, 1.5f)
                        scaleX = 1f + (slideDelta * 0.075f).coerceAtMost(0.105f)
                        scaleY = 1f - (slideDelta * 0.042f).coerceAtMost(0.055f)
                    }
                    .padding(horizontal = 2.dp, vertical = 0.5.dp)
                    .figmaDropShadow(
                        color = Color.Black,
                        tintAlpha = 0.28f,
                        cornerRadius = 25.5.dp,
                        offsetY = 3.dp,
                        spread = 6.dp
                    )
                    .clip(pillShape)
                    .drawWithCache {
                        val vividNav = vividGlossColor(smoothAccent)
                        val w = size.width
                        val h = size.height
                        val cornerPx = 25.5.dp.toPx()
                        val cornerR = CornerRadius(cornerPx, cornerPx)
                        val rimWidth = 0.9.dp.toPx()
                        val halfRim = rimWidth * 0.5f
                        val rimOffset = Offset(halfRim, halfRim)
                        val rimSize = Size((w - rimWidth).coerceAtLeast(1f), (h - rimWidth).coerceAtLeast(1f))
                        val rimCornerR = CornerRadius((cornerPx - halfRim).coerceAtLeast(0f), (cornerPx - halfRim).coerceAtLeast(0f))
                        val rimStroke = Stroke(width = rimWidth)

                        val bodyBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to (if (isFrostGlass) Color(0x52122B46) else Color(0x521E2436)),
                                0.48f to (if (isFrostGlass) Color(0x3A0B1E33) else Color(0x3E151A28)),
                                1.00f to blendDark(if (isFrostGlass) Color(0xFF0A1D32) else Color(0xFF121723), vividNav, 0.16f).copy(alpha = 0.50f)
                            )
                        )
                        val crownSheen = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.00f to Color.White.copy(alpha = 0.22f),
                                0.52f to Color.White.copy(alpha = 0.05f),
                                1.00f to Color.Transparent
                            ),
                            center = Offset(w * 0.5f, -h * 0.34f),
                            radius = (w * 0.72f).coerceAtLeast(1f)
                        )
                        val iconAura = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.00f to vividNav.copy(alpha = 0.22f),
                                0.55f to vividNav.copy(alpha = 0.06f),
                                1.00f to Color.Transparent
                            ),
                            center = Offset(w * 0.5f, h * 0.36f),
                            radius = (w * 0.54f).coerceAtLeast(1f)
                        )
                        val bottomCaustic = Brush.radialGradient(
                            colors = listOf(vividNav.copy(alpha = 0.18f), Color.Transparent),
                            center = Offset(w * 0.5f, h * 1.12f),
                            radius = (w * 0.55f).coerceAtLeast(1f)
                        )
                        val rimBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.White.copy(alpha = 0.38f),
                                0.24f to Color.White.copy(alpha = 0.08f),
                                0.52f to Color.White.copy(alpha = 0.02f),
                                0.80f to vividNav.copy(alpha = 0.08f),
                                1.00f to vividNav.copy(alpha = 0.28f)
                            )
                        )
                        val topArcStart = (cornerPx * 0.72f).coerceAtMost(w * 0.45f)
                        val topArcEnd = (w - topArcStart).coerceAtLeast(topArcStart + 1f)
                        val topArcY = 0.7.dp.toPx()
                        val topArcWidth = 0.55.dp.toPx()
                        val topArcBrush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.50f to Color.White.copy(alpha = 0.32f),
                                1.00f to Color.Transparent
                            ),
                            startX = topArcStart,
                            endX = topArcEnd
                        )
                        onDrawBehind {
                            drawRoundRect(brush = bodyBrush, cornerRadius = cornerR)
                            drawRoundRect(brush = crownSheen, cornerRadius = cornerR)
                            drawRoundRect(brush = iconAura, cornerRadius = cornerR)
                            drawRoundRect(brush = bottomCaustic, cornerRadius = cornerR)
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = rimOffset,
                                size = rimSize,
                                cornerRadius = rimCornerR,
                                style = rimStroke
                            )
                            drawLine(
                                brush = topArcBrush,
                                start = Offset(topArcStart, topArcY),
                                end = Offset(topArcEnd, topArcY),
                                strokeWidth = topArcWidth
                            )
                        }
                    }
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                (0..3).forEach { idx ->
                    val selected = activeTab == idx
                    val tint by animateColorAsState(
                        targetValue = if (selected) Color(0xFFF7FAFF) else Color(0x9ED8E0F0),
                        animationSpec = tween(durationMillis = 320, easing = SilkEase),
                        label = "navTint_$idx"
                    )
                    val activeIconTint by animateColorAsState(
                        targetValue = if (selected) vividGlossColor(smoothAccent) else Color(0xA6D8E0F0),
                        animationSpec = tween(durationMillis = 280, easing = SilkEase),
                        label = "navIconTint_$idx"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.06f else 0.96f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                        label = "navScale_$idx"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(pillShape)
                            .bounceClick(pressedScale = 0.90f) {
                                if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectTab(idx)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier.graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                            ) {
                                when (idx) {
                                    0 -> YandexStarburstIcon(
                                        tint = activeIconTint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    1 -> Icon(
                                        imageVector = Icons.Rounded.Equalizer,
                                        contentDescription = "Чарт и тренды",
                                        tint = activeIconTint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    2 -> Icon(
                                        imageVector = Icons.Rounded.Album,
                                        contentDescription = "Студия ZMusic",
                                        tint = activeIconTint,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    else -> Icon(
                                        imageVector = if (selected) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = "Медиатека",
                                        tint = activeIconTint,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = labels[idx],
                                color = tint,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartTrendsTabScreen(
    ctrl: ZAudioController,
    onOpenSearch: () -> Unit,
    onOpenPlayer: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit
) {
    val bottomPad = rememberListBottomPadding()
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(400), label = "chartAccent")

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenAmbientHeaderGlow(auraColor = ctrl.auraColor)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(bottom = bottomPad)
        ) {
            item(key = "chart_top") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Чарт и тренды",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .liquidGlass(
                                    shape = CircleShape,
                                    tint = Color(0xFF1A1822),
                                    alphaTop = 0.60f,
                                    alphaBottom = 0.42f
                                )
                                .bounceClick(pressedScale = 0.90f, onClick = onOpenSearch),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = "Поиск",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    MusicSourceSwitcherBar(
                        activeSource = ctrl.activeMusicSource,
                        onSelect = { ctrl.selectMusicSource(it) },
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
            itemsIndexed(ctrl.chartTracks, key = { idx, t -> "ch_${t.id}_$idx" }) { idx, track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (idx < 3) {
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .padding(end = 4.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(accent.copy(alpha = if (idx == 0) 0.28f else 0.16f))
                                .padding(vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${idx + 1}",
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    } else {
                        Text(
                            text = "${idx + 1}",
                            color = YandexColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(28.dp)
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        YandexCompactTrackRow(
                            track = track,
                            isCurrent = track.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = ctrl.isTrackDownloaded(track.id),
                            onClick = {
                                ctrl.playTrackFromList(
                                    ctrl.chartTracks.toList(),
                                    idx,
                                    "Чарт • ${ctrl.activeMusicSource.title}",
                                    "Чарт • ${ctrl.activeMusicSource.shortBadge}"
                                )
                                onOpenPlayer()
                            },
                            onMoreClick = { onTrackMenu(track) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> GlassSegmentedControl(
    items: List<T>,
    selected: T?,
    label: (T) -> String,
    accent: Color,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x0DFFFFFF))
            .border(0.8.dp, Color(0x1AFFFFFF), RoundedCornerShape(16.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            val sel = selected == item
            val textColor by animateColorAsState(
                if (sel) Color.White else Color(0xFF9BA6BC),
                tween(180),
                label = "segTxt_${label(item)}"
            )
            val selShape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(selShape)
                    .then(
                        if (sel) {
                            Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(accent.copy(alpha = 0.28f), accent.copy(alpha = 0.15f))
                                    )
                                )
                                .border(
                                    0.9.dp,
                                    Brush.verticalGradient(
                                        listOf(Color(0x55FFFFFF), accent.copy(alpha = 0.45f))
                                    ),
                                    selShape
                                )
                        } else {
                            Modifier
                        }
                    )
                    .bounceClick(pressedScale = 0.96f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(item)
                    }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label(item),
                    color = textColor,
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WaveMoodSheetContent(
    ctrl: ZAudioController,
    @Suppress("UNUSED_PARAMETER") onSelected: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(320), label = "waveSheetAccent")
    val hasAnyFilter = ctrl.waveMood != null || ctrl.waveCharacter != null || ctrl.waveLanguage != null || ctrl.waveAllPlatformsMix
    val sectionLabelColor = Color(0xFF8C99B2)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // --- Заголовок + активная формула волны ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Моя волна",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = ctrl.currentWaveTuning().summaryChipLabel(ctrl.waveAllPlatformsMix),
                    color = sectionLabelColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            if (hasAnyFilter) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x14FFFFFF))
                        .border(0.8.dp, Color(0x22FFFFFF), RoundedCornerShape(50))
                        .bounceClick(pressedScale = 0.94f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.resetToDefaultWave()
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Сбросить",
                        color = accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // --- 1. МОТИВ (2 ровных ряда, всё видно сразу без скрытой прокрутки) ---
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "МОТИВ",
                color = sectionLabelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            val moodsTop = WaveMood.entries.take(3)
            val moodsBottom = WaveMood.entries.drop(3)
            listOf(moodsTop, moodsBottom).forEach { rowMoods ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowMoods.forEach { mood ->
                        val sel = ctrl.waveMood == mood
                        val bg by animateColorAsState(
                            if (sel) mood.accent.copy(alpha = 0.20f) else Color(0x0DFFFFFF),
                            tween(180),
                            label = "wMoodBg_${mood.id}"
                        )
                        val borderCol by animateColorAsState(
                            if (sel) mood.accent.copy(alpha = 0.72f) else Color(0x18FFFFFF),
                            tween(180),
                            label = "wMoodBorder_${mood.id}"
                        )
                        val chipShape = RoundedCornerShape(14.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(chipShape)
                                .background(bg)
                                .border(if (sel) 1.dp else 0.8.dp, borderCol, chipShape)
                                .bounceClick(pressedScale = 0.96f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.selectWaveMood(mood)
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .drawBehind {
                                            if (sel) {
                                                drawCircle(
                                                    color = mood.accent.copy(alpha = 0.42f),
                                                    radius = size.minDimension * 1.15f
                                                )
                                            }
                                        }
                                        .clip(CircleShape)
                                        .background(mood.accent)
                                )
                                Text(
                                    text = mood.title,
                                    color = if (sel) Color.White else Color(0xFFC8D2E6),
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- 2. ХАРАКТЕР (единый стеклянный сегмент) ---
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ХАРАКТЕР",
                color = sectionLabelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            GlassSegmentedControl(
                items = WaveCharacter.entries,
                selected = ctrl.waveCharacter,
                label = { it.title },
                accent = accent,
                onSelect = { ctrl.selectWaveCharacter(it) }
            )
        }

        // --- 3. ЯЗЫК (единый стеклянный сегмент) ---
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ЯЗЫК",
                color = sectionLabelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            GlassSegmentedControl(
                items = WaveLanguage.entries,
                selected = ctrl.waveLanguage,
                label = { it.title },
                accent = accent,
                onSelect = { ctrl.selectWaveLanguage(it) }
            )
        }

        // --- 4. ПЛОЩАДКА (единая матовая карточка с Switch + компактные пилюли) ---
        val allFiveSelected = ctrl.waveAllPlatformsMix
        val cardShape = RoundedCornerShape(18.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ПЛОЩАДКА",
                color = sectionLabelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(Color(0x0CFFFFFF))
                    .border(0.8.dp, Color(0x18FFFFFF), cardShape)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.toggleWaveAllPlatformsMix()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Все 5 площадок",
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Микс из Яндекс, SC, YouTube, Spotify и VK",
                            color = sectionLabelColor,
                            fontSize = 11.5.sp
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = allFiveSelected,
                        onCheckedChange = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.toggleWaveAllPlatformsMix(enabled)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF0A0D14),
                            checkedTrackColor = accent,
                            uncheckedThumbColor = Color(0xFFB8C2D6),
                            uncheckedTrackColor = Color(0x1FFFFFFF),
                            uncheckedBorderColor = Color(0x28FFFFFF)
                        )
                    )
                }

                HorizontalDivider(
                    color = Color(0x12FFFFFF),
                    thickness = 0.7.dp,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .graphicsLayer { alpha = if (allFiveSelected) 0.45f else 1f },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MusicSource.cloudSources.forEach { src ->
                        val sel = !allFiveSelected && ctrl.activeMusicSource == src
                        val pShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(pShape)
                                .background(if (sel) src.accentColor.copy(alpha = 0.22f) else Color(0x0BFFFFFF))
                                .border(
                                    width = if (sel) 0.9.dp else 0.7.dp,
                                    color = if (sel) src.accentColor.copy(alpha = 0.70f) else Color(0x18FFFFFF),
                                    shape = pShape
                                )
                                .bounceClick(pressedScale = 0.95f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.selectWaveSingleSource(src)
                                }
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(src.accentColor)
                                )
                                Text(
                                    text = src.title,
                                    color = if (sel) Color.White else Color(0xFFC5CEE0),
                                    fontSize = 12.5.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- 5. ОФОРМЛЕНИЕ (компактные стеклянные свотчи тем) ---
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ОФОРМЛЕНИЕ",
                color = sectionLabelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ctrl.availableVisualThemes().forEach { th ->
                    val sel = ctrl.visualTheme == th
                    val chipBg by animateColorAsState(
                        if (sel) th.accent.copy(alpha = 0.18f) else Color(0x0DFFFFFF),
                        tween(200),
                        label = "themeBg_${th.name}"
                    )
                    val borderCol by animateColorAsState(
                        if (sel) th.accent.copy(alpha = 0.72f) else Color(0x18FFFFFF),
                        tween(200),
                        label = "themeBorder_${th.name}"
                    )
                    val previewCols = remember(th, ctrl.auraColor) {
                        themePreviewColors(th, ctrl.auraColor)
                    }
                    val thShape = RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(thShape)
                            .background(chipBg)
                            .border(if (sel) 1.dp else 0.8.dp, borderCol, thShape)
                            .bounceClick(pressedScale = 0.95f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                ctrl.selectVisualTheme(th)
                            }
                            .padding(start = 8.dp, end = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Brush.linearGradient(previewCols))
                                .border(0.8.dp, Color(0x44FFFFFF), RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = th.title,
                            color = if (sel) Color.White else Color(0xFFC8D2E6),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Верхняя пилюля «❄ 2026»: короткий тап открывает итоги года,
 * а удержание и свайп влево (или вправо при активном снеге) переключают снегопад и новогоднее поздравление.
 */
@Composable
private fun NewYearSnowTogglePill(
    snowEnabled: Boolean,
    onOpenYearRecap: () -> Unit,
    onToggleSnow: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val currentSnowEnabled by rememberUpdatedState(snowEnabled)
    val currentOnToggleSnow by rememberUpdatedState(onToggleSnow)
    val currentOnOpenYearRecap by rememberUpdatedState(onOpenYearRecap)

    val maxLeftPx = with(density) { 20.dp.toPx() }
    val maxRightPx = with(density) { 14.dp.toPx() }
    val triggerThresholdPx = with(density) { 13.dp.toPx() }

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragTargetPx by remember { mutableFloatStateOf(0f) }

    val badgeShiftPx by animateFloatAsState(
        targetValue = dragTargetPx,
        animationSpec = if (isDragging) {
            snap()
        } else {
            spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "newYearBadgeShift"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !isDragging) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "newYearPillScale"
    )

    val pullProgress = ((-badgeShiftPx) / maxLeftPx).coerceIn(0f, 1f)
    val activeVisual = if (snowEnabled) 1f else pullProgress
    val pillTint by animateColorAsState(
        targetValue = if (snowEnabled || pullProgress > 0.2f) Color(0xFF132A40) else Color(0xFF1A2034),
        animationSpec = tween(durationMillis = 280, easing = SilkEase),
        label = "newYearPillTint"
    )
    val borderTop by animateFloatAsState(
        targetValue = if (snowEnabled || pullProgress > 0.2f) 0.78f else 0.56f,
        animationSpec = tween(durationMillis = 260, easing = SilkEase),
        label = "newYearPillBorderTop"
    )
    val snowTint by animateColorAsState(
        targetValue = if (snowEnabled || pullProgress > 0.45f) Color(0xFFD9FBFF) else Color(0xFF8BE9FF),
        animationSpec = tween(durationMillis = 220, easing = SilkEase),
        label = "newYearSnowTint"
    )
    val snowRotation = if (snowEnabled) {
        val infinite = rememberInfiniteTransition(label = "newYearSnowSpin")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing)
            ),
            label = "newYearSnowSpinAngle"
        ).value
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .height(34.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .liquidGlass(
                shape = RoundedCornerShape(50),
                tint = pillTint,
                alphaTop = 0.68f + activeVisual * 0.08f,
                alphaBottom = 0.44f + activeVisual * 0.08f,
                borderAlphaTop = borderTop,
                borderAlphaBottom = 0.18f + activeVisual * 0.16f,
                accentGlow = Color(0xFF56E4FF)
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    isPressed = true
                    var accumX = 0f
                    var accumY = 0f
                    var dragged = false
                    var cancelled = false
                    var thresholdTriggered = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                            if (change == null) {
                                cancelled = true
                                break
                            }
                            if (!change.pressed) {
                                break
                            }
                            val delta = change.positionChange()
                            accumX += delta.x
                            accumY += delta.y

                            if (!dragged) {
                                val slop = viewConfig.touchSlop * 0.45f
                                if (abs(accumX) > slop && abs(accumX) >= abs(accumY) * 0.65f) {
                                    dragged = true
                                    isDragging = true
                                    change.consume()
                                } else if (abs(accumY) > viewConfig.touchSlop * 1.2f && abs(accumY) > abs(accumX) * 1.4f) {
                                    cancelled = true
                                    break
                                }
                            } else {
                                change.consume()
                            }

                            if (dragged) {
                                val visualShift = when {
                                    accumX < 0f -> {
                                        val mag = -accumX
                                        if (mag <= maxLeftPx) -mag
                                        else -(maxLeftPx + (mag - maxLeftPx) * 0.22f)
                                    }
                                    currentSnowEnabled -> {
                                        if (accumX <= maxRightPx) accumX
                                        else maxRightPx + (accumX - maxRightPx) * 0.22f
                                    }
                                    else -> {
                                        accumX * 0.15f
                                    }
                                }
                                dragTargetPx = visualShift

                                val crossed = if (currentSnowEnabled) {
                                    accumX <= -triggerThresholdPx || accumX >= triggerThresholdPx
                                } else {
                                    accumX <= -triggerThresholdPx
                                }
                                if (crossed && !thresholdTriggered) {
                                    thresholdTriggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                } else if (!crossed && thresholdTriggered) {
                                    thresholdTriggered = false
                                }
                            }
                        }
                    } finally {
                        isPressed = false
                        isDragging = false
                        dragTargetPx = 0f
                    }

                    if (dragged && thresholdTriggered) {
                        currentOnToggleSnow(!currentSnowEnabled)
                    } else if (!dragged && !cancelled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnOpenYearRecap()
                    }
                }
            }
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier.graphicsLayer {
                    val s = 1f + pullProgress * 0.18f + (if (snowEnabled) 0.06f else 0f)
                    scaleX = s
                    scaleY = s
                    rotationZ = snowRotation + pullProgress * -36f
                },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "❄",
                    color = snowTint,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            YandexYear2026Badge(
                compact = true,
                modifier = Modifier.graphicsLayer {
                    translationX = badgeShiftPx
                }
            )
        }
    }
}

/**
 * Аккуратная стеклянная карточка новогоднего поздравления.
 * Появляется на ~3.6 секунды при включении снегопада и плавно исчезает, оставляя только снег.
 */
@Composable
private fun HolidayGreetingOverlay(
    visible: Boolean,
    greeting: HolidayGreeting,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 420, easing = SilkEase)
        ) { -it / 2 } + scaleIn(
            initialScale = 0.94f,
            animationSpec = tween(durationMillis = 420, easing = SilkEase)
        ) + fadeIn(animationSpec = tween(durationMillis = 360, easing = SilkEase)),
        exit = slideOutVertically(
            animationSpec = tween(durationMillis = 460, easing = SilkEase)
        ) { -it / 3 } + scaleOut(
            targetScale = 0.96f,
            animationSpec = tween(durationMillis = 460, easing = SilkEase)
        ) + fadeOut(animationSpec = tween(durationMillis = 420, easing = SilkEase)),
        modifier = modifier
    ) {
        val cardShape = RoundedCornerShape(22.dp)
        Row(
            modifier = Modifier
                .figmaDropShadow(
                    color = Color.Black,
                    tintAlpha = 0.44f,
                    cornerRadius = 22.dp,
                    offsetY = 8.dp,
                    spread = 14.dp
                )
                .clip(cardShape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xEE10192A), Color(0xEA0B1220))
                    )
                )
                .border(
                    width = 0.85.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            greeting.accentColor.copy(alpha = 0.46f),
                            Color(0x28FFFFFF),
                            greeting.secondaryColor.copy(alpha = 0.34f)
                        )
                    ),
                    shape = cardShape
                )
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                greeting.accentColor.copy(alpha = 0.32f),
                                greeting.accentColor.copy(alpha = 0.10f)
                            )
                        )
                    )
                    .border(0.75.dp, greeting.accentColor.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = greeting.icon,
                    color = Color(0xFFF7FAFF),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = greeting.title,
                    color = Color(0xFFF7FAFF),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = greeting.subtitle,
                    color = Color(0xB8C7DDF0),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
