package com.zmusic.mobile.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.zmusic.mobile.model.BrowseScreenMode
import com.zmusic.mobile.model.CurationCard
import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.SearchAlbumItem
import com.zmusic.mobile.model.SearchArtistItem
import com.zmusic.mobile.model.TrackItem
import com.zmusic.mobile.network.YandexMusicApi
import com.zmusic.mobile.player.ZAudioController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Экран «Коллекция» — адаптивные колонки, живой перелив баннера, динамические отступы и единый акцент.
 */
@OptIn(ExperimentalMaterial3Api::class)
private class OpenDownloadsJsonDocument : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "*/*"))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(
                    DocumentsContract.EXTRA_INITIAL_URI,
                    Uri.parse("content://com.android.externalstorage.documents/document/primary:Download")
                )
            }
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null
    }
}

private data class CollectionBannerPalette(
    val primary: Color,
    val secondary: Color,
    val accentText: Color,
    val borderTint: Color
)

private fun normalizeCollectionTone(
    src: Color,
    minSat: Float,
    maxSat: Float,
    minVal: Float,
    maxVal: Float
): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(src.toArgb(), hsv)
    if (hsv[1] < 0.08f) {
        hsv[0] = 242f
        hsv[1] = 0.18f
        hsv[2] = hsv[2].coerceIn(minVal, maxVal)
    } else {
        hsv[1] = hsv[1].coerceIn(minSat, maxSat)
        hsv[2] = hsv[2].coerceIn(minVal, maxVal)
    }
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun shiftHueQuiet(src: Color, deltaDeg: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(src.toArgb(), hsv)
    hsv[0] = (hsv[0] + deltaDeg + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun hueDistanceDeg(h1: Float, h2: Float): Float {
    val d = abs(h1 - h2) % 360f
    return if (d > 180f) 360f - d else d
}

private fun buildCollectionBannerPalette(
    samples: List<Color>,
    fallback: Color
): CollectionBannerPalette {
    val scored = samples.map { color ->
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        Triple(color, hsv[0], hsv[1] * 0.72f + hsv[2] * 0.28f to hsv[1])
    }
    val chromatic = scored.filter { it.third.second >= 0.12f }.sortedByDescending { it.third.first }
    val ranked = if (chromatic.isNotEmpty()) chromatic else scored.sortedByDescending { it.third.first }
    val primaryEntry = ranked.firstOrNull()
    val primaryRaw = primaryEntry?.first ?: fallback
    val primaryHue = if (primaryEntry != null) {
        primaryEntry.second
    } else {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(primaryRaw.toArgb(), hsv)
        hsv[0]
    }
    val secondaryRaw = ranked.drop(1)
        .firstOrNull { hueDistanceDeg(primaryHue, it.second) in 22f..145f }
        ?.first
        ?: shiftHueQuiet(primaryRaw, 28f)

    val primary = normalizeCollectionTone(primaryRaw, minSat = 0.22f, maxSat = 0.46f, minVal = 0.24f, maxVal = 0.37f)
    val secondary = normalizeCollectionTone(secondaryRaw, minSat = 0.20f, maxSat = 0.42f, minVal = 0.27f, maxVal = 0.41f)
    val accentText = normalizeCollectionTone(primaryRaw, minSat = 0.28f, maxSat = 0.54f, minVal = 0.78f, maxVal = 0.90f)
    return CollectionBannerPalette(
        primary = primary,
        secondary = secondary,
        accentText = accentText,
        borderTint = accentText.copy(alpha = 0.22f)
    )
}

@Composable
fun CollectionTabScreen(
    ctrl: ZAudioController,
    onOpenAccount: () -> Unit,
    onOpenFx: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenLikedAll: () -> Unit,
    onOpenOffline: () -> Unit,
    onOpenLocalMusic: () -> Unit = {},
    onOpenPlaylist: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit,
    onOpenDynamicBrowse: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onSearchArtist: (String) -> Unit = {},
    onOpenYearRecap: () -> Unit = {},
    isTabVisible: Boolean = true
) {
    val activeTrackId = ctrl.currentTrack?.id
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    val bottomPad = rememberListBottomPadding()
    val colWidth = (LocalConfiguration.current.screenWidthDp.dp * 0.84f).coerceIn(280.dp, 360.dp)

    val likedChunks = remember(ctrl.likedListVersion, ctrl.likedTracks.size) {
        ctrl.likedTracks.take(18).chunked(3)
    }
    val personalCurations = remember(ctrl.curations.size, ctrl.likedListVersion) {
        ctrl.curations.filter { it.isPersonalCuration }
    }
    val cloudPlaylists = remember(ctrl.curations.size, ctrl.likedListVersion) {
        ctrl.curations.filter { !it.isPersonalCuration }
    }
    val yearList = remember(ctrl.likedListVersion, ctrl.likedTracks.size) {
        val sz = ctrl.likedTracks.size
        if (sz > 3) {
            val end = minOf(8, sz)
            ArrayList<TrackItem>(end - 3).apply {
                for (i in 3 until end) add(ctrl.likedTracks[i])
            }
        } else {
            val end = minOf(5, sz)
            ArrayList<TrackItem>(end).apply {
                for (i in 0 until end) add(ctrl.likedTracks[i])
            }
        }
    }

    val collectionCoverUrls = remember(
        ctrl.likedListVersion,
        ctrl.likedTracks.size,
        ctrl.recentTracks.size,
        ctrl.localDeviceTracks.size,
        ctrl.currentTrack?.id
    ) {
        val out = ArrayList<String>(6)
        val seen = HashSet<String>(8)
        fun addTrack(t: TrackItem?) {
            if (out.size >= 6 || t == null) return
            val url = t.thumbUrl.ifBlank { t.coverUrl }
            if (url.isNotBlank() && seen.add(url)) out.add(url)
        }
        ctrl.likedTracks.take(12).forEach { addTrack(it) }
        if (out.size < 6) ctrl.recentTracks.take(6).forEach { addTrack(it) }
        if (out.size < 6) ctrl.localDeviceTracks.take(6).forEach { addTrack(it) }
        if (out.size < 6) addTrack(ctrl.currentTrack)
        out
    }
    val fallbackSeed = if (ctrl.currentTrack != null) ctrl.auraColor else Color(0xFF473E6E)
    var collectionPalette by remember {
        mutableStateOf(
            buildCollectionBannerPalette(
                collectionCoverUrls.mapNotNull { YandexMusicApi.getCachedColor(it) },
                fallbackSeed
            )
        )
    }
    LaunchedEffect(collectionCoverUrls, fallbackSeed) {
        val cached = ArrayList<Color>(collectionCoverUrls.size)
        val missing = ArrayList<String>(collectionCoverUrls.size)
        for (url in collectionCoverUrls) {
            val c = YandexMusicApi.getCachedColor(url)
            if (c != null) cached.add(c) else missing.add(url)
        }
        collectionPalette = buildCollectionBannerPalette(cached, fallbackSeed)
        if (missing.isNotEmpty()) {
            val resolved = withContext(Dispatchers.IO) {
                missing.mapNotNull { url -> YandexMusicApi.loadCoverImage(url).second }
            }
            if (resolved.isNotEmpty()) {
                val combined = ArrayList<Color>(cached.size + resolved.size).apply {
                    addAll(cached)
                    addAll(resolved)
                }
                collectionPalette = buildCollectionBannerPalette(combined, fallbackSeed)
            }
        }
    }
    val bannerPrimary by animateColorAsState(collectionPalette.primary, tween(1050, easing = SilkEase), label = "bannerPri")
    val bannerSecondary by animateColorAsState(collectionPalette.secondary, tween(1050, easing = SilkEase), label = "bannerSec")
    val bannerAccentText by animateColorAsState(collectionPalette.accentText, tween(1050, easing = SilkEase), label = "bannerTxt")
    val bannerBorder by animateColorAsState(collectionPalette.borderTint, tween(1050, easing = SilkEase), label = "bannerBrd")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
    ) {
        ScreenAmbientHeaderGlow(
            auraColor = ctrl.auraColor,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.42f }
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(bottom = bottomPad)
        ) {
        // --- Верхняя панель ---
        item(key = "col_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Коллекция",
                    color = Color.White,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onOpenAccount) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = "Аккаунт",
                        tint = if (ctrl.userProfile.isAuthorized) accent else Color.White,
                        modifier = Modifier.size(25.dp)
                    )
                }
                IconButton(onClick = onOpenFx) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Настройки звука",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(onClick = onOpenSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Поиск",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        // --- Баннер пакетного скачивания ---
        if (ctrl.isBatchDownloading) {
            item(key = "col_batch_dl_banner") {
                BatchDownloadProgressCard(
                    ctrl = ctrl,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        } else if (ctrl.lastFailedDownloadTracks.isNotEmpty()) {
            item(key = "col_failed_dl_banner") {
                FailedDownloadsRetryBanner(
                    ctrl = ctrl,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }

        // --- Подсказка восстановления после переустановки (Android 11+) ---
        if (ctrl.showFreshInstallBackupHint) {
            item(key = "col_restore_backup_hint") {
                val restoreBannerPicker = rememberLauncherForActivityResult(
                    contract = OpenDownloadsJsonDocument()
                ) { uri ->
                    if (uri != null) ctrl.restoreBackupFromUri(uri)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF171E30))
                        .border(1.dp, accent.copy(alpha = 0.38f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Восстановить треки и порядок из бэкапа",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "После переустановки выберите Загрузки/ZMusic_backup.json или привяжите Telegram-бота ниже",
                            color = Color(0xFF98A3BC),
                            fontSize = 11.sp,
                            lineHeight = 14.sp
                        )
                        Button(
                            onClick = { restoreBannerPicker.launch(Unit) },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Text("Выбрать бэкап (.json)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = { ctrl.dismissFreshInstallBackupHint() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Скрыть",
                            tint = Color(0xFF98A3BC),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // --- Баннер докачки восстановленных офлайн-треков в 1 тап ---
        if (ctrl.pendingRedownloadTracks.isNotEmpty() && !ctrl.isBatchDownloading) {
            item(key = "col_pending_redownload_banner") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF142429))
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Восстановлено офлайн-треков: ${ctrl.pendingRedownloadTracks.size}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Список и порядок сохранены — можно скачать файлы обратно в 1 тап",
                            color = Color(0xFF9BB4C0),
                            fontSize = 11.sp,
                            lineHeight = 14.sp
                        )
                        Button(
                            onClick = { ctrl.redownloadRestoredOfflineTracks() },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Text("Докачать все", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = { ctrl.dismissPendingRedownload() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Скрыть",
                            tint = Color(0xFF9BB4C0),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // --- Спокойный адаптивный баннер «Моя волна по коллекции» (цвет из обложек, анимация в Draw-фазе) ---
        item(key = "col_wave_banner") {
            val shimmerShiftState = if (isTabVisible) {
                rememberInfiniteTransition(label = "waveBannerShimmer").animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 7600, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "bannerShift"
                )
            } else null
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(0.75.dp, bannerBorder, RoundedCornerShape(18.dp))
                        .drawWithCache {
                            val deepAnchor = blendDark(bannerPrimary, Color(0xFF0C0F16), 0.42f)
                            val deepEdge = blendDark(bannerSecondary, Color(0xFF0D1018), 0.34f)
                            val span = size.width * 1.40f
                            val brush = Brush.linearGradient(
                                colors = listOf(
                                    deepAnchor,
                                    bannerPrimary,
                                    bannerSecondary,
                                    deepEdge,
                                    deepAnchor
                                ),
                                start = Offset(-size.width * 0.40f, 0f),
                                end = Offset(span, size.height)
                            )
                            val softSheen = Brush.radialGradient(
                                colors = listOf(
                                    bannerAccentText.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.24f, size.height * 0.18f),
                                radius = size.width * 0.72f
                            )
                            onDrawBehind {
                                val shiftX = (shimmerShiftState?.value ?: 0f) * (size.width * 0.26f)
                                translate(left = shiftX, top = 0f) {
                                    drawRect(
                                        brush = brush,
                                        topLeft = Offset(-shiftX, 0f),
                                        size = size
                                    )
                                }
                                drawRect(brush = softSheen, size = size)
                            }
                        }
                        .bounceClick(pressedScale = 0.965f) {
                            ctrl.startWaveByCollection()
                            onOpenPlayer()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Моя волна по коллекции",
                            color = Color(0xCCFFFFFF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xF5FFFFFF),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "Коллекция",
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(9.dp))
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = YandexColors.TextSecondary)) {
                            append("У вашей музыки есть ")
                        }
                        withStyle(SpanStyle(color = bannerAccentText, fontWeight = FontWeight.SemiBold)) {
                            append("цвет")
                        }
                    },
                    fontSize = 12.sp
                )
            }
        }

        // --- Плашка входа ---
        if (!ctrl.userProfile.isAuthorized) {
            item(key = "col_login_prompt") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF15151B),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .bounceClick(pressedScale = 0.97f, onClick = onOpenAccount)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Подключите Яндекс Музыку", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("Загрузит ваши треки «Мне нравится» и «Мою волну»", color = YandexColors.TextSecondary, fontSize = 12.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Surface(shape = RoundedCornerShape(50), color = accent) {
                            Text(
                                "Войти",
                                color = onAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // --- Заголовок секции «Мне нравится >» ---
        item(key = "col_liked_header") {
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bounceClick(pressedScale = 0.98f, onClick = onOpenLikedAll)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                YandexLikedHeartBadge(modifier = Modifier.size(52.dp))
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Мне нравится",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFFB4B4BC),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = pluralTracksRu(if (ctrl.totalLikedCount > 0) ctrl.totalLikedCount else ctrl.likedTracks.size),
                        color = YandexColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .liquidGlass(
                            shape = CircleShape,
                            tint = Color(0xFF1A1C26),
                            alphaTop = 0.68f,
                            alphaBottom = 0.48f
                        )
                        .bounceClick(pressedScale = 0.88f) { ctrl.refreshLibrary() },
                    contentAlignment = Alignment.Center
                ) {
                    val syncRot = if (ctrl.isSyncingLibrary) {
                        val tr = rememberInfiniteTransition(label = "colSyncSpin")
                        tr.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)),
                            label = "colSyncDeg"
                        ).value
                    } else 0f
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить лайки",
                        tint = if (ctrl.isSyncingLibrary) accent else Color(0xFFD8DEEC),
                        modifier = Modifier
                            .size(19.dp)
                            .graphicsLayer { rotationZ = syncRot }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // --- Адаптивные горизонтальные колонки по 3 трека ---
        item(key = "col_liked_pager") {
            if (ctrl.isSyncingLibrary && ctrl.likedTracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(likedChunks, key = { idx, _ -> "chunk_$idx" }) { colIdx, chunk ->
                        Column(
                            modifier = Modifier.width(colWidth),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            chunk.forEachIndexed { rowIdx, track ->
                                val realIdx = colIdx * 3 + rowIdx
                                val isCurrent = track.id == activeTrackId
                                YandexCompactTrackRow(
                                    track = track,
                                    isCurrent = isCurrent,
                                    isPlaying = ctrl.isPlaying,
                                    accentColor = accent,
                                    showGreenCheck = ctrl.isTrackDownloaded(track.id),
                                    animateIndicators = isTabVisible,
                                    onClick = {
                                        ctrl.playTrackFromList(
                                            ctrl.likedTracks.toList(),
                                            realIdx,
                                            sourceTitle = "Плейлист «Мне нравится»",
                                            chipLabel = "Мне нравится"
                                        )
                                    },
                                    onMoreClick = { onTrackMenu(track) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- Персональные подборки ---
        if (personalCurations.isNotEmpty()) {
            item(key = "col_curations_header") {
                Spacer(Modifier.height(24.dp))
                Text(
                    text = "Собрано для вас",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            item(key = "col_curations_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(personalCurations, key = { _, c -> "cur_${c.key}" }) { _, card ->
                        YandexCurationCardView(
                            card = card,
                            accent = accent,
                            onClick = {
                                ctrl.openCurationOrCloudPlaylist(card, autoPlay = false)
                                onOpenDynamicBrowse()
                            },
                            onQuickPlay = {
                                ctrl.openCurationOrCloudPlaylist(card, autoPlay = true)
                                onOpenPlayer()
                            }
                        )
                    }
                }
            }
        }

        // --- Секция «Мой 2026 >» ---
        item(key = "col_2026_header") {
            Spacer(Modifier.height(28.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bounceClick(pressedScale = 0.98f) { onOpenYearRecap() }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                YandexYear2026Badge(size = 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Мои итоги 2026",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFFB4B4BC),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = "Новогодняя карточка ваших минут, артистов и треков",
                        color = YandexColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            val stats = ctrl.yearStats
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .liquidGlass(
                        shape = RoundedCornerShape(18.dp),
                        tint = Color(0xFF151928),
                        alphaTop = 0.68f,
                        alphaBottom = 0.44f,
                        borderAlphaTop = 0.44f,
                        borderAlphaBottom = 0.14f,
                        accentGlow = accent
                    )
                    .bounceClick(pressedScale = 0.98f) { onOpenYearRecap() }
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatMetricBox(value = "${stats.listenedMinutes}", label = "минут музыки", accent = accent, modifier = Modifier.weight(1f))
                        StatMetricBox(value = "${stats.tracksPlayedCount}", label = "включений", accent = Color.White, modifier = Modifier.weight(1f))
                        StatMetricBox(
                            value = "${if (ctrl.totalLikedCount > 0) ctrl.totalLikedCount else ctrl.likedTracks.size}",
                            label = "в любимых",
                            accent = YandexColors.CoralHeart,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (stats.topArtists.isNotEmpty()) {
                        Text("Топ артистов вашего 2026:", color = YandexColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(stats.topArtists, key = { idx, pair -> "${idx}_${pair.first}" }) { idx, (artistName, cnt) ->
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xFF1F2332),
                                    modifier = Modifier.bounceClick(pressedScale = 0.94f) { onSearchArtist(artistName) }
                                ) {
                                    Text(
                                        text = "#${idx + 1} $artistName • $cnt",
                                        color = if (idx == 0) accent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        itemsIndexed(yearList, key = { idx, t -> "y2026_${t.id}_$idx" }) { idx, track ->
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
                YandexCompactTrackRow(
                    track = track,
                    isCurrent = track.id == activeTrackId,
                    isPlaying = ctrl.isPlaying,
                    accentColor = accent,
                    showGreenCheck = ctrl.isTrackDownloaded(track.id),
                    animateIndicators = isTabVisible,
                    onClick = {
                        ctrl.playTrackFromList(
                            yearList,
                            idx,
                            sourceTitle = "Мой 2026",
                            chipLabel = "Мой 2026"
                        )
                    },
                    onMoreClick = { onTrackMenu(track) }
                )
            }
        }

        // --- Карточка «Скачано офлайн» ---
        item(key = "col_offline_card") {
            val offCount = ctrl.downloadedTrackIds.size
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .figmaSoftCardSurface(
                        accentColor = if (offCount > 0) YandexColors.GreenCheck else Color.Transparent,
                        cornerRadius = 18.dp
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .bounceClick(pressedScale = 0.97f, onClick = onOpenOffline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x2234D399)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = YandexColors.GreenCheck,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Скачано на телефон", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (offCount > 0) "${pluralTracksRu(offCount)} • доступны офлайн"
                            else "Нажмите ⋮ → Скачать на любом треке",
                            color = YandexColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color(0xFF90909A),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // --- Карточка «На устройстве (MP3 / FLAC)» ---
        item(key = "col_local_device_card") {
            val localCount = ctrl.localDeviceTracks.size
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .figmaSoftCardSurface(
                        accentColor = if (localCount > 0) Color(0xFF38E8FF) else Color.Transparent,
                        cornerRadius = 18.dp
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .bounceClick(pressedScale = 0.97f, onClick = onOpenLocalMusic)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x2238E8FF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Smartphone,
                            contentDescription = null,
                            tint = Color(0xFF38E8FF),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("На устройстве (MP3 / FLAC)", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            when {
                                ctrl.isScanningLocalTracks && localCount == 0 -> "Собираем треки с телефона..."
                                localCount > 0 -> "${pluralTracksRu(localCount)} • автосбор с телефона"
                                !ctrl.hasLocalAudioPermission -> "Разрешите доступ — треки соберутся автоматически"
                                else -> "Автосбор включён • добавьте MP3/FLAC в Music или Download"
                            },
                            color = YandexColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color(0xFF90909A),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // --- История прослушивания ---
        if (ctrl.recentTracks.isNotEmpty() || ctrl.listeningHistory.isNotEmpty()) {
            item(key = "col_recent_header") {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bounceClick(pressedScale = 0.98f, onClick = onOpenHistory)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "История прослушивания",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Все (${ctrl.listeningHistory.size})",
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Вся история",
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            item(key = "col_recent_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(ctrl.recentTracks, key = { idx, t -> "rec_${t.id}_$idx" }) { idx, tr ->
                        Column(
                            modifier = Modifier
                                .width(116.dp)
                                .bounceClick(pressedScale = 0.94f) {
                                    ctrl.playTrackFromList(
                                        ctrl.recentTracks.toList(),
                                        idx,
                                        "Недавно прослушано",
                                        "История"
                                    )
                                    onOpenPlayer()
                                }
                        ) {
                            TrackCoverImage(
                                url = tr.thumbUrl.ifBlank { tr.coverUrl },
                                size = 116.dp,
                                cornerRadius = 12.dp
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr.title,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = tr.artist,
                                color = YandexColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // --- Облачные плейлисты Яндекс Музыки ---
        if (cloudPlaylists.isNotEmpty()) {
            item(key = "col_cloud_playlists_header") {
                Spacer(Modifier.height(24.dp))
                Text(
                    text = "Плейлисты Яндекс Музыки",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            item(key = "col_cloud_playlists_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(cloudPlaylists, key = { _, c -> "cloud_${c.key}" }) { _, card ->
                        YandexCurationCardView(
                            card = card,
                            accent = accent,
                            onClick = {
                                ctrl.openCurationOrCloudPlaylist(card, autoPlay = false)
                                onOpenDynamicBrowse()
                            },
                            onQuickPlay = {
                                ctrl.openCurationOrCloudPlaylist(card, autoPlay = true)
                                onOpenPlayer()
                            }
                        )
                    }
                }
            }
        }

        // --- Мои плейлисты + Экспорт / Импорт ---
        item(key = "col_user_playlists_header") {
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Мои плейлисты",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (ctrl.userPlaylists.isNotEmpty()) {
            item(key = "col_user_playlists_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(ctrl.userPlaylists, key = { _, p -> p.id }) { _, pl ->
                        Box(
                            modifier = Modifier
                                .width(154.dp)
                                .figmaSoftCardSurface(accentColor = Color.Transparent, cornerRadius = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .bounceClick(pressedScale = 0.95f) { onOpenPlaylist(pl.id) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                TrackCoverImage(
                                    url = pl.tracks.firstOrNull()?.thumbUrl.orEmpty(),
                                    size = 130.dp,
                                    cornerRadius = 10.dp
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    pl.name,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    pluralTracksRu(pl.tracks.size),
                                    color = YandexColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
fun OfflineTracksScreen(
    ctrl: ZAudioController,
    onBack: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit
) {
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    val offlineTracks = remember(ctrl.downloadedTrackIds, ctrl.likedTracks.size) {
        ctrl.getDownloadedTracksList()
    }
    var searchQuery by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }
    val filteredOffline = remember(offlineTracks, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) offlineTracks
        else offlineTracks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
    }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = Color(0xFF161923),
            title = { Text("Очистить офлайн-треки?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Будут удалены все ${pluralTracksRu(offlineTracks.size)} (%.1f МБ). Список избранного и его порядок сохранятся.".format(
                        ctrl.getOfflineFilesSizeMb()
                    ),
                    color = YandexColors.TextSecondary,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    ctrl.clearAllOfflineTracks()
                }) {
                    Text("Удалить", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Отмена", color = YandexColors.TextSecondary)
                }
            }
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Скачано на телефон", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${pluralTracksRu(offlineTracks.size)} • %.1f МБ офлайн".format(ctrl.getOfflineFilesSizeMb()),
                    color = YandexColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            if (offlineTracks.isNotEmpty()) {
                IconButton(onClick = { ctrl.exportAllOfflineTracksToMusicFolder() }) {
                    Icon(
                        Icons.Rounded.FileUpload,
                        contentDescription = "Экспорт в Music/ZMusic",
                        tint = Color(0xFF34D399)
                    )
                }
                IconButton(onClick = { showClearConfirm = true }) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Очистить офлайн-треки",
                        tint = Color(0xFFFF7A7A)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent,
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .bounceClick(pressedScale = 0.94f) {
                            ctrl.playTrackFromList(filteredOffline, 0, "Скачанные треки", "Офлайн")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Слушать", color = onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (ctrl.isBatchDownloading) {
            BatchDownloadProgressCard(
                ctrl = ctrl,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        } else if (ctrl.lastFailedDownloadTracks.isNotEmpty()) {
            FailedDownloadsRetryBanner(
                ctrl = ctrl,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        if (offlineTracks.size >= 5) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Поиск среди скачанных...", color = YandexColors.TextSecondary, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = YandexColors.TextSecondary) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить", tint = YandexColors.TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(0x28FFFFFF),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = accent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        if (offlineTracks.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Пока нет скачанных треков.\nНажмите «⋮» у любого трека и выберите «Скачать», чтобы слушать его без интернета и с мгновенным стартом.",
                    color = YandexColors.TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else if (filteredOffline.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Ничего не найдено по «$searchQuery»", color = YandexColors.TextSecondary, fontSize = 14.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = bottomPad)
            ) {
                itemsIndexed(filteredOffline, key = { idx, t -> "off_${t.id}_$idx" }) { idx, tr ->
                    Box(modifier = Modifier.animateItem()) {
                        YandexCompactTrackRow(
                            track = tr,
                            isCurrent = tr.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = true,
                            onClick = { ctrl.playTrackFromList(filteredOffline, idx, "Скачанные треки", "Офлайн") },
                            onMoreClick = { onTrackMenu(tr) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LocalDeviceTracksScreen(
    ctrl: ZAudioController,
    onBack: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit
) {
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    var searchQuery by remember { mutableStateOf("") }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            ctrl.refreshLocalDeviceTracks(showResultToast = true)
        } else {
            ctrl.showToast("Без разрешения можно импортировать файлы кнопкой «Импорт»")
        }
    }
    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) ctrl.importLocalAudioFromUri(uri)
    }

    LaunchedEffect(Unit) {
        ctrl.onAppResumedForLocalMusic()
    }

    val filtered = remember(ctrl.localDeviceVersion, ctrl.localDeviceTracks.size, searchQuery) {
        val all = ctrl.localDeviceTracks.toList()
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) all
        else all.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("На устройстве", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        ctrl.isScanningLocalTracks -> "Сканирование..."
                        ctrl.hasLocalAudioPermission -> "${pluralTracksRu(ctrl.localDeviceTracks.size)} • автосбор"
                        else -> pluralTracksRu(ctrl.localDeviceTracks.size)
                    },
                    color = YandexColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            IconButton(onClick = { importAudioLauncher.launch(arrayOf("audio/*")) }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = "Импорт файла", tint = Color(0xFF38E8FF))
            }
            IconButton(onClick = { ctrl.refreshLocalDeviceTracks(showResultToast = true) }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Обновить", tint = Color.White)
            }
            if (filtered.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .bounceClick(pressedScale = 0.94f) {
                            ctrl.playTrackFromList(filtered, 0, "На устройстве", "Локально")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Играть", color = onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (!ctrl.hasLocalAudioPermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF142129))
                    .border(1.dp, Color(0x4438E8FF), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Доступ к аудиофайлам", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Разрешите чтение музыки, чтобы видеть треки из Music и Download",
                        color = YandexColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        permLauncher.launch(com.zmusic.mobile.player.LocalDeviceMusicManager.requiredAudioPermission())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Разрешить", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (ctrl.localDeviceTracks.size >= 4) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Поиск на устройстве...", color = YandexColors.TextSecondary, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = YandexColors.TextSecondary) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить", tint = YandexColors.TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(0x28FFFFFF),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = accent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        if (ctrl.isScanningLocalTracks && filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
        } else if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (searchQuery.isNotBlank()) "Ничего не найдено по «$searchQuery»"
                        else "Локальных треков пока нет.\nНажмите «Импорт», чтобы добавить MP3/FLAC/OGG, или разрешите доступ к памяти.",
                        color = YandexColors.TextSecondary,
                        fontSize = 14.sp
                    )
                    Button(
                        onClick = { importAudioLauncher.launch(arrayOf("audio/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Импортировать файл", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = bottomPad)
            ) {
                itemsIndexed(filtered, key = { idx, t -> "loc_${t.id}_$idx" }) { idx, tr ->
                    Box(modifier = Modifier.animateItem()) {
                        YandexCompactTrackRow(
                            track = tr,
                            isCurrent = tr.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = false,
                            onClick = { ctrl.playTrackFromList(filtered, idx, "На устройстве", "Локально") },
                            onMoreClick = { onTrackMenu(tr) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CustomPlaylistDetailScreen(
    ctrl: ZAudioController,
    playlistId: String,
    onBack: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit
) {
    val pl = ctrl.userPlaylists.firstOrNull { it.id == playlistId }
    if (pl == null) {
        LaunchedEffect(playlistId) { onBack() }
        return
    }
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    val haptic = LocalHapticFeedback.current
    val itemHeightPx = with(LocalDensity.current) { 64.dp.toPx() }
    var reorderMode by remember(playlistId) { mutableStateOf(false) }
    var draggingKey by remember(playlistId) { mutableStateOf<String?>(null) }
    var dragOffsetY by remember(playlistId) { mutableFloatStateOf(0f) }

    // Стабильные ключи без индекса позиции: при перестановке элементов Compose сохраняет идентичность и плавно анимирует!
    val keyedTracks = remember(pl.id, pl.tracks) {
        val counts = HashMap<String, Int>(pl.tracks.size)
        pl.tracks.map { tr ->
            val occ = (counts[tr.id] ?: 0) + 1
            counts[tr.id] = occ
            "pl_${pl.id}_${tr.id}_$occ" to tr
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
    ) {
        ScreenAmbientHeaderGlow(auraColor = ctrl.auraColor)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Ряд 1: Назад | Название и количество треков | Удалить
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(pl.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pluralTracksRu(pl.tracks.size), color = YandexColors.TextSecondary, fontSize = 12.sp, maxLines = 1)
                }
                IconButton(
                    onClick = {
                        ctrl.deletePlaylist(pl.id)
                        onBack()
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Удалить плейлист",
                        tint = Color(0xFFFF6B6B),
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            // Ряд 2: Кнопки действий (никогда не сжимаются и не переносятся по буквам!)
            if (pl.tracks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accent,
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                            ctrl.playTrackFromList(pl.tracks, 0, "Плейлист «${pl.name}»", pl.name)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Слушать", color = onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                    if (pl.tracks.size > 1) {
                        Box(
                            modifier = Modifier
                                .liquidGlass(
                                    shape = RoundedCornerShape(50),
                                    tint = if (reorderMode) blendDark(Color(0xFF1A2234), accent, 0.36f) else Color(0xFF171A26),
                                    alphaTop = if (reorderMode) 0.80f else 0.64f,
                                    alphaBottom = if (reorderMode) 0.56f else 0.44f,
                                    borderAlphaTop = if (reorderMode) 0.65f else 0.36f,
                                    borderAlphaBottom = 0.14f,
                                    accentGlow = if (reorderMode) accent else Color.Transparent
                                )
                                .bounceClick(pressedScale = 0.93f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    reorderMode = !reorderMode
                                    draggingKey = null
                                    dragOffsetY = 0f
                                }
                                .padding(horizontal = 13.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (reorderMode) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                                    contentDescription = "Порядок треков",
                                    tint = if (reorderMode) accent else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (reorderMode) "Готово" else "Порядок",
                                    color = if (reorderMode) accent else Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    if (!reorderMode) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF1B2420),
                            border = BorderStroke(1.dp, Color(0x4434D399)),
                            modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                                ctrl.downloadTrackBatch(pl.tracks, "«${pl.name}»")
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = null, tint = YandexColors.GreenCheck, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Скачать", color = YandexColors.GreenCheck, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            if (ctrl.isBatchDownloading) {
                BatchDownloadProgressCard(ctrl = ctrl, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
            }

            if (pl.tracks.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Плейлист пуст.\nДобавляйте треки через «⋮ → Добавить в плейлист».",
                        color = YandexColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(keyedTracks, key = { _, pair -> pair.first }) { idx, (itemKey, tr) ->
                        val isDragged = reorderMode && draggingKey == itemKey
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(
                                    fadeInSpec = tween(170),
                                    placementSpec = if (isDragged) null else spring(
                                        dampingRatio = 0.82f,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                                .zIndex(if (isDragged) 2f else 0f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        translationY = if (isDragged) dragOffsetY else 0f
                                        scaleX = if (isDragged) 1.025f else 1f
                                        scaleY = if (isDragged) 1.025f else 1f
                                        shadowElevation = if (isDragged) 16f else 0f
                                    }
                                    .background(if (isDragged) Color(0xFF232736) else Color.Transparent, RoundedCornerShape(14.dp))
                            ) {
                                YandexCompactTrackRow(
                                    track = tr,
                                    isCurrent = tr.id == ctrl.currentTrack?.id,
                                    isPlaying = ctrl.isPlaying,
                                    accentColor = accent,
                                    showGreenCheck = ctrl.isTrackDownloaded(tr.id),
                                    showDragHandle = reorderMode,
                                    onClick = {
                                        if (!reorderMode) {
                                            ctrl.playTrackFromList(pl.tracks, idx, "Плейлист «${pl.name}»", pl.name)
                                        }
                                    },
                                    onMoreClick = {
                                        if (!reorderMode) onTrackMenu(tr)
                                    }
                                )
                            }
                            if (reorderMode) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(54.dp)
                                        .height(64.dp)
                                        .pointerInput(pl.id, itemKey) {
                                            var curIdx = -1
                                            var lastSwapUptimeMs = 0L
                                            detectVerticalDragGestures(
                                                onDragStart = {
                                                    curIdx = keyedTracks.indexOfFirst { it.first == itemKey }
                                                    if (curIdx >= 0) {
                                                        draggingKey = itemKey
                                                        dragOffsetY = 0f
                                                        lastSwapUptimeMs = 0L
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    if (draggingKey != itemKey) return@detectVerticalDragGestures
                                                    val nowMs = android.os.SystemClock.uptimeMillis()
                                                    if (nowMs - lastSwapUptimeMs < 130L && kotlin.math.abs(dragAmount) > itemHeightPx * 0.45f) {
                                                        return@detectVerticalDragGestures
                                                    }
                                                    val listSize = ctrl.userPlaylists.firstOrNull { it.id == pl.id }?.tracks?.size ?: return@detectVerticalDragGestures
                                                    if (curIdx !in 0 until listSize) return@detectVerticalDragGestures
                                                    dragOffsetY += dragAmount
                                                    val threshold = itemHeightPx * 0.78f
                                                    if (dragOffsetY > threshold && curIdx < listSize - 1) {
                                                        val next = curIdx + 1
                                                        ctrl.moveTrackInUserPlaylist(pl.id, curIdx, next)
                                                        curIdx = next
                                                        dragOffsetY = 0f
                                                        lastSwapUptimeMs = nowMs
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    } else if (dragOffsetY < -threshold && curIdx > 0) {
                                                        val prev = curIdx - 1
                                                        ctrl.moveTrackInUserPlaylist(pl.id, curIdx, prev)
                                                        curIdx = prev
                                                        dragOffsetY = 0f
                                                        lastSwapUptimeMs = nowMs
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                },
                                                onDragEnd = {
                                                    draggingKey = null
                                                    dragOffsetY = 0f
                                                },
                                                onDragCancel = {
                                                    draggingKey = null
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
        }
    }
}

private fun formatTrackDurationShort(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = (ms / 1000L).toInt()
    val min = totalSec / 60
    val sec = totalSec % 60
    return "$min:${sec.toString().padStart(2, '0')}"
}

@Composable
fun YandexCompactTrackRow(
    track: TrackItem,
    isCurrent: Boolean,
    isPlaying: Boolean = false,
    accentColor: Color = YandexColors.Yellow,
    showGreenCheck: Boolean = false,
    showDragHandle: Boolean = false,
    animateIndicators: Boolean = true,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    // 0 лишних слоёв и анимаций на неактивных строках; активный трек — живое стекло с размытой обложкой!
    val vividAccent = if (isCurrent) remember(accentColor) { vividGlossColor(accentColor) } else accentColor
    val titleColor = if (isCurrent) remember(vividAccent) { blendDark(Color.White, vividAccent, 0.42f) } else Color.White
    val artistColor = if (isCurrent) Color(0xFFD2DAE8) else YandexColors.TextSecondary
    val durColor = if (isCurrent) Color(0xFFE0E8F5) else Color(0xFF7D8396)
    val coverUrl = track.thumbUrl.ifBlank { track.coverUrl }
    val coverSz = 48.dp
    val coverCorner = 10.dp
    val durStr = remember(track.durationMs) { formatTrackDurationShort(track.durationMs) }

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .padding(start = 2.dp, end = 8.dp)
                        .width(2.5.dp)
                        .height(22.dp)
                        .drawWithCache {
                            val glowBrush = Brush.radialGradient(
                                colors = listOf(vividAccent.copy(alpha = 0.24f), Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.5f),
                                radius = (size.height * 0.52f).coerceAtLeast(1f)
                            )
                            val cr = androidx.compose.ui.geometry.CornerRadius(size.width * 0.5f, size.width * 0.5f)
                            onDrawBehind {
                                drawCircle(brush = glowBrush, radius = size.height * 0.52f, center = Offset(size.width * 0.5f, size.height * 0.5f))
                                drawRoundRect(color = vividAccent, cornerRadius = cr)
                            }
                        }
                )
            }
            Box(contentAlignment = Alignment.Center) {
                TrackCoverImage(
                    url = coverUrl,
                    size = coverSz,
                    cornerRadius = coverCorner
                )
                if (isCurrent) {
                    GlossyActiveTrackCoverOverlay(
                        size = coverSz,
                        cornerRadius = coverCorner,
                        isPlaying = isPlaying,
                        accentColor = vividAccent,
                        animate = animateIndicators
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = titleColor,
                    fontSize = 15.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Цветной микро-бейдж площадки (SC / YT / AU / ЯМ)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(track.source.accentColor.copy(alpha = if (track.source == MusicSource.YANDEX) 0.16f else 0.22f))
                            .padding(horizontal = 4.5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = track.source.shortBadge,
                            color = track.source.accentColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 11.sp
                        )
                    }
                    Text(
                        text = track.artist,
                        color = artistColor,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (track.matchedLyricSnippet.isNotBlank()) {
                    Text(
                        text = "🎤 ${track.matchedLyricSnippet}",
                        color = accentColor.copy(alpha = 0.88f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (showGreenCheck) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = "Скачано офлайн",
                    tint = YandexColors.GreenCheck,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(15.dp)
                )
            }
            if (durStr.isNotEmpty()) {
                Text(
                    text = durStr,
                    color = durColor,
                    fontSize = 11.sp,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                )
            }
            if (showDragHandle) {
                Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = "Перетащить",
                        tint = Color(0xFFD5DCEB),
                        modifier = Modifier.size(23.dp)
                    )
                }
            } else {
                IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Ещё",
                        tint = if (isCurrent) Color(0xFFC8D0E0) else Color(0xFF9095A4),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    if (isCurrent) {
        ActiveTrackGlassContainer(
            coverUrl = coverUrl,
            accentColor = vividAccent,
            isPlaying = isPlaying,
            animate = animateIndicators,
            cornerRadius = 15.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .bounceClick(pressedScale = 0.975f, onClick = onClick)
        ) {
            rowContent()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .bounceClick(pressedScale = 0.975f, onClick = onClick)
        ) {
            rowContent()
        }
    }
}

/**
 * Полный список плейлиста «Мне нравится» с фильтром по площадкам, кнопкой обновления и 120 Гц анимацией карточек.
 */
@Composable
fun LikedAllPlaylistScreen(
    ctrl: ZAudioController,
    onBack: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit
) {
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    val haptic = LocalHapticFeedback.current
    val itemHeightPx = with(LocalDensity.current) { 64.dp.toPx() }
    var filter by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf<MusicSource?>(null) }
    var reorderMode by remember { mutableStateOf(false) }
    var draggingTrackId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val canReorder = filter.isBlank() && sourceFilter == null && ctrl.likedTracks.size > 1
    LaunchedEffect(canReorder) {
        if (!canReorder) {
            reorderMode = false
            draggingTrackId = null
            dragOffsetY = 0f
        }
    }

    val sourceCounts = remember(ctrl.likedListVersion, ctrl.likedTracks.size) {
        ctrl.likedTracks.groupingBy { it.source }.eachCount()
    }
    val filtered = remember(filter, sourceFilter, ctrl.likedListVersion, ctrl.likedTracks.size) {
        val q = filter.trim().lowercase()
        ctrl.likedTracks
            .asSequence()
            .filter { sourceFilter == null || it.source == sourceFilter }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
            .distinctBy { it.id }
            .toList()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
    ) {
        ScreenAmbientHeaderGlow(auraColor = ctrl.auraColor)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
        ) {
            // Ряд 1: Назад | Заголовок и счётчик | Обновить (всегда на полную ширину, 0 наложений!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Мне нравится", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        pluralTracksRu(
                            if (sourceFilter == null && filter.isBlank() && ctrl.totalLikedCount > 0) ctrl.totalLikedCount
                            else filtered.size
                        ),
                        color = YandexColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                IconButton(
                    onClick = { ctrl.refreshLibrary() },
                    modifier = Modifier.size(38.dp)
                ) {
                    val syncRot = if (ctrl.isSyncingLibrary) {
                        val tr = rememberInfiniteTransition(label = "likedSyncSpin")
                        tr.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)),
                            label = "likedSyncDeg"
                        ).value
                    } else 0f
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить",
                        tint = if (ctrl.isSyncingLibrary) accent else Color.White,
                        modifier = Modifier
                            .size(21.dp)
                            .graphicsLayer { rotationZ = syncRot }
                    )
                }
            }

            // Ряд 2: Кнопки Слушать | Порядок | Скачать (свободное место, maxLines = 1, без переносов!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent,
                    modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                        if (filtered.isNotEmpty()) {
                            ctrl.playTrackFromList(filtered, 0, "Плейлист «Мне нравится»", "Мне нравится")
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Слушать", color = onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
                if (canReorder) {
                    Box(
                        modifier = Modifier
                            .liquidGlass(
                                shape = RoundedCornerShape(50),
                                tint = if (reorderMode) blendDark(Color(0xFF1A2234), accent, 0.36f) else Color(0xFF171A26),
                                alphaTop = if (reorderMode) 0.80f else 0.64f,
                                alphaBottom = if (reorderMode) 0.56f else 0.44f,
                                borderAlphaTop = if (reorderMode) 0.65f else 0.36f,
                                borderAlphaBottom = 0.14f,
                                accentGlow = if (reorderMode) accent else Color.Transparent
                            )
                            .bounceClick(pressedScale = 0.93f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                reorderMode = !reorderMode
                                draggingTrackId = null
                                dragOffsetY = 0f
                            }
                            .padding(horizontal = 13.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (reorderMode) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                                contentDescription = "Порядок",
                                tint = if (reorderMode) accent else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (reorderMode) "Готово" else "Порядок",
                                color = if (reorderMode) accent else Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (reorderMode && ctrl.hasCustomLikedOrder) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF1F2333),
                        border = BorderStroke(1.dp, Color(0x38FFFFFF)),
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ctrl.resetLikedCustomOrder()
                        }
                    ) {
                        Text(
                            text = "Сбросить",
                            color = Color(0xFFD6DDF0),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                        )
                    }
                }
                if (filtered.isNotEmpty() && !reorderMode) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF1B2420),
                        border = BorderStroke(1.dp, Color(0x4434D399)),
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                            ctrl.downloadTrackBatch(filtered.take(30), "топ-30 из «Мне нравится»")
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = null, tint = YandexColors.GreenCheck, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Скачать", color = YandexColors.GreenCheck, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            if (ctrl.isBatchDownloading) {
                BatchDownloadProgressCard(ctrl = ctrl, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Поиск в «Мне нравится»...", color = YandexColors.TextSecondary) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = YandexColors.TextSecondary) },
                trailingIcon = {
                    if (filter.isNotEmpty()) {
                        IconButton(onClick = { filter = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = YandexColors.TextSecondary)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color(0xCC14151D),
                    unfocusedContainerColor = Color(0xAA14151D),
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(0x1EFFFFFF)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // Стеклянные чипы фильтра по площадкам
            if (sourceCounts.size > 1 || sourceFilter != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val filterItems = buildList<Pair<String, MusicSource?>> {
                        add("Все (${ctrl.likedTracks.size})" to null)
                        MusicSource.entries.forEach { src ->
                            val cnt = sourceCounts[src] ?: 0
                            if (cnt > 0 || sourceFilter == src) {
                                add("${src.title} ($cnt)" to src)
                            }
                        }
                    }
                    filterItems.forEach { (lbl, srcVal) ->
                        val sel = sourceFilter == srcVal
                        val col = srcVal?.accentColor ?: accent
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sel) col.copy(alpha = 0.24f) else Color(0xFF151720),
                            border = BorderStroke(1.dp, if (sel) col else Color(0x22FFFFFF)),
                            modifier = Modifier.bounceClick(pressedScale = 0.93f) { sourceFilter = srcVal }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (srcVal != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(col)
                                    )
                                }
                                Text(
                                    text = lbl,
                                    color = if (sel) Color.White else Color(0xFFBDC3D4),
                                    fontSize = 11.sp,
                                    fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            val keyedFiltered = remember(filtered) {
                val seen = HashMap<String, Int>(filtered.size)
                filtered.map { t ->
                    val occ = seen.getOrDefault(t.id, 0)
                    seen[t.id] = occ + 1
                    val key = if (occ == 0) t.id else "${t.id}#$occ"
                    key to t
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = bottomPad),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(keyedFiltered, key = { _, pair -> pair.first }) { idx, pair ->
                    val track = pair.second
                    val isDragged = reorderMode && canReorder && draggingTrackId == track.id
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(
                                fadeInSpec = tween(180),
                                placementSpec = if (isDragged) null else spring(
                                    dampingRatio = 0.82f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                            .zIndex(if (isDragged) 2f else 0f)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = if (isDragged) dragOffsetY else 0f
                                    scaleX = if (isDragged) 1.025f else 1f
                                    scaleY = if (isDragged) 1.025f else 1f
                                    shadowElevation = if (isDragged) 16f else 0f
                                }
                                .background(if (isDragged) Color(0xFF232736) else Color.Transparent, RoundedCornerShape(14.dp))
                        ) {
                            YandexCompactTrackRow(
                                track = track,
                                isCurrent = track.id == ctrl.currentTrack?.id,
                                isPlaying = ctrl.isPlaying,
                                accentColor = accent,
                                showGreenCheck = ctrl.isTrackDownloaded(track.id),
                                showDragHandle = reorderMode && canReorder,
                                onClick = {
                                    if (!reorderMode) {
                                        ctrl.playTrackFromList(filtered, idx, "Плейлист «Мне нравится»", "Мне нравится")
                                    }
                                },
                                onMoreClick = {
                                    if (!reorderMode) onTrackMenu(track)
                                }
                            )
                        }
                        if (reorderMode && canReorder) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(54.dp)
                                    .height(64.dp)
                                    .pointerInput(track.id) {
                                        var lastSwapUptimeMs = 0L
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                val realIdx = ctrl.likedTracks.indexOfFirst { it.id == track.id }
                                                if (realIdx >= 0) {
                                                    draggingTrackId = track.id
                                                    dragOffsetY = 0f
                                                    lastSwapUptimeMs = 0L
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                if (draggingTrackId != track.id) return@detectVerticalDragGestures
                                                val nowMs = android.os.SystemClock.uptimeMillis()
                                                if (nowMs - lastSwapUptimeMs < 130L && kotlin.math.abs(dragAmount) > itemHeightPx * 0.45f) {
                                                    return@detectVerticalDragGestures
                                                }
                                                val curIdx = ctrl.likedTracks.indexOfFirst { it.id == track.id }
                                                if (curIdx !in ctrl.likedTracks.indices) return@detectVerticalDragGestures
                                                dragOffsetY += dragAmount
                                                val threshold = itemHeightPx * 0.78f
                                                if (dragOffsetY > threshold && curIdx < ctrl.likedTracks.lastIndex) {
                                                    ctrl.moveLikedTrack(curIdx, curIdx + 1)
                                                    dragOffsetY = 0f
                                                    lastSwapUptimeMs = nowMs
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                } else if (dragOffsetY < -threshold && curIdx > 0) {
                                                    ctrl.moveLikedTrack(curIdx, curIdx - 1)
                                                    dragOffsetY = 0f
                                                    lastSwapUptimeMs = nowMs
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            },
                                            onDragEnd = {
                                                draggingTrackId = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggingTrackId = null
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
    }
}

@Composable
fun YandexCurationCardView(
    card: CurationCard,
    accent: Color = YandexColors.Yellow,
    onClick: () -> Unit,
    onQuickPlay: () -> Unit
) {
    val onAccent = contentColorOnAccent(accent)
    Box(
        modifier = Modifier
            .width(156.dp)
            .figmaSoftCardSurface(accentColor = accent, cornerRadius = 18.dp)
            .clip(RoundedCornerShape(18.dp))
            .bounceClick(pressedScale = 0.95f, onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(11.dp)) {
            Box(modifier = Modifier.size(134.dp)) {
                TrackCoverImage(
                    url = card.coverUrl,
                    size = 134.dp,
                    cornerRadius = 12.dp
                )
                val vividPlay = remember(accent) { vividGlossColor(accent) }
                val onVividPlay = contentColorOnAccent(vividPlay)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to blendDark(Color.White, vividPlay, 0.58f),
                                    0.46f to vividPlay,
                                    1.00f to blendDark(vividPlay, Color.Black, 0.14f)
                                )
                            )
                        )
                        .border(0.8.dp, Color(0x78FFFFFF), CircleShape)
                        .bounceClick(pressedScale = 0.86f, onClick = onQuickPlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Слушать",
                        tint = onVividPlay,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = card.title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = card.subtitle,
                color = YandexColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatCountSpaces(n: Long): String {
    val s = n.coerceAtLeast(0L).toString()
    val sb = StringBuilder(s.length + s.length / 3)
    for (i in s.indices) {
        if (i > 0 && (s.length - i) % 3 == 0) sb.append(' ')
        sb.append(s[i])
    }
    return sb.toString()
}

@Composable
fun DynamicBrowseTracksScreen(
    ctrl: ZAudioController,
    onBack: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit,
    onOpenArtist: (String, MusicSource?) -> Unit = { _, _ -> }
) {
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    val haptic = LocalHapticFeedback.current

    when (ctrl.dynamicBrowseMode) {
        BrowseScreenMode.ARTIST -> {
            val isLikedArtist = ctrl.isArtistLiked(ctrl.dynamicBrowseEntityId)
            val heroUrl = ctrl.dynamicBrowseCoverUrl.ifBlank { ctrl.dynamicBrowseTopTrack?.coverUrl.orEmpty() }
            val topTrack = ctrl.dynamicBrowseTopTrack
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(YandexColors.OledBlack),
                contentPadding = PaddingValues(bottom = bottomPad)
            ) {
                item(key = "artist_hero") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(312.dp)
                            .background(Color(0xFF101219))
                    ) {
                        if (heroUrl.isNotBlank()) {
                            TrackCoverImage(
                                url = heroUrl,
                                size = null,
                                cornerRadius = 0.dp,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.00f to Color(0x8F000000),
                                            0.24f to Color(0x29000000),
                                            0.48f to Color(0x4706070A),
                                            0.68f to Color(0xAD06070A),
                                            0.86f to Color(0xF006070A),
                                            1.00f to YandexColors.OledBlack
                                        )
                                    )
                                )
                        )
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .statusBarsPadding()
                                .padding(start = 10.dp, top = 8.dp)
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color(0x66000000))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                tint = Color.White
                            )
                        }
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = ctrl.dynamicBrowseTitle.ifBlank { "Исполнитель" },
                                color = Color.White,
                                fontSize = 27.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subText = if (ctrl.dynamicBrowseMonthlyListeners > 0L) {
                                val label = ctrl.dynamicBrowseStatsLabel.ifBlank { "слушателей в месяц" }
                                "${formatCountSpaces(ctrl.dynamicBrowseMonthlyListeners)} $label"
                            } else {
                                ctrl.dynamicBrowseSubtitle
                            }
                            if (subText.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = subText,
                                    color = Color(0xCCFFFFFF),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (ctrl.dynamicBrowseTracks.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = accent,
                                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                                            ctrl.playTrackFromList(
                                                ctrl.dynamicBrowseTracks.toList(),
                                                0,
                                                sourceTitle = ctrl.dynamicBrowseTitle,
                                                chipLabel = ctrl.dynamicBrowseTitle
                                            )
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(19.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text("Слушать", color = onAccent, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (isLikedArtist) Color(0x33FF4B6E) else Color(0x28FFFFFF),
                                    border = BorderStroke(
                                        0.75.dp,
                                        if (isLikedArtist) YandexColors.CoralHeart.copy(alpha = 0.65f) else Color(0x38FFFFFF)
                                    ),
                                    modifier = Modifier.bounceClick(pressedScale = 0.93f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        ctrl.toggleLikeArtist(ctrl.dynamicBrowseEntityId, ctrl.dynamicBrowseTitle)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (isLikedArtist) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = "Нравится исполнитель",
                                            tint = if (isLikedArtist) YandexColors.CoralHeart else Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (ctrl.dynamicBrowseLikesCount > 0) {
                                                formatCountSpaces(ctrl.dynamicBrowseLikesCount.toLong())
                                            } else if (isLikedArtist) {
                                                "В любимых"
                                            } else {
                                                "Нравится"
                                            },
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                if (ctrl.dynamicBrowseTracks.isNotEmpty()) {
                                    IconButton(
                                        onClick = { ctrl.downloadTrackBatch(ctrl.dynamicBrowseTracks.take(35), ctrl.dynamicBrowseTitle) },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x24FFFFFF))
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Скачать треки", tint = YandexColors.GreenCheck)
                                    }
                                }
                            }
                        }
                    }
                }

                if (ctrl.isBatchDownloading) {
                    item(key = "artist_batch_dl") {
                        BatchDownloadProgressCard(ctrl = ctrl, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                    }
                }

                if (topTrack != null && ctrl.dynamicBrowseCoverUrl.isNotBlank() && !ctrl.isLoadingBrowse) {
                    item(key = "artist_top_track_spotlight") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .figmaSoftCardSurface(accentColor = accent, cornerRadius = 18.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .bounceClick(pressedScale = 0.97f) {
                                    ctrl.playTrackFromList(
                                        ctrl.dynamicBrowseTracks.toList(),
                                        0,
                                        sourceTitle = ctrl.dynamicBrowseTitle,
                                        chipLabel = ctrl.dynamicBrowseTitle
                                    )
                                }
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TrackCoverImage(
                                    url = topTrack.coverUrl.ifBlank { topTrack.thumbUrl },
                                    size = 64.dp,
                                    cornerRadius = 12.dp
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Самый популярный трек",
                                        color = accent.copy(alpha = 0.90f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = topTrack.title,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (topTrack.albumTitle.isNotBlank()) {
                                        Text(
                                            text = topTrack.albumTitle,
                                            color = YandexColors.TextSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }

                if (ctrl.isLoadingBrowse) {
                    item(key = "artist_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
                        }
                    }
                } else if (ctrl.dynamicBrowseTracks.isEmpty()) {
                    item(key = "artist_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Треки исполнителя пока недоступны.", color = YandexColors.TextSecondary, fontSize = 14.sp)
                        }
                    }
                } else {
                    item(key = "artist_tracks_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Популярные треки",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = pluralTracksRu(ctrl.dynamicBrowseTracks.size),
                                color = YandexColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    itemsIndexed(ctrl.dynamicBrowseTracks, key = { idx, t -> "dyn_art_${t.id}_$idx" }) { idx, tr ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 10.dp)
                                .animateItem()
                        ) {
                            YandexCompactTrackRow(
                                track = tr,
                                isCurrent = tr.id == ctrl.currentTrack?.id,
                                isPlaying = ctrl.isPlaying,
                                accentColor = accent,
                                showGreenCheck = ctrl.isTrackDownloaded(tr.id),
                                onClick = {
                                    ctrl.playTrackFromList(
                                        ctrl.dynamicBrowseTracks.toList(),
                                        idx,
                                        sourceTitle = ctrl.dynamicBrowseTitle,
                                        chipLabel = ctrl.dynamicBrowseTitle
                                    )
                                },
                                onMoreClick = { onTrackMenu(tr) }
                            )
                        }
                    }
                }
            }
        }

        BrowseScreenMode.ALBUM -> {
            val isLikedAlbum = ctrl.isAlbumLiked(ctrl.dynamicBrowseEntityId)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(YandexColors.OledBlack)
            ) {
                ScreenAmbientHeaderGlow(
                    auraColor = accent,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.34f }
                )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPad)
            ) {
                item(key = "album_top_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        if (ctrl.dynamicBrowseTracks.isNotEmpty()) {
                            IconButton(
                                onClick = { ctrl.downloadTrackBatch(ctrl.dynamicBrowseTracks.take(35), ctrl.dynamicBrowseTitle) }
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Скачать альбом", tint = YandexColors.GreenCheck)
                            }
                        }
                    }
                }

                item(key = "album_cover_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .border(0.75.dp, Color(0x28FFFFFF), RoundedCornerShape(18.dp))
                        ) {
                            TrackCoverImage(
                                url = ctrl.dynamicBrowseCoverUrl,
                                size = 220.dp,
                                cornerRadius = 18.dp
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = ctrl.dynamicBrowseTitle.ifBlank { "Альбом" },
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (ctrl.dynamicBrowseSubtitle.isNotBlank()) {
                            Spacer(Modifier.height(5.dp))
                            val clickableArtist = ctrl.dynamicBrowseArtistName.isNotBlank()
                            Text(
                                text = ctrl.dynamicBrowseSubtitle,
                                color = if (clickableArtist) accent.copy(alpha = 0.90f) else YandexColors.TextSecondary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = if (clickableArtist) {
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenArtist(ctrl.dynamicBrowseArtistName, ctrl.dynamicBrowseSource) }
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                } else Modifier
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isLikedAlbum) Color(0x33FF4B6E) else Color(0x20FFFFFF),
                                border = BorderStroke(
                                    0.75.dp,
                                    if (isLikedAlbum) YandexColors.CoralHeart.copy(alpha = 0.65f) else Color(0x2EFFFFFF)
                                ),
                                modifier = Modifier.bounceClick(pressedScale = 0.93f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ctrl.toggleLikeAlbum(ctrl.dynamicBrowseEntityId, ctrl.dynamicBrowseTitle)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isLikedAlbum) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = "Нравится альбом",
                                        tint = if (isLikedAlbum) YandexColors.CoralHeart else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (ctrl.dynamicBrowseLikesCount > 0) {
                                            formatCountSpaces(ctrl.dynamicBrowseLikesCount.toLong())
                                        } else if (isLikedAlbum) {
                                            "В любимых"
                                        } else {
                                            "Нравится"
                                        },
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (ctrl.dynamicBrowseTracks.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = accent,
                                    modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                                        ctrl.playTrackFromList(
                                            ctrl.dynamicBrowseTracks.toList(),
                                            0,
                                            sourceTitle = ctrl.dynamicBrowseTitle,
                                            chipLabel = ctrl.dynamicBrowseTitle
                                        )
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(19.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Слушать", color = onAccent, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }

                if (ctrl.isBatchDownloading) {
                    item(key = "album_batch_dl") {
                        BatchDownloadProgressCard(ctrl = ctrl, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                    }
                }

                if (ctrl.isLoadingBrowse && ctrl.dynamicBrowseTracks.size <= 1) {
                    item(key = "album_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
                        }
                    }
                }

                itemsIndexed(ctrl.dynamicBrowseTracks, key = { idx, t -> "dyn_alb_${t.id}_$idx" }) { idx, tr ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 10.dp)
                            .animateItem()
                    ) {
                        YandexCompactTrackRow(
                            track = tr,
                            isCurrent = tr.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = ctrl.isTrackDownloaded(tr.id),
                            onClick = {
                                ctrl.playTrackFromList(
                                    ctrl.dynamicBrowseTracks.toList(),
                                    idx,
                                    sourceTitle = ctrl.dynamicBrowseTitle,
                                    chipLabel = ctrl.dynamicBrowseTitle
                                )
                            },
                            onMoreClick = { onTrackMenu(tr) }
                        )
                    }
                }
            }
            }
        }

        BrowseScreenMode.GENERIC -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(YandexColors.OledBlack)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                    }
                    TrackCoverImage(
                        url = ctrl.dynamicBrowseCoverUrl,
                        size = 46.dp,
                        cornerRadius = 10.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ctrl.dynamicBrowseTitle.ifBlank { "Подборка" },
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = ctrl.dynamicBrowseSubtitle.ifBlank { pluralTracksRu(ctrl.dynamicBrowseTracks.size) },
                            color = YandexColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (ctrl.dynamicBrowseTracks.isNotEmpty()) {
                        IconButton(
                            onClick = { ctrl.downloadTrackBatch(ctrl.dynamicBrowseTracks.take(35), ctrl.dynamicBrowseTitle) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Скачать подборку", tint = YandexColors.GreenCheck)
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .bounceClick(pressedScale = 0.94f) {
                                    ctrl.playTrackFromList(
                                        ctrl.dynamicBrowseTracks.toList(),
                                        0,
                                        sourceTitle = ctrl.dynamicBrowseTitle,
                                        chipLabel = ctrl.dynamicBrowseTitle
                                    )
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Слушать", color = onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (ctrl.isBatchDownloading) {
                    BatchDownloadProgressCard(ctrl = ctrl, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                }

                if (ctrl.isLoadingBrowse) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
                    }
                } else if (ctrl.dynamicBrowseTracks.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("В этой подборке пока нет доступных треков.", color = YandexColors.TextSecondary, fontSize = 14.sp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = bottomPad)
                    ) {
                        itemsIndexed(ctrl.dynamicBrowseTracks, key = { idx, t -> "dyn_${t.id}_$idx" }) { idx, tr ->
                            Box(modifier = Modifier.animateItem()) {
                                YandexCompactTrackRow(
                                    track = tr,
                                    isCurrent = tr.id == ctrl.currentTrack?.id,
                                    isPlaying = ctrl.isPlaying,
                                    accentColor = accent,
                                    showGreenCheck = ctrl.isTrackDownloaded(tr.id),
                                    onClick = {
                                        ctrl.playTrackFromList(
                                            ctrl.dynamicBrowseTracks.toList(),
                                            idx,
                                            sourceTitle = ctrl.dynamicBrowseTitle,
                                            chipLabel = ctrl.dynamicBrowseTitle
                                        )
                                    },
                                    onMoreClick = { onTrackMenu(tr) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Экран мультикатегорийного поиска Яндекс Музыки с поддержкой клавиатуры (`imePadding`).
 */
/**
 * Стеклянная капсула переключения музыкальных источников (как в Spide):
 * Яндекс | SoundCloud | YouTube | Audius — работает в 1 тап.
 */
@Composable
fun MusicSourceSwitcherBar(
    activeSource: MusicSource,
    onSelect: (MusicSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val sources = remember {
        listOf(
            MusicSource.YANDEX,
            MusicSource.SOUNDCLOUD,
            MusicSource.YOUTUBE,
            MusicSource.SPOTIFY,
            MusicSource.VK
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(
                shape = RoundedCornerShape(50),
                tint = Color(0xFF171820),
                alphaTop = 0.72f,
                alphaBottom = 0.56f,
                borderAlphaTop = 0.28f,
                borderAlphaBottom = 0.08f
            )
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sources.forEach { src ->
            val selected = src == activeSource
            Surface(
                shape = RoundedCornerShape(50),
                color = if (selected) Color.White else Color.Transparent,
                modifier = Modifier.bounceClick(pressedScale = 0.93f) { onSelect(src) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(src.accentColor)
                    )
                    Text(
                        text = src.title,
                        color = if (selected) Color.Black else Color(0xFFD6DAE6),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun SearchOverlayScreen(
    ctrl: ZAudioController,
    initialQuery: String = "",
    onClose: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit,
    onOpenDynamicBrowse: () -> Unit = {}
) {
    val bottomPad = rememberListBottomPadding()
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            ctrl.performSearch(initialQuery)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenAmbientHeaderGlow(auraColor = ctrl.auraColor)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        ctrl.performSearch(it)
                    },
                    placeholder = {
                        Text(
                            if (ctrl.searchByLyricsMode && ctrl.activeMusicSource == MusicSource.YANDEX)
                                "Введите строчку из песни по памяти..."
                            else "Поиск в ${ctrl.activeMusicSource.title}: треки, артисты...",
                            color = YandexColors.TextSecondary,
                            fontSize = 14.sp
                        )
                    },
                    singleLine = true,
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = {
                                query = ""
                                ctrl.performSearch("")
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = YandexColors.TextSecondary)
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0x881A1822),
                        unfocusedContainerColor = Color(0x701A1822),
                        focusedBorderColor = ctrl.activeMusicSource.accentColor,
                        unfocusedBorderColor = Color(0x28FFFFFF)
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                )
            }

            // --- Переключатель музыкальных источников (Яндекс | SoundCloud | YouTube | Audius) ---
            MusicSourceSwitcherBar(
                activeSource = ctrl.activeMusicSource,
                onSelect = { ctrl.selectMusicSource(it) },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )

            // --- Переключатель режима поиска (для Яндекса) или бейдж открытого API ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (ctrl.activeMusicSource == MusicSource.YANDEX) {
                    listOf(false to "🎵 Всё", true to "🎤 По строчке из песни").forEach { (lyricsMode, label) ->
                        val sel = ctrl.searchByLyricsMode == lyricsMode
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sel) accent else Color(0x88161822),
                            border = if (sel) null else BorderStroke(1.dp, Color(0x22FFFFFF)),
                            modifier = Modifier.bounceClick(pressedScale = 0.94f) { ctrl.toggleSearchByLyricsMode(lyricsMode) }
                        ) {
                            Text(
                                text = label,
                                color = if (sel) onAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Открытый источник ${ctrl.activeMusicSource.title} • без подписки и входа",
                        color = Color(0xFFB8C2D4),
                        fontSize = 11.sp
                    )
                }
            }

        if (ctrl.isSearching) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp)
            }
        } else {
            val isBlankQuery = query.isBlank()
            val shownList = if (isBlankQuery) ctrl.chartTracks else ctrl.searchResults
            val bestArtist: SearchArtistItem? = if (isBlankQuery) null else ctrl.searchBestArtist

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = bottomPad)
            ) {
                if (bestArtist != null) {
                    item(key = "sr_best_artist") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF151720),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .bounceClick(pressedScale = 0.97f) {
                                    ctrl.openArtistTracks(bestArtist, autoPlay = false)
                                    onOpenDynamicBrowse()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TrackCoverImage(
                                    url = bestArtist.coverUrl,
                                    size = 56.dp,
                                    cornerRadius = 28.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bestArtist.name,
                                        color = Color.White,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = bestArtist.genres.ifBlank { "Исполнитель" },
                                        color = YandexColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xFF232736),
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .bounceClick(pressedScale = 0.92f) {
                                            ctrl.startWaveStation("artist:${bestArtist.id}", "Волна: ${bestArtist.name}")
                                        }
                                ) {
                                    Text(
                                        "Волна",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = accent,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .bounceClick(pressedScale = 0.88f) {
                                            ctrl.openArtistTracks(bestArtist, autoPlay = true)
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Играть", tint = onAccent, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isBlankQuery && ctrl.searchArtists.size > 1) {
                    item(key = "sr_artists_row") {
                        Text(
                            text = "Исполнители",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(ctrl.searchArtists, key = { idx, a -> "sra_${a.id}_$idx" }) { _, artist ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(84.dp)
                                        .bounceClick(pressedScale = 0.93f) {
                                            ctrl.openArtistTracks(artist, autoPlay = false)
                                            onOpenDynamicBrowse()
                                        }
                                ) {
                                    TrackCoverImage(
                                        url = artist.coverUrl,
                                        size = 68.dp,
                                        cornerRadius = 34.dp
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = artist.name,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }

                if (!isBlankQuery && ctrl.searchAlbums.isNotEmpty()) {
                    item(key = "sr_albums_row") {
                        Text(
                            text = "Альбомы и релизы",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(ctrl.searchAlbums, key = { idx, al -> "sral_${al.id}_$idx" }) { _, album: SearchAlbumItem ->
                                Column(
                                    modifier = Modifier
                                        .width(120.dp)
                                        .bounceClick(pressedScale = 0.94f) {
                                            ctrl.openAlbumTracks(album, autoPlay = false)
                                            onOpenDynamicBrowse()
                                        }
                                ) {
                                    TrackCoverImage(
                                        url = album.coverUrl,
                                        size = 120.dp,
                                        cornerRadius = 12.dp
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = album.title,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (album.year > 0) "${album.artist} • ${album.year}" else album.artist,
                                        color = YandexColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }

                item(key = "sr_tracks_header") {
                    Text(
                        text = if (isBlankQuery) "Популярное сейчас" else "Треки (${shownList.size})",
                        color = YandexColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }

                itemsIndexed(shownList, key = { idx, t -> "sr_${t.id}_$idx" }) { idx, track ->
                    Box(modifier = Modifier.animateItem()) {
                        YandexCompactTrackRow(
                            track = track,
                            isCurrent = track.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = ctrl.isTrackDownloaded(track.id),
                            onClick = {
                                ctrl.playTrackFromList(
                                    shownList.toList(),
                                    idx,
                                    sourceTitle = if (isBlankQuery) "Чарт • ${ctrl.activeMusicSource.title}" else "Поиск (${ctrl.activeMusicSource.shortBadge}): $query",
                                    chipLabel = if (isBlankQuery) "Чарт" else ctrl.activeMusicSource.title
                                )
                            },
                            onMoreClick = { onTrackMenu(track) }
                        )
                    }
                }
            }
        }
        }
    }
}

/**
 * Шторка аккаунта и мультиаккаунт Яндекс ID.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YandexAccountSheetContent(
    ctrl: ZAudioController,
    onClose: () -> Unit
) {
    var showWebAuth by remember { mutableStateOf(false) }
    var addingExtraAccount by remember { mutableStateOf(false) }
    var manualToken by remember { mutableStateOf("") }
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Профили Яндекс Музыки", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)

        if (showWebAuth) {
            Text("Войдите в Яндекс ID — аккаунт добавится автоматически:", color = YandexColors.TextSecondary, fontSize = 12.sp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(410.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.setGeolocationEnabled(false)
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                settings.safeBrowsingEnabled = true
                            }
                            webViewClient = object : WebViewClient() {
                                private fun isTrustedYandexHost(hostRaw: String?): Boolean {
                                    val h = hostRaw?.lowercase(Locale.US)?.trim().orEmpty()
                                    return h == "yandex.ru" || h.endsWith(".yandex.ru") ||
                                        h == "yandex.com" || h.endsWith(".yandex.com") ||
                                        h == "yandex.net" || h.endsWith(".yandex.net") ||
                                        h == "yandex.by" || h.endsWith(".yandex.by") ||
                                        h == "yandex.kz" || h.endsWith(".yandex.kz") ||
                                        h == "yastatic.net" || h.endsWith(".yastatic.net")
                                }

                                private fun extractToken(url: String?): Boolean {
                                    if (url.isNullOrBlank() || !url.contains("access_token=")) return false
                                    val parsed = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
                                    if (!parsed.scheme.equals("https", ignoreCase = true) || !isTrustedYandexHost(parsed.host)) {
                                        return false
                                    }
                                    val tok = url.substringAfter("access_token=").substringBefore("&")
                                    if (tok.length > 10) {
                                        ctrl.authenticateWithToken(tok)
                                        showWebAuth = false
                                        addingExtraAccount = false
                                        onClose()
                                        return true
                                    }
                                    return false
                                }

                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val uri = request?.url ?: return true
                                    val urlStr = uri.toString()
                                    if (extractToken(urlStr)) return true
                                    if (!uri.scheme.equals("https", ignoreCase = true)) return true
                                    if (!isTrustedYandexHost(uri.host)) return true
                                    return false
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    extractToken(url)
                                }
                            }
                            val oauthUrl = "https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d"
                            // Чистим сессию Яндекса, чтобы можно было войти во второй аккаунт.
                            val cm = android.webkit.CookieManager.getInstance()
                            try { android.webkit.WebStorage.getInstance().deleteAllData() } catch (_: Exception) {}
                            clearCache(true)
                            clearHistory()
                            cm.removeAllCookies {
                                cm.flush()
                                post { loadUrl(oauthUrl) }
                            }
                        }
                    },
                    onRelease = { it.stopLoading(); it.destroy() },
                    modifier = Modifier.fillMaxSize()
                )
            }
            Button(
                onClick = { showWebAuth = false },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF202432), contentColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Назад")
            }
            return@Column
        }

        if (ctrl.savedAccounts.isNotEmpty()) {
            Text("Сохранённые аккаунты (нажмите для переключения):", color = YandexColors.TextSecondary, fontSize = 12.sp)
            ctrl.savedAccounts.forEach { acc ->
                val isActive = ctrl.userProfile.isAuthorized && ctrl.userProfile.uid == acc.uid
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isActive) Color(0xFF1E2436) else Color(0xFF151822),
                    border = BorderStroke(1.dp, if (isActive) accent else Color(0x1EFFFFFF)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bounceClick(pressedScale = 0.97f) {
                            ctrl.switchSavedAccount(acc)
                            onClose()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (acc.avatarUrl.isNotBlank()) {
                            TrackCoverImage(url = acc.avatarUrl, size = 42.dp, cornerRadius = 21.dp)
                        } else {
                            Box(
                                modifier = Modifier.size(42.dp).clip(CircleShape).background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(acc.displayName.take(1).uppercase(), color = onAccent, fontSize = 17.sp, fontWeight = FontWeight.Black)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(acc.displayName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                buildString {
                                    if (acc.login.isNotBlank()) append(acc.login).append(" • ")
                                    append(if (acc.hasPlus) "Плюс активен" else "Стандарт")
                                },
                                color = YandexColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        if (isActive) {
                            Icon(Icons.Rounded.Check, contentDescription = "Активен", tint = accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        IconButton(onClick = { ctrl.removeSavedAccount(acc.uid) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Удалить аккаунт", tint = Color(0xFF8C92A4), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        if (ctrl.userProfile.isAuthorized && !addingExtraAccount) {
            Button(
                onClick = { addingExtraAccount = true },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E2434), contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Добавить ещё один аккаунт", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = {
                    ctrl.logout()
                    onClose()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2A1820), contentColor = Color(0xFFFF6B6B)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Выйти из текущего профиля", fontWeight = FontWeight.Bold)
            }
        } else {
            Text(
                if (addingExtraAccount) "Подключите второй аккаунт Яндекс ID через браузер или токен:"
                else "Войдите, чтобы загрузить ваши треки «Мне нравится», подборки, «Мою волну» и тексты песен.",
                color = YandexColors.TextSecondary,
                fontSize = 13.sp
            )
            Button(
                onClick = { showWebAuth = true },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Войти через Яндекс ID", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(
                value = manualToken,
                onValueChange = { manualToken = it },
                placeholder = { Text("Или вставьте OAuth-токен (y0_...)", color = YandexColors.TextSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color(0x33FFFFFF)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (manualToken.isNotBlank()) {
                Button(
                    onClick = {
                        ctrl.authenticateWithToken(manualToken)
                        addingExtraAccount = false
                        onClose()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF26304A), contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Подключить по токену")
                }
            }
            if (addingExtraAccount) {
                Button(
                    onClick = { addingExtraAccount = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A1D28), contentColor = YandexColors.TextSecondary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Отмена")
                }
            }
        }
    }
}

@Composable
private fun StatMetricBox(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = accent, fontSize = 21.sp, fontWeight = FontWeight.Black)
        Text(text = label, color = YandexColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
fun BatchDownloadProgressCard(
    ctrl: ZAudioController,
    modifier: Modifier = Modifier
) {
    val total = ctrl.batchDownloadTotal
    val done = ctrl.batchDownloadDone
    if (total <= 0) return
    val rawProgress = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(260),
        label = "batchDlProgress"
    )
    val titlePrefix = ctrl.batchDownloadLabel.ifBlank { "Скачивание офлайн" }
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    val speedTxt = ctrl.batchDownloadSpeedText
    val errCnt = ctrl.batchDownloadFailedCount
    val statusLine = buildString {
        if (ctrl.batchDownloadPaused) {
            append("На паузе")
        } else if (ctrl.batchDownloadCurrentTitle.isNotBlank()) {
            append(ctrl.batchDownloadCurrentTitle)
        }
        if (speedTxt.isNotBlank() && !ctrl.batchDownloadPaused) {
            if (isNotEmpty()) append(" • ")
            append(speedTxt)
        }
        if (errCnt > 0) {
            if (isNotEmpty()) append(" • ")
            append("ошибок: $errCnt")
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF14221E),
        border = BorderStroke(1.dp, Color(0x5534D399)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$titlePrefix: $done из $total",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (statusLine.isNotBlank()) {
                        Text(
                            text = statusLine,
                            color = Color(0xB8A7F3D0),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (ctrl.batchDownloadPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (ctrl.batchDownloadPaused) "Продолжить" else "Пауза",
                    tint = YandexColors.GreenCheck,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { ctrl.togglePauseBatchDownload() }
                        .padding(4.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Отмена",
                    color = Color(0xFFFF6B6B),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { ctrl.cancelBatchDownload() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { smoothProgress },
                color = if (ctrl.batchDownloadPaused) Color(0xFFFFC107) else YandexColors.GreenCheck,
                trackColor = Color(0x28FFFFFF),
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
            )
        }
    }
}

@Composable
fun FailedDownloadsRetryBanner(
    ctrl: ZAudioController,
    modifier: Modifier = Modifier
) {
    val count = ctrl.lastFailedDownloadTracks.size
    if (count <= 0) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF281818),
        border = BorderStroke(1.dp, Color(0x55FF6B6B)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                tint = Color(0xFFFF8585),
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Не скачалось треков: $count",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Повторить",
                color = YandexColors.GreenCheck,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { ctrl.retryFailedDownloads() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Icon(
                Icons.Rounded.Close,
                contentDescription = "Скрыть",
                tint = YandexColors.TextSecondary,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable { ctrl.dismissFailedDownloadsBanner() }
                    .padding(3.dp)
            )
        }
    }
}

/**
 * Центр переноса музыки (SoundCloud, Spotify, Яндекс, YouTube, VK, Apple Music, CSV/M3U) + резервное копирование JSON.
 */
@Composable
fun PlaylistExportImportSheetContent(
    ctrl: ZAudioController,
    onClose: () -> Unit,
    onOpenPlaylist: ((String) -> Unit)? = null
) {
    val ctx = LocalContext.current
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)

    var targetSourceOverride by remember { mutableStateOf<MusicSource?>(null) }
    var importText by remember { mutableStateOf("") }
    var customPlName by remember { mutableStateOf("") }
    var alsoLikeTracks by remember { mutableStateOf(true) }
    var loginPlatform by remember { mutableStateOf<TransferPlatform?>(null) }
    val vkConnected = remember(loginPlatform) { com.zmusic.mobile.network.MusicSourceRouter.hasVkSession() }

    val detectedBadge = remember(importText) {
        val low = importText.trim().lowercase()
        when {
            low.isBlank() -> null
            low.startsWith("[") || low.startsWith("{") -> "JSON-бэкап ZMusic" to accent
            low.contains("soundcloud.com") -> "SoundCloud (прямой импорт)" to Color(0xFFFF5500)
            low.contains("spotify.com") || low.contains("spotify.link") -> "Spotify (через ByeDPI)" to Color(0xFF1ED760)
            low.contains("youtube.com") || low.contains("youtu.be") -> "YouTube / YT Music" to Color(0xFFFF2E4C)
            low.contains("music.yandex.") -> "Яндекс Музыка (1-в-1)" to Color(0xFFFFDB00)
            low.contains("vk.com") || low.contains("vk.ru") -> "VK Музыка" to Color(0xFF0077FF)
            low.contains("track name") && low.contains("artist") -> "CSV (Exportify / TuneMyMusic)" to Color(0xFF38BDF8)
            else -> "Список треков (${importText.lines().count { it.isNotBlank() }} стр.)" to Color(0xFFA855F7)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Text("Перенос треков и бэкап", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            "Встроенный браузер работает через ByeDPI (без VPN) с кнопкой «Авто ↓» для длинных списков. Или просто вставьте ссылку ниже.",
            color = YandexColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )

        // --- 1. Вход в аккаунты платформ (2x2) ---
        Text("1. Войти в аккаунт (через ByeDPI)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                TransferPlatform.SOUNDCLOUD to TransferPlatform.SPOTIFY,
                TransferPlatform.VK to TransferPlatform.YOUTUBE
            ).forEach { (leftP, rightP) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(leftP, rightP).forEach { pf ->
                        val isConnected = pf == TransferPlatform.VK && vkConnected
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = pf.brandColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, pf.brandColor.copy(alpha = if (isConnected) 0.85f else 0.48f)),
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(pressedScale = 0.95f) { loginPlatform = pf }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(pf.brandColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = pf.shortCode,
                                        color = if (pf == TransferPlatform.SPOTIFY) Color.Black else Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pf.title,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isConnected) "Подключён ✓" else "Войти и забрать →",
                                        color = pf.brandColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("2. Ссылка, CSV или список", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (detectedBadge != null) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = detectedBadge.second.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, detectedBadge.second.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = detectedBadge.first,
                        color = detectedBadge.second,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
        }

        OutlinedTextField(
            value = importText,
            onValueChange = { importText = it },
            placeholder = {
                Text(
                    "Вставьте ссылку на плейлист Spotify / SoundCloud / YouTube / Яндекс / VK, CSV или строки «Артист — Трек»",
                    color = YandexColors.TextSecondary,
                    fontSize = 12.sp
                )
            },
            minLines = 3,
            maxLines = 6,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF171A24),
                unfocusedContainerColor = Color(0xFF171A24),
                focusedBorderColor = detectedBadge?.second ?: accent,
                unfocusedBorderColor = Color(0x28FFFFFF)
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = customPlName,
            onValueChange = { customPlName = it },
            singleLine = true,
            placeholder = {
                Text("Название плейлиста (необязательно — определится само)", color = YandexColors.TextSecondary, fontSize = 12.sp)
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF171A24),
                unfocusedContainerColor = Color(0xFF171A24),
                focusedBorderColor = accent,
                unfocusedBorderColor = Color(0x22FFFFFF)
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        // Выбор целевой площадки для поиска / сохранения переносимых треков
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Площадка для поиска и сохранения",
                color = Color(0xFFB8C0D0),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            val targetChoices = remember {
                listOf<Pair<String, MusicSource?>>(
                    "Авто (Все)" to null,
                    "SoundCloud" to MusicSource.SOUNDCLOUD,
                    "YouTube" to MusicSource.YOUTUBE,
                    "Spotify" to MusicSource.SPOTIFY,
                    "VK" to MusicSource.VK,
                    "Яндекс" to MusicSource.YANDEX
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                targetChoices.forEach { (label, srcVal) ->
                    val sel = targetSourceOverride == srcVal
                    val chipCol = srcVal?.accentColor ?: accent
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (sel) chipCol.copy(alpha = 0.24f) else Color(0xFF171A24),
                        border = BorderStroke(1.dp, if (sel) chipCol else Color(0x22FFFFFF)),
                        modifier = Modifier.bounceClick(pressedScale = 0.93f) { targetSourceOverride = srcVal }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(chipCol)
                            )
                            Text(
                                text = label,
                                color = if (sel) Color.White else Color(0xFFB8C0D0),
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        // Переключатель «Также добавить в Мне нравится»
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF171A24),
            border = BorderStroke(1.dp, Color(0x1EFFFFFF)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { alsoLikeTracks = !alsoLikeTracks }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Также добавить треки в «Мне нравится»",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = alsoLikeTracks,
                    onCheckedChange = { alsoLikeTracks = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = onAccent,
                        checkedTrackColor = accent
                    )
                )
            }
        }

        if (ctrl.isTransferringMusic || ctrl.musicTransferStatus.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1A1E2B))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (ctrl.isTransferringMusic) {
                    LinearProgressIndicator(
                        progress = { ctrl.musicTransferProgress },
                        color = accent,
                        trackColor = Color(0x26FFFFFF),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = ctrl.musicTransferStatus,
                        color = if (ctrl.isTransferringMusic) accent else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (ctrl.isTransferringMusic) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0x33EF4444),
                            modifier = Modifier.bounceClick(pressedScale = 0.94f) { ctrl.cancelMusicTransfer() }
                        ) {
                            Text(
                                "Отмена",
                                color = Color(0xFFFCA5A5),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                    if (clip.isNotBlank()) {
                        importText = clip
                    } else {
                        ctrl.showToast("Буфер обмена пуст")
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF222738), contentColor = Color.White),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Вставить", fontSize = 12.sp)
            }
            Button(
                enabled = !ctrl.isTransferringMusic && importText.isNotBlank(),
                onClick = {
                    ctrl.transferMusicFromExternal(
                        rawInput = importText,
                        customPlaylistName = customPlName,
                        alsoLikeTracks = alsoLikeTracks,
                        targetSourceOverride = targetSourceOverride,
                        onFinished = { pid ->
                            if (pid != null && onOpenPlaylist != null) {
                                onOpenPlaylist(pid)
                            } else {
                                onClose()
                            }
                        }
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1.3f)
            ) {
                Text(
                    if (ctrl.isTransferringMusic) "Переносим..." else "Перенести треки",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Компактный блок резервного экспорта и восстановления ZMusic Vault v3
        val backupPicker = rememberLauncherForActivityResult(
            contract = OpenDownloadsJsonDocument()
        ) { uri ->
            if (uri != null) ctrl.restoreBackupFromUri(uri)
        }
        val saveAsPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) ctrl.exportBackupToUri(uri)
        }

        Text(
            text = "Vault v3 сохраняет все любимые треки и их точный порядок, плейлисты, список офлайн-треков, историю, дизлайки и настройки (в Загрузки/ZMusic_backup.json + Android Auto Backup).",
            color = Color(0xFF98A3BC),
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
        if (ctrl.lastBackupStatusNote.isNotBlank()) {
            Text(
                text = ctrl.lastBackupStatusNote,
                color = accent.copy(alpha = 0.90f),
                fontSize = 11.sp,
                lineHeight = 14.sp
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { ctrl.saveBackupToDownloadsAsync(showResultToast = true) },
                colors = ButtonDefaults.buttonColors(containerColor = accent.copy(alpha = 0.20f), contentColor = Color.White),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Сохранить в Загрузки", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { backupPicker.launch(Unit) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2638), contentColor = Color(0xFFE4ECFF)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Открыть бэкап (.json)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { saveAsPicker.launch("ZMusic_backup.json") },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E2433), contentColor = Color(0xFFDCE4F8)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Экспорт в файл…", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = {
                    val json = ctrl.exportPlaylistsAsJson()
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("ZMusic Backup JSON", json))
                    ctrl.showToast("Полный JSON-бэкап Vault v3 скопирован ✓")
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A1D28), contentColor = Color(0xFFD0D6E6)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Копировать JSON", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val txt = ctrl.exportPlaylistsAsReadableText()
                    try {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, txt)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        ctx.startActivity(Intent.createChooser(send, "Экспорт плейлистов").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("ZMusic Playlists", txt))
                        ctrl.showToast("Текстовый список скопирован в буфер")
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A1D28), contentColor = Color(0xFFD0D6E6)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Поделиться списком", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // --- Telegram Облако (личный @BotFather бот, 0 серверов) ---
        var tgTokenInput by remember { mutableStateOf("") }
        var tgChatIdInput by remember { mutableStateOf("") }
        var showTgToken by remember { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF131B2B))
                .border(1.dp, Color(0x3838BDF8), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (ctrl.isTelegramConnected) {
                            "Telegram Облако • @${ctrl.telegramBotUsername}"
                        } else {
                            "Telegram Облако (личный бот)"
                        },
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (ctrl.isTelegramConnected) {
                            "${ctrl.telegramChatTitle.ifBlank { "Личный чат" }} • MP3 в облаке: ${ctrl.telegramAudioCount}"
                        } else {
                            "Создай бота в @BotFather → напиши ему /start → вставь токен. Треки, их порядок, плейлисты и MP3 сохранятся в твоём Telegram."
                        },
                        color = Color(0xFF93A8C8),
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }
                if (ctrl.isTelegramConnected) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF281924),
                        border = BorderStroke(1.dp, Color(0x44FF5A7A)),
                        modifier = Modifier.bounceClick(pressedScale = 0.94f) {
                            ctrl.disconnectTelegramBot()
                        }
                    ) {
                        Text(
                            text = "Отвязать",
                            color = Color(0xFFFF8AA0),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (ctrl.telegramSyncStatus.isNotBlank()) {
                Text(
                    text = ctrl.telegramSyncStatus,
                    color = Color(0xFF7DD3FC),
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                )
            }

            if (!ctrl.isTelegramConnected) {
                OutlinedTextField(
                    value = tgTokenInput,
                    onValueChange = { tgTokenInput = it },
                    singleLine = true,
                    placeholder = { Text("Токен бота: 123456789:AAH...", fontSize = 12.sp, color = Color(0xFF6B7B96)) },
                    visualTransformation = if (showTgToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showTgToken = !showTgToken }) {
                            Icon(
                                imageVector = if (showTgToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Показать токен",
                                tint = Color(0xFF93A8C8),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF38BDF8),
                        unfocusedBorderColor = Color(0x2EFFFFFF),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color(0xFF38BDF8)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tgChatIdInput,
                    onValueChange = { tgChatIdInput = it },
                    singleLine = true,
                    placeholder = { Text("Chat ID (необязательно — найдётся сам)", fontSize = 12.sp, color = Color(0xFF6B7B96)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF38BDF8),
                        unfocusedBorderColor = Color(0x2EFFFFFF),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color(0xFF38BDF8)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { ctrl.connectTelegramBot(tgTokenInput, tgChatIdInput) },
                        enabled = !ctrl.telegramSyncBusy && tgTokenInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (ctrl.telegramSyncBusy) "Проверка..." else "Привязать бота",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (ctrl.telegramPendingBotUsername.isNotBlank()) {
                        Button(
                            onClick = {
                                try {
                                    val open = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://t.me/${ctrl.telegramPendingBotUsername}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    ctx.startActivity(open)
                                } catch (_: Exception) {}
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2B42), contentColor = Color(0xFF7DD3FC)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Открыть @${ctrl.telegramPendingBotUsername} ↗", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Авто-синк Vault в Telegram",
                        color = Color(0xFFDCE7F7),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = ctrl.telegramAutoSync,
                        onCheckedChange = { ctrl.toggleTelegramAutoSync() },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF0284C7))
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Авто-загрузка скачанных MP3",
                        color = Color(0xFFDCE7F7),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = ctrl.telegramAutoUploadAudio,
                        onCheckedChange = { ctrl.toggleTelegramAutoUploadAudio() },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF0284C7))
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { ctrl.syncVaultToTelegramNow(silent = false) },
                        enabled = !ctrl.telegramSyncBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Сохранить в ТГ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { ctrl.restoreVaultFromTelegramNow() },
                        enabled = !ctrl.telegramSyncBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F2B42), contentColor = Color(0xFFE4F2FF)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Восстановить из ТГ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Button(
                    onClick = { ctrl.uploadAllOfflineTracksToTelegram() },
                    enabled = !ctrl.telegramSyncBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B2E3C), contentColor = Color(0xFF7DD3FC)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (ctrl.telegramSyncBusy) "Синхронизация..." else "Загрузить офлайн MP3 в ТГ",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    loginPlatform?.let { pf ->
        PlatformAccountTransferDialog(
            platform = pf,
            accent = accent,
            likedIdsSnapshot = ctrl.likedTracks.map { it.id }.toSet(),
            onDismiss = { loginPlatform = null },
            onTransferDirectTracks = { plName, directTracks, likeFlag ->
                loginPlatform = null
                ctrl.importDirectExternalTracks(
                    playlistName = plName,
                    tracks = directTracks,
                    alsoLikeTracks = likeFlag,
                    onFinished = { pid ->
                        if (pid != null && onOpenPlaylist != null) {
                            onOpenPlaylist(pid)
                        } else {
                            onClose()
                        }
                    }
                )
            },
            onTransferCollectedLines = { plName, rawTrackLines, likeFlag ->
                loginPlatform = null
                ctrl.transferMusicFromExternal(
                    rawInput = rawTrackLines,
                    customPlaylistName = plName,
                    alsoLikeTracks = likeFlag,
                    targetSourceOverride = targetSourceOverride,
                    onFinished = { pid ->
                        if (pid != null && onOpenPlaylist != null) {
                            onOpenPlaylist(pid)
                        } else {
                            onClose()
                        }
                    }
                )
            }
        )
    }
}

/**
 * Умная история прослушивания с датами, временем и поддержкой клавиатуры.
 */
@Composable
fun ListeningHistoryScreen(
    ctrl: ZAudioController,
    onBack: () -> Unit,
    onTrackMenu: (TrackItem) -> Unit
) {
    val bottomPad = rememberListBottomPadding()
    var filter by remember { mutableStateOf("") }
    val filtered = remember(filter, ctrl.listeningHistory.size) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) ctrl.listeningHistory.toList()
        else ctrl.listeningHistory.filter {
            it.track.title.lowercase().contains(q) || it.track.artist.lowercase().contains(q)
        }
    }
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YandexColors.OledBlack)
            .statusBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("История прослушивания", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("${filtered.size} записей по датам", color = YandexColors.TextSecondary, fontSize = 12.sp)
            }
            if (ctrl.listeningHistory.isNotEmpty()) {
                Text(
                    "Очистить",
                    color = Color(0xFFFF6B6B),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { ctrl.clearListeningHistory() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            if (filtered.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent,
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .bounceClick(pressedScale = 0.94f) {
                            ctrl.playTrackFromList(filtered.map { it.track }, 0, "История прослушивания", "История")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = onAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Слушать", color = onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            placeholder = { Text("Поиск по истории прослушивания...", color = YandexColors.TextSecondary) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, tint = YandexColors.TextSecondary) },
            trailingIcon = {
                if (filter.isNotEmpty()) {
                    IconButton(onClick = { filter = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = YandexColors.TextSecondary)
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF141418),
                unfocusedContainerColor = Color(0xFF141418),
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.Transparent
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        )

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("История пока пуста — включите любой трек.", color = YandexColors.TextSecondary, fontSize = 14.sp)
            }
        } else {
            val allTracks = remember(filtered) { filtered.map { it.track } }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = bottomPad)
            ) {
                itemsIndexed(filtered, key = { idx, e -> "hist_${e.track.id}_${e.playedAtMs}_$idx" }) { idx, entry ->
                    Column(modifier = Modifier.fillMaxWidth().animateItem()) {
                        Text(
                            text = formatHistoryTimestampRu(entry.playedAtMs),
                            color = Color(0xFF6E758A),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 12.dp, top = 6.dp)
                        )
                        YandexCompactTrackRow(
                            track = entry.track,
                            isCurrent = entry.track.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = ctrl.isTrackDownloaded(entry.track.id),
                            onClick = {
                                ctrl.playTrackFromList(allTracks, idx, "История прослушивания", "История")
                            },
                            onMoreClick = { onTrackMenu(entry.track) }
                        )
                    }
                }
            }
        }
    }
}

private fun formatHistoryTimestampRu(epochMs: Long): String {
    val now = System.currentTimeMillis()
    val diffMin = (now - epochMs) / 60_000L
    if (diffMin < 1L) return "Только что"
    if (diffMin < 60L) return "$diffMin мин назад"

    val calNow = Calendar.getInstance()
    val calItem = Calendar.getInstance().apply { timeInMillis = epochMs }
    val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))

    val sameYear = calNow.get(Calendar.YEAR) == calItem.get(Calendar.YEAR)
    val dayDiff = calNow.get(Calendar.DAY_OF_YEAR) - calItem.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "Сегодня • $timeStr"
        sameYear && dayDiff == 1 -> "Вчера • $timeStr"
        else -> SimpleDateFormat("dd.MM.yyyy • HH:mm", Locale.getDefault()).format(Date(epochMs))
    }
}

fun pluralTracksRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "треков"
        mod10 == 1 -> "трек"
        mod10 in 2..4 -> "трека"
        else -> "треков"
    }
    return "$count $word"
}

/**
 * Праздничный новогодний экран «Мои итоги 2026» (кнопка справа от аватарки и секция в Коллекции).
 */
@Composable
fun NewYearRecapModal(
    ctrl: ZAudioController,
    onClose: () -> Unit,
    onOpenPlayer: () -> Unit,
    onSearchArtist: (String) -> Unit
) {
    BackHandler(onBack = onClose)
    val ctx = LocalContext.current
    val accent = rememberSmoothAccent(ctrl.uiAccentColor)
    val onAccent = contentColorOnAccent(accent)
    val stats = ctrl.yearStats
    val totalLiked = max(ctrl.totalLikedCount, ctrl.likedTracks.size)

    val platformCounts = remember(ctrl.likedListVersion, ctrl.likedTracks.size, ctrl.listeningHistory.size) {
        val all = (ctrl.likedTracks + ctrl.listeningHistory.map { it.track }).filter { !it.isDemo }
        MusicSource.entries.mapNotNull { src ->
            val cnt = all.count { it.source == src }
            if (cnt > 0) src to cnt else null
        }.sortedByDescending { it.second }
    }
    val topArtists2026 = remember(stats.topArtists, ctrl.likedListVersion, ctrl.likedTracks.size) {
        if (stats.topArtists.size >= 3) {
            stats.topArtists.take(5)
        } else {
            val merged = LinkedHashMap<String, Int>()
            stats.topArtists.forEach { (a, c) -> merged[a] = c }
            ctrl.likedTracks.filter { !it.isDemo }.forEach { tr ->
                val a = tr.artist.substringBefore(",").trim()
                if (a.isNotBlank() && a != "Неизвестный исполнитель") {
                    merged[a] = (merged[a] ?: 0) + 1
                }
            }
            merged.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }
        }
    }
    val topTracks2026 = remember(ctrl.listeningHistory.size, ctrl.likedListVersion, ctrl.likedTracks.size) {
        val histCounts = ctrl.listeningHistory
            .filter { !it.track.isDemo }
            .groupingBy { it.track.id }
            .eachCount()
        val histDistinct = ctrl.listeningHistory
            .map { it.track }
            .filter { !it.isDemo }
            .distinctBy { it.id }
            .sortedByDescending { histCounts[it.id] ?: 0 }
        (histDistinct + ctrl.likedTracks.filter { !it.isDemo }).distinctBy { it.id }.take(12)
    }

    val externalShare = remember(platformCounts) {
        val total = platformCounts.sumOf { it.second }.coerceAtLeast(1)
        val ext = platformCounts.filter { it.first != MusicSource.YANDEX }.sumOf { it.second }
        ext.toFloat() / total.toFloat()
    }
    val personaTitle = remember(stats.listenedMinutes, totalLiked, externalShare) {
        when {
            stats.listenedMinutes >= 1500 -> "Легенда ночного эфира 2026"
            externalShare >= 0.25f -> "Мультиплатформенный диггер 2026"
            totalLiked >= 120 -> "Коллекционер чистого вайба 2026"
            stats.tracksPlayedCount >= 30 -> "Ритм-навигатор 2026"
            else -> "Первооткрыватель волны 2026"
        }
    }
    val hoursText = remember(stats.listenedMinutes) {
        if (stats.listenedMinutes >= 60) {
            val h = stats.listenedMinutes / 60
            val m = stats.listenedMinutes % 60
            "${h} ч ${m} мин"
        } else {
            "${stats.listenedMinutes} мин"
        }
    }

    val snowPhaseState = rememberInfiniteTransition(label = "nySnow").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
        label = "nySnowPhase"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val baseBrush = Brush.verticalGradient(
                    listOf(
                        Color(0xFF071124),
                        Color(0xFF0D142C),
                        Color(0xFF0A0B14)
                    )
                )
                val auroraLeftCenter = Offset(size.width * 0.22f, size.height * 0.10f)
                val auroraLeftR = size.width * 0.85f
                val auroraLeftBrush = Brush.radialGradient(
                    colors = listOf(Color(0x4038E8FF), Color(0x188B5CF6), Color.Transparent),
                    center = auroraLeftCenter,
                    radius = auroraLeftR
                )
                val auroraRightCenter = Offset(size.width * 0.84f, size.height * 0.22f)
                val auroraRightR = size.width * 0.68f
                val auroraRightBrush = Brush.radialGradient(
                    colors = listOf(Color(0x36FFD166), Color(0x14FF5E9C), Color.Transparent),
                    center = auroraRightCenter,
                    radius = auroraRightR
                )
                onDrawBehind {
                    drawRect(baseBrush)
                    drawCircle(brush = auroraLeftBrush, radius = auroraLeftR, center = auroraLeftCenter)
                    drawCircle(brush = auroraRightBrush, radius = auroraRightR, center = auroraRightCenter)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val phase = snowPhaseState.value
            for (i in 0 until 36) {
                val seed = (i * 197 + 41) % 1000
                val baseX = (seed / 1000f) * size.width
                val speedMul = 1f + (i % 3) * 0.45f
                val yFrac = ((i * 0.173f) + phase * speedMul) % 1f
                val sway = sin((phase * 6.283f * speedMul) + i * 1.1f).toFloat() * (14f + (i % 4) * 6f)
                val x = (baseX + sway + size.width) % size.width
                val y = yFrac * size.height
                val isGold = (i % 5 == 0)
                val r = if (isGold) 2.2f + (i % 2) * 1.1f else 1.8f + (i % 3) * 1.15f
                val alpha = (0.28f + 0.48f * sin(yFrac * 3.14159f).toFloat()).coerceIn(0.10f, 0.82f)
                drawCircle(
                    color = if (isGold) Color(0xFFFFDE7D).copy(alpha = alpha) else Color(0xFFE8F7FF).copy(alpha = alpha),
                    radius = r,
                    center = Offset(x, y)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .liquidGlass(
                            shape = RoundedCornerShape(50),
                            tint = Color(0xFF17233B),
                            alphaTop = 0.74f,
                            alphaBottom = 0.48f,
                            borderAlphaTop = 0.56f,
                            borderAlphaBottom = 0.18f,
                            accentGlow = Color(0xFF56E4FF)
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "❄ НОВОГОДНИЕ ИТОГИ • 2026",
                        color = Color(0xFF8BE9FF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .liquidGlass(
                            shape = CircleShape,
                            tint = Color(0xFF1A1D2B),
                            alphaTop = 0.72f,
                            alphaBottom = 0.48f,
                            borderAlphaTop = 0.44f,
                            borderAlphaBottom = 0.14f
                        )
                        .bounceClick(pressedScale = 0.90f, onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Закрыть",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(
                        shape = RoundedCornerShape(24.dp),
                        tint = Color(0xFF151E34),
                        alphaTop = 0.74f,
                        alphaBottom = 0.48f,
                        borderAlphaTop = 0.64f,
                        borderAlphaBottom = 0.20f,
                        accentGlow = Color(0xFFFFD166)
                    )
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        YandexYear2026Badge(size = 56.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "С Новым годом, ${ctrl.userProfile.displayName.takeIf { ctrl.userProfile.isAuthorized && it.isNotBlank() } ?: "Меломан"}!",
                                color = Color(0xFFFFE08A),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = personaTitle,
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 24.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Triple(hoursText, "в эфире 2026", Color(0xFF56E4FF)),
                            Triple("${stats.tracksPlayedCount}", "включений", Color(0xFFFFD166)),
                            Triple("$totalLiked", "в любимых", YandexColors.CoralHeart)
                        ).forEach { (valStr, lbl, col) ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .liquidGlass(
                                        shape = RoundedCornerShape(16.dp),
                                        tint = Color(0xFF131826),
                                        alphaTop = 0.68f,
                                        alphaBottom = 0.42f,
                                        borderAlphaTop = 0.40f,
                                        borderAlphaBottom = 0.12f,
                                        accentGlow = col
                                    )
                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = valStr,
                                        color = col,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = lbl,
                                        color = Color(0xFFB4BED4),
                                        fontSize = 10.5.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (platformCounts.isNotEmpty()) {
                val sumAll = platformCounts.sumOf { it.second }.coerceAtLeast(1)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(
                            shape = RoundedCornerShape(20.dp),
                            tint = Color(0xFF141826),
                            alphaTop = 0.68f,
                            alphaBottom = 0.44f,
                            borderAlphaTop = 0.42f,
                            borderAlphaBottom = 0.12f
                        )
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(
                            "Ваша музыкальная вселенная 2026",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x22FFFFFF)),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            platformCounts.forEach { (src, cnt) ->
                                Box(
                                    modifier = Modifier
                                        .weight((cnt.toFloat() / sumAll.toFloat()).coerceAtLeast(0.06f))
                                        .fillMaxSize()
                                        .background(src.accentColor)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            platformCounts.forEach { (src, cnt) ->
                                val pct = ((cnt * 100f) / sumAll).toInt().coerceAtLeast(1)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(src.accentColor)
                                    )
                                    Text(
                                        "${src.title} $pct%",
                                        color = Color(0xFFD6DCEB),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (topArtists2026.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .liquidGlass(
                            shape = RoundedCornerShape(20.dp),
                            tint = Color(0xFF141826),
                            alphaTop = 0.68f,
                            alphaBottom = 0.44f,
                            borderAlphaTop = 0.42f,
                            borderAlphaBottom = 0.12f,
                            accentGlow = accent
                        )
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Топ артистов вашего 2026",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        topArtists2026.forEachIndexed { idx, (artistName, cnt) ->
                            val medal = when (idx) {
                                0 -> "👑"
                                1 -> "🥈"
                                2 -> "🥉"
                                else -> "#${idx + 1}"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (idx == 0) accent.copy(alpha = 0.16f) else Color(0x16FFFFFF))
                                    .bounceClick(pressedScale = 0.97f) { onSearchArtist(artistName) }
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = medal,
                                    color = if (idx == 0) Color(0xFFFFD166) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.width(28.dp)
                                )
                                Text(
                                    text = artistName,
                                    color = if (idx == 0) Color.White else Color(0xFFE2E7F5),
                                    fontSize = 14.sp,
                                    fontWeight = if (idx == 0) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "$cnt",
                                    color = if (idx == 0) accent else Color(0xFF9EA7BE),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (topTracks2026.isNotEmpty()) {
                Text(
                    "Саундтрек вашего 2026",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(start = 2.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    topTracks2026.take(5).forEachIndexed { idx, tr ->
                        YandexCompactTrackRow(
                            track = tr,
                            isCurrent = tr.id == ctrl.currentTrack?.id,
                            isPlaying = ctrl.isPlaying,
                            accentColor = accent,
                            showGreenCheck = ctrl.isTrackDownloaded(tr.id),
                            onClick = {
                                ctrl.playTrackFromList(
                                    topTracks2026,
                                    idx,
                                    sourceTitle = "Мои итоги 2026",
                                    chipLabel = "Итоги 2026"
                                )
                                onOpenPlayer()
                            },
                            onMoreClick = {
                                ctrl.playTrackFromList(
                                    topTracks2026,
                                    idx,
                                    sourceTitle = "Мои итоги 2026",
                                    chipLabel = "Итоги 2026"
                                )
                                onOpenPlayer()
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = accent,
                    modifier = Modifier
                        .weight(1.25f)
                        .bounceClick(pressedScale = 0.95f) {
                            val list = topTracks2026.ifEmpty { ctrl.likedTracks.take(25) }
                            if (list.isNotEmpty()) {
                                ctrl.playTrackFromList(
                                    list,
                                    0,
                                    sourceTitle = "Мой плейлист 2026",
                                    chipLabel = "Итоги 2026"
                                )
                                onOpenPlayer()
                            } else {
                                ctrl.startWaveByCollection()
                                onOpenPlayer()
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 13.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = onAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "Плейлист 2026",
                            color = onAccent,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .liquidGlass(
                            shape = RoundedCornerShape(16.dp),
                            tint = Color(0xFF1A2236),
                            alphaTop = 0.74f,
                            alphaBottom = 0.48f,
                            borderAlphaTop = 0.50f,
                            borderAlphaBottom = 0.16f
                        )
                        .bounceClick(pressedScale = 0.95f) {
                            val shareText = buildString {
                                append("❄ Мои музыкальные итоги 2026 в ZMusic!\n")
                                append("✦ Титул: ").append(personaTitle).append("\n")
                                append("🎧 В эфире: ").append(hoursText)
                                    .append(" • Включений: ").append(stats.tracksPlayedCount)
                                    .append(" • Любимых: ").append(totalLiked).append("\n")
                                if (topArtists2026.isNotEmpty()) {
                                    append("👑 Топ артистов: ")
                                        .append(topArtists2026.take(3).joinToString(", ") { it.first })
                                        .append("\n")
                                }
                                topTracks2026.firstOrNull()?.let {
                                    append("🔥 Главный трек: ").append(it.artist).append(" — ").append(it.title)
                                }
                            }
                            try {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                ctx.startActivity(Intent.createChooser(sendIntent, "Поделиться итогами 2026"))
                            } catch (_: Exception) {
                                ctrl.showToast("Не удалось открыть окно отправки")
                            }
                        }
                        .padding(vertical = 13.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            "Поделиться",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
