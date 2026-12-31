package com.zmusic.mobile.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.zmusic.mobile.MainActivity
import com.zmusic.mobile.R
import com.zmusic.mobile.model.ZVisualTheme
import com.zmusic.mobile.player.ZAudioController
import com.zmusic.mobile.player.ZPlaybackService
import java.lang.ref.WeakReference
import java.util.EnumMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Пластичный адаптивный виджет ZMusic на рабочий стол Android:
 * - Органично перестраивается под любой размер (компактная капсула 2x1/3x1, бар 4x1, крупная карточка 4x2/4x3+);
 * - Плавно переливается в палитре активной темы (Аура Яндекс, Ледяная Корона / Артас, Чёрная дыра, Киберпанк, OLED)
 *   и цвета обложки трека.
 * - Рендерит Bitmap лениво в выделенном фоновом потоке (goAsync + коалесцинг), без нагрузки на Main Thread.
 */
class ZMusicWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        if (!action.startsWith("android.appwidget.action.")) return
        super.onReceive(context, intent)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        updateAllWidgetsAsync(context, smallCover = null, pendingResult = pendingResult)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        updateAllWidgetsAsync(context, smallCover = null, pendingResult = pendingResult)
    }

    companion object {
        internal enum class WidgetTier { COMPACT, BAR, SQUARE, EXPANDED }

        internal fun tierForSizeDp(widthDp: Float, heightDp: Float): WidgetTier = when {
            heightDp >= 115f && widthDp < 230f -> WidgetTier.SQUARE
            heightDp >= 115f -> WidgetTier.EXPANDED
            widthDp < 220f -> WidgetTier.COMPACT
            else -> WidgetTier.BAR
        }

        internal fun backdropDimensionsForTier(tier: WidgetTier): Triple<Int, Int, Float> = when (tier) {
            WidgetTier.COMPACT -> Triple(320, 120, 36f)
            WidgetTier.BAR -> Triple(520, 148, 38f)
            WidgetTier.SQUARE -> Triple(380, 380, 44f)
            WidgetTier.EXPANDED -> Triple(520, 280, 44f)
        }

        private data class ThemePalette(
            val baseStart: Int,
            val baseMid: Int,
            val baseEnd: Int,
            val glowA: Int,
            val glowB: Int,
            val accent: Int,
            val accentSecondary: Int,
            val rimStart: Int,
            val rimEnd: Int,
            val shortLabel: String
        )

        private data class WidgetRenderRequest(
            val appCtx: Context,
            val theme: ZVisualTheme?,
            val auraArgb: Int?,
            val title: String?,
            val artist: String?,
            val sourceBadge: String?,
            val isPlaying: Boolean,
            val liked: Boolean,
            val hasTrack: Boolean,
            val posMs: Long,
            val durMs: Long,
            val coverRef: WeakReference<Bitmap>?
        )

        private data class CoverCacheEntry(
            val srcRef: WeakReference<Bitmap>,
            val srcId: Int,
            val rimColor: Int,
            val rendered: Bitmap
        )

        private val widgetDispatcher = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ZMusicWidgetRender").apply { isDaemon = true }
        }.asCoroutineDispatcher()

        private val widgetScope = CoroutineScope(SupervisorJob() + widgetDispatcher)
        private val pendingBroadcastResults = ConcurrentLinkedQueue<PendingResult>()
        private val renderScheduled = AtomicBoolean(false)

        @Volatile
        private var latestRequest: WidgetRenderRequest? = null

        @Volatile
        private var lastRenderSignature: String = ""

        // Используются исключительно внутри single-thread widgetDispatcher
        private var cachedCoverSmall: CoverCacheEntry? = null
        private var cachedCoverLarge: CoverCacheEntry? = null

        @Volatile
        private var shimmerStep: Int = 0

        fun updateAllWidgets(context: Context, smallCover: Bitmap? = null) {
            updateAllWidgetsAsync(context, smallCover, pendingResult = null)
        }

        private fun updateAllWidgetsAsync(
            context: Context,
            smallCover: Bitmap? = null,
            pendingResult: PendingResult? = null
        ) {
            if (pendingResult != null) {
                pendingBroadcastResults.add(pendingResult)
            }
            try {
                val appCtx = context.applicationContext
                val ctrl = ZPlaybackService.activeController
                val track = ctrl?.currentTrack
                val rawCover = ctrl?.currentCoverBitmapForNotif?.takeIf { !it.isRecycled }
                    ?: smallCover?.takeIf { !it.isRecycled }

                val request = WidgetRenderRequest(
                    appCtx = appCtx,
                    theme = ctrl?.visualTheme,
                    auraArgb = ctrl?.auraColor?.toArgb(),
                    title = track?.title,
                    artist = track?.artist,
                    sourceBadge = track?.source?.shortBadge?.uppercase(),
                    isPlaying = ctrl?.isPlaying == true,
                    liked = track?.liked == true,
                    hasTrack = track != null,
                    posMs = ctrl?.positionMsFlow?.value ?: 0L,
                    durMs = (ctrl?.durationMs ?: 0L).coerceAtLeast(1L),
                    coverRef = rawCover?.let { WeakReference(it) }
                )
                latestRequest = request
                if (renderScheduled.compareAndSet(false, true)) {
                    widgetScope.launch { drainRenderQueue() }
                }
            } catch (_: Throwable) {
                if (!renderScheduled.get()) {
                    finishPendingResults()
                }
            }
        }

        private fun finishPendingResults() {
            while (true) {
                val pr = pendingBroadcastResults.poll() ?: break
                try { pr.finish() } catch (_: Throwable) {}
            }
        }

        private fun drainRenderQueue() {
            try {
                while (true) {
                    while (true) {
                        val req = latestRequest
                        latestRequest = null
                        if (req == null) break
                        renderAndPushWidgets(req)
                    }
                    renderScheduled.set(false)
                    if (latestRequest != null && renderScheduled.compareAndSet(false, true)) {
                        continue
                    }
                    break
                }
            } finally {
                if (!renderScheduled.get()) {
                    finishPendingResults()
                }
            }
        }

        private fun getOrRenderRoundedCover(
            rawCover: Bitmap?,
            sizePx: Int,
            radiusPx: Float,
            rimColor: Int,
            isLarge: Boolean
        ): Bitmap? {
            if (rawCover == null || rawCover.isRecycled) return null
            val srcId = System.identityHashCode(rawCover)
            val existing = if (isLarge) cachedCoverLarge else cachedCoverSmall
            if (existing != null &&
                existing.srcRef.get() === rawCover &&
                existing.srcId == srcId &&
                existing.rimColor == rimColor &&
                !existing.rendered.isRecycled
            ) {
                return existing.rendered
            }
            val rendered = renderRoundedCover(rawCover, sizePx, radiusPx, rimColor) ?: return null
            val entry = CoverCacheEntry(WeakReference(rawCover), srcId, rimColor, rendered)
            if (isLarge) cachedCoverLarge = entry else cachedCoverSmall = entry
            return rendered
        }

        private fun renderAndPushWidgets(req: WidgetRenderRequest) {
            try {
                val appCtx = req.appCtx
                val mgr = AppWidgetManager.getInstance(appCtx)
                val component = ComponentName(appCtx, ZMusicWidgetProvider::class.java)
                val ids = mgr.getAppWidgetIds(component)
                if (ids == null || ids.isEmpty()) return

                val theme = req.theme ?: run {
                    val prefs = appCtx.getSharedPreferences("zmusic_mobile_prefs", Context.MODE_PRIVATE)
                    ZVisualTheme.fromId(prefs.getInt("visual_theme", ZVisualTheme.YANDEX_AURA.id))
                }
                val auraArgb = req.auraArgb ?: theme.accent.toArgb()
                val palette = buildThemePalette(theme, auraArgb)

                val rawCoverSig = req.coverRef?.get()?.takeIf { !it.isRecycled }?.let { System.identityHashCode(it) } ?: 0
                val progressBucket = if (req.hasTrack && req.durMs > 1000L) {
                    ((req.posMs.toFloat() / req.durMs.toFloat()).coerceIn(0f, 1f) * 20f).toInt()
                } else 0
                val sig = "${req.title}|${req.artist}|${req.isPlaying}|${req.liked}|${theme.id}|$auraArgb|$progressBucket|$rawCoverSig|${ids.joinToString(",")}"
                if (sig == lastRenderSignature) return
                lastRenderSignature = sig

                // Плавный сдвиг фазы перелива при смене трека / темы / прогресса
                shimmerStep = (shimmerStep + 1) % 720
                val phase = (shimmerStep * 0.14f) + (req.posMs / 14_000f)

                val progress = if (req.hasTrack && req.durMs > 1000L) {
                    (req.posMs.toFloat() / req.durMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                val rawCover = req.coverRef?.get()?.takeIf { !it.isRecycled }

                // Ленивый рендер: создаём Bitmap только для тех тиров, которые реально есть на рабочем столе
                val coverSmall by lazy(LazyThreadSafetyMode.NONE) {
                    getOrRenderRoundedCover(rawCover, 132, 26f, palette.rimStart, isLarge = false)
                }
                val coverLarge by lazy(LazyThreadSafetyMode.NONE) {
                    getOrRenderRoundedCover(rawCover, 184, 34f, palette.rimStart, isLarge = true)
                }
                val playCircleBmp by lazy(LazyThreadSafetyMode.NONE) {
                    renderPlayButtonBitmap(palette, phase)
                }
                val compactBackdrop by lazy(LazyThreadSafetyMode.NONE) {
                    val (bw, bh, br) = backdropDimensionsForTier(WidgetTier.COMPACT)
                    renderWidgetBackdrop(bw, bh, br, palette, phase + 0.5f, rawCover)
                }
                val barBackdrop by lazy(LazyThreadSafetyMode.NONE) {
                    val (bw, bh, br) = backdropDimensionsForTier(WidgetTier.BAR)
                    renderWidgetBackdrop(bw, bh, br, palette, phase, rawCover)
                }
                val squareBackdrop by lazy(LazyThreadSafetyMode.NONE) {
                    val (bw, bh, br) = backdropDimensionsForTier(WidgetTier.SQUARE)
                    renderWidgetBackdrop(bw, bh, br, palette, phase, rawCover)
                }
                val expandedBackdrop by lazy(LazyThreadSafetyMode.NONE) {
                    val (bw, bh, br) = backdropDimensionsForTier(WidgetTier.EXPANDED)
                    renderWidgetBackdrop(bw, bh, br, palette, phase, rawCover)
                }
                val progressBarBmp by lazy(LazyThreadSafetyMode.NONE) {
                    renderProgressBarBitmap(320, 12, progress, palette)
                }

                val openAppPi = PendingIntent.getActivity(
                    appCtx,
                    100,
                    Intent(appCtx, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                fun actionPi(reqCode: Int, action: String): PendingIntent {
                    val intent = Intent(appCtx, ZPlaybackService::class.java)
                        .setAction(action)
                        .putExtra(ZPlaybackService.EXTRA_FROM_FGS, true)
                    return PendingIntent.getForegroundService(
                        appCtx,
                        reqCode,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                }

                val prevPi = actionPi(101, ZPlaybackService.ACTION_PREV)
                val togglePi = actionPi(102, ZPlaybackService.ACTION_TOGGLE)
                val nextPi = actionPi(103, ZPlaybackService.ACTION_NEXT)
                val likePi = actionPi(104, ZPlaybackService.ACTION_LIKE)
                val dislikePi = actionPi(105, ZPlaybackService.ACTION_DISLIKE)

                fun buildViews(tier: WidgetTier): RemoteViews {
                    val layoutId = when (tier) {
                        WidgetTier.COMPACT -> R.layout.widget_zmusic_compact
                        WidgetTier.BAR -> R.layout.widget_zmusic_player
                        WidgetTier.SQUARE -> R.layout.widget_zmusic_square
                        WidgetTier.EXPANDED -> R.layout.widget_zmusic_expanded
                    }
                    val views = RemoteViews(appCtx.packageName, layoutId)

                    val backdrop = when (tier) {
                        WidgetTier.COMPACT -> compactBackdrop
                        WidgetTier.BAR -> barBackdrop
                        WidgetTier.SQUARE -> squareBackdrop
                        WidgetTier.EXPANDED -> expandedBackdrop
                    }
                    views.setImageViewBitmap(R.id.widget_backdrop, backdrop)

                    val titleText = req.title ?: "ZMusic • Моя волна"
                    val artistText = req.artist ?: "Нажмите ▶ для воспроизведения"
                    views.setTextViewText(R.id.widget_title, titleText)
                    views.setTextViewText(R.id.widget_artist, artistText)

                    if (tier != WidgetTier.SQUARE) {
                        val chosenCover = if (tier == WidgetTier.EXPANDED) coverLarge else coverSmall
                        if (chosenCover != null) {
                            views.setImageViewBitmap(R.id.widget_cover, chosenCover)
                        } else {
                            views.setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
                        }
                    }

                    views.setImageViewBitmap(R.id.widget_play_circle, playCircleBmp)
                    views.setImageViewResource(
                        R.id.widget_btn_play,
                        if (req.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                    )

                    views.setOnClickPendingIntent(R.id.widget_root, openAppPi)
                    views.setOnClickPendingIntent(R.id.widget_btn_play_wrap, togglePi)
                    views.setOnClickPendingIntent(R.id.widget_btn_play, togglePi)
                    views.setOnClickPendingIntent(R.id.widget_btn_next, nextPi)

                    if (tier != WidgetTier.COMPACT) {
                        val srcBadge = req.sourceBadge ?: "ZMUSIC"
                        views.setTextViewText(R.id.widget_badge, "$srcBadge • ${palette.shortLabel}")
                        views.setTextColor(R.id.widget_badge, palette.accent)
                        views.setImageViewBitmap(R.id.widget_progress_img, progressBarBmp)
                        views.setImageViewResource(
                            R.id.widget_btn_like,
                            if (req.liked) R.drawable.ic_notif_like_on else R.drawable.ic_notif_like_off
                        )
                        views.setOnClickPendingIntent(R.id.widget_btn_prev, prevPi)
                        views.setOnClickPendingIntent(R.id.widget_btn_like, likePi)
                    }

                    if (tier == WidgetTier.SQUARE || tier == WidgetTier.EXPANDED) {
                        views.setTextViewText(R.id.widget_time_cur, formatTimeMs(req.posMs))
                        views.setTextViewText(R.id.widget_time_dur, formatTimeMs(if (req.hasTrack) req.durMs else 0L))
                    }

                    if (tier == WidgetTier.EXPANDED) {
                        views.setOnClickPendingIntent(R.id.widget_btn_dislike, dislikePi)
                    }
                    return views
                }

                val builtViews = EnumMap<WidgetTier, RemoteViews>(WidgetTier::class.java)
                for (id in ids) {
                    val opts = mgr.getAppWidgetOptions(id)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            opts.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            opts.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                        }
                        if (!sizes.isNullOrEmpty()) {
                            val sizeMap = sizes.associateWith { sz ->
                                val tier = tierForSizeDp(sz.width, sz.height)
                                builtViews.getOrPut(tier) { buildViews(tier) }
                            }
                            mgr.updateAppWidget(id, RemoteViews(sizeMap))
                            continue
                        }
                    }
                    val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
                    val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 64)
                    val tier = tierForSizeDp(minW.toFloat(), minH.toFloat())
                    mgr.updateAppWidget(id, builtViews.getOrPut(tier) { buildViews(tier) })
                }
            } catch (_: Throwable) {}
        }

        private fun buildThemePalette(theme: ZVisualTheme, auraArgb: Int): ThemePalette {
            return when (theme) {
                ZVisualTheme.YANDEX_AURA -> {
                    val vivid = brightenColor(auraArgb, 1.45f)
                    val shifted = shiftHue(vivid, 42f)
                    ThemePalette(
                        baseStart = mixColors(0xFF142A42.toInt(), vivid, 0.36f),
                        baseMid = mixColors(0xFF102036.toInt(), shifted, 0.28f),
                        baseEnd = 0xFF0A101C.toInt(),
                        glowA = setAlpha(vivid, 162),
                        glowB = setAlpha(shifted, 140),
                        accent = vivid,
                        accentSecondary = shifted,
                        rimStart = setAlpha(vivid, 195),
                        rimEnd = setAlpha(shifted, 130),
                        shortLabel = "АУРА ЯНДЕКС"
                    )
                }
                ZVisualTheme.VINYL_SUNSET -> ThemePalette(
                    baseStart = 0xFF241013.toInt(),
                    baseMid = 0xFF2E1512.toInt(),
                    baseEnd = 0xFF0B0608.toInt(),
                    glowA = 0xA4FFA94D.toInt(),
                    glowB = 0x7CFF5E62.toInt(),
                    accent = 0xFFFFB25C.toInt(),
                    accentSecondary = 0xFFFF7A59.toInt(),
                    rimStart = 0xC4FFB25C.toInt(),
                    rimEnd = 0x78FF5E62.toInt(),
                    shortLabel = "ВИНИЛ & ЗАКАТ"
                )
                ZVisualTheme.LIQUID_CHROME -> ThemePalette(
                    baseStart = 0xFF110F22.toInt(),
                    baseMid = 0xFF18152E.toInt(),
                    baseEnd = 0xFF07070F.toInt(),
                    glowA = 0x9EE9D5FF.toInt(),
                    glowB = 0x847DD3FC.toInt(),
                    accent = 0xFFE9D5FF.toInt(),
                    accentSecondary = 0xFF7DD3FC.toInt(),
                    rimStart = 0xCCE9D5FF.toInt(),
                    rimEnd = 0x997DD3FC.toInt(),
                    shortLabel = "ЖИДКИЙ ХРОМ"
                )
                ZVisualTheme.ARTHAS_SECRET -> ThemePalette(
                    baseStart = 0xFF030B1B.toInt(),
                    baseMid = 0xFF072448.toInt(),
                    baseEnd = 0xFF020714.toInt(),
                    glowA = 0xB81EC4FF.toInt(),
                    glowB = 0x9064F4FF.toInt(),
                    accent = 0xFF3CEEFF.toInt(),
                    accentSecondary = 0xFFD8FCFF.toInt(),
                    rimStart = 0xD43CEEFF.toInt(),
                    rimEnd = 0x880C62D8.toInt(),
                    shortLabel = "ВИХРЬ СКОРБИ"
                )
                ZVisualTheme.BLACK_HOLE -> ThemePalette(
                    baseStart = 0xFF08070C.toInt(),
                    baseMid = 0xFF181115.toInt(),
                    baseEnd = 0xFF060A12.toInt(),
                    glowA = 0x9EFF9C3B.toInt(),
                    glowB = 0x783CE0FF.toInt(),
                    accent = 0xFFFFB85C.toInt(),
                    accentSecondary = 0xFF42E8FF.toInt(),
                    rimStart = 0xBAFFAD4D.toInt(),
                    rimEnd = 0x8042E8FF.toInt(),
                    shortLabel = "ЧЁРНАЯ ДЫРА"
                )
                ZVisualTheme.CYBERPUNK -> ThemePalette(
                    baseStart = 0xFF120826.toInt(),
                    baseMid = 0xFF1C0C35.toInt(),
                    baseEnd = 0xFF071626.toInt(),
                    glowA = 0x9CFF2E93.toInt(),
                    glowB = 0x8800F0FF.toInt(),
                    accent = 0xFF00F0FF.toInt(),
                    accentSecondary = 0xFFFF3DA5.toInt(),
                    rimStart = 0xCCFF3DA5.toInt(),
                    rimEnd = 0xCC00F0FF.toInt(),
                    shortLabel = "КИБЕРПАНК"
                )
                ZVisualTheme.OLED_BLACK -> ThemePalette(
                    baseStart = 0xFF050608.toInt(),
                    baseMid = 0xFF111217.toInt(),
                    baseEnd = 0xFF050608.toInt(),
                    glowA = 0x5EFFD84A.toInt(),
                    glowB = 0x3DFFFFFF.toInt(),
                    accent = 0xFFFFDB4D.toInt(),
                    accentSecondary = 0xFFFFF0A6.toInt(),
                    rimStart = 0x88FFDB4D.toInt(),
                    rimEnd = 0x38FFFFFF.toInt(),
                    shortLabel = "OLED BLACK"
                )
            }
        }

        private fun renderWidgetBackdrop(
            w: Int,
            h: Int,
            radius: Float,
            palette: ThemePalette,
            phase: Float,
            rawCover: Bitmap?
        ): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val rect = RectF(1.5f, 1.5f, w - 1.5f, h - 1.5f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            val save = canvas.save()
            val clipPath = android.graphics.Path().apply {
                addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
            }
            canvas.clipPath(clipPath)

            val safeCover = rawCover?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
            if (safeCover != null) {
                // Полноразмерный center-crop обложки трека с сохранением пропорций (без растягивания)
                val srcW = safeCover.width.toFloat()
                val srcH = safeCover.height.toFloat()
                val srcAspect = srcW / srcH
                val dstAspect = w.toFloat() / h.toFloat()
                val srcRect = if (srcAspect > dstAspect) {
                    val cropW = (srcH * dstAspect).toInt().coerceIn(1, safeCover.width)
                    val sx = (safeCover.width - cropW) / 2
                    Rect(sx, 0, sx + cropW, safeCover.height)
                } else {
                    val cropH = (srcW / dstAspect).toInt().coerceIn(1, safeCover.height)
                    val sy = (safeCover.height - cropH) / 2
                    Rect(0, sy, safeCover.width, sy + cropH)
                }
                paint.shader = null
                canvas.drawBitmap(safeCover, srcRect, rect, paint)

                // Кинематографичное затемнение сверху и снизу — обложка хорошо видна, а текст и кнопки чёткие
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(0x55050812, 0x80060B16.toInt(), 0xD8050912.toInt()),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, paint)

                // Деликатный оттенок активной темы
                paint.shader = RadialGradient(
                    w * 0.25f, h * 0.22f, maxOf(w, h) * 0.72f,
                    intArrayOf(setAlpha(palette.glowA, 64), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, paint)
            } else {
                // Фоллбэк без обложки: многослойный переливающийся градиент темы
                val angle = (phase * 0.55f) % (2f * PI.toFloat())
                val dx = cos(angle) * w * 0.45f
                val dy = sin(angle) * h * 0.45f
                paint.shader = LinearGradient(
                    w * 0.5f - dx, h * 0.5f - dy,
                    w * 0.5f + dx, h * 0.5f + dy,
                    intArrayOf(palette.baseStart, palette.baseMid, palette.baseEnd),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, paint)

                val gx1 = w * (0.24f + 0.16f * cos(phase * 0.8f))
                val gy1 = h * (0.26f + 0.18f * sin(phase * 0.65f))
                paint.shader = RadialGradient(
                    gx1, gy1, maxOf(w, h) * 0.62f,
                    intArrayOf(palette.glowA, setAlpha(palette.glowA, 38), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, paint)

                val gx2 = w * (0.78f + 0.14f * sin(phase * 0.72f))
                val gy2 = h * (0.76f + 0.16f * cos(phase * 0.85f))
                paint.shader = RadialGradient(
                    gx2, gy2, maxOf(w, h) * 0.58f,
                    intArrayOf(palette.glowB, setAlpha(palette.glowB, 34), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, paint)
            }

            // Сатиновый стеклянный блик
            val sheenShift = ((sin(phase * 0.5f) * 0.35f) + 0.5f) * w
            paint.shader = LinearGradient(
                sheenShift - w * 0.38f, 0f,
                sheenShift + w * 0.38f, h.toFloat(),
                intArrayOf(Color.TRANSPARENT, 0x1AFFFFFF, 0x06FFFFFF, Color.TRANSPARENT),
                floatArrayOf(0f, 0.46f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, paint)
            canvas.restoreToCount(save)

            // Переливающаяся тонкая рамка по периметру карточки
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(palette.rimStart, 0x33FFFFFF, palette.rimEnd),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, radius, radius, borderPaint)

            return bmp
        }

        private fun renderPlayButtonBitmap(palette: ThemePalette, phase: Float): Bitmap {
            val size = 96
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val cx = size * 0.5f
            val cy = size * 0.5f
            val r = size * 0.48f

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val shift = cos(phase * 0.7f) * 24f
                shader = LinearGradient(
                    0f + shift, 0f, size.toFloat() - shift, size.toFloat(),
                    intArrayOf(palette.accent, palette.accentSecondary),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, r, paint)

            // Лёгкий верхний стеклянный блик на кнопке
            val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    cx, 0f, cx, size * 0.55f,
                    0x55FFFFFF, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, r - 1f, gloss)
            return bmp
        }

        private fun renderProgressBarBitmap(w: Int, h: Int, progress: Float, palette: ThemePalette): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val radius = h * 0.5f
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x30FFFFFF
            }
            canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, bgPaint)

            val fillW = (w * progress.coerceIn(0f, 1f)).coerceAtLeast(if (progress > 0f) h.toFloat() else 0f)
            if (fillW > 0f) {
                val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, w.toFloat(), 0f,
                        intArrayOf(palette.accent, palette.accentSecondary),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(0f, 0f, fillW, h.toFloat(), radius, radius, fgPaint)
            }
            return bmp
        }

        private fun renderRoundedCover(src: Bitmap, sizePx: Int, radiusPx: Float, rimColor: Int): Bitmap? {
            return try {
                val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val dstRect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
                canvas.drawRoundRect(dstRect, radiusPx, radiusPx, paint)
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)

                // Center-crop исходника без искажения пропорций
                val minSide = minOf(src.width, src.height)
                val sx = (src.width - minSide) / 2
                val sy = (src.height - minSide) / 2
                val srcRect = Rect(sx, sy, sx + minSide, sy + minSide)
                canvas.drawBitmap(src, srcRect, dstRect, paint)
                paint.xfermode = null

                // Аккуратная стеклянная кромка вокруг обложки
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.2f
                    color = setAlpha(rimColor, 115)
                }
                canvas.drawRoundRect(RectF(1f, 1f, sizePx - 1f, sizePx - 1f), radiusPx, radiusPx, stroke)
                out
            } catch (_: Throwable) {
                null
            }
        }

        private fun formatTimeMs(ms: Long): String {
            val sec = (ms / 1000L).coerceAtLeast(0L)
            return "%d:%02d".format(sec / 60L, sec % 60L)
        }

        private fun setAlpha(color: Int, alpha: Int): Int {
            return (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)
        }

        private fun mixColors(c1: Int, c2: Int, ratio: Float): Int {
            val t = ratio.coerceIn(0f, 1f)
            val r = (Color.red(c1) * (1f - t) + Color.red(c2) * t).toInt().coerceIn(0, 255)
            val g = (Color.green(c1) * (1f - t) + Color.green(c2) * t).toInt().coerceIn(0, 255)
            val b = (Color.blue(c1) * (1f - t) + Color.blue(c2) * t).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }

        private fun brightenColor(color: Int, factor: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[1] = (hsv[1] * 1.15f).coerceIn(0.45f, 1f)
            hsv[2] = (hsv[2] * factor).coerceIn(0.65f, 1f)
            return Color.HSVToColor(hsv)
        }

        private fun shiftHue(color: Int, deltaDeg: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[0] = (hsv[0] + deltaDeg + 360f) % 360f
            hsv[1] = hsv[1].coerceIn(0.55f, 1f)
            hsv[2] = hsv[2].coerceIn(0.70f, 1f)
            return Color.HSVToColor(hsv)
        }
    }
}
