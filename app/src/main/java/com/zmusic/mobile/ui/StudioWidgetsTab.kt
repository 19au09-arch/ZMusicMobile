package com.zmusic.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zmusic.mobile.model.EqPreset
import com.zmusic.mobile.model.StudioSoundMode
import com.zmusic.mobile.model.WaveMood
import com.zmusic.mobile.player.ZAudioController
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Вкладка «Студия ZMusic» — Direct-Drive винил со стробоскопом и DJ-питчем,
 * ИИ-Караоке LRC, живой 20-полосный анализатор спектра и пульт 32-bit мастеринга.
 */
@Composable
fun StudioWidgetsTabScreen(
    ctrl: ZAudioController,
    onOpenPlayer: () -> Unit
) {
    var subDeck by remember { mutableIntStateOf(0) }
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
    ) {
        ScreenAmbientHeaderGlow(auraColor = ctrl.auraColor)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "studio_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Студия ZMusic", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Direct-Drive дека • 32-bit DSP • ИИ-Караоке",
                            color = YandexColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .liquidGlass(
                                shape = RoundedCornerShape(50),
                                tint = blendDark(Color(0xFF171B28), accent, 0.24f),
                                alphaTop = 0.72f,
                                alphaBottom = 0.48f,
                                borderAlphaTop = 0.46f,
                                borderAlphaBottom = 0.14f,
                                accentGlow = accent
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${ctrl.studioSoundMode.shortTitle} • ${String.format(Locale.US, "%.2fx", ctrl.playbackSpeed)}",
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(
                            shape = RoundedCornerShape(16.dp),
                            tint = Color(0xFF151822),
                            alphaTop = 0.68f,
                            alphaBottom = 0.44f,
                            borderAlphaTop = 0.36f,
                            borderAlphaBottom = 0.12f
                        )
                        .padding(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "1 · Винил и Караоке", 1 to "2 · Пульт и Мастеринг").forEach { (idx, title) ->
                            val active = subDeck == idx
                            val bg by animateColorAsState(
                                if (active) accent else Color.Transparent,
                                tween(220),
                                label = "deckTabBg_$idx"
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = bg,
                                modifier = Modifier
                                    .weight(1f)
                                    .bounceClick(pressedScale = 0.95f) { subDeck = idx }
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                                    Text(
                                        text = title,
                                        color = if (active) onAccent else Color(0xFFD5DCEB),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "studio_deck_content") {
                AnimatedContent(
                    targetState = subDeck,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(240)) { it / 5 * dir } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(180)) { -it / 5 * dir } + fadeOut(tween(140)))
                    },
                    label = "studioSubDeckSwap"
                ) { deck ->
                    if (deck == 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            VinylTurntableWidgetCard(ctrl = ctrl, accent = accent, onOpenPlayer = onOpenPlayer)
                            StudioKaraokeWidgetCard(ctrl = ctrl, accent = accent)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            StudioLiveSpectrumCard(ctrl = ctrl, accent = accent)
                            StudioMasteringConsoleCard(ctrl = ctrl, accent = accent, onAccent = onAccent)
                            StudioMoodAndTimerCard(
                                ctrl = ctrl,
                                accent = accent,
                                onAccent = onAccent,
                                onOpenPlayer = onOpenPlayer
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Изолированные листовые компоненты виниловой деки: подписка на `positionMsFlow` (5 Гц)
 * не пересобирает весь вращающийся блин и кнопки транспорта!
 */
@Composable
private fun IsolatedVinylTimeLabel(ctrl: ZAudioController) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    Text(
        "${formatTimeMs(posMs)} / ${formatTimeMs(ctrl.durationMs)}",
        color = Color(0xFFB7C0D6),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun IsolatedVinylProgressAndGlow(
    ctrl: ZAudioController,
    accent: Color
) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val frac = (posMs.toFloat() / max(1000L, ctrl.durationMs).toFloat()).coerceIn(0f, 1f)
    val bpmPulseState = rememberSmoothBeatPulse(
        bpmPulseFlow = ctrl.bpmPulseFlow,
        enabled = ctrl.isPlaying && ctrl.bpmPulseEnabled
    )
    Box(
        modifier = Modifier
            .size(234.dp)
            .drawWithCache {
                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                val arcPad = 6.dp.toPx()
                val arcSize = Size(size.width - arcPad * 2f, size.height - arcPad * 2f)
                val arcTopLeft = Offset(arcPad, arcPad)
                val trackStroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                val progStroke = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
                val glowBrush = Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.42f),
                        accent.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = size.minDimension * 0.52f
                )
                onDrawBehind {
                    val pulse = bpmPulseState.value
                    drawCircle(
                        brush = glowBrush,
                        radius = size.minDimension * (0.46f + pulse * 0.055f),
                        center = c,
                        alpha = (0.58f + pulse * 0.42f).coerceIn(0f, 1f)
                    )
                    drawArc(
                        color = Color(0x20FFFFFF),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = trackStroke
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = 360f * frac,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = progStroke
                    )
                }
            }
    )
}

@Composable
private fun IsolatedVinylTonearm(
    ctrl: ZAudioController,
    accent: Color
) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val frac = (posMs.toFloat() / max(1000L, ctrl.durationMs).toFloat()).coerceIn(0f, 1f)
    val targetArmAngle = if (ctrl.isPlaying) (21f + frac * 18f) else 7f
    val smoothArmAngle by animateFloatAsState(
        targetValue = targetArmAngle,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessLow),
        label = "tonearmAngle"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val pivot = Offset(size.width - 24.dp.toPx(), 24.dp.toPx())
        val baseRad = Math.toRadians((90.0 + smoothArmAngle))
        val backLen = 18.dp.toPx()
        val midLen = 84.dp.toPx()
        val headLen = 138.dp.toPx()

        val counterweight = Offset(
            pivot.x - (cos(baseRad) * backLen).toFloat(),
            pivot.y - (sin(baseRad) * backLen).toFloat()
        )
        val elbow = Offset(
            pivot.x + (cos(baseRad - 0.10) * midLen).toFloat(),
            pivot.y + (sin(baseRad - 0.10) * midLen).toFloat()
        )
        val head = Offset(
            pivot.x + (cos(baseRad + 0.05) * headLen).toFloat(),
            pivot.y + (sin(baseRad + 0.05) * headLen).toFloat()
        )

        drawCircle(Color(0xFF202534), radius = 15.dp.toPx(), center = pivot)
        drawCircle(Color(0xFF3A4256), radius = 15.dp.toPx(), center = pivot, style = Stroke(1.4.dp.toPx()))
        drawLine(
            color = Color(0xFF8C96AE),
            start = counterweight,
            end = pivot,
            strokeWidth = 6.dp.toPx(),
            cap = StrokeCap.Round
        )
        val armPath = Path().apply {
            moveTo(pivot.x, pivot.y)
            quadraticTo(elbow.x, elbow.y, head.x, head.y)
        }
        drawPath(
            path = armPath,
            color = Color(0xFFDCE4F5),
            style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(Color(0xFFB5C0D8), radius = 5.5.dp.toPx(), center = pivot)
        drawCircle(Color(0xFF1A1F2E), radius = 7.dp.toPx(), center = head)
        drawCircle(accent, radius = 4.2.dp.toPx(), center = head)
    }
}

/**
 * Профессиональная Direct-Drive виниловая дека со стробоскопом, живой BPM-подсветкой,
 * S-образным металлическим тонармом и DJ-переключателем темпа (Slowed / Normal / Nightcore).
 */
@Composable
private fun VinylTurntableWidgetCard(
    ctrl: ZAudioController,
    accent: Color,
    onOpenPlayer: () -> Unit
) {
    val track = ctrl.currentTrack
    val haptic = LocalHapticFeedback.current
    val onAccent = contentColorOnAccent(accent)

    var angleDeg by remember { mutableFloatStateOf(0f) }
    var angularVelocity by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(ctrl.isPlaying, ctrl.playbackSpeed, lifecycleOwner) {
        val targetVel = if (ctrl.isPlaying) 142f * ctrl.playbackSpeed else 0f
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNs = 0L
            while (ctrl.isPlaying || angularVelocity > 0.5f) {
                withFrameNanos { nowNs ->
                    if (lastNs != 0L) {
                        val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        val rate = if (ctrl.isPlaying) 4.6f else 3.2f
                        angularVelocity += (targetVel - angularVelocity) * (dt * rate).coerceIn(0f, 1f)
                        angleDeg = (angleDeg + angularVelocity * dt) % 360f
                    }
                    lastNs = nowNs
                }
            }
            if (!ctrl.isPlaying) angularVelocity = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = RoundedCornerShape(24.dp),
                tint = Color(0xFF131622),
                alphaTop = 0.72f,
                alphaBottom = 0.48f,
                borderAlphaTop = 0.46f,
                borderAlphaBottom = 0.14f,
                accentGlow = accent
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (ctrl.isPlaying) accent else Color(0xFF6B7388))
                    )
                    Text("DIRECT DRIVE • QUARTZ LOCK", color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                }
                IsolatedVinylTimeLabel(ctrl = ctrl)
            }

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(242.dp),
                contentAlignment = Alignment.Center
            ) {
                IsolatedVinylProgressAndGlow(ctrl = ctrl, accent = accent)

                Box(
                    modifier = Modifier
                        .size(214.dp)
                        .graphicsLayer { rotationZ = angleDeg }
                        .pointerInput(ctrl.durationMs) {
                            detectTapGestures { tap ->
                                val cx = size.width * 0.5f
                                val cy = size.height * 0.5f
                                val dist = hypot(tap.x - cx, tap.y - cy)
                                val outer = size.width * 0.48f
                                val inner = size.width * 0.19f
                                if (dist < inner) {
                                    onOpenPlayer()
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val seekF = (1f - ((dist - inner) / (outer - inner))).coerceIn(0f, 0.98f)
                                    ctrl.seekToFraction(seekF)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        val rMax = size.minDimension * 0.495f
                        drawCircle(Color(0xFF1D2230), radius = rMax, center = c)
                        drawCircle(Color(0xFF090A0F), radius = rMax * 0.945f, center = c)

                        val dotCount = 36
                        val dotR = rMax * 0.972f
                        for (i in 0 until dotCount) {
                            val a = (i * (2.0 * PI) / dotCount)
                            val dx = c.x + (cos(a) * dotR).toFloat()
                            val dy = c.y + (sin(a) * dotR).toFloat()
                            drawCircle(
                                color = if (i % 3 == 0) Color(0x88E2EAFF) else Color(0x38FFFFFF),
                                radius = if (i % 3 == 0) 1.7.dp.toPx() else 1.0.dp.toPx(),
                                center = Offset(dx, dy)
                            )
                        }

                        drawCircle(
                            brush = Brush.sweepGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0x2EFFFFFF),
                                    Color.Transparent,
                                    Color(0x16FFFFFF),
                                    Color.Transparent,
                                    Color(0x2CFFFFFF),
                                    Color.Transparent
                                ),
                                center = c
                            ),
                            radius = rMax * 0.94f,
                            center = c
                        )
                        for (g in 1..9) {
                            val gr = rMax * (0.41f + g * 0.056f)
                            drawCircle(
                                color = if (g % 3 == 0) Color(0x22FFFFFF) else Color(0x13FFFFFF),
                                radius = gr,
                                center = c,
                                style = Stroke(width = 1.0f)
                            )
                        }
                    }

                    TrackCoverImage(
                        url = track?.thumbUrl.orEmpty().ifBlank { track?.coverUrl.orEmpty() },
                        size = 78.dp,
                        cornerRadius = 39.dp,
                        preloaded = ctrl.currentCoverImage
                    )
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFD5DCEB))
                            .border(2.5.dp, Color(0xFF10131C), CircleShape)
                    )
                }

                IsolatedVinylTonearm(ctrl = ctrl, accent = accent)
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = track?.title ?: "Выберите трек",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track?.artist ?: "Тап по дорожке — перемотка • центр — плеер",
                color = YandexColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    ctrl.toggleLikeCurrent()
                }) {
                    Icon(
                        imageVector = if (track?.liked == true) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Лайк",
                        tint = if (track?.liked == true) YandexColors.CoralHeart else Color(0xFFBFC6D8),
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    ctrl.playPrev()
                }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Назад", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Surface(
                    shape = CircleShape,
                    color = accent,
                    modifier = Modifier
                        .size(56.dp)
                        .bounceClick(pressedScale = 0.88f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.togglePlayPause()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = ctrl.isPlaying,
                            transitionSpec = {
                                (scaleIn(spring(dampingRatio = 0.58f)) + fadeIn(tween(140))) togetherWith
                                    (scaleOut(tween(100)) + fadeOut(tween(100)))
                            },
                            label = "vinylPlayIcon"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = onAccent,
                                modifier = Modifier.size(29.dp)
                            )
                        }
                    }
                }
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    ctrl.playNext()
                }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Вперёд", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    track?.let { ctrl.startWaveByTrack(it) } ?: ctrl.startWaveByCollection()
                }) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Волна по треку",
                        tint = accent,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0.85f to "0.85x Slow",
                    1.0f to "1.0x Норма",
                    1.15f to "1.15x",
                    1.25f to "1.25x Speed"
                ).forEach { (spd, lbl) ->
                    val sel = abs(ctrl.playbackSpeed - spd) < 0.03f
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) accent else Color(0xFF1C202E),
                        border = if (sel) null else BorderStroke(1.dp, Color(0x22FFFFFF)),
                        modifier = Modifier
                            .weight(1f)
                            .bounceClick(pressedScale = 0.93f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                ctrl.updatePlaybackSpeed(spd)
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                            Text(
                                text = lbl,
                                color = if (sel) onAccent else Color(0xFFD0D7E8),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioKaraokeWidgetCard(
    ctrl: ZAudioController,
    accent: Color
) {
    val posMs by ctrl.positionMsFlow.collectAsStateWithLifecycle()
    val effSec = ctrl.effectiveLyricsTimeSec(posMs)
    val listState = rememberLazyListState()
    val onAccent = contentColorOnAccent(accent)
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
    val inIntro = ctrl.lyricsAreSynced && firstVocal != null && firstVocal.timeSec >= 1.5f && effSec < firstVocal.timeSec - 0.08f
    val activeIdx = if (ctrl.lyricsAreSynced && !inIntro) {
        ctrl.parsedLyrics.indexOfLast { it.timeSec in 0f..(effSec + 0.08f) }
    } else -1

    LaunchedEffect(activeIdx) {
        if (activeIdx < 0) return@LaunchedEffect
        val sinceDrag = android.os.SystemClock.elapsedRealtime() - lastUserScrollEndMs
        if (isUserDraggingLyrics || (lastUserScrollEndMs > 0L && sinceDrag < 2400L)) return@LaunchedEffect
        val layout = listState.layoutInfo
        val viewportH = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
        val anchorOffset = (viewportH * 0.28f).toInt()
        val visible = layout.visibleItemsInfo.firstOrNull { it.index == activeIdx }
        if (visible != null) {
            val delta = (visible.offset - anchorOffset).toFloat()
            if (abs(delta) > 4f) {
                listState.animateScrollBy(delta, tween(durationMillis = 360, easing = SilkEase))
            }
        } else {
            val firstVis = layout.visibleItemsInfo.firstOrNull()?.index ?: 0
            val dist = abs(activeIdx - firstVis)
            if (dist <= 6) {
                val avgSize = layout.visibleItemsInfo.map { it.size }.average().takeIf { !it.isNaN() }?.toFloat() ?: 56f
                val estDelta = (activeIdx - firstVis) * avgSize - anchorOffset
                listState.animateScrollBy(estDelta, tween(durationMillis = 360, easing = SilkEase))
            } else {
                listState.scrollToItem(max(0, activeIdx - 1))
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(276.dp)
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                tint = Color(0xFF131622),
                alphaTop = 0.70f,
                alphaBottom = 0.46f,
                borderAlphaTop = 0.42f,
                borderAlphaBottom = 0.14f
            )
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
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
                        text = if (ctrl.isAutoAligningLyrics) "КАРАОКЕ • АВТО-СИНХР."
                        else if (ctrl.lyricsAreSynced) "КАРАОКЕ • LRC"
                        else "ТЕКСТ ТРЕКА",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.weight(1f)
                    )
                    if (ctrl.currentTrack != null && ctrl.currentTrack?.isDemo != true) {
                        val langLabel = when {
                            ctrl.aiLyricsLangTag.startsWith("uk") -> "UK"
                            ctrl.aiLyricsLangTag.startsWith("ru") -> "RU"
                            else -> "EN"
                        }
                        Text(
                            text = langLabel,
                            color = Color(0xFFD0D7E8),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0x22FFFFFF))
                                .bounceClick(pressedScale = 0.9f) { ctrl.toggleAiLyricsLanguage() }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        Text(
                            text = if (ctrl.isGeneratingAiLyrics) "ИИ..." else "✦ ИИ-текст",
                            color = onAccent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent)
                                .bounceClick(pressedScale = 0.92f) { ctrl.generateAiLyricsForCurrentTrack() }
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
                val hasSecondary = ctrl.lyricsAreSynced || (!ctrl.lyricsIsStatus && ctrl.parsedLyrics.isNotEmpty())
                if (hasSecondary) {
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
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (ctrl.showLyricsTranslation) accent.copy(alpha = 0.28f) else Color(0x22FFFFFF))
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
                                    color = if (ctrl.showLyricsTranslation) Color.White else Color(0xFFD0D7E8),
                                    fontSize = 10.5.sp,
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
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Color(0x24FFFFFF))
                                    .bounceClick(pressedScale = 0.9f) { ctrl.adjustLyricsOffset(-0.5f) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            Text(
                                "+0.5с",
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Color(0x24FFFFFF))
                                    .bounceClick(pressedScale = 0.9f) { ctrl.adjustLyricsOffset(+0.5f) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            if (abs(ctrl.lyricsOffsetSec) >= 0.05f) {
                                Text(
                                    text = "%+.1fс ↺".format(Locale.US, ctrl.lyricsOffsetSec),
                                    color = accent,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(accent.copy(alpha = 0.18f))
                                        .border(0.8.dp, accent.copy(alpha = 0.52f), RoundedCornerShape(7.dp))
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
                LinearProgressIndicator(
                    color = accent,
                    trackColor = Color(0x24FFFFFF),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                )
                Text(
                    text = ctrl.aiLyricsStatus,
                    color = accent,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            if (ctrl.lyricsIsStatus || ctrl.parsedLyrics.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(ctrl.rawLyricsText, color = YandexColors.TextSecondary, fontSize = 13.5.sp)
                        if (ctrl.currentTrack != null && ctrl.currentTrack?.isDemo != true && !ctrl.isGeneratingAiLyrics) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accent.copy(alpha = 0.20f),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                                modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                                    ctrl.generateAiLyricsForCurrentTrack()
                                }
                            ) {
                                Text(
                                    text = "✦ Распознать текст из песни (ИИ)",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                if (inIntro) {
                    val rem = max(0, ((firstVocal?.timeSec ?: 0f) - effSec).toInt())
                    Text(
                        text = "♪ Вступление / Проигрыш (-0:%02d)".format(rem),
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    itemsIndexed(ctrl.parsedLyrics, key = { idx, line -> "${idx}_${line.timeSec}" }) { idx, line ->
                        SmoothKaraokeLine(
                            text = line.text,
                            isActive = idx == activeIdx,
                            isPast = ctrl.lyricsAreSynced && activeIdx >= 0 && idx < activeIdx,
                            activeColor = accent,
                            baseFontSize = 14.sp,
                            enabled = ctrl.lyricsAreSynced && line.timeSec >= 0f,
                            translatedText = if (ctrl.showLyricsTranslation) ctrl.translatedLyrics.getOrNull(idx) else null,
                            onClick = { ctrl.seekToLyricLine(line.timeSec) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Живой 20-полосный анализатор спектра, работающий напрямую от PCM BPM-импульса (Draw-phase, 0 аллокаций).
 */
@Composable
private fun StudioLiveSpectrumCard(
    ctrl: ZAudioController,
    accent: Color
) {
    val bpmPulseState = rememberSmoothBeatPulse(
        bpmPulseFlow = ctrl.bpmPulseFlow,
        enabled = ctrl.isPlaying && ctrl.bpmPulseEnabled
    )
    var waveClock by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(ctrl.isPlaying, lifecycleOwner) {
        if (!ctrl.isPlaying) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNs = 0L
            while (ctrl.isPlaying) {
                withFrameNanos { nowNs ->
                    if (lastNs != 0L) {
                        val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        waveClock = (waveClock + dt * 4.2f) % 628f
                    }
                    lastNs = nowNs
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                tint = Color(0xFF131622),
                alphaTop = 0.72f,
                alphaBottom = 0.48f,
                borderAlphaTop = 0.44f,
                borderAlphaBottom = 0.14f,
                accentGlow = accent
            )
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("LIVE SPECTRUM • 32-BIT DSP", color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    "${ctrl.streamQuality.shortBadge} • ${if (ctrl.loudnessNormEnabled) "LUFS ON" else "RAW"}",
                    color = Color(0xFFB7C0D6),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .drawWithCache {
                        val bars = 20
                        val gap = 4.dp.toPx()
                        val barW = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(3f)
                        val cr = CornerRadius(barW * 0.45f, barW * 0.45f)
                        // Предвыделенные кисти: 0 аллокаций на каждый кадр 60–144 FPS!
                        val bassBrush = Brush.verticalGradient(
                            colors = listOf(accent, accent.copy(alpha = 0.35f)),
                            startY = 0f,
                            endY = size.height
                        )
                        val trebleBrush = Brush.verticalGradient(
                            colors = listOf(Color(0xFFE0ECFF).copy(alpha = 0.86f), accent.copy(alpha = 0.32f)),
                            startY = 0f,
                            endY = size.height
                        )
                        onDrawBehind {
                            val pulse = bpmPulseState.value
                            val playing = ctrl.isPlaying
                            val t = waveClock
                            for (i in 0 until bars) {
                                val norm = i.toFloat() / (bars - 1).toFloat()
                                val bassWeight = (1f - norm * 0.72f).coerceIn(0.25f, 1f)
                                val harmonic = 0.5f + 0.5f * sin(t * (1.2f + (i % 5) * 0.37f) + i * 0.65f).toFloat()
                                val targetH = if (playing) {
                                    val energy = (0.16f + pulse * 0.68f * bassWeight + harmonic * (0.20f + pulse * 0.25f))
                                    size.height * energy.coerceIn(0.10f, 0.98f)
                                } else {
                                    size.height * (0.10f + 0.05f * sin(i * 0.8f).toFloat())
                                }
                                drawRoundRect(
                                    brush = if (i < 6) bassBrush else trebleBrush,
                                    topLeft = Offset(i * (barW + gap), size.height - targetH),
                                    size = Size(barW, targetH),
                                    cornerRadius = cr
                                )
                            }
                        }
                    }
            )
        }
    }
}

/**
 * Компактный студийный пульт 32-bit мастеринга, Bass Boost, пресетов эквалайзера и кроссфейда.
 */
@Composable
private fun StudioMasteringConsoleCard(
    ctrl: ZAudioController,
    accent: Color,
    onAccent: Color
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                tint = Color(0xFF131622),
                alphaTop = 0.70f,
                alphaBottom = 0.46f,
                borderAlphaTop = 0.44f,
                borderAlphaBottom = 0.14f
            )
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Мастеринг-пульт", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text(ctrl.studioSoundMode.subtitle, color = YandexColors.TextSecondary, fontSize = 11.5.sp)
                }
                Text(ctrl.studioSoundMode.shortTitle, color = accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                StudioSoundMode.entries.forEach { sm ->
                    val sel = ctrl.studioSoundMode == sm
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) accent else Color(0xFF1C202E),
                        border = if (sel) null else BorderStroke(1.dp, Color(0x24FFFFFF)),
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.selectStudioSoundMode(sm)
                        }
                    ) {
                        Text(
                            sm.shortTitle,
                            color = if (sel) onAccent else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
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
                        Text("Панч и детальность", color = YandexColors.TextSecondary, fontSize = 11.5.sp)
                        Text("${(ctrl.studioSoundIntensity * 100f).toInt()}%", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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
                        Text("Ширина 3D-сцены", color = YandexColors.TextSecondary, fontSize = 11.5.sp)
                        Text("${(ctrl.studioStereoWidth * 100f).toInt()}%", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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

            Text("Пресеты EQ", color = Color(0xFFB7C0D6), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                EqPreset.entries.forEach { p ->
                    val sel = ctrl.eqEnabled && ctrl.eqPreset == p
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) accent else Color(0xFF1C202E),
                        border = if (sel) null else BorderStroke(1.dp, Color(0x1EFFFFFF)),
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) { ctrl.selectEqPreset(p) }
                    ) {
                        Text(
                            p.title,
                            color = if (sel) onAccent else Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Саб-Бас (Bass Boost)", color = YandexColors.TextSecondary, fontSize = 11.5.sp)
                    Text("${(ctrl.bassBoostLevel * 100f).toInt()}%", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = ctrl.bassBoostLevel,
                    onValueChange = { ctrl.setBassBoost(it) },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color(0x28FFFFFF)
                    ),
                    modifier = Modifier.fillMaxWidth().height(32.dp)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("DJ Кроссфейд сведения", color = YandexColors.TextSecondary, fontSize = 11.5.sp)
                    Text(
                        if (ctrl.crossfadeSec < 0.5f) "Выкл" else String.format(Locale.US, "%.1f с", ctrl.crossfadeSec),
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = ctrl.crossfadeSec,
                    onValueChange = { ctrl.updateCrossfadeSec(it) },
                    valueRange = 0f..10f,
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

/**
 * Быстрый запуск мотива волны + студийный таймер сна.
 */
@Composable
private fun StudioMoodAndTimerCard(
    ctrl: ZAudioController,
    accent: Color,
    onAccent: Color,
    onOpenPlayer: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                tint = Color(0xFF131622),
                alphaTop = 0.70f,
                alphaBottom = 0.46f,
                borderAlphaTop = 0.40f,
                borderAlphaBottom = 0.12f
            )
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Мотив волны в 1 тап", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WaveMood.entries.forEach { mood ->
                    val sel = ctrl.waveMood == mood
                    Box(
                        modifier = Modifier
                            .liquidGlass(
                                shape = RoundedCornerShape(14.dp),
                                tint = if (sel) blendDark(Color(0xFF1A2034), mood.accent, 0.36f) else Color(0xFF181C28),
                                alphaTop = if (sel) 0.78f else 0.62f,
                                alphaBottom = if (sel) 0.54f else 0.42f,
                                borderAlphaTop = if (sel) 0.64f else 0.32f,
                                borderAlphaBottom = 0.12f,
                                accentGlow = if (sel) mood.accent else Color.Transparent
                            )
                            .bounceClick(pressedScale = 0.94f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                ctrl.selectWaveMood(mood)
                                onOpenPlayer()
                            }
                            .padding(horizontal = 13.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(mood.badge, fontSize = 14.sp)
                            Text(
                                mood.title,
                                color = if (sel) mood.accent else Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Таймер сна", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
                listOf(0 to "Выкл", -1 to "Трек", 15 to "15 м", 30 to "30 м", 60 to "60 м").forEach { (mins, lbl) ->
                    val active = when (mins) {
                        0 -> ctrl.sleepTimerSec == 0 && !ctrl.sleepAfterTrack
                        -1 -> ctrl.sleepAfterTrack
                        else -> ctrl.sleepTimerSec in ((mins - 5) * 60 + 1)..(mins * 60)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) accent else Color(0xFF1C202E),
                        border = if (active) null else BorderStroke(1.dp, Color(0x1EFFFFFF)),
                        modifier = Modifier
                            .weight(1f)
                            .bounceClick(pressedScale = 0.93f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (mins == -1) ctrl.configureSleepTimer(0, afterCurrentTrack = true)
                                else ctrl.configureSleepTimer(mins, afterCurrentTrack = false)
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                lbl,
                                color = if (active) onAccent else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
