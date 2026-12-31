package com.zmusic.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.zmusic.mobile.R
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.zmusic.mobile.model.EqPreset
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.RepeatMode
import com.zmusic.mobile.model.StreamQuality
import com.zmusic.mobile.model.StudioSoundMode
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.network.DpiBypass
import com.zmusic.mobile.network.DpiBypassMode
import com.zmusic.mobile.network.GitHubUpdater
import com.zmusic.mobile.model.ZVisualTheme
import com.zmusic.mobile.player.ZAudioController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.max

private data class PlayerMetaSnapshot(
    val id: String,
    val title: String,
    val artist: String
)

/**
 * Полноэкранный плеер с плавной сменой градиента, морфингом кнопки Play/Pause,
 * живым караоке без дёрганий и физикой свайпа 1:1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenPlayerSheet(
    ctrl: ZAudioController,
    onClosingStart: () -> Unit = {},
    onClose: () -> Unit,
    onSearchArtist: (String, MusicSource?) -> Unit,
    onOpenAlbum: (TrackItem) -> Unit = {}
) {
    val track = ctrl.currentTrack
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rootViewH = LocalView.current.height.toFloat()
    val fallbackH = with(density) { (LocalConfiguration.current.screenHeightDp + 100).dp.toPx() }
    val screenHeightPx = max(rootViewH, fallbackH)
    val dismissThresholdPx = with(density) { 145.dp.toPx() }
    val dragSheetShape = remember { RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp) }

    var showLyrics by remember { mutableStateOf(false) }
    var showQueueScreen by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showDeviceSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showFxSheet by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }

    var dragY by remember { mutableFloatStateOf(screenHeightPx) }

    LaunchedEffect(Unit) {
        animate(
            initialValue = dragY,
            targetValue = 0f,
            animationSpec = spring(dampingRatio = 0.88f, stiffness = 200f)
        ) { value, _ -> dragY = value }
    }

    fun animateClose() {
        if (isClosing) return
        isClosing = true
        onClosingStart()
        scope.launch {
            animate(
                initialValue = dragY,
                targetValue = screenHeightPx,
                animationSpec = tween(durationMillis = 420, easing = VelvetCloseEase)
            ) { value, _ -> dragY = value }
            onClose()
        }
    }

    BackHandler {
        when {
            showQueueScreen -> showQueueScreen = false
            showLyrics -> showLyrics = false
            else -> animateClose()
        }
    }

    val (targetBgTop, targetBgBottom) = remember(ctrl.auraColor, ctrl.visualTheme) {
        playerGradientForTheme(ctrl.visualTheme, ctrl.auraColor)
    }
    val bgTop by animateColorAsState(targetBgTop, tween(durationMillis = 1150, easing = SilkEase), label = "playerBgTop")
    val bgBottom by animateColorAsState(targetBgBottom, tween(durationMillis = 1150, easing = SilkEase), label = "playerBgBottom")
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(durationMillis = 850, easing = SilkEase), label = "playerAccent")
    val onAccent = contentColorOnAccent(accent)

    val bpmPulseState = rememberSmoothBeatPulse(
        bpmPulseFlow = ctrl.bpmPulseFlow,
        enabled = !showLyrics && !showQueueScreen && ctrl.isPlaying && ctrl.bpmPulseEnabled
    )
    val tiltState = LocalLiquidGlassTilt.current ?: rememberDeviceTiltOffset(ctrl.motionCoverEnabled && !showLyrics && !showQueueScreen)
    val playerBackdrop = rememberLiquidGlassBackdropState()
    var crownTapStreak by remember { mutableIntStateOf(0) }

    val playingCoverScale by animateFloatAsState(
        targetValue = if (ctrl.isPlaying) 1f else 0.91f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "playingCoverScale"
    )
    val playCorner by animateDpAsState(
        targetValue = if (ctrl.isPlaying) 24.dp else 36.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "playCorner"
    )

    val liked = track?.liked == true
    val heartScale by animateFloatAsState(
        targetValue = if (liked) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.38f, stiffness = Spring.StiffnessMedium),
        label = "heartBounce"
    )
    val heartTint by animateColorAsState(
        targetValue = if (liked) YandexColors.CoralHeart else YandexColors.TextSecondary,
        animationSpec = tween(durationMillis = 320, easing = SilkEase),
        label = "heartTint"
    )

    var showHeartBurst by remember { mutableStateOf(false) }
    LaunchedEffect(showHeartBurst) {
        if (showHeartBurst) {
            delay(650L)
            showHeartBurst = false
        }
    }

    // Затемнение подложки
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .graphicsLayer {
                val p = (dragY / screenHeightPx).coerceIn(0f, 1f)
                alpha = 1f - p * 0.85f
            }
            .background(Color(0xCC000000))
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val y = dragY.coerceAtLeast(0f)
                translationY = y
                shape = dragSheetShape
                clip = y > 3f
            }
            .pointerInput(showLyrics, showQueueScreen) {
                if (showLyrics || showQueueScreen) return@pointerInput
                val tracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onVerticalDrag = { change, dragAmount ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragY = (dragY + dragAmount).coerceAtLeast(0f)
                    },
                    onDragEnd = {
                        val velY = tracker.calculateVelocity().y
                        if (dragY > dismissThresholdPx || velY > 950f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            animateClose()
                        } else {
                            val startY = dragY
                            scope.launch {
                                animate(
                                    initialValue = startY,
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 240f)
                                ) { value, _ -> dragY = value }
                            }
                        }
                    },
                    onDragCancel = {
                        val startY = dragY
                        scope.launch {
                            animate(
                                initialValue = startY,
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.88f, stiffness = 380f)
                            ) { value, _ -> dragY = value }
                        }
                    }
                )
            }
    ) {
        // Живая 120 FPS сцена выбранной темы — записывается в GPU-бэкдроп для реального преломления всех стеклянных элементов плеера!
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to bgTop,
                            0.26f to lerp(bgTop, bgBottom, 0.22f),
                            0.54f to lerp(bgTop, bgBottom, 0.56f),
                            0.80f to lerp(bgTop, bgBottom, 0.85f),
                            1.00f to bgBottom
                        )
                    )
                )
                .recordLiquidGlassBackdrop(playerBackdrop)
        ) {
            HomeWaveAuraBackground(
                auraColor = ctrl.auraColor,
                isPlaying = ctrl.isPlaying || ctrl.isLoadingTrack,
                visualTheme = ctrl.visualTheme,
                paused = showQueueScreen,
                bpmPulseFlow = ctrl.bpmPulseFlow,
                centerYFraction = 0.375f,
                modifier = Modifier.fillMaxSize()
            )
        }

        CompositionLocalProvider(LocalLiquidGlassBackdrop provides playerBackdrop) {
        Crossfade(
            targetState = showQueueScreen,
            animationSpec = tween(durationMillis = 380, easing = VelvetOpenEase),
            label = "playerOrQueue",
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) { queueOpen ->
            if (queueOpen) {
                FullScreenQueueView(
                    ctrl = ctrl,
                    onCollapseAll = { animateClose() },
                    onCloseQueue = { showQueueScreen = false },
                    onOpenDevices = { showDeviceSheet = true }
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // --- Индикатор свайпа вниз ---
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp, bottom = 2.dp)
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x45FFFFFF))
                    )

                    // --- Верхняя панель ---
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { animateClose() }) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Свернуть",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Text(
                            text = ctrl.activeSourceTitle,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        )
                        IconButton(onClick = { showDeviceSheet = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Cast,
                                contentDescription = "Выберите устройство",
                                tint = Color(0xFFD0D6E4),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(onClick = { showQueueScreen = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "Очередь",
                                tint = Color(0xFFD0D6E4),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // --- Карусель обложек (с запасом сверху под корону Артаса) или караоке ---
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        val isFrostVortex = ctrl.visualTheme == ZVisualTheme.ARTHAS_SECRET
                        val coverSide = if (isFrostVortex) {
                            minOf(
                                maxWidth - 68.dp,
                                (maxHeight - 36.dp) / 1.26f
                            ).coerceIn(172.dp, 306.dp)
                        } else {
                            minOf(
                                maxWidth - 48.dp,
                                maxHeight - 20.dp
                            ).coerceIn(156.dp, 322.dp)
                        }
                        val crownSidePad = if (isFrostVortex) (coverSide * 0.12f).coerceIn(26.dp, 38.dp) else 0.dp
                        val pageSlotW = coverSide + crownSidePad * 2f
                        val horizPad = ((maxWidth - pageSlotW) / 2f).coerceAtLeast(4.dp)

                        Crossfade(
                            targetState = showLyrics,
                            animationSpec = tween(durationMillis = 380, easing = VelvetOpenEase),
                            label = "coverOrLyrics"
                        ) { lyricsVisible ->
                            if (!lyricsVisible) {
                                key(ctrl.queueVersion) {
                                    val queueSize = max(1, ctrl.playQueue.size)
                                    val safeIdx = ctrl.currentIndex.coerceIn(0, queueSize - 1)
                                    val pagerState = rememberPagerState(initialPage = safeIdx) { queueSize }
                                    var isUserDragging by remember { mutableStateOf(false) }
                                    var pendingUserSwipe by remember { mutableStateOf(false) }

                                    LaunchedEffect(pagerState) {
                                        pagerState.interactionSource.interactions.collect { interaction ->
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

                                    LaunchedEffect(pagerState) {
                                        snapshotFlow { pagerState.isScrollInProgress to pagerState.settledPage }
                                            .distinctUntilChanged()
                                            .collect { (inProgress, settled) ->
                                                if (!inProgress && pendingUserSwipe) {
                                                    pendingUserSwipe = false
                                                    if (settled != ctrl.currentIndex && settled in ctrl.playQueue.indices) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        ctrl.playQueueIndex(settled)
                                                    }
                                                }
                                            }
                                    }

                                    LaunchedEffect(ctrl.currentIndex, queueSize) {
                                        val target = ctrl.currentIndex.coerceIn(0, queueSize - 1)
                                        if (!isUserDragging &&
                                            (pagerState.currentPage != target || abs(pagerState.currentPageOffsetFraction) > 0.005f)
                                        ) {
                                            pendingUserSwipe = false
                                            if (abs(target - pagerState.currentPage) > 2) {
                                                pagerState.scrollToPage(target)
                                            } else {
                                                pagerState.animateScrollToPage(
                                                    page = target,
                                                    animationSpec = spring(
                                                        dampingRatio = 0.86f,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    LaunchedEffect(isUserDragging, pagerState.isScrollInProgress, ctrl.currentIndex, queueSize) {
                                        if (!isUserDragging && !pagerState.isScrollInProgress && !pendingUserSwipe) {
                                            val target = ctrl.currentIndex.coerceIn(0, queueSize - 1)
                                            if (pagerState.currentPage != target || abs(pagerState.currentPageOffsetFraction) > 0.01f) {
                                                pagerState.scrollToPage(target)
                                            }
                                        }
                                    }

                                    HorizontalPager(
                                        state = pagerState,
                                        contentPadding = PaddingValues(horizontal = horizPad),
                                        pageSpacing = if (isFrostVortex) 4.dp else 18.dp,
                                        beyondViewportPageCount = 1,
                                        modifier = Modifier.fillMaxSize()
                                    ) { page ->
                                        val item = ctrl.playQueue.getOrNull(page)
                                        val isCurrent = page == ctrl.currentIndex
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val off = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                                        .absoluteValue
                                                        .coerceIn(0f, 1f)
                                                    val focus = 1f - off
                                                    val rawP = if (ctrl.isPlaying && ctrl.bpmPulseEnabled) {
                                                        val v = bpmPulseState.value
                                                        if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
                                                    } else 0f
                                                    val pulseBoost = rawP * 0.024f * focus * focus
                                                    val sc = lerp(0.86f, playingCoverScale + pulseBoost, focus)
                                                    scaleX = sc
                                                    scaleY = sc
                                                    val tiltWeight = if (ctrl.motionCoverEnabled) focus * focus else 0f
                                                    if (tiltWeight > 0.001f) {
                                                        val tilt = tiltState.value
                                                        cameraDistance = 16f * this.density
                                                        rotationX = tilt.y * 6.5f * tiltWeight
                                                        rotationY = -tilt.x * 6.5f * tiltWeight
                                                        translationX = tilt.x * 4.5f * tiltWeight
                                                        translationY = tilt.y * 4.5f * tiltWeight
                                                    } else {
                                                        rotationX = 0f
                                                        rotationY = 0f
                                                        translationX = 0f
                                                        translationY = 0f
                                                    }
                                                    alpha = lerp(0.56f, 1f, focus)
                                                }
                                                .padding(
                                                    top = if (isFrostVortex) 8.dp else 0.dp,
                                                    bottom = if (isFrostVortex) 12.dp else 0.dp
                                                )
                                                .pointerInput(item?.id) {
                                                    detectTapGestures(
                                                        onDoubleTap = {
                                                            if (isCurrent && item != null) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                if (!item.liked) ctrl.toggleLikeCurrent()
                                                                showHeartBurst = true
                                                            }
                                                        }
                                                    )
                                                },
                                            contentAlignment = if (isFrostVortex) Alignment.BottomCenter else Alignment.Center
                                        ) {
                                            Box(contentAlignment = Alignment.TopCenter) {
                                                TrackCoverImage(
                                                    url = item?.coverUrl.orEmpty(),
                                                    size = coverSide,
                                                    cornerRadius = 20.dp,
                                                    preloaded = if (isCurrent) ctrl.currentCoverImage else null
                                                )
                                                if (ctrl.visualTheme == ZVisualTheme.CYBERPUNK) {
                                                    // Sleek rendered metallic-holographic Night-City glass bezel
                                                    Box(
                                                        modifier = Modifier
                                                            .matchParentSize()
                                                            .border(
                                                                width = 1.15.dp,
                                                                brush = Brush.linearGradient(
                                                                    colorStops = arrayOf(
                                                                        0.00f to Color(0x9900F0FF),
                                                                        0.32f to Color(0x28FFFFFF),
                                                                        0.66f to Color(0x18FFFFFF),
                                                                        1.00f to Color(0x88FF2A85)
                                                                    )
                                                                ),
                                                                shape = RoundedCornerShape(20.dp)
                                                            )
                                                            .background(
                                                                brush = Brush.verticalGradient(
                                                                    colorStops = arrayOf(
                                                                        0.00f to Color(0x1CFFFFFF),
                                                                        0.18f to Color.Transparent,
                                                                        0.86f to Color.Transparent,
                                                                        1.00f to Color(0x1400F0FF)
                                                                    )
                                                                ),
                                                                shape = RoundedCornerShape(20.dp)
                                                            )
                                                    )
                                                    Canvas(
                                                        modifier = Modifier
                                                            .size(coverSide + 12.dp)
                                                            .offset(y = (-6).dp)
                                                    ) {
                                                        val len = 18.dp.toPx()
                                                        val sw = 1.5.dp.toPx()
                                                        val gSw = 4.2.dp.toPx()
                                                        val w = size.width
                                                        val h = size.height
                                                        val cCyan = Color(0xE000F0FF)
                                                        val cCyanGlow = Color(0x3800F0FF)
                                                        val cPink = Color(0xCCFF2A85)
                                                        val cPinkGlow = Color(0x32FF2A85)
                                                        drawLine(cCyanGlow, Offset(0f, 0f), Offset(len, 0f), gSw)
                                                        drawLine(cCyanGlow, Offset(0f, 0f), Offset(0f, len), gSw)
                                                        drawLine(cCyan, Offset(0f, 0f), Offset(len, 0f), sw)
                                                        drawLine(cCyan, Offset(0f, 0f), Offset(0f, len), sw)
                                                        drawLine(cPinkGlow, Offset(w - len, h), Offset(w, h), gSw)
                                                        drawLine(cPinkGlow, Offset(w, h - len), Offset(w, h), gSw)
                                                        drawLine(cPink, Offset(w - len, h), Offset(w, h), sw)
                                                        drawLine(cPink, Offset(w, h - len), Offset(w, h), sw)
                                                    }
                                                }
                                                if (isFrostVortex) {
                                                    Box(
                                                        modifier = Modifier
                                                            .matchParentSize()
                                                            .border(
                                                                width = 1.1.dp,
                                                                brush = Brush.linearGradient(
                                                                    listOf(
                                                                        Color(0x88BCEEFF),
                                                                        Color(0x301A8EE8),
                                                                        Color(0x66DCF8FF)
                                                                    )
                                                                ),
                                                                shape = RoundedCornerShape(20.dp)
                                                            )
                                                    )
                                                    ArthasHelmCrownOverlay(
                                                        secretMode = true,
                                                        bpmPulseFlow = ctrl.bpmPulseFlow,
                                                        animate = isCurrent && !com.zmusic.mobile.perf.DevicePerf.liteMode,
                                                        alphaProvider = {
                                                            val o = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                                                .absoluteValue
                                                                .coerceIn(0f, 1f)
                                                            (1f - o * 1.75f).coerceIn(0f, 1f)
                                                        },
                                                        modifier = Modifier
                                                            .width(coverSide * 0.96f)
                                                            .height(coverSide * 0.30f)
                                                            .offset(y = -(coverSide * 0.16f))
                                                    )
                                                }
                                            }
                                            if (isCurrent) {
                                                androidx.compose.animation.AnimatedVisibility(
                                                    visible = showHeartBurst,
                                                    enter = scaleIn(
                                                        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium)
                                                    ) + fadeIn(tween(120)),
                                                    exit = scaleOut(tween(220)) + fadeOut(tween(220))
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Favorite,
                                                        contentDescription = null,
                                                        tint = YandexColors.CoralHeart,
                                                        modifier = Modifier.size(80.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 20.dp, vertical = 4.dp)
                                ) {
                                    PlayerKaraokeBox(ctrl = ctrl, accent = accent)
                                }
                            }
                        }
                    }

                    // --- Живая 1-строчная подсказка караоке над названием ---
                    if (!showLyrics && ctrl.lyricsAreSynced) {
                        IsolatedMiniKaraokeTeaser(
                            ctrl = ctrl,
                            onOpenLyrics = { showLyrics = true }
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))
                    }

                    // --- Название трека и артист с плавной сменой и бегущей строкой ---
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    ) {
                        val metaSnapshot = PlayerMetaSnapshot(
                            id = track?.id.orEmpty(),
                            title = track?.title ?: "Выберите трек",
                            artist = track?.artist ?: "ZMusic"
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnimatedContent(
                                targetState = metaSnapshot,
                                transitionSpec = {
                                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 4 }) togetherWith
                                        (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 4 })
                                },
                                label = "playerTrackMeta",
                                modifier = Modifier.weight(1f)
                            ) { meta ->
                                Column {
                                    Text(
                                        text = meta.title,
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = meta.artist,
                                        color = YandexColors.TextSecondary,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (track != null && !track.isDemo) {
                                val isDl = ctrl.isTrackDownloaded(track.id)
                                val isBusy = ctrl.isTrackDownloading(track.id)
                                IconButton(onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.toggleDownloadTrack(track)
                                }) {
                                    when {
                                        isBusy -> CircularProgressIndicator(
                                            color = accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        isDl -> Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Скачано офлайн",
                                            tint = YandexColors.GreenCheck,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        else -> Icon(
                                            imageVector = Icons.Rounded.ArrowDownward,
                                            contentDescription = "Скачать трек",
                                            tint = YandexColors.TextSecondary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { if (track != null) showShareSheet = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.IosShare,
                                    contentDescription = "Поделиться треком",
                                    tint = YandexColors.TextSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            IconButton(onClick = { if (track != null) showOptionsSheet = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Ещё",
                                    tint = YandexColors.TextSecondary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // --- Плавный слайдер перемотки с неоновым градиентом и свечением ---
                        IsolatedYandexSeekBar(
                            ctrl = ctrl,
                            accent = accent,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(14.dp))

                        // --- Главные кнопки управления с пружинным откликом и мягким ореолом ---
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .bounceClick(pressedScale = 0.86f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ctrl.dislikeCurrent()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HeartBroken,
                                    contentDescription = "Не нравится",
                                    tint = YandexColors.TextSecondary,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .bounceClick(pressedScale = 0.86f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ctrl.playPrev()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Назад",
                                    tint = Color.White,
                                    modifier = Modifier.size(37.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(74.dp)
                                    .drawBehind {
                                        drawCircle(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    accent.copy(alpha = if (ctrl.isPlaying) 0.44f else 0.24f),
                                                    Color.Transparent
                                                ),
                                                radius = size.minDimension * 0.82f
                                            )
                                        )
                                    }
                                    .bounceClick(pressedScale = 0.89f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ctrl.togglePlayPause()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(RoundedCornerShape(playCorner))
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(
                                                    blendDark(accent, Color.White, 0.24f),
                                                    accent,
                                                    blendDark(accent, Color.Black, 0.12f)
                                                )
                                            )
                                        )
                                        .border(
                                            width = 1.dp,
                                            brush = Brush.verticalGradient(
                                                listOf(Color(0x66FFFFFF), Color.Transparent)
                                            ),
                                            shape = RoundedCornerShape(playCorner)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (ctrl.isLoadingTrack) {
                                        CircularProgressIndicator(
                                            color = onAccent,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    } else {
                                        AnimatedContent(
                                            targetState = ctrl.isPlaying,
                                            transitionSpec = {
                                                (scaleIn(spring(dampingRatio = 0.56f)) + fadeIn(tween(140))) togetherWith
                                                    (scaleOut(tween(100)) + fadeOut(tween(100)))
                                            },
                                            label = "playerPlayIcon"
                                        ) { playing ->
                                            Icon(
                                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = if (playing) "Пауза" else "Играть",
                                                tint = onAccent,
                                                modifier = Modifier.size(38.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .bounceClick(pressedScale = 0.86f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ctrl.playNext()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Вперёд",
                                    tint = Color.White,
                                    modifier = Modifier.size(37.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .bounceClick(pressedScale = 0.84f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ctrl.toggleLikeCurrent()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Нравится",
                                    tint = heartTint,
                                    modifier = Modifier
                                        .size(27.dp)
                                        .graphicsLayer {
                                            scaleX = heartScale
                                            scaleY = heartScale
                                        }
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        // --- Три скруглённые пилюли (Повтор | Текст песни | Перемешать) ---
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val repeatActive = ctrl.repeatMode != RepeatMode.OFF
                            PlayerPillButton(
                                active = repeatActive,
                                accent = accent,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.cycleRepeatMode()
                                }
                            ) {
                                Icon(
                                    imageVector = if (ctrl.repeatMode == RepeatMode.ONE) {
                                        Icons.Rounded.RepeatOne
                                    } else {
                                        Icons.Rounded.Repeat
                                    },
                                    contentDescription = "Повтор",
                                    tint = if (repeatActive) Color.White else Color(0xFF9EA6BA),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            PlayerPillButton(
                                active = showLyrics,
                                accent = accent,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showLyrics = !showLyrics
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                                    contentDescription = "Текст песни",
                                    tint = if (showLyrics) Color.White else Color(0xFF8C94A8),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            PlayerPillButton(
                                active = ctrl.shuffleEnabled,
                                accent = accent,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.toggleShuffle()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Перемешать",
                                    tint = if (ctrl.shuffleEnabled) Color.White else Color(0xFF9EA6BA),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // --- Нижняя карточка «Моя волна по треку» в стиле Liquid Glass ---
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .height(60.dp)
                            .liquidGlass(
                                shape = RoundedCornerShape(18.dp),
                                tint = blendDark(Color(0xFF141826), bgTop, 0.45f),
                                alphaTop = 0.84f,
                                alphaBottom = 0.72f,
                                borderAlphaTop = 0.42f,
                                borderAlphaBottom = 0.14f,
                                accentGlow = accent
                            )
                            .bounceClick(pressedScale = 0.965f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                track?.let { ctrl.startWaveByTrack(it) }
                            }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Моя волна по треку",
                                color = Color(0xFFD0D8EC),
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = (track?.title ?: "Моя волна").uppercase(),
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        FastTrackOptionsOverlay(
            visible = showOptionsSheet && track != null,
            track = track,
            ctrl = ctrl,
            onDismiss = { showOptionsSheet = false },
            onOpenShare = { showShareSheet = true },
            onOpenDevices = { showDeviceSheet = true },
            onSearchArtist = { artist, src ->
                showOptionsSheet = false
                onClose()
                onSearchArtist(artist, src)
            },
            onOpenAlbum = { tr ->
                showOptionsSheet = false
                onClose()
                onOpenAlbum(tr)
            }
        )
    }

    if (showDeviceSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDeviceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF141416),
            contentColor = Color.White
        ) {
            DevicePickerSheetContent(
                ctrl = ctrl,
                onDismiss = { showDeviceSheet = false },
                onOpenSoundFx = { showFxSheet = true }
            )
        }
    }

    if (showShareSheet && track != null) {
        ModalBottomSheet(
            onDismissRequest = { showShareSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF141416),
            contentColor = Color.White
        ) {
            ShareTrackSheetContent(
                ctrl = ctrl,
                track = track,
                onDismiss = { showShareSheet = false }
            )
        }
    }

    if (showFxSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFxSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF141416),
            contentColor = Color.White
        ) {
            SoundAndFxSheetContent(ctrl = ctrl, onClose = { showFxSheet = false })
        }
    }
}

@Composable
private fun PlayerPillButton(
    active: Boolean,
    accent: Color = Color.White,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (active) accent.copy(alpha = 0.24f) else Color(0x1CFFFFFF),
        animationSpec = tween(220),
        label = "pillBg"
    )
    val borderCol by animateColorAsState(
        targetValue = if (active) accent.copy(alpha = 0.85f) else Color(0x22FFFFFF),
        animationSpec = tween(220),
        label = "pillBorder"
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bg,
        border = BorderStroke(1.2.dp, borderCol),
        modifier = Modifier
            .width(86.dp)
            .height(44.dp)
            .bounceClick(pressedScale = 0.91f, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun IsolatedYandexSeekBar(
    ctrl: ZAudioController,
    accent: Color = Color.White,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val durMs = max(1000L, ctrl.durationMs)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val targetFraction = if (dragging) dragFraction else (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
    val smoothFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (dragging) tween(0) else tween(140),
        label = "seekSmooth"
    )
    val thumbRadiusDp by animateFloatAsState(
        targetValue = if (dragging) 5.2f else 3.2f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "thumbRadius"
    )
    val trackHeightDp by animateFloatAsState(
        targetValue = if (dragging) 4.4f else 2.6f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "trackH"
    )
    val dragGlowAlpha by animateFloatAsState(
        targetValue = if (dragging) 0.22f else 0f,
        animationSpec = tween(160),
        label = "dragGlow"
    )
    val shownMs = if (dragging) (dragFraction * durMs).toLong() else posMs

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(durMs) {
                    detectTapGestures { offset ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val f = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        ctrl.seekToFraction(f)
                    }
                }
                .pointerInput(durMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            dragging = true
                            dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            dragging = false
                            ctrl.seekToFraction(dragFraction)
                        },
                        onDragCancel = { dragging = false }
                    )
                }
        ) {
            val cy = size.height * 0.5f
            val trackH = trackHeightDp.dp.toPx()
            val thumbR = thumbRadiusDp.dp.toPx()
            val fillW = (size.width * smoothFraction).coerceAtLeast(0f)
            val thumbX = fillW.coerceIn(thumbR, size.width - thumbR)

            drawRoundRect(
                color = Color(0x24FFFFFF),
                topLeft = Offset(0f, cy - trackH * 0.5f),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH, trackH)
            )
            val softTint = lerp(Color.White, accent, 0.28f)
            if (fillW > 1f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            softTint.copy(alpha = if (dragging) 0.86f else 0.72f),
                            Color.White.copy(alpha = if (dragging) 0.94f else 0.82f)
                        ),
                        startX = 0f,
                        endX = fillW.coerceAtLeast(1f)
                    ),
                    topLeft = Offset(0f, cy - trackH * 0.5f),
                    size = Size(fillW, trackH),
                    cornerRadius = CornerRadius(trackH, trackH)
                )
            }
            if (dragGlowAlpha > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            lerp(Color.White, accent, 0.40f).copy(alpha = dragGlowAlpha),
                            Color.Transparent
                        ),
                        center = Offset(thumbX, cy),
                        radius = thumbR * 1.9f
                    ),
                    radius = thumbR * 1.9f,
                    center = Offset(thumbX, cy)
                )
            }
            drawCircle(
                color = Color(0x24000000),
                radius = thumbR + 0.8.dp.toPx(),
                center = Offset(thumbX, cy + 0.5.dp.toPx())
            )
            drawCircle(
                color = if (dragging) Color.White else Color(0xEBFFFFFF),
                radius = thumbR,
                center = Offset(thumbX, cy)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatTimeMs(shownMs),
                color = if (dragging) Color(0xF0FFFFFF) else Color(0x99FFFFFF),
                fontSize = 11.sp,
                fontWeight = if (dragging) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                text = formatTimeMs(durMs),
                color = Color(0x8AFFFFFF),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun PlayerKaraokeBox(
    ctrl: ZAudioController,
    accent: Color
) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val effSec = ctrl.effectiveLyricsTimeSec(posMs)
    val listState = rememberLazyListState()
    var isUserDraggingLyrics by remember { mutableStateOf(false) }
    var lastUserScrollEndMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> isUserDraggingLyrics = true
                is DragInteraction.Stop,
                is DragInteraction.Cancel -> {
                    isUserDraggingLyrics = false
                    lastUserScrollEndMs = android.os.SystemClock.elapsedRealtime()
                }
            }
        }
    }

    val firstVocal = ctrl.parsedLyrics.firstOrNull { !it.isInstrumental && it.timeSec >= 0f }
    val inIntro = ctrl.lyricsAreSynced && firstVocal != null && firstVocal.timeSec >= 3.0f && effSec < firstVocal.timeSec - 0.08f
    val activeIdx = if (ctrl.lyricsAreSynced && !inIntro) {
        ctrl.parsedLyrics.indexOfLast { it.timeSec in 0f..(effSec + 0.08f) }
    } else -1

    // Автозапуск ИИ-текста 1 раз для каждого трека/мэшапа, которого нет в базах LRC
    val autoAiTriggeredIds = remember { mutableSetOf<String>() }
    val currentTrackId = ctrl.currentTrack?.id
    LaunchedEffect(currentTrackId, ctrl.isSearchingLyrics, ctrl.lyricsIsStatus, ctrl.parsedLyrics.size) {
        val tr = ctrl.currentTrack
        if (tr != null && !tr.isDemo && !ctrl.isSearchingLyrics && !ctrl.isGeneratingAiLyrics &&
            (ctrl.lyricsIsStatus || ctrl.parsedLyrics.isEmpty()) && autoAiTriggeredIds.add(tr.id)
        ) {
            ctrl.generateAiLyricsForCurrentTrack()
        }
    }

    LaunchedEffect(activeIdx) {
        if (activeIdx < 0) return@LaunchedEffect
        val sinceDrag = android.os.SystemClock.elapsedRealtime() - lastUserScrollEndMs
        if (isUserDraggingLyrics || (lastUserScrollEndMs > 0L && sinceDrag < 2400L)) return@LaunchedEffect
        val layout = listState.layoutInfo
        val viewportH = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
        val anchorOffset = (viewportH * 0.30f).toInt()
        val visible = layout.visibleItemsInfo.firstOrNull { it.index == activeIdx }
        if (visible != null) {
            val delta = (visible.offset - anchorOffset).toFloat()
            if (abs(delta) > 4f) {
                listState.animateScrollBy(delta, tween(durationMillis = 400, easing = VelvetOpenEase))
            }
        } else {
            val firstVis = layout.visibleItemsInfo.firstOrNull()?.index ?: 0
            val dist = abs(activeIdx - firstVis)
            if (dist <= 6) {
                val avgSize = layout.visibleItemsInfo.map { it.size }.average().takeIf { !it.isNaN() }?.toFloat() ?: 64f
                val estDelta = (activeIdx - firstVis) * avgSize - anchorOffset
                listState.animateScrollBy(estDelta, tween(durationMillis = 400, easing = VelvetOpenEase))
            } else {
                listState.scrollToItem(max(0, activeIdx - 2))
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                tint = Color(0xFF0A0E1A),
                alphaTop = 0.58f,
                alphaBottom = 0.44f,
                borderAlphaTop = 0.46f,
                borderAlphaBottom = 0.16f,
                accentGlow = accent
            )
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (ctrl.isGeneratingAiLyrics) "ИИ • ВОКАЛ"
                        else if (ctrl.isAutoAligningLyrics) "КАРАОКЕ • АВТО-СИНХР."
                        else if (ctrl.lyricsAreSynced) "КАРАОКЕ • LRC"
                        else "ТЕКСТ ПЕСНИ",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.weight(1f)
                    )
                    if (!ctrl.isGeneratingAiLyrics && ctrl.currentTrack?.isDemo != true) {
                        val langLabel = when {
                            ctrl.aiLyricsLangTag.startsWith("uk") -> "UK"
                            ctrl.aiLyricsLangTag.startsWith("ru") -> "RU"
                            else -> "EN"
                        }
                        Text(
                            text = langLabel,
                            color = Color(0xFFD6DEEE),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x22FFFFFF))
                                .bounceClick(pressedScale = 0.9f) { ctrl.toggleAiLyricsLanguage() }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        Text(
                            text = "✦ ИИ-текст",
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .border(0.8.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                .bounceClick(pressedScale = 0.9f) { ctrl.generateAiLyricsForCurrentTrack() }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                val hasSecondaryControls = (!ctrl.lyricsIsStatus && ctrl.parsedLyrics.isNotEmpty()) || ctrl.lyricsAreSynced
                if (hasSecondaryControls) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!ctrl.lyricsIsStatus && ctrl.parsedLyrics.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (ctrl.showLyricsTranslation) accent.copy(alpha = 0.28f) else Color(0x22FFFFFF))
                                    .border(
                                        0.8.dp,
                                        if (ctrl.showLyricsTranslation) accent.copy(alpha = 0.72f) else Color(0x24FFFFFF),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .bounceClick(pressedScale = 0.9f) { ctrl.toggleLyricsTranslation() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                if (ctrl.isTranslatingLyrics) {
                                    CircularProgressIndicator(
                                        color = accent,
                                        strokeWidth = 1.6.dp,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                                Text(
                                    text = "Перевод",
                                    color = if (ctrl.showLyricsTranslation) Color.White else Color(0xFFD6DEEE),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (ctrl.lyricsAreSynced) {
                            Text(
                                "-0.5с",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x22FFFFFF))
                                    .bounceClick(pressedScale = 0.9f) { ctrl.adjustLyricsOffset(-0.5f) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            Text(
                                "+0.5с",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x22FFFFFF))
                                    .bounceClick(pressedScale = 0.9f) { ctrl.adjustLyricsOffset(+0.5f) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            if (abs(ctrl.lyricsOffsetSec) >= 0.05f) {
                                Text(
                                    text = "%+.1fс ↺".format(java.util.Locale.US, ctrl.lyricsOffsetSec),
                                    color = accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(accent.copy(alpha = 0.18f))
                                        .border(0.8.dp, accent.copy(alpha = 0.52f), RoundedCornerShape(6.dp))
                                        .bounceClick(pressedScale = 0.9f) { ctrl.adjustLyricsOffset(0f) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (ctrl.isGeneratingAiLyrics && ctrl.aiLyricsStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Text(
                        text = ctrl.aiLyricsStatus,
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (ctrl.isSearchingLyrics) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
                }
            } else if (ctrl.lyricsIsStatus || ctrl.parsedLyrics.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        if (ctrl.isGeneratingAiLyrics) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.8.dp, modifier = Modifier.size(34.dp))
                            Text(
                                text = ctrl.aiLyricsStatus.ifBlank { "Анализируем вокал трека..." },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            Text(
                                text = ctrl.rawLyricsText,
                                color = YandexColors.TextSecondary,
                                fontSize = 14.5.sp
                            )
                            if (ctrl.currentTrack?.isDemo != true) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val langTitle = when {
                                        ctrl.aiLyricsLangTag.startsWith("uk") -> "Язык: Українська (UK)"
                                        ctrl.aiLyricsLangTag.startsWith("ru") -> "Язык: Русский (RU)"
                                        else -> "Язык: English (EN)"
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = Color(0x24FFFFFF),
                                        border = BorderStroke(1.dp, Color(0x38FFFFFF)),
                                        modifier = Modifier.bounceClick(pressedScale = 0.93f) { ctrl.toggleAiLyricsLanguage() }
                                    ) {
                                        Text(
                                            text = langTitle,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = accent.copy(alpha = 0.24f),
                                    border = BorderStroke(1.2.dp, accent),
                                    modifier = Modifier.bounceClick(pressedScale = 0.93f) {
                                        ctrl.generateAiLyricsForCurrentTrack()
                                    }
                                ) {
                                    Text(
                                        text = "✦ Сгенерировать текст из звука (ИИ)",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val introRemSec = if (inIntro) firstVocal.timeSec - effSec else 0f
                AnimatedVisibility(
                    visible = introRemSec >= 3.0f,
                    enter = expandVertically() + fadeIn(tween(260, easing = VelvetOpenEase)),
                    exit = shrinkVertically() + fadeOut(tween(220, easing = VelvetCloseEase))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 6.dp, top = 4.dp, bottom = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        YandexInstrumentalDots(
                            isActive = true,
                            accentColor = accent
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    0.08f to Color.Black,
                                    0.88f to Color.Black,
                                    1.00f to Color.Transparent
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 18.dp, bottom = 68.dp, start = 4.dp, end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(ctrl.parsedLyrics, key = { idx, line -> "${idx}_${line.timeSec}" }) { idx, line ->
                            SmoothKaraokeLine(
                                text = line.text,
                                isActive = idx == activeIdx,
                                isPast = ctrl.lyricsAreSynced && activeIdx >= 0 && idx < activeIdx,
                                activeColor = Color.White,
                                baseFontSize = 21.sp,
                                enabled = ctrl.lyricsAreSynced && line.timeSec >= 0f,
                                translatedText = if (ctrl.showLyricsTranslation) ctrl.translatedLyrics.getOrNull(idx) else null,
                                isInstrumental = line.isInstrumental,
                                onClick = { ctrl.seekToLyricLine(line.timeSec) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IsolatedMiniKaraokeTeaser(
    ctrl: ZAudioController,
    onOpenLyrics: () -> Unit
) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val line = ctrl.getActiveLyricLine(posMs)
    if (line.isBlank()) {
        Spacer(Modifier.height(10.dp))
        return
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x1AFFFFFF))
            .bounceClick(pressedScale = 0.97f, onClick = onOpenLyrics)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = line,
            transitionSpec = {
                (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(220))) togetherWith
                    (slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(160)))
            },
            label = "miniLyricScroll"
        ) { currentLine ->
            Text(
                text = currentLine,
                color = Color(0xECFFFFFF),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    subtitle: String,
    accent: Color,
    topPadding: Boolean = true
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (topPadding) 10.dp else 2.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(15.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Text(
            text = subtitle,
            color = YandexColors.TextSecondary,
            fontSize = 11.sp,
            modifier = Modifier.padding(start = 11.dp)
        )
    }
}

private enum class SettingsPage(val title: String, val subtitle: String) {
    APPEARANCE("Оформление и интерфейс", "Тема, BPM-пульс, 3D-обложка, виджет"),
    AUDIO("Звук и качество", "Битрейт, 32-bit DSP, эквалайзер, LUFS"),
    PLAYBACK("Воспроизведение и переходы", "Кроссфейд, пауза, наушники, скорость, сон"),
    NETWORK("Сеть и обход блокировок", "ByeDPI (YT / SC / Spotify), DoH DNS, тест"),
    DATA("Данные и обновления", "Офлайн, перенос музыки, GitHub")
}

@Composable
private fun SettingsCategoryButton(
    title: String,
    subtitle: String,
    badge: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF171A24),
        border = BorderStroke(1.dp, Color(0x1EFFFFFF)),
        modifier = Modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 15.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = YandexColors.TextSecondary, fontSize = 11.sp, maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (badge.isNotBlank()) {
                    Text(badge, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Text("›", color = Color(0xFF8C94AA), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundAndFxSheetContent(
    ctrl: ZAudioController,
    @Suppress("UNUSED_PARAMETER") onClose: () -> Unit,
    scrollable: Boolean = true
) {
    val ctx = LocalContext.current
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(400), label = "fxAccent")
    val onAccent = contentColorOnAccent(accent)
    val freqLabels = listOf("60 Гц", "230 Гц", "910 Гц", "3.6 кГц", "14 кГц")
    var showTransferSheet by remember { mutableStateOf(false) }
    var activePage by remember { mutableStateOf<SettingsPage?>(null) }
    val colMod = if (scrollable) {
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(bottom = 22.dp)
    }

    Column(
        modifier = colMod,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (ctrl.simpleSettingsMode) {
            // =====================================================================
            // УПРОЩЁННЫЙ ЛАКОНИЧНЫЙ ВИД (iOS-STYLE — МИНИМУМ КНОПОК, ПОЛНАЯ МОЩЬ)
            // =====================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Настройки", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Упрощённый вид • только самое нужное",
                        color = YandexColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = Color(0xFF1A1E2B),
                            alphaTop = 0.72f,
                            alphaBottom = 0.48f,
                            borderAlphaTop = 0.45f,
                            borderAlphaBottom = 0.16f,
                            accentGlow = accent
                        )
                        .bounceClick(pressedScale = 0.93f) {
                            activePage = null
                            ctrl.toggleSimpleSettingsMode()
                        }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Все разделы",
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 1. Стиль оформления (компактная лента карточек)
            Text(
                "ОФОРМЛЕНИЕ",
                color = Color(0xFF8A92A6),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ctrl.availableVisualThemes().forEach { th ->
                    val sel = ctrl.visualTheme == th
                    val previewCols = remember(th, ctrl.auraColor) {
                        themePreviewColors(th, ctrl.auraColor)
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlass(
                                shape = RoundedCornerShape(16.dp),
                                tint = if (sel) blendDark(Color(0xFF1C2030), th.accent, 0.30f) else Color(0xFF171A24),
                                alphaTop = if (sel) 0.78f else 0.58f,
                                alphaBottom = if (sel) 0.54f else 0.40f,
                                borderAlphaTop = if (sel) 0.65f else 0.28f,
                                borderAlphaBottom = if (sel) 0.22f else 0.08f,
                                accentGlow = if (sel) th.accent else Color.Transparent
                            )
                            .bounceClick(pressedScale = 0.94f) { ctrl.selectVisualTheme(th) }
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(previewCols))
                                    .border(1.dp, Color(0x55FFFFFF), CircleShape)
                            )
                            Text(
                                th.title,
                                color = if (sel) th.accent else Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 2. Звучание (1 лаконичная сегментная панель 32-bit DSP)
            Text(
                "ЗВУЧАНИЕ",
                color = Color(0xFF8A92A6),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        shape = RoundedCornerShape(16.dp),
                        tint = Color(0xFF161924),
                        alphaTop = 0.66f,
                        alphaBottom = 0.44f,
                        borderAlphaTop = 0.36f,
                        borderAlphaBottom = 0.12f
                    )
                    .padding(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val quickModes = listOf(
                        StudioSoundMode.OFF to "Чистый",
                        StudioSoundMode.HIFI_CRYSTAL to "Hi-Fi ✦",
                        StudioSoundMode.CLUB_BASS to "Бас",
                        StudioSoundMode.SPATIAL_3D to "3D Сцена"
                    )
                    quickModes.forEach { (sm, label) ->
                        val sel = ctrl.studioSoundMode == sm ||
                            (sm == StudioSoundMode.HIFI_CRYSTAL && ctrl.studioSoundMode == StudioSoundMode.WARM_TAPE)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (sel) accent else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(pressedScale = 0.94f) { ctrl.selectStudioSoundMode(sm) }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
                            ) {
                                Text(
                                    label,
                                    color = if (sel) onAccent else Color(0xFFD6DCEB),
                                    fontSize = 12.sp,
                                    fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 3. Единая стеклянная iOS-карточка из 4 главных переключателей
            Text(
                "ОСНОВНОЕ",
                color = Color(0xFF8A92A6),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        shape = RoundedCornerShape(18.dp),
                        tint = Color(0xFF171A24),
                        alphaTop = 0.68f,
                        alphaBottom = 0.46f,
                        borderAlphaTop = 0.38f,
                        borderAlphaBottom = 0.12f
                    )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactSettingSwitchRow(
                        title = "Музыка без VPN",
                        subtitle = "Автоматический обход для YouTube, SoundCloud и Spotify",
                        checked = ctrl.dpiBypassMode != DpiBypassMode.OFF,
                        accent = accent,
                        onAccent = onAccent,
                        onToggle = { ctrl.toggleSimpleBypass() }
                    )
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0x1FFFFFFF)))
                    CompactSettingSwitchRow(
                        title = "Плавные переходы",
                        subtitle = "Мягкое сведение треков без пауз",
                        checked = ctrl.crossfadeSec >= 0.5f,
                        accent = accent,
                        onAccent = onAccent,
                        onToggle = { ctrl.toggleSimpleCrossfade() }
                    )
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0x1FFFFFFF)))
                    CompactSettingSwitchRow(
                        title = "Автоскачивание любимых",
                        subtitle = "Новые лайки сразу доступны без интернета",
                        checked = ctrl.autoDownloadFavorites,
                        accent = accent,
                        onAccent = onAccent,
                        onToggle = { ctrl.toggleAutoDownloadFavorites() }
                    )
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0x1FFFFFFF)))
                    CompactSettingSwitchRow(
                        title = "Живой пульс и 3D-обложка",
                        subtitle = "Отклик на бас и гироскоп",
                        checked = ctrl.bpmPulseEnabled || ctrl.motionCoverEnabled,
                        accent = accent,
                        onAccent = onAccent,
                        onToggle = { ctrl.toggleSimpleVisualLife() }
                    )
                }
            }

            // 4. Две аккуратные стеклянные кнопки: Перенос/Бэкап и Обновление
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .liquidGlass(
                            shape = RoundedCornerShape(14.dp),
                            tint = Color(0xFF1A1E2C),
                            alphaTop = 0.66f,
                            alphaBottom = 0.44f,
                            borderAlphaTop = 0.36f,
                            borderAlphaBottom = 0.12f
                        )
                        .bounceClick(pressedScale = 0.95f) { showTransferSheet = true }
                        .padding(vertical = 12.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Перенос музыки",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .liquidGlass(
                            shape = RoundedCornerShape(14.dp),
                            tint = if (ctrl.availableGithubRelease != null) blendDark(Color(0xFF1A2230), accent, 0.32f) else Color(0xFF1A1E2C),
                            alphaTop = 0.66f,
                            alphaBottom = 0.44f,
                            borderAlphaTop = if (ctrl.availableGithubRelease != null) 0.62f else 0.36f,
                            borderAlphaBottom = 0.12f,
                            accentGlow = if (ctrl.availableGithubRelease != null) accent else Color.Transparent
                        )
                        .bounceClick(pressedScale = 0.95f) {
                            if (ctrl.availableGithubRelease != null) {
                                ctrl.openUpdateSheet()
                            } else if (!ctrl.githubUpdateChecking) {
                                ctrl.checkForGitHubUpdate(silent = false)
                            }
                        }
                        .padding(vertical = 12.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            ctrl.availableGithubRelease != null -> "Обновить APK ✦"
                            ctrl.githubUpdateChecking -> "Проверка..."
                            else -> "v${GitHubUpdater.currentVersionName()} • Обновить"
                        },
                        color = if (ctrl.availableGithubRelease != null) accent else Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        } else if (activePage == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Настройки", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Выберите раздел — всё сгруппировано от общего к частному",
                        color = YandexColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = blendDark(Color(0xFF1A1F2E), accent, 0.28f),
                            alphaTop = 0.74f,
                            alphaBottom = 0.50f,
                            borderAlphaTop = 0.55f,
                            borderAlphaBottom = 0.18f,
                            accentGlow = accent
                        )
                        .bounceClick(pressedScale = 0.93f) { ctrl.toggleSimpleSettingsMode() }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "✦ Простой вид",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            val totalFav = remember(ctrl.likedTracks.size) { ctrl.likedTracks.count { !it.isDemo } }
            val offlineFav = remember(ctrl.likedTracks.size, ctrl.downloadedTrackIds.size) {
                ctrl.likedTracks.count { !it.isDemo && ctrl.isTrackDownloaded(it.id) }
            }

            SettingsCategoryButton(
                title = SettingsPage.APPEARANCE.title,
                subtitle = SettingsPage.APPEARANCE.subtitle,
                badge = ctrl.visualTheme.title,
                accent = accent,
                onClick = { activePage = SettingsPage.APPEARANCE }
            )
            SettingsCategoryButton(
                title = SettingsPage.AUDIO.title,
                subtitle = SettingsPage.AUDIO.subtitle,
                badge = "${ctrl.streamQuality.shortBadge} • ${ctrl.studioSoundMode.shortTitle}",
                accent = accent,
                onClick = { activePage = SettingsPage.AUDIO }
            )
            SettingsCategoryButton(
                title = SettingsPage.PLAYBACK.title,
                subtitle = SettingsPage.PLAYBACK.subtitle,
                badge = if (ctrl.crossfadeSec < 0.5f) "%.2fx".format(ctrl.playbackSpeed) else String.format(java.util.Locale.US, "Кросс %.0fс", ctrl.crossfadeSec),
                accent = accent,
                onClick = { activePage = SettingsPage.PLAYBACK }
            )
            SettingsCategoryButton(
                title = SettingsPage.NETWORK.title,
                subtitle = SettingsPage.NETWORK.subtitle,
                badge = ctrl.dpiBypassMode.shortTitle,
                accent = accent,
                onClick = { activePage = SettingsPage.NETWORK }
            )
            SettingsCategoryButton(
                title = SettingsPage.DATA.title,
                subtitle = SettingsPage.DATA.subtitle,
                badge = "$offlineFav/$totalFav офлайн",
                accent = accent,
                onClick = { activePage = SettingsPage.DATA }
            )
        } else {
            val page = activePage ?: return@Column
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1D2230),
                    border = BorderStroke(1.dp, Color(0x28FFFFFF)),
                    modifier = Modifier.bounceClick(pressedScale = 0.94f) { activePage = null }
                ) {
                    Text(
                        "← Назад",
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(page.title, color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(page.subtitle, color = YandexColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1A2030),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
                    modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                        activePage = null
                        ctrl.toggleSimpleSettingsMode()
                    }
                ) {
                    Text(
                        "✦ Простой",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // =====================================================================
        // 1. ОФОРМЛЕНИЕ И ИНТЕРФЕЙС (ОБЩЕЕ)
        // =====================================================================
        if (activePage == SettingsPage.APPEARANCE) {

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ctrl.availableVisualThemes().forEach { th ->
                val sel = ctrl.visualTheme == th
                val chipBg by animateColorAsState(
                    if (sel) th.accent.copy(alpha = 0.20f) else Color(0xFF181B26),
                    tween(240),
                    label = "fxThemeBg_${th.name}"
                )
                val borderCol by animateColorAsState(
                    if (sel) th.accent else Color(0x26FFFFFF),
                    tween(240),
                    label = "fxThemeBorder_${th.name}"
                )
                val previewCols = remember(th, ctrl.auraColor) {
                    themePreviewColors(th, ctrl.auraColor)
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = chipBg,
                    border = BorderStroke(if (sel) 1.4.dp else 1.dp, borderCol),
                    modifier = Modifier.bounceClick(pressedScale = 0.94f) { ctrl.selectVisualTheme(th) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(previewCols))
                                .border(1.dp, Color(0x48FFFFFF), RoundedCornerShape(10.dp))
                        )
                        Column {
                            Text(
                                th.title,
                                color = if (sel) th.accent else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                th.subtitle,
                                color = YandexColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        if (!ctrl.arthasSecretUnlocked) {
            var secretHintTaps by remember { mutableIntStateOf(0) }
            Text(
                "Секрет: введите «Артас» или «Вихрь Скорби» в поиске (или нажмите сюда 5 раз)",
                color = Color(0xFF6B7388),
                fontSize = 11.sp,
                modifier = Modifier
                    .clickable {
                        secretHintTaps++
                        if (secretHintTaps >= 5) {
                            secretHintTaps = 0
                            ctrl.unlockArthasSecret()
                        } else if (secretHintTaps == 3) {
                            ctrl.showToast("❄ Печать Вихря Скорби дрогнула (3/5)...")
                        }
                    }
                    .padding(vertical = 2.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactSettingSwitchRow(
                    title = "Реактивный BPM-пульс обложки",
                    subtitle = "Пульсация в такт реальному басу трека",
                    checked = ctrl.bpmPulseEnabled,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleBpmPulse() }
                )
                CompactSettingSwitchRow(
                    title = "3D-параллакс обложки (Motion Cover)",
                    subtitle = "Плавный 3D-наклон обложки от гироскопа",
                    checked = ctrl.motionCoverEnabled,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleMotionCover() }
                )
                CompactSettingSwitchRow(
                    title = "Динамический акцент интерфейса",
                    subtitle = "Цвет кнопок подстраивается под тему и обложку",
                    checked = ctrl.dynamicAccentEnabled,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleDynamicAccent() }
                )
                CompactSettingSwitchRow(
                    title = "Облегчённый режим (60 FPS на слабых телефонах)",
                    subtitle = "Оптимизированные текстуры, обложки 480px и меньше ОЗУ • " +
                        com.zmusic.mobile.perf.DevicePerf.deviceSummary(),
                    checked = com.zmusic.mobile.perf.DevicePerf.liteMode,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = {
                        val next = !com.zmusic.mobile.perf.DevicePerf.liteMode
                        com.zmusic.mobile.perf.DevicePerf.setLiteMode(ctx, next)
                        ctrl.showToast(
                            if (next) "Облегчённый режим вкл (буфер плеера применится после перезапуска)"
                            else "Облегчённый режим выкл"
                        )
                    }
                )
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF232838),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bounceClick(pressedScale = 0.96f) {
                            try {
                                val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
                                val provider = android.content.ComponentName(
                                    ctx.packageName,
                                    "com.zmusic.mobile.widget.ZMusicWidgetProvider"
                                )
                                if (mgr.isRequestPinAppWidgetSupported) {
                                    mgr.requestPinAppWidget(provider, null, null)
                                } else {
                                    ctrl.showToast("Удерживайте пустое место на рабочем столе → Виджеты → ZMusic")
                                }
                            } catch (_: Exception) {
                                ctrl.showToast("Добавьте виджет ZMusic через меню виджетов рабочего стола")
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Widgets, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Добавить виджет ZMusic на рабочий стол", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        } // end APPEARANCE

        // =====================================================================
        // 2. ЗВУК И КАЧЕСТВО (АУДИО)
        // =====================================================================
        if (activePage == SettingsPage.AUDIO) {

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StreamQuality.entries.forEach { q ->
                val sel = ctrl.streamQuality == q
                val bg by animateColorAsState(
                    if (sel) accent else Color(0xFF1D2230),
                    tween(220),
                    label = "qualBg_${q.name}"
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = if (sel) null else BorderStroke(1.dp, Color(0x1EFFFFFF)),
                    modifier = Modifier
                        .weight(1f)
                        .bounceClick(pressedScale = 0.94f) { ctrl.selectStreamQuality(q) }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                    ) {
                        Text(
                            q.shortBadge,
                            color = if (sel) onAccent else Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            when (q) {
                                StreamQuality.HIGH_320 -> "Максимум"
                                StreamQuality.BALANCED_192 -> "Баланс"
                                StreamQuality.ECONOMY_128 -> "Экономия"
                            },
                            color = if (sel) onAccent.copy(alpha = 0.8f) else YandexColors.TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        // --- Алгоритмическое 32-bit улучшение звука (ZStudio Mastering Engine) ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171B26),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.34f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Алгоритмический мастеринг (32-bit DSP)",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            ctrl.studioSoundMode.subtitle,
                            color = YandexColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        ctrl.studioSoundMode.shortTitle,
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StudioSoundMode.entries.forEach { sm ->
                        val sel = ctrl.studioSoundMode == sm
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) accent else Color(0xFF222737),
                            border = if (sel) null else BorderStroke(1.dp, Color(0x1EFFFFFF)),
                            modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                                ctrl.selectStudioSoundMode(sm)
                            }
                        ) {
                            Text(
                                sm.shortTitle,
                                color = if (sel) onAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = ctrl.studioSoundMode != StudioSoundMode.OFF,
                    enter = expandVertically() + fadeIn(tween(180)),
                    exit = shrinkVertically() + fadeOut(tween(140))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Сила алгоритма (панч + кристальность)", color = YandexColors.TextSecondary, fontSize = 11.sp)
                            Text("${(ctrl.studioSoundIntensity * 100f).toInt()}%", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = ctrl.studioSoundIntensity,
                            onValueChange = { ctrl.updateStudioSoundIntensity(it) },
                            valueRange = 0.10f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = accent,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color(0x28FFFFFF)
                            ),
                            modifier = Modifier.fillMaxWidth().height(32.dp)
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Ширина 3D-сцены (Mid/Side, моно-бас)", color = YandexColors.TextSecondary, fontSize = 11.sp)
                            Text(
                                String.format(java.util.Locale.US, "%.0f%%", ctrl.studioStereoWidth * 100f),
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = ctrl.studioStereoWidth,
                            onValueChange = { ctrl.updateStudioStereoWidth(it) },
                            valueRange = 0.90f..1.65f,
                            colors = SliderDefaults.colors(
                                thumbColor = accent,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color(0x28FFFFFF)
                            ),
                            modifier = Modifier.fillMaxWidth().height(32.dp)
                        )
                    }
                }
            }
        }

        // --- Аппаратный 5-полосный эквалайзер + Bass Boost ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Эквалайзер (Android DSP)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("5 полос + аппаратный Bass Boost", color = YandexColors.TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = ctrl.eqEnabled,
                        onCheckedChange = { ctrl.toggleEqEnabled() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = onAccent,
                            checkedTrackColor = accent,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color(0xFF2B2E3A)
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EqPreset.entries.forEach { p ->
                        val sel = ctrl.eqEnabled && ctrl.eqPreset == p
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) accent else Color(0xFF222737),
                            modifier = Modifier.bounceClick(pressedScale = 0.94f) { ctrl.selectEqPreset(p) }
                        ) {
                            Text(
                                p.title,
                                color = if (sel) onAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = ctrl.eqEnabled,
                    enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (i in 0 until 5) {
                            val db = ctrl.eqBandsDb[i]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    freqLabels[i],
                                    color = YandexColors.TextSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.width(48.dp)
                                )
                                Slider(
                                    value = db,
                                    onValueChange = { ctrl.setEqBandDb(i, it) },
                                    valueRange = -10f..10f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = accent,
                                        activeTrackColor = accent,
                                        inactiveTrackColor = Color(0x28FFFFFF)
                                    ),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                )
                                Text(
                                    "%+.0f дБ".format(db),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    modifier = Modifier.width(42.dp)
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Бас +", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp))
                            Slider(
                                value = ctrl.bassBoostLevel,
                                onValueChange = { ctrl.setBassBoost(it) },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = accent,
                                    activeTrackColor = accent,
                                    inactiveTrackColor = Color(0x28FFFFFF)
                                ),
                                modifier = Modifier.weight(1f).height(34.dp)
                            )
                            Text(
                                "${(ctrl.bassBoostLevel * 100).toInt()}%",
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(42.dp)
                            )
                        }
                    }
                }
            }
        }

        // --- Выравнивание громкости (LUFS) ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                CompactSettingSwitchRow(
                    title = "Выравнивание громкости (LUFS)",
                    subtitle = "Одинаковая комфортная громкость всех треков",
                    checked = ctrl.loudnessNormEnabled,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleLoudnessNorm() }
                )
            }
        }

        } // end AUDIO

        // =====================================================================
        // 3. ВОСПРОИЗВЕДЕНИЕ И ПЕРЕХОДЫ (ПЛЕЕР)
        // =====================================================================
        if (activePage == SettingsPage.PLAYBACK) {

        // --- Настраиваемый плавный переход между треками (Двухдековый Кроссфейд) ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Плавный переход треков (Кроссфейд)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (ctrl.crossfadeSec < 0.5f) "Выкл" else String.format(java.util.Locale.US, "%.1f с", ctrl.crossfadeSec),
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    "Следующий трек плавно накладывается на уходящий (все площадки)",
                    color = YandexColors.TextSecondary,
                    fontSize = 11.sp
                )
                Slider(
                    value = ctrl.crossfadeSec,
                    onValueChange = { ctrl.updateCrossfadeSec(it) },
                    valueRange = 0f..10f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color(0x28FFFFFF)
                    ),
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0f to "Выкл", 2.0f to "2 с", 4.0f to "4 с", 6.0f to "6 с", 8.0f to "8 с").forEach { (secVal, lbl) ->
                        val active = abs(ctrl.crossfadeSec - secVal) < 0.45f
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) accent else Color(0xFF232736),
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(pressedScale = 0.94f) { ctrl.updateCrossfadeSec(secVal) }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(lbl, color = if (active) onAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // --- Настраиваемое плавное затухание Play / Pause ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Плавный старт / стоп (Play/Pause)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (ctrl.playPauseFadeMs < 30) "Выкл" else "${ctrl.playPauseFadeMs} мс",
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = ctrl.playPauseFadeMs.toFloat(),
                    onValueChange = { ctrl.updatePlayPauseFadeMs(it.toInt()) },
                    valueRange = 0f..900f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color(0x28FFFFFF)
                    ),
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Выкл", 200 to "200 мс", 380 to "380 мс", 650 to "650 мс").forEach { (ms, lbl) ->
                        val active = abs(ctrl.playPauseFadeMs - ms) < 45
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) accent else Color(0xFF232736),
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(pressedScale = 0.94f) { ctrl.updatePlayPauseFadeMs(ms) }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(lbl, color = if (active) onAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // --- Gapless + Умные наушники ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactSettingSwitchRow(
                    title = "Gapless (бесшовные переходы)",
                    subtitle = "Нулевая пауза между треками в очереди",
                    checked = ctrl.gaplessEnabled,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleGapless() }
                )
                CompactSettingSwitchRow(
                    title = "Авто-старт при подключении наушников",
                    subtitle = "Авто-пауза при снятии и продолжение при возврате",
                    checked = ctrl.autoResumeOnHeadset,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleAutoResumeOnHeadset() }
                )
            }
        }

        // --- Скорость воспроизведения ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Скорость воспроизведения", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("%.2fx".format(ctrl.playbackSpeed), color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = ctrl.playbackSpeed,
                    onValueChange = { ctrl.updatePlaybackSpeed(it) },
                    valueRange = 0.75f..1.35f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color(0x28FFFFFF)
                    ),
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.85f to "0.85x Slow", 1.0f to "1.0x Норма", 1.15f to "1.15x", 1.25f to "1.25x Speed").forEach { (spd, lbl) ->
                        val sel = abs(ctrl.playbackSpeed - spd) < 0.03f
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) accent else Color(0xFF232736),
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(pressedScale = 0.94f) { ctrl.updatePlaybackSpeed(spd) }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                                Text(
                                    lbl,
                                    color = if (sel) onAccent else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- Таймер сна ---
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Таймер сна", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (ctrl.sleepTimerSec > 0) {
                        Text(
                            "Осталось ${formatTimeMs(ctrl.sleepTimerSec * 1000L)}",
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Выкл", -1 to "После трека", 15 to "15 мин", 30 to "30 мин", 60 to "60 мин").forEach { (mins, lbl) ->
                        val active = when (mins) {
                            0 -> ctrl.sleepTimerSec == 0 && !ctrl.sleepAfterTrack
                            -1 -> ctrl.sleepAfterTrack
                            else -> ctrl.sleepTimerSec in ((mins - 5) * 60 + 1)..(mins * 60)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) accent else Color(0xFF232736),
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(pressedScale = 0.94f) {
                                    if (mins == -1) ctrl.configureSleepTimer(0, afterCurrentTrack = true)
                                    else ctrl.configureSleepTimer(mins, afterCurrentTrack = false)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                Text(
                                    lbl,
                                    color = if (active) onAccent else Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                CompactSettingSwitchRow(
                    title = "Плавное затухание таймера сна (15 сек)",
                    subtitle = "Музыка мягко стихает перед остановкой, а не обрывается",
                    checked = ctrl.sleepFadeOutEnabled,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleSleepFadeOut() }
                )
            }
        }

        } // end PLAYBACK

        // =====================================================================
        // 4. СЕТЬ И ОБХОД БЛОКИРОВОК (ЧАСТНОЕ — СЕТЬ)
        // =====================================================================
        if (activePage == SettingsPage.NETWORK) {

        Text(
            DpiBypass.engineStatus,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DpiBypassMode.entries.forEach { m ->
                val sel = ctrl.dpiBypassMode == m
                val bg by animateColorAsState(
                    if (sel) accent else Color(0xFF1D2230),
                    tween(220),
                    label = "dpiBg_${m.name}"
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = if (sel) null else BorderStroke(1.dp, Color(0x1EFFFFFF)),
                    modifier = Modifier
                        .weight(1f)
                        .bounceClick(pressedScale = 0.94f) { ctrl.selectDpiBypassMode(m) }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                    ) {
                        Text(
                            m.shortTitle,
                            color = if (sel) onAccent else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                        Text(
                            when (m) {
                                DpiBypassMode.AUTO_BYEDPI -> "ByeDPI"
                                DpiBypassMode.AGGRESSIVE_BYEDPI -> "ТСПУ"
                                DpiBypassMode.OOB_SPLIT_BYEDPI -> "Split"
                                DpiBypassMode.OFF -> "Прямо"
                            },
                            color = if (sel) onAccent.copy(alpha = 0.8f) else YandexColors.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF171A24),
            modifier = Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.98f) { ctrl.toggleDpiDoh() }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Быстрый DoH DNS (8.8.8.8 / AdGuard)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Параллельный DNS поверх HTTPS без подмены провайдером",
                        color = YandexColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = ctrl.dpiDohEnabled,
                    onCheckedChange = { ctrl.toggleDpiDoh() }
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1D2230),
            border = BorderStroke(1.dp, Color(0x28FFFFFF)),
            modifier = Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.97f) { ctrl.runDpiSelfTest() }
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    if (ctrl.dpiTestRunning) "Идёт проверка YT, SC и Spotify..." else "Проверить обход (YT + SC + Spotify)",
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                if (ctrl.dpiTestReport.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        ctrl.dpiTestReport,
                        color = Color(0xFFD0D5E2),
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        } // end NETWORK

        // =====================================================================
        // 5. ДАННЫЕ, ПЕРЕНОС И ОБНОВЛЕНИЯ (СЛУЖЕБНОЕ — ВНИЗУ)
        // =====================================================================
        if (activePage == SettingsPage.DATA) {

        // --- Автоскачивание любимых треков (офлайн) ---
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF171A24),
            border = BorderStroke(1.dp, if (ctrl.autoDownloadFavorites) accent.copy(alpha = 0.45f) else Color(0x1EFFFFFF)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactSettingSwitchRow(
                    title = "Автоскачивание любимых треков",
                    subtitle = "Новые лайки автоматически сохраняются на телефон для офлайна",
                    checked = ctrl.autoDownloadFavorites,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleAutoDownloadFavorites() }
                )
                CompactSettingSwitchRow(
                    title = "Отсекать локальные аудио > 3:30",
                    subtitle = "Скрывает длинные записи/подкасты (короче 45 сек скрываются всегда)",
                    checked = ctrl.filterLocalTracksMaxDuration,
                    accent = accent,
                    onAccent = onAccent,
                    onToggle = { ctrl.toggleFilterLocalTracksMaxDuration() }
                )
                val totalFav = remember(ctrl.likedTracks.size) { ctrl.likedTracks.count { !it.isDemo } }
                val offlineFav = remember(ctrl.likedTracks.size, ctrl.downloadedTrackIds.size) {
                    ctrl.likedTracks.count { !it.isDemo && ctrl.isTrackDownloaded(it.id) }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF232838),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bounceClick(pressedScale = 0.97f) { ctrl.downloadAllFavoritesNow() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (ctrl.batchDownloadTotal > 0 && ctrl.batchDownloadDone < ctrl.batchDownloadTotal) {
                                "Загрузка: ${ctrl.batchDownloadDone}/${ctrl.batchDownloadTotal}..."
                            } else {
                                "Скачать все любимые сейчас"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$offlineFav / $totalFav офлайн",
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (ctrl.devModeUnlocked) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF1A1626),
                border = BorderStroke(1.dp, if (ctrl.devEditCloudTracksEnabled) Color(0x88A855F7) else Color(0x33A855F7)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Режим разработчика",
                        color = Color(0xFFD8B4FE),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    CompactSettingSwitchRow(
                        title = "Права админа: редактор и экспорт MP3",
                        subtitle = "Редактировать треки с площадок и сохранять MP3 в Music/ZMusic",
                        checked = ctrl.devEditCloudTracksEnabled,
                        accent = accent,
                        onAccent = onAccent,
                        onToggle = { ctrl.toggleDevEditCloudTracks() }
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF171A24),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.97f) { showTransferSheet = true }
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                        listOf(
                            "VK" to Color(0xFF0077FF),
                            "SP" to Color(0xFF1ED760),
                            "SC" to Color(0xFFFF5500),
                            "YT" to Color(0xFFFF2E4C)
                        ).forEach { (code, col) ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(col)
                                    .border(1.5.dp, Color(0xFF171A24), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    code,
                                    color = if (code == "SP") Color.Black else Color.White,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Перенести свою музыку", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Вход в VK / Spotify / SC / YT через ByeDPI, ссылки, CSV и бэкап JSON",
                            color = YandexColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 2
                        )
                    }
                    Text("Открыть →", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                if (ctrl.isTransferringMusic || ctrl.musicTransferStatus.isNotBlank()) {
                    if (ctrl.isTransferringMusic) {
                        LinearProgressIndicator(
                            progress = { ctrl.musicTransferProgress },
                            color = accent,
                            trackColor = Color(0x26FFFFFF),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                    Text(
                        text = ctrl.musicTransferStatus,
                        color = if (ctrl.isTransferringMusic) accent else Color(0xFFB8C0D4),
                        fontSize = 11.sp,
                        maxLines = 2
                    )
                }
            }
        }

        // --- Обновления приложения с GitHub (19au09-arch/ZMusicMobile) ---
        val updateRelease = ctrl.availableGithubRelease
        val animatedCardProgress by animateFloatAsState(
            targetValue = ctrl.githubUpdateProgress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 160),
            label = "settingsUpdateProgress"
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(
                    shape = RoundedCornerShape(18.dp),
                    tint = if (updateRelease != null) blendDark(Color(0xFF161C2B), accent, 0.20f) else Color(0xFF171A24),
                    alphaTop = 0.78f,
                    alphaBottom = 0.58f,
                    borderAlphaTop = if (updateRelease != null) 0.58f else 0.28f,
                    borderAlphaBottom = if (updateRelease != null) 0.20f else 0.08f,
                    accentGlow = if (updateRelease != null) accent else Color.Transparent
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_arthas_brand_badge),
                        contentDescription = "ZMusic",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, Color(0x553CEEFF), RoundedCornerShape(12.dp))
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "ZMusic Mobile v${GitHubUpdater.currentVersionName()}",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (updateRelease != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(accent.copy(alpha = 0.18f))
                                    .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(50))
                                    .padding(horizontal = 7.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    "v${GitHubUpdater.currentVersionName()} → ${updateRelease.versionTag}",
                                    color = accent,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Text(
                                GitHubUpdater.DEFAULT_REPO,
                                color = YandexColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF232838),
                        border = BorderStroke(1.dp, Color(0x28FFFFFF)),
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                            try {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/${GitHubUpdater.DEFAULT_REPO}/releases")
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                ctx.startActivity(intent)
                            } catch (_: Exception) {}
                        }
                    ) {
                        Text(
                            "GitHub ↗",
                            color = Color(0xFFD0D6E6),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Text(
                    text = if (ctrl.githubUpdateDownloading) {
                        val sp = ctrl.githubUpdateSpeedText.takeIf { it.isNotEmpty() }?.let { " • $it" }.orEmpty()
                        "${ctrl.githubUpdateStage}$sp"
                    } else {
                        ctrl.githubUpdateStatus
                    },
                    color = if (updateRelease != null) accent else Color(0xFFB8C0D4),
                    fontSize = 12.sp
                )

                if (ctrl.githubUpdateDownloading) {
                    LinearProgressIndicator(
                        progress = { animatedCardProgress },
                        color = accent,
                        trackColor = Color(0x26FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF232838),
                        modifier = Modifier
                            .weight(1f)
                            .bounceClick(pressedScale = 0.96f) {
                                if (!ctrl.githubUpdateChecking && !ctrl.githubUpdateDownloading) {
                                    ctrl.checkForGitHubUpdate(silent = false)
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                            Text(
                                if (ctrl.githubUpdateChecking) "Проверяем..." else "Проверить",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (updateRelease != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = accent,
                            modifier = Modifier
                                .weight(1.25f)
                                .bounceClick(pressedScale = 0.96f) {
                                    ctrl.openUpdateSheet()
                                    if (!ctrl.githubUpdateDownloading) {
                                        ctrl.downloadAndInstallGitHubUpdate()
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                                Text(
                                    when {
                                        ctrl.githubUpdateDownloading -> "${(animatedCardProgress * 100).toInt()}%"
                                        ctrl.hasReadyUpdateApk -> "Установить"
                                        else -> "Обновить ✦"
                                    },
                                    color = onAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Показывается ТОЛЬКО если в предыдущей сессии был пойман краш — 1 тап чтобы скопировать лог
        val crashFile = remember { java.io.File(ctx.filesDir, "last_crash.txt") }
        var crashText by remember { mutableStateOf("") }
        LaunchedEffect(crashFile) {
            crashText = withContext(Dispatchers.IO) {
                if (crashFile.exists()) runCatching { crashFile.readText() }.getOrNull().orEmpty() else ""
            }
        }
        if (crashText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF28131A),
                border = BorderStroke(1.dp, Color(0x66FF4B3E)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Лог последнего падения", color = Color(0xFFFF8A80), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(crashText.take(420), color = Color(0xFFE2D8DC), fontSize = 10.sp, lineHeight = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF3D1D28),
                            modifier = Modifier.bounceClick(pressedScale = 0.95f) {
                                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("ZMusicCrash", crashText))
                                ctrl.showToast("Лог падения скопирован")
                            }
                        ) {
                            Text("Скопировать", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF242836),
                            modifier = Modifier.bounceClick(pressedScale = 0.95f) {
                                runCatching { crashFile.delete() }
                                crashText = ""
                            }
                        ) {
                            Text("Скрыть", color = YandexColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
            }
        }
        } // end DATA
    }

    if (showTransferSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTransferSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF141620),
            contentColor = Color.White
        ) {
            PlaylistExportImportSheetContent(
                ctrl = ctrl,
                onClose = { showTransferSheet = false }
            )
        }
    }
}

@Composable
private fun CompactSettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onAccent: Color,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = YandexColors.TextSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = onAccent,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFF2B2E3A)
            )
        )
    }
}