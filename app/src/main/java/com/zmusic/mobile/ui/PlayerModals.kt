package com.zmusic.mobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.zmusic.mobile.R
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.model.splitTrackArtists
import com.zmusic.mobile.network.GitHubReleaseInfo
import com.zmusic.mobile.network.GitHubUpdater
import com.zmusic.mobile.player.ZAudioController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun trackShareUrl(track: TrackItem): String {
    val pid = track.id.substringBefore(":")
    return if (pid.all { it.isDigit() } && pid.isNotEmpty()) {
        "https://music.yandex.ru/track/$pid"
    } else {
        "https://music.yandex.ru/search?text=${android.net.Uri.encode("${track.artist}${track.title}")}"
    }
}

private fun trackShareText(track: TrackItem): String =
    "${track.artist} — ${track.title}\n${trackShareUrl(track)}"

private fun launchShareIntent(
    ctx: Context,
    track: TrackItem,
    targetPackage: String? = null,
    onFallbackToast: (String) -> Unit
) {
    val text = trackShareText(track)
    val base = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (targetPackage != null) {
        val targeted = Intent(base).setPackage(targetPackage)
        try {
            ctx.startActivity(targeted)
            return
        } catch (_: Exception) {
            onFallbackToast("Приложение не найдено — открываем системное меню")
        }
    }
    try {
        val chooser = Intent.createChooser(base, "Поделиться треком").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
    } catch (_: Exception) {
        onFallbackToast("Не удалось открыть меню отправки")
    }
}

private fun copyTextToClipboard(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * Меню «Три точки» (⋮) с плавными переходами между подэкранами и единым акцентом.
 */
@Composable
fun FastTrackOptionsOverlay(
    visible: Boolean,
    track: TrackItem?,
    ctrl: ZAudioController,
    onDismiss: () -> Unit,
    onOpenShare: () -> Unit,
    onOpenDevices: () -> Unit,
    onSearchArtist: (String, MusicSource?) -> Unit,
    onOpenAlbum: (TrackItem) -> Unit
) {
    var cachedTrack by remember { mutableStateOf<TrackItem?>(null) }
    if (track != null && visible) {
        cachedTrack = track
    }
    val progress by animateFloatAsState(
        targetValue = if (visible && track != null) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (visible) 400 else 330,
            easing = if (visible) VelvetOpenEase else VelvetCloseEase
        ),
        label = "fastOptProgress"
    )
    LaunchedEffect(visible) {
        if (!visible) {
            delay(350L)
            cachedTrack = null
        }
    }

    val activeTrack = if (visible && track != null) track else cachedTrack
    if (activeTrack == null || (!visible && progress <= 0.005f)) return

    BackHandler(enabled = visible) { onDismiss() }

    val density = LocalDensity.current
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val maxSheetH = (screenH * 0.78f).coerceAtLeast(320.dp)
    val maxSlidePx = with(density) { (screenH * 0.92f).toPx() }
    var dragOffsetY by remember(visible, activeTrack.id) { mutableFloatStateOf(0f) }
    var isDraggingSheet by remember(visible, activeTrack.id) { mutableStateOf(false) }
    val animatedDragY by animateFloatAsState(
        targetValue = dragOffsetY.coerceAtLeast(0f),
        animationSpec = if (isDraggingSheet) snap() else spring(dampingRatio = 0.86f, stiffness = 420f),
        label = "optDragY"
    )
    val dismissDragThresholdPx = with(density) { 110.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(90f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress }
                .background(Color(0x90000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = visible,
                    onClick = onDismiss
                )
        )
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = Color(0xFF14151B),
            contentColor = Color.White,
            border = BorderStroke(0.75.dp, Color(0x1CFFFFFF)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = maxSheetH)
                .graphicsLayer {
                    translationY = (1f - progress) * maxSlidePx + animatedDragY
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(activeTrack.id) {
                            detectVerticalDragGestures(
                                onDragStart = { isDraggingSheet = true },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                },
                                onDragEnd = {
                                    isDraggingSheet = false
                                    if (dragOffsetY > dismissDragThresholdPx) {
                                        onDismiss()
                                    } else {
                                        dragOffsetY = 0f
                                    }
                                },
                                onDragCancel = {
                                    isDraggingSheet = false
                                    dragOffsetY = 0f
                                }
                            )
                        }
                        .padding(top = 10.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x3DFFFFFF))
                    )
                }
                TrackOptionsSheetContent(
                    ctrl = ctrl,
                    track = activeTrack,
                    onDismiss = onDismiss,
                    onOpenShare = onOpenShare,
                    onOpenDevices = onOpenDevices,
                    onSearchArtist = onSearchArtist,
                    onOpenAlbum = onOpenAlbum
                )
            }
        }
    }
}

@Composable
fun TrackOptionsSheetContent(
    ctrl: ZAudioController,
    track: TrackItem,
    onDismiss: () -> Unit,
    onOpenShare: () -> Unit,
    onOpenDevices: () -> Unit,
    onSearchArtist: (String, MusicSource?) -> Unit,
    onOpenAlbum: (TrackItem) -> Unit = {}
) {
    var subView by remember(track.id) { mutableStateOf("main") } // main | playlist | info | diagnostics | edit
    val artists = remember(track.artist) {
        splitTrackArtists(track.artist)
    }
    val canEdit = ctrl.canEditTrack(track)
    val downloaded = ctrl.isTrackDownloaded(track.id)
    val downloading = ctrl.isTrackDownloading(track.id)
    val isLiked = ctrl.isTrackLiked(track.id)
    val queueIdx = remember(track.id, ctrl.queueVersion) {
        ctrl.playQueue.indexOfFirst { it.id == track.id }
    }
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val accent = rememberSmoothAccent(ctrl.uiAccentColor, durationMs = 650)

    Crossfade(
        targetState = subView,
        animationSpec = tween(durationMillis = 200, easing = SilkEase),
        label = "optSubFade"
    ) { currentView ->
    when (currentView) {
        "playlist" -> AddToPlaylistSubSheet(
            ctrl = ctrl,
            track = track,
            onBack = { subView = "main" }
        )
        "info" -> TrackInfoSubSheet(
            ctrl = ctrl,
            track = track,
            onBack = { subView = "main" },
            onCopyInfo = {
                copyTextToClipboard(ctx, "О треке", trackShareText(track))
                ctrl.showToast("Информация о треке скопирована")
            }
        )
        "diagnostics" -> TrackDiagnosticsSubSheet(
            ctrl = ctrl,
            track = track,
            onBack = { subView = "main" },
            onDone = onDismiss
        )
        "edit" -> if (canEdit) {
            EditTrackSubSheet(
                ctrl = ctrl,
                track = track,
                onBack = { subView = "main" },
                onDone = onDismiss
            )
        } else {
            subView = "main"
        }
        else -> {
            val likeScale by animateFloatAsState(
                targetValue = if (isLiked) 1.14f else 1f,
                animationSpec = spring(dampingRatio = 0.44f, stiffness = Spring.StiffnessMedium),
                label = "sheetLikeScale"
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 22.dp)
            ) {
                // --- Шапка трека со стрелкой: открывает альбом ---
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .bounceClick(pressedScale = 0.98f) {
                            onDismiss()
                            onOpenAlbum(track)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackCoverImage(
                        url = track.thumbUrl.ifBlank { track.coverUrl },
                        size = 56.dp,
                        cornerRadius = 10.dp
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (track.albumTitle.isNotBlank()) {
                                "${track.albumTitle} • ${formatTimeMs(track.durationMs)}"
                            } else {
                                formatTimeMs(track.durationMs)
                            },
                            color = YandexColors.TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Открыть альбом",
                        tint = Color(0xFF9E9EA8),
                        modifier = Modifier.size(24.dp)
                    )
                }

                // --- Строка кликабельных артистов (монограмма + аккуратная рамка) ---
                if (artists.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        artists.forEach { artistName ->
                            val initial = artistName.firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1C1E27))
                                    .border(
                                        width = 0.75.dp,
                                        brush = Brush.linearGradient(
                                            listOf(Color(0x28FFFFFF), accent.copy(alpha = 0.24f))
                                        ),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .bounceClick(pressedScale = 0.94f) {
                                        onDismiss()
                                        onSearchArtist(artistName, track.source)
                                    }
                                    .padding(start = 6.dp, end = 10.dp, top = 5.dp, bottom = 5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(accent.copy(alpha = 0.28f), Color(0xFF141822))
                                            )
                                        )
                                        .border(0.6.dp, accent.copy(alpha = 0.42f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initial,
                                        color = Color(0xF5FFFFFF),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = artistName,
                                    color = Color(0xF2FFFFFF),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = Color(0x6EFFFFFF),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // --- Три крупные круглые кнопки: Нравится | Волна по треку | Скачать ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF232327),
                            modifier = Modifier
                                .size(58.dp)
                                .bounceClick(pressedScale = 0.88f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.toggleLikeTrack(track)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Нравится",
                                    tint = if (isLiked) YandexColors.CoralHeart else Color.White,
                                    modifier = Modifier
                                        .size(27.dp)
                                        .graphicsLayer {
                                            scaleX = likeScale
                                            scaleY = likeScale
                                        }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (isLiked) "В любимых" else "Нравится",
                            color = Color.White,
                            fontSize = 13.sp
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = accent.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .size(58.dp)
                                .bounceClick(pressedScale = 0.88f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDismiss()
                                    ctrl.startWaveByTrack(track)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Волна по треку",
                                    tint = accent,
                                    modifier = Modifier.size(27.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Волна по треку",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF232327),
                            modifier = Modifier
                                .size(58.dp)
                                .bounceClick(pressedScale = 0.88f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.toggleDownloadTrack(track)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                when {
                                    downloading -> CircularProgressIndicator(
                                        color = accent,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    downloaded -> Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Скачано",
                                        tint = YandexColors.GreenCheck,
                                        modifier = Modifier.size(27.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Скачать",
                                        tint = Color.White,
                                        modifier = Modifier.size(27.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = when {
                                downloading -> "Загрузка..."
                                downloaded -> "Скачано"
                                else -> "Скачать"
                            },
                            color = if (downloaded) YandexColors.GreenCheck else Color.White,
                            fontSize = 13.sp
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                TrackOptionActionRow(
                    icon = Icons.Rounded.IosShare,
                    label = "Поделиться",
                    onClick = {
                        onDismiss()
                        onOpenShare()
                    }
                )
                TrackOptionActionRow(
                    icon = Icons.Rounded.Add,
                    label = "Добавить в плейлист",
                    onClick = { subView = "playlist" }
                )
                TrackOptionActionRow(
                    icon = Icons.Rounded.Cast,
                    label = "Слушать на устройстве",
                    onClick = {
                        onDismiss()
                        onOpenDevices()
                    }
                )
                TrackOptionActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Удалить из очереди",
                    tint = if (queueIdx >= 0) Color.White else Color(0xFF66666E),
                    onClick = {
                        if (queueIdx >= 0) {
                            ctrl.removeFromQueue(queueIdx)
                            onDismiss()
                        } else {
                            ctrl.showToast("Трека нет в текущей очереди")
                        }
                    }
                )

                Spacer(Modifier.height(8.dp))

                if (canEdit) {
                    TrackOptionActionRow(
                        icon = Icons.Rounded.Edit,
                        label = "Редактировать трек (теги, обложка, обрезка)",
                        onClick = { subView = "edit" }
                    )
                }
                if (ctrl.canExportTrackToPublicMusic(track)) {
                    TrackOptionActionRow(
                        icon = Icons.Rounded.FileUpload,
                        label = "Сохранить MP3 в папку Music/ZMusic",
                        tint = Color(0xFF34D399),
                        onClick = {
                            onDismiss()
                            ctrl.exportTrackToMusicFolder(track)
                        }
                    )
                }
                TrackOptionActionRow(
                    icon = Icons.Outlined.Info,
                    label = "О треке",
                    tint = Color(0xFFD0D0D8),
                    onClick = { subView = "info" }
                )
                TrackOptionActionRow(
                    icon = Icons.Rounded.HeartBroken,
                    label = "Не нравится",
                    tint = Color(0xFFD0D0D8),
                    onClick = {
                        ctrl.dislikeTrack(track)
                        onDismiss()
                    }
                )
                TrackOptionActionRow(
                    icon = Icons.Outlined.Flag,
                    label = "Сообщить о проблеме / кэш",
                    tint = Color(0xFFB4B4BC),
                    onClick = { subView = "diagnostics" }
                )
            }
        }
    }
    }
}

@Composable
private fun TrackOptionActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .bounceClick(pressedScale = 0.98f, onClick = onClick)
            .padding(vertical = 13.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(23.dp)
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun AddToPlaylistSubSheet(
    ctrl: ZAudioController,
    track: TrackItem,
    onBack: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    val accent = ctrl.uiAccentColor
    val onAccent = contentColorOnAccent(accent)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Добавить в плейлист", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                placeholder = { Text("Новый плейлист...", color = YandexColors.TextSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(0x33FFFFFF)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (newName.isNotBlank()) {
                        ctrl.createPlaylist(newName, initialTrack = track)
                        newName = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Создать", fontWeight = FontWeight.Bold)
            }
        }

        ctrl.userPlaylists.forEach { pl ->
            val hasTrack = pl.tracks.any { it.id == track.id }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF1C1D24),
                modifier = Modifier
                    .fillMaxWidth()
                    .bounceClick(pressedScale = 0.97f) { ctrl.toggleTrackInPlaylist(pl.id, track) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pl.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(pluralTracksRu(pl.tracks.size), color = YandexColors.TextSecondary, fontSize = 12.sp)
                    }
                    Icon(
                        imageVector = if (hasTrack) Icons.Rounded.Check else Icons.Rounded.Add,
                        contentDescription = null,
                        tint = if (hasTrack) accent else Color.White
                    )
                }
            }
        }

        Button(
            onClick = onBack,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF23242C), contentColor = Color.White),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Назад")
        }
    }
}

@Composable
private fun TrackInfoSubSheet(
    ctrl: ZAudioController,
    track: TrackItem,
    onBack: () -> Unit,
    onCopyInfo: () -> Unit
) {
    val accent = ctrl.uiAccentColor
    val onAccent = contentColorOnAccent(accent)
    val sourceStatus = when {
        track.isDemo -> "Встроенный демо-синтезатор"
        ctrl.isTrackDownloaded(track.id) -> "Скачан офлайн (мгновенный старт)"
        ctrl.isTrackCachedOnDisk(track.id) -> "В быстром кэше диска (мгновенный старт)"
        else -> "Яндекс Музыка • MP3 Поток"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("О треке", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF1C1D24), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoKV("Название", track.title)
                InfoKV("Исполнитель", track.artist)
                if (track.albumTitle.isNotBlank()) InfoKV("Альбом", track.albumTitle)
                InfoKV("Длительность", formatTimeMs(track.durationMs))
                InfoKV("Источник", sourceStatus)
                InfoKV(
                    "Аудиотракт",
                    "${if (ctrl.eqEnabled) "DSP (${ctrl.eqPreset.title})" else "Direct Hi-Fi"} • Скорость %.2fx".format(ctrl.playbackSpeed)
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onCopyInfo,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Копировать", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF23242C), contentColor = Color.White),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Назад")
            }
        }
    }
}

@Composable
private fun InfoKV(k: String, v: String) {
    Column {
        Text(k, color = YandexColors.TextSecondary, fontSize = 12.sp)
        Text(v, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TrackDiagnosticsSubSheet(
    ctrl: ZAudioController,
    track: TrackItem,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    val cacheMb = remember { ctrl.getAudioCacheSizeMb() }
    val accent = ctrl.uiAccentColor
    val onAccent = contentColorOnAccent(accent)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Проблемы со звуком и кэш", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(
            "Если трек «${track.title}» долго буферизуется или оборвался, перезагрузите поток или очистите временный кэш (сейчас занято %.1f МБ).".format(cacheMb),
            color = YandexColors.TextSecondary,
            fontSize = 13.sp
        )
        Button(
            onClick = {
                ctrl.reloadCurrentStream()
                onDone()
            },
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Перезагрузить поток трека", fontWeight = FontWeight.Bold)
        }
        Button(
            onClick = {
                ctrl.clearAudioCache()
                onDone()
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF252630), contentColor = Color.White),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Очистить временный аудиокэш")
        }
        Button(
            onClick = onBack,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A1B22), contentColor = YandexColors.TextSecondary),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Назад")
        }
    }
}

/**
 * «Выберите устройство» — реальные аудиоустройства Android + системный Bluetooth + переход в настройки звука.
 */
@Composable
fun DevicePickerSheetContent(
    ctrl: ZAudioController,
    onDismiss: () -> Unit,
    onOpenSoundFx: () -> Unit
) {
    val ctx = LocalContext.current
    val devices = remember { ctrl.queryAudioOutputDevices() }
    val accent = ctrl.uiAccentColor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Выберите устройство",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp, bottom = 18.dp)
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1E1E22),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                devices.forEachIndexed { idx, dev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (dev.isPhone) {
                                    ctrl.showToast("Воспроизведение на этом телефоне")
                                } else {
                                    ctrl.showToast("Активный вывод: ${dev.name}")
                                }
                                onDismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when {
                                dev.isPhone -> Icons.Rounded.Smartphone
                                dev.isBluetooth -> Icons.Rounded.BluetoothAudio
                                else -> Icons.Rounded.Headphones
                            },
                            contentDescription = null,
                            tint = if (dev.isActive) accent else Color(0xFF909098),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = dev.name,
                            color = if (dev.isActive) Color.White else Color(0xFFB4B4BC),
                            fontSize = 15.sp,
                            fontWeight = if (dev.isActive) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (dev.isActive) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Активно",
                                tint = accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    if (idx < devices.lastIndex) {
                        HorizontalDivider(color = Color(0x16FFFFFF), thickness = 0.7.dp)
                    }
                }

                if (devices.size == 1) {
                    HorizontalDivider(color = Color(0x16FFFFFF), thickness = 0.7.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                try {
                                    val i = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    ctx.startActivity(i)
                                } catch (_: Exception) {
                                    ctrl.showToast("Откройте Bluetooth в настройках телефона")
                                }
                                onDismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speaker,
                            contentDescription = null,
                            tint = Color(0xFF909098),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = "Подключить колонку / Bluetooth",
                            color = Color(0xFFB4B4BC),
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFF777780),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1E1E22),
            modifier = Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.97f) {
                    onDismiss()
                    onOpenSoundFx()
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Звук, кроссфейд и скорость",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Полноэкранная очередь с плавной перестановкой (`animateItem`), перетаскиванием за `≡`
 * и живым эквалайзером поверх текущего трека (без двойных системных отступов!).
 */
@Composable
fun FullScreenQueueView(
    ctrl: ZAudioController,
    onCollapseAll: () -> Unit,
    onCloseQueue: () -> Unit,
    onOpenDevices: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 68.dp.toPx() }
    val listState = rememberLazyListState()
    val accent by animateColorAsState(ctrl.uiAccentColor, tween(400), label = "queueAccent")

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        if (ctrl.currentIndex in ctrl.playQueue.indices) {
            listState.scrollToItem((ctrl.currentIndex - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF111214))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCollapseAll) {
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
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onOpenDevices) {
                Icon(
                    imageVector = Icons.Rounded.Cast,
                    contentDescription = "Устройства",
                    tint = Color(0xFFB8BCC6),
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(onClick = onCloseQueue) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Назад к обложке",
                    tint = accent,
                    modifier = Modifier.size(25.dp)
                )
            }
        }

        LazyColumn(
            state = listState,
            userScrollEnabled = draggingIndex == -1,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
        ) {
            itemsIndexed(
                items = ctrl.playQueue,
                key = { idx, item -> if (item.queueUid != 0L) item.queueUid else (idx.toLong() * 31L + item.id.hashCode()) }
            ) { idx, track ->
                val isCurrent = idx == ctrl.currentIndex
                val isDragged = idx == draggingIndex
                val downloaded = ctrl.isTrackDownloaded(track.id)

                val rowScale by animateFloatAsState(
                    targetValue = if (isDragged) 1.03f else 1f,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                    label = "qDragScale"
                )
                val rowBg by animateColorAsState(
                    targetValue = when {
                        isDragged -> Color(0xFF282B36)
                        else -> Color.Transparent
                    },
                    animationSpec = tween(200),
                    label = "qRowBg"
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .animateItem(
                            placementSpec = if (isDragged) null else spring(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                        .zIndex(if (isDragged) 2f else 0f)
                ) {
                    val queueRowContent: @Composable () -> Unit = {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable {
                            if (idx == ctrl.currentIndex) ctrl.togglePlayPause()
                            else ctrl.playQueueIndex(idx)
                        }
                                .padding(start = if (isCurrent && !isDragged) 10.dp else 16.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                TrackCoverImage(
                                    url = track.thumbUrl.ifBlank { track.coverUrl },
                                    size = 50.dp,
                                    cornerRadius = 10.dp
                                )
                                if (isCurrent) {
                                    GlossyActiveTrackCoverOverlay(
                                        size = 50.dp,
                                        cornerRadius = 10.dp,
                                        isPlaying = ctrl.isPlaying,
                                        accentColor = accent
                                    )
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    color = if (isCurrent) blendDark(Color.White, vividGlossColor(accent), 0.42f) else Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = track.artist,
                                    color = if (isCurrent) Color(0xFFD2DAE8) else YandexColors.TextSecondary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (downloaded) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDownward,
                                    contentDescription = "Скачано",
                                    tint = YandexColors.GreenCheck,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .size(16.dp)
                                )
                            }

                            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = "Перетащить",
                                    tint = if (isDragged) Color.White else Color(0xFF7D7F88),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    val rowMotionMod = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = if (isDragged) dragOffsetY else 0f
                            scaleX = rowScale
                            scaleY = rowScale
                            shadowElevation = if (isDragged) 18f else 0f
                        }

                    if (isCurrent && !isDragged) {
                        ActiveTrackGlassContainer(
                            coverUrl = track.thumbUrl.ifBlank { track.coverUrl },
                            accentColor = accent,
                            isPlaying = ctrl.isPlaying,
                            cornerRadius = 16.dp,
                            modifier = rowMotionMod.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            queueRowContent()
                        }
                    } else {
                        Box(
                            modifier = rowMotionMod.background(rowBg, RoundedCornerShape(12.dp))
                        ) {
                            queueRowContent()
                        }
                    }

                    // Неподвижная зона захвата ручки ≡ справа с защитой от координатного отскока при перестановке
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(52.dp)
                            .height(68.dp)
                            .pointerInput(track.queueUid) {
                                var lastSwapUptimeMs = 0L
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        val realIdx = ctrl.playQueue.indexOfFirst { it.queueUid == track.queueUid }
                                        if (realIdx >= 0) {
                                            draggingIndex = realIdx
                                            dragOffsetY = 0f
                                            lastSwapUptimeMs = 0L
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        if (draggingIndex !in ctrl.playQueue.indices) return@detectVerticalDragGestures
                                        val nowMs = android.os.SystemClock.uptimeMillis()
                                        // Игнорируем синтетический скачок локальных координат сразу после смещения строки в LazyColumn
                                        if (nowMs - lastSwapUptimeMs < 130L && kotlin.math.abs(dragAmount) > itemHeightPx * 0.45f) {
                                            return@detectVerticalDragGestures
                                        }
                                        dragOffsetY += dragAmount
                                        val threshold = itemHeightPx * 0.78f
                                        if (dragOffsetY > threshold && draggingIndex < ctrl.playQueue.lastIndex) {
                                            val next = draggingIndex + 1
                                            ctrl.moveQueueItem(draggingIndex, next)
                                            draggingIndex = next
                                            dragOffsetY = 0f
                                            lastSwapUptimeMs = nowMs
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else if (dragOffsetY < -threshold && draggingIndex > 0) {
                                            val prev = draggingIndex - 1
                                            ctrl.moveQueueItem(draggingIndex, prev)
                                            draggingIndex = prev
                                            dragOffsetY = 0f
                                            lastSwapUptimeMs = nowMs
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    },
                                    onDragEnd = {
                                        draggingIndex = -1
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = {
                                        draggingIndex = -1
                                        dragOffsetY = 0f
                                    }
                                )
                            }
                    )
                }
            }
        }
    }
}

/**
 * «Поделиться треком» (Telegram | WhatsApp | Ссылка | Ещё).
 */
@Composable
fun ShareTrackSheetContent(
    ctrl: ZAudioController,
    track: TrackItem,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Поделиться треком",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp, bottom = 26.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ShareCircleButton(
                label = "Telegram",
                bg = Color(0xFF2AABEE),
                icon = Icons.AutoMirrored.Rounded.Send,
                onClick = {
                    onDismiss()
                    launchShareIntent(ctx, track, "org.telegram.messenger") { ctrl.showToast(it) }
                }
            )
            ShareCircleButton(
                label = "WhatsApp",
                bg = Color(0xFF25D366),
                icon = Icons.Rounded.ChatBubble,
                onClick = {
                    onDismiss()
                    launchShareIntent(ctx, track, "com.whatsapp") { ctrl.showToast(it) }
                }
            )
            ShareCircleButton(
                label = "Ссылка",
                bg = Color(0xFF33343A),
                icon = Icons.Rounded.Link,
                onClick = {
                    copyTextToClipboard(ctx, track.title, trackShareUrl(track))
                    ctrl.showToast("Ссылка на трек скопирована")
                    onDismiss()
                }
            )
            ShareCircleButton(
                label = "Ещё",
                bg = Color(0xFF33343A),
                icon = Icons.Rounded.MoreHoriz,
                onClick = {
                    onDismiss()
                    launchShareIntent(ctx, track, null) { ctrl.showToast(it) }
                }
            )
        }
    }
}

@Composable
private fun ShareCircleButton(
    label: String,
    bg: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .bounceClick(pressedScale = 0.88f, onClick = onClick)
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = Color(0xFFD0D2DA),
            fontSize = 12.sp
        )
    }
}

/**
 * Встроенный редактор трека прямо в приложении:
 * ID3v2-теги (название, артист, альбом), своя обложка, текст/LRC,
 * lossless-обрезка MP3 по границам фреймов и опциональный экспорт в Music/ZMusic.
 */
@Composable
fun EditTrackSubSheet(
    ctrl: ZAudioController,
    track: TrackItem,
    onBack: () -> Unit,
    onDone: () -> Unit
) {
    val ctx = LocalContext.current
    val accent = ctrl.uiAccentColor
    val onAccent = contentColorOnAccent(accent)

    var title by remember(track.id) { mutableStateOf(track.title) }
    var artist by remember(track.id) { mutableStateOf(track.artist) }
    var album by remember(track.id) { mutableStateOf(track.albumTitle) }
    var lyrics by remember(track.id) { mutableStateOf(ctrl.getEditableLyricsForTrack(track)) }
    var pickedCoverUri by remember(track.id) { mutableStateOf<Uri?>(null) }
    var resetCover by remember(track.id) { mutableStateOf(false) }
    var pickedCoverBitmap by remember(pickedCoverUri) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var trimStart by remember(track.id) { mutableFloatStateOf(0f) }
    var trimEnd by remember(track.id) { mutableFloatStateOf(1f) }
    var alsoExport by remember(track.id) { mutableStateOf(false) }

    val hasEditableMp3 = remember(track.id, ctrl.downloadedTrackIds) { ctrl.hasEditableLocalMp3File(track) }
    val durMs = track.durationMs.coerceAtLeast(1000L)

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pickedCoverUri = uri
            resetCover = false
        }
    }

    LaunchedEffect(pickedCoverUri) {
        val uri = pickedCoverUri ?: run {
            pickedCoverBitmap = null
            return@LaunchedEffect
        }
        pickedCoverBitmap = withContext(Dispatchers.IO) {
            try {
                ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Назад", tint = Color.White)
            }
            Text(
                text = "Редактировать трек",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onBack) {
                Text("Отмена", color = YandexColors.TextSecondary, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(10.dp))

        // --- Превью и выбор обложки ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val previewBmp = pickedCoverBitmap
            if (previewBmp != null) {
                Image(
                    bitmap = previewBmp,
                    contentDescription = "Новая обложка",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(68.dp).clip(RoundedCornerShape(12.dp))
                )
            } else {
                TrackCoverImage(
                    url = if (resetCover) "" else track.coverUrl.ifBlank { track.thumbUrl },
                    size = 68.dp,
                    cornerRadius = 12.dp
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { coverPicker.launch("image/*") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF232634), contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Выбрать обложку", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = {
                        pickedCoverUri = null
                        pickedCoverBitmap = null
                        resetCover = true
                    }) {
                        Text("Сброс", color = YandexColors.TextSecondary, fontSize = 12.sp)
                    }
                }
                Text(
                    text = if (hasEditableMp3) "Вшивается в ID3v2.3 прямо в MP3" else "Сохраняется в профиле ZMusic",
                    color = YandexColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accent,
            unfocusedBorderColor = Color(0x28FFFFFF),
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = accent,
            focusedLabelColor = accent,
            unfocusedLabelColor = YandexColors.TextSecondary
        )

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Название") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = artist,
            onValueChange = { artist = it },
            label = { Text("Исполнитель") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = album,
            onValueChange = { album = it },
            label = { Text("Альбом") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = lyrics,
            onValueChange = { lyrics = it },
            label = { Text("Текст песни / LRC") },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth()
        )

        if (hasEditableMp3) {
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF171B26),
                border = BorderStroke(1.dp, Color(0x26FFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Lossless-обрезка MP3",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${formatTimeMs((durMs * trimStart).toLong())} — ${formatTimeMs((durMs * trimEnd).toLong())}",
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Начало", color = YandexColors.TextSecondary, fontSize = 11.sp)
                    Slider(
                        value = trimStart,
                        onValueChange = { trimStart = it.coerceIn(0f, (trimEnd - 0.03f).coerceAtLeast(0f)) },
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                    )
                    Text("Конец", color = YandexColors.TextSecondary, fontSize = 11.sp)
                    Slider(
                        value = trimEnd,
                        onValueChange = { trimEnd = it.coerceIn((trimStart + 0.03f).coerceAtMost(1f), 1f) },
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                if (ctrl.currentTrack?.id == track.id) {
                                    ctrl.seekToFraction(trimStart)
                                    ctrl.resume()
                                } else {
                                    ctrl.playTrackFromList(listOf(track), 0, track.title, "Предпрослушивание")
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF252A3A), contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("С точки старта", fontSize = 11.5.sp)
                        }
                        if (trimStart > 0.005f || trimEnd < 0.995f) {
                            TextButton(onClick = { trimStart = 0f; trimEnd = 1f }) {
                                Text("Сбросить отрез", color = YandexColors.TextSecondary, fontSize = 11.5.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Также сохранить копию в Music/ZMusic",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = alsoExport,
                            onCheckedChange = { alsoExport = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = accent)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                ctrl.saveEditedTrack(
                    track = track,
                    newTitle = title,
                    newArtist = artist,
                    newAlbum = album,
                    newLyrics = lyrics,
                    newCoverUri = pickedCoverUri,
                    resetCover = resetCover,
                    trimStartFraction = trimStart,
                    trimEndFraction = trimEnd,
                    alsoExportToMusic = alsoExport
                )
                onDone()
            },
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Сохранить изменения", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun UpdateAvailableModal(
    ctrl: ZAudioController,
    release: GitHubReleaseInfo
) {
    val accent = rememberSmoothAccent(ctrl.uiAccentColor, durationMs = 600)
    val onAccent = contentColorOnAccent(accent)
    val cleanNotes = remember(release.releaseNotes) {
        GitHubUpdater.cleanReleaseNotesForDisplay(release.releaseNotes)
    }
    val sizeLabel = remember(release.apkSizeBytes) {
        if (release.apkSizeBytes > 0L) {
            String.format(java.util.Locale.US, "%.1f МБ", release.apkSizeBytes / (1024f * 1024f))
        } else ""
    }
    val animatedProgress by animateFloatAsState(
        targetValue = ctrl.githubUpdateProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 160),
        label = "otaProgress"
    )
    val isDownloading = ctrl.githubUpdateDownloading
    val isReady = ctrl.hasReadyUpdateApk
    val isAwaitingPerm = ctrl.githubUpdateAwaitingPermission
    val errorText = ctrl.githubUpdateError

    BackHandler(enabled = !isDownloading) {
        ctrl.dismissUpdateSheet(rememberLater = false)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB806080E))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!isDownloading) {
                    ctrl.dismissUpdateSheet(rememberLater = false)
                }
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .liquidGlass(
                    shape = RoundedCornerShape(26.dp),
                    tint = Color(0xFF141824),
                    alphaTop = 0.90f,
                    alphaBottom = 0.80f,
                    borderAlphaTop = 0.48f,
                    borderAlphaBottom = 0.16f,
                    accentGlow = accent
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Заголовок и версия
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_arthas_brand_badge),
                    contentDescription = "ZMusic",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(13.dp))
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Доступно обновление",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent.copy(alpha = 0.18f))
                                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "v${GitHubUpdater.currentVersionName()} → ${release.versionTag}",
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        if (sizeLabel.isNotEmpty()) {
                            Text(
                                sizeLabel,
                                color = YandexColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Что нового
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x660B0E16))
                    .border(1.dp, Color(0x1EFFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "ЧТО НОВОГО",
                    color = Color(0xFF9AA4BC),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = cleanNotes.ifBlank {
                            "Новые улучшения интерфейса, стабильности и скорости работы ZMusic"
                        },
                        color = Color(0xFFE4E9F5),
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            // Строка доверия
            Text(
                "✓ Авто-бэкап библиотеки • Проверка SHA-256 и подписи",
                color = Color(0xFF9FB0C9),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )

            // Прогресс скачивания / ожидание разрешения / ошибка
            AnimatedVisibility(visible = isDownloading || (isReady && errorText == null)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            ctrl.githubUpdateStage.ifBlank { "Подготовка..." },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (ctrl.githubUpdateSpeedText.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                ctrl.githubUpdateSpeedText,
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        color = accent,
                        trackColor = Color(0x28FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
            }

            AnimatedVisibility(visible = isAwaitingPerm) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        "Включите «Разрешить установку» для ZMusic и нажмите «Назад» — установка продолжится автоматически",
                        color = Color(0xFFEAF6FF),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            AnimatedVisibility(visible = errorText != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x5536141C))
                        .border(1.dp, Color(0x66FF5A52), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        errorText.orEmpty(),
                        color = Color(0xFFFFB4AE),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0x33FFFFFF),
                        border = BorderStroke(1.dp, Color(0x38FFFFFF)),
                        modifier = Modifier.bounceClick(pressedScale = 0.95f) {
                            ctrl.openGitHubReleaseInBrowserFallback()
                        }
                    ) {
                        Text(
                            "Скачать через браузер ↗",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Кнопки действия
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .liquidGlass(
                            shape = RoundedCornerShape(14.dp),
                            tint = Color(0xFF1D2232),
                            alphaTop = 0.72f,
                            alphaBottom = 0.52f,
                            borderAlphaTop = 0.34f,
                            borderAlphaBottom = 0.12f
                        )
                        .bounceClick(pressedScale = 0.96f) {
                            if (isDownloading) {
                                ctrl.cancelGitHubUpdateDownload()
                            } else {
                                ctrl.dismissUpdateSheet(rememberLater = true)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (isDownloading) "Отмена" else "Позже",
                        color = Color(0xFFDCE2F2),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                val primaryLabel = when {
                    isDownloading -> "Загрузка ${(animatedProgress * 100).toInt()}%"
                    isAwaitingPerm -> "Выдать право"
                    isReady -> "Установить"
                    errorText != null -> "Повторить"
                    else -> "Обновить сейчас"
                }
                Box(
                    modifier = Modifier
                        .weight(1.35f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDownloading) accent.copy(alpha = 0.55f) else accent)
                        .then(
                            if (!isDownloading) {
                                Modifier.bounceClick(pressedScale = 0.96f) {
                                    ctrl.downloadAndInstallGitHubUpdate()
                                }
                            } else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        primaryLabel,
                        color = onAccent,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}