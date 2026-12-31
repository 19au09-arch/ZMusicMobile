package com.zmusic.mobile.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zmusic.mobile.network.YandexMusicApi
import kotlin.math.max

val SilkEase = CubicBezierEasing(0.25f, 0.84f, 0.24f, 1.0f)
val VelvetOpenEase = CubicBezierEasing(0.22f, 0.78f, 0.20f, 1.0f)
val VelvetCloseEase = CubicBezierEasing(0.30f, 0.03f, 0.18f, 1.0f)

@Composable
fun rememberSmoothAccent(target: Color, durationMs: Int = 820): Color {
    return animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = durationMs, easing = SilkEase),
        label = "smoothAccent"
    ).value
}

/**
 * Единая тёмная Material 3 тема приложения с плавной сменой акцента.
 * Исправляет баги с фиолетовыми курсорами, выделением текста и светлыми ripple-эффектами.
 */
@Composable
fun ZMusicTheme(
    accentColor: Color,
    content: @Composable () -> Unit
) {
    // Без animateColorAsState на корне: смена трека не должна пересобирать всё дерево UI на каждом кадре.
    // Плавность акцента обеспечивают локальные animateColorAsState в самих экранах.
    val onAccent = contentColorOnAccent(accentColor)

    val scheme = remember(accentColor) {
        darkColorScheme(
            primary = accentColor,
            onPrimary = onAccent,
            secondary = accentColor,
            onSecondary = onAccent,
            background = YandexColors.OledBlack,
            onBackground = Color.White,
            surface = Color(0xFF14151B),
            onSurface = Color.White,
            surfaceVariant = Color(0xFF1E202A),
            onSurfaceVariant = YandexColors.TextSecondary,
            outline = Color(0x2EFFFFFF)
        )
    }

    MaterialTheme(
        colorScheme = scheme,
        content = content
    )
}

/**
 * Стеклянная поверхность в стиле Liquid Glass (оптимизирована через drawWithCache — 0 аллокаций на кадр!):
 * полупрозрачный градиентный слой с верхним спекулярным бликом и тонким световым контуром (rim light).
 */
/**
 * Реалистичное преломляющее жидкое стекло (iOS 26 / visionOS Crystal Liquid Glass, 0 аллокаций на кадр!):
 * - Прозрачная хрустальная линза (не мутный матовый пластик!), пропускающая живое свечение волн и обложки;
 * - Острый верхний мениск-блик (0..22%), чистая середина и нижняя каустика внутреннего отражения;
 * - Двойной диагональный зеркальный кант (rim light + объёмная фаска стекла).
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color = Color(0xFF141620),
    alphaTop: Float = 0.80f,
    alphaBottom: Float = 0.66f,
    borderAlphaTop: Float = 0.38f,
    borderAlphaBottom: Float = 0.10f,
    borderWidth: Dp = 1.dp,
    accentGlow: Color = Color.Transparent,
    blurRadius: Dp = 14.dp
): Modifier = liquidGlassImpl(
    shape = shape,
    tint = tint,
    alphaTop = alphaTop,
    alphaBottom = alphaBottom,
    borderAlphaTop = borderAlphaTop,
    borderAlphaBottom = borderAlphaBottom,
    borderWidth = borderWidth,
    accentGlow = accentGlow,
    blurRadius = blurRadius
)

/**
 * Тактильное пружинное нажатие (упругий 120/144 Гц микро-отклик как в iOS).
 */
fun Modifier.bounceClick(
    pressedScale: Float = 0.94f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.58f,
            stiffness = 700f
        ),
        label = "bounceScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (isPressed && enabled) 0.93f else 1f
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Динамический нижний отступ для списков с учётом реальной высоты системной панели навигации
 * и парящей Liquid Glass панели.
 */
@Composable
fun rememberListBottomPadding(extraDp: Dp = 154.dp): Dp {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return extraDp + navBottom
}

/**
 * Boosts muted/chalky dynamic colors into rich, eye-comfort glossy jewel hues for active track highlights
 * while leaving neutral whites/greys clean (never chalky matte, never harsh eye-searing neon).
 */
fun vividGlossColor(color: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    if (hsv[1] > 0.08f) {
        hsv[1] = hsv[1].coerceIn(0.62f, 0.86f)
        hsv[2] = max(hsv[2], 0.92f).coerceIn(0f, 1f)
    }
    return Color(android.graphics.Color.HSVToColor((color.alpha * 255f).toInt().coerceIn(0, 255), hsv))
}

/**
 * Pure drawWithCache Figma "01 Drop shadow" (multi-layer soft diffused elevation without software-layer cost).
 * Place BEFORE `.clip(shape)` so the diffused shadow extends cleanly outside the rounded element.
 */
fun Modifier.figmaDropShadow(
    color: Color = Color.Black,
    tintAlpha: Float = 0.28f,
    cornerRadius: Dp = 20.dp,
    offsetY: Dp = 8.dp,
    spread: Dp = 10.dp
): Modifier = this.drawWithCache {
    val crBase = cornerRadius.toPx()
    val dy = offsetY.toPx()
    val sp = spread.toPx().coerceAtLeast(2f)
    val aOuter = (tintAlpha * 0.22f).coerceIn(0f, 0.45f)
    val aMid = (tintAlpha * 0.34f).coerceIn(0f, 0.50f)
    val aCore = (tintAlpha * 0.44f).coerceIn(0f, 0.55f)
    val cOuter = color.copy(alpha = aOuter)
    val cMid = color.copy(alpha = aMid)
    val cCore = color.copy(alpha = aCore)
    val spMid = sp * 0.62f
    val spCore = sp * 0.30f
    onDrawBehind {
        drawRoundRect(
            color = cOuter,
            topLeft = Offset(-sp, dy - sp * 0.25f),
            size = Size(size.width + sp * 2f, size.height + sp * 1.1f),
            cornerRadius = CornerRadius(crBase + sp, crBase + sp)
        )
        drawRoundRect(
            color = cMid,
            topLeft = Offset(-spMid, dy * 0.72f - spMid * 0.2f),
            size = Size(size.width + spMid * 2f, size.height + spMid * 0.9f),
            cornerRadius = CornerRadius(crBase + spMid, crBase + spMid)
        )
        drawRoundRect(
            color = cCore,
            topLeft = Offset(-spCore, dy * 0.48f),
            size = Size(size.width + spCore * 2f, size.height + spCore * 0.65f),
            cornerRadius = CornerRadius(crBase + spCore, crBase + spCore)
        )
    }
}

/**
 * Figma "06 Stack" soft card surface: diffused outer Drop Shadow + quiet dark fill + optional
 * Layer-Blur ambient accent glow + plush Inner Shadow (top cushion & bottom depth) + barely-there rim.
 */
fun Modifier.figmaSoftCardSurface(
    accentColor: Color = Color.Transparent,
    cornerRadius: Dp = 18.dp
): Modifier = this
    .figmaDropShadow(color = Color.Black, tintAlpha = 0.24f, cornerRadius = cornerRadius, offsetY = 6.dp, spread = 8.dp)
    .drawWithCache {
        val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
        val strokePx = 0.75.dp.toPx().coerceAtLeast(0.75f)
        val bodyBrush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF141824),
                0.55f to Color(0xFF10131D),
                1.00f to Color(0xFF0C0F17)
            )
        )
        val hasAccent = accentColor.alpha > 0.01f
        val accentOrb = if (hasAccent) {
            Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to accentColor.copy(alpha = 0.14f),
                    0.62f to accentColor.copy(alpha = 0.04f),
                    1.00f to Color.Transparent
                ),
                center = Offset(34.dp.toPx(), size.height * 0.5f),
                radius = (size.height * 1.45f).coerceAtLeast(1f)
            )
        } else null
        val innerTopCushion = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.075f),
                0.18f to Color.White.copy(alpha = 0.018f),
                0.30f to Color.Transparent
            ),
            startY = 0f,
            endY = size.height
        )
        val innerBotDepth = Brush.verticalGradient(
            colorStops = arrayOf(
                0.68f to Color.Transparent,
                1.00f to Color.Black.copy(alpha = 0.18f)
            ),
            startY = 0f,
            endY = size.height
        )
        val quietRim = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.14f),
                0.45f to Color.White.copy(alpha = 0.05f),
                1.00f to if (hasAccent) accentColor.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.035f)
            ),
            startY = 0f,
            endY = size.height
        )
        onDrawBehind {
            drawRoundRect(brush = bodyBrush, cornerRadius = cr)
            accentOrb?.let { drawRoundRect(brush = it, cornerRadius = cr) }
            drawRoundRect(brush = innerTopCushion, cornerRadius = cr)
            drawRoundRect(brush = innerBotDepth, cornerRadius = cr)
            drawRoundRect(
                brush = quietRim,
                topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(1f),
                    (size.height - strokePx).coerceAtLeast(1f)
                ),
                cornerRadius = cr,
                style = Stroke(width = strokePx)
            )
        }
    }

/**
 * Pure drawWithCache glossy obsidian capsule (Figma Stack #06: calm plush inner shadow +
 * diffused Layer-Blur neon aura behind the track cover + quiet 0.85dp specular rim).
 */
fun Modifier.glossyActiveTrackCapsule(
    accentColor: Color,
    cornerRadius: Dp = 14.dp
): Modifier = this.drawWithCache {
    val vivid = vividGlossColor(accentColor)
    val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
    val strokePx = 0.85.dp.toPx().coerceAtLeast(0.8f)
    val baseBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Color(0xEC0C121E),
            0.52f to Color(0xE0080C15),
            1.00f to Color(0xE4060911)
        )
    )
    val iconAuraBrush = Brush.radialGradient(
        colorStops = arrayOf(
            0.00f to vivid.copy(alpha = 0.28f),
            0.48f to vivid.copy(alpha = 0.09f),
            1.00f to Color.Transparent
        ),
        center = Offset(38.dp.toPx(), size.height * 0.5f),
        radius = (size.height * 1.75f).coerceAtLeast(1f)
    )
    val topInnerCushion = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Color.White.copy(alpha = 0.11f),
            0.24f to Color.White.copy(alpha = 0.024f),
            0.34f to Color.Transparent
        ),
        startY = 0f,
        endY = size.height
    )
    val botInnerDepth = Brush.verticalGradient(
        colorStops = arrayOf(
            0.70f to Color.Transparent,
            1.00f to Color.Black.copy(alpha = 0.20f)
        ),
        startY = 0f,
        endY = size.height
    )
    val rimBrush = Brush.linearGradient(
        colorStops = arrayOf(
            0.00f to Color.White.copy(alpha = 0.26f),
            0.34f to vivid.copy(alpha = 0.42f),
            0.76f to vivid.copy(alpha = 0.16f),
            1.00f to Color.White.copy(alpha = 0.10f)
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    onDrawBehind {
        drawRoundRect(brush = baseBrush, cornerRadius = cr)
        drawRoundRect(brush = iconAuraBrush, cornerRadius = cr)
        drawRoundRect(brush = topInnerCushion, cornerRadius = cr)
        drawRoundRect(brush = botInnerDepth, cornerRadius = cr)
        drawRoundRect(
            brush = rimBrush,
            topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
            size = Size(
                (size.width - strokePx).coerceAtLeast(1f),
                (size.height - strokePx).coerceAtLeast(1f)
            ),
            cornerRadius = cr,
            style = Stroke(width = strokePx)
        )
    }
}

/**
 * Minimalist active track card:
 * - Soft blurred album-art tint flowing quietly across the card (zero stepped shadow rings);
 * - Single subtle left accent aura + whisper-quiet top inner light + hairline 0.65dp rim.
 */
@Composable
fun ActiveTrackGlassContainer(
    coverUrl: String,
    accentColor: Color,
    isPlaying: Boolean,
    animate: Boolean = true,
    cornerRadius: Dp = 15.dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val smoothAccent = rememberSmoothAccent(accentColor, durationMs = 720)
    val vivid = remember(smoothAccent) { vividGlossColor(smoothAccent) }
    var coverBmp by remember(coverUrl) {
        mutableStateOf<ImageBitmap?>(YandexMusicApi.getCachedImage(coverUrl))
    }
    LaunchedEffect(coverUrl) {
        if (coverBmp == null && coverUrl.isNotBlank()) {
            coverBmp = YandexMusicApi.loadCoverImage(coverUrl).first
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier.clip(shape)
    ) {
        val safeBmp = coverBmp
        if (safeBmp != null) {
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(28.dp)
            } else Modifier
            Image(
                bitmap = safeBmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.28f
                        scaleY = 1.28f
                        alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.28f else 0.12f
                    }
                    .then(blurMod)
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                    val strokePx = 0.65.dp.toPx().coerceAtLeast(0.65f)

                    val veilBrush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xAA070A12),
                            0.55f to Color(0xC2060910),
                            1.00f to Color(0xCC060910)
                        )
                    )
                    val leftAura = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to vivid.copy(alpha = 0.18f),
                            0.34f to vivid.copy(alpha = 0.09f),
                            0.68f to vivid.copy(alpha = 0.03f),
                            1.00f to Color.Transparent
                        ),
                        center = Offset(38.dp.toPx(), h * 0.50f),
                        radius = (h * 1.55f).coerceAtLeast(1f)
                    )
                    val topLight = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.White.copy(alpha = 0.06f),
                            0.24f to Color.Transparent
                        ),
                        startY = 0f,
                        endY = h
                    )
                    val rimBrush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.00f to Color.White.copy(alpha = 0.15f),
                            0.32f to vivid.copy(alpha = 0.20f),
                            1.00f to Color.White.copy(alpha = 0.04f)
                        ),
                        start = Offset.Zero,
                        end = Offset(w, h)
                    )

                    onDrawBehind {
                        drawRoundRect(brush = veilBrush, cornerRadius = cr)
                        drawRoundRect(brush = leftAura, cornerRadius = cr)
                        drawRoundRect(brush = topLight, cornerRadius = cr)
                        drawRoundRect(
                            brush = rimBrush,
                            topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                            size = Size(
                                (w - strokePx).coerceAtLeast(1f),
                                (h - strokePx).coerceAtLeast(1f)
                            ),
                            cornerRadius = cr,
                            style = Stroke(width = strokePx)
                        )
                    }
                }
        )
        content()
    }
}

/**
 * Minimalist borderless equalizer overlay for active track cover icons:
 * crisp cover artwork with 3 free-floating glossy equalizer bars backed only by a soft invisible
 * radial shadow for contrast on bright white covers (zero box, zero border around the bars!).
 */
@Composable
fun GlossyActiveTrackCoverOverlay(
    size: Dp,
    cornerRadius: Dp,
    isPlaying: Boolean,
    accentColor: Color,
    animate: Boolean = true,
    modifier: Modifier = Modifier
) {
    val smoothAccent = rememberSmoothAccent(accentColor, durationMs = 720)
    val vivid = remember(smoothAccent) { vividGlossColor(smoothAccent) }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .drawWithCache {
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                val strokePx = 0.6.dp.toPx().coerceAtLeast(0.6f)
                val centerR = (this.size.minDimension * 0.44f).coerceAtLeast(1f)
                val barBacking = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0x70000000),
                        0.60f to Color(0x2A000000),
                        1.00f to Color.Transparent
                    ),
                    center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                    radius = centerR
                )
                val edgeHairline = Color.White.copy(alpha = 0.22f)
                onDrawBehind {
                    drawCircle(brush = barBacking, radius = centerR)
                    drawRoundRect(
                        color = edgeHairline,
                        topLeft = Offset(strokePx * 0.5f, strokePx * 0.5f),
                        size = Size(
                            (this.size.width - strokePx).coerceAtLeast(1f),
                            (this.size.height - strokePx).coerceAtLeast(1f)
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = strokePx)
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        LiveEqualizerBars(
            isPlaying = isPlaying,
            color = vivid,
            maxHeight = 15.dp,
            animate = animate
        )
    }
}

/**
 * Живой 3-полосный глянцевый неоновый эквалайзер для текущего играющего трека:
 * рисуется на одном Canvas прямо в фазе Draw (0 рекомпозиций и 0 вложенных Layout!).
 */
@Composable
fun LiveEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 16.dp,
    animate: Boolean = true
) {
    val vivid = remember(color) { vividGlossColor(color) }
    val tipHighlight = remember(vivid) {
        Color(
            red = (vivid.red * 0.45f + 0.55f).coerceIn(0f, 1f),
            green = (vivid.green * 0.45f + 0.55f).coerceIn(0f, 1f),
            blue = (vivid.blue * 0.45f + 0.55f).coerceIn(0f, 1f),
            alpha = 1f
        )
    }
    val barBrush = remember(vivid, tipHighlight) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to tipHighlight,
                0.35f to vivid,
                1.00f to vivid.copy(alpha = 0.88f)
            )
        )
    }
    val shouldAnimate = isPlaying && animate

    if (!shouldAnimate) {
        Canvas(modifier = modifier.size(width = 14.dp, height = maxHeight)) {
            val barW = 3.dp.toPx()
            val gap = 2.5.dp.toPx()
            val bloom = 1.1.dp.toPx()
            val cr = CornerRadius(barW * 0.5f, barW * 0.5f)
            val bloomCr = CornerRadius((barW + bloom * 2f) * 0.5f, (barW + bloom * 2f) * 0.5f)
            val glintH = 1.dp.toPx()
            for (i in 0..2) {
                val frac = when (i) {
                    0 -> 0.34f
                    1 -> 0.62f
                    else -> 0.44f
                }
                val h = size.height * frac
                val x = i * (barW + gap)
                val y = size.height - h
                drawRoundRect(
                    color = vivid.copy(alpha = 0.28f),
                    topLeft = Offset(x - bloom, (y - bloom).coerceAtLeast(0f)),
                    size = Size(barW + bloom * 2f, (h + bloom * 2f).coerceAtMost(size.height)),
                    cornerRadius = bloomCr
                )
                drawRoundRect(
                    brush = barBrush,
                    topLeft = Offset(x, y),
                    size = Size(barW, h),
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.72f),
                    topLeft = Offset(x + 0.3f, y + 0.2f),
                    size = Size((barW - 0.6f).coerceAtLeast(1f), glintH.coerceAtMost(h * 0.4f)),
                    cornerRadius = cr
                )
            }
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "eqBars")
    val b1 = transition.animateFloat(
        initialValue = 0.24f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq1"
    )
    val b2 = transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(tween(310, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq2"
    )
    val b3 = transition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq3"
    )

    Canvas(modifier = modifier.size(width = 14.dp, height = maxHeight)) {
        val barW = 3.dp.toPx()
        val gap = 2.5.dp.toPx()
        val bloom = 1.2.dp.toPx()
        val cr = CornerRadius(barW * 0.5f, barW * 0.5f)
        val bloomCr = CornerRadius((barW + bloom * 2f) * 0.5f, (barW + bloom * 2f) * 0.5f)
        val glintH = 1.dp.toPx()
        for (i in 0..2) {
            val rawVal = when (i) {
                0 -> b1.value
                1 -> b2.value
                else -> b3.value
            }
            val h = (size.height * rawVal.coerceIn(0.22f, 1f))
            val x = i * (barW + gap)
            val y = size.height - h
            drawRoundRect(
                color = vivid.copy(alpha = 0.32f),
                topLeft = Offset(x - bloom, (y - bloom).coerceAtLeast(0f)),
                size = Size(barW + bloom * 2f, (h + bloom * 2f).coerceAtMost(size.height)),
                cornerRadius = bloomCr
            )
            drawRoundRect(
                brush = barBrush,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = cr
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.82f),
                topLeft = Offset(x + 0.3f, y + 0.2f),
                size = Size((barW - 0.6f).coerceAtLeast(1f), glintH.coerceAtMost(h * 0.4f)),
                cornerRadius = cr
            )
        }
    }
}

/**
 * Анимированные точки проигрыша в стиле Яндекс Музыки.
 */
@Composable
fun YandexInstrumentalDots(
    isActive: Boolean,
    accentColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    if (!isActive) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.28f))
                )
            }
        }
        return
    }
    val inf = rememberInfiniteTransition(label = "yandexInstrDots")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "yandexInstrPhase"
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 3) {
            val dist = kotlin.math.abs(phase - (i + 0.5f)).let { d -> kotlin.math.min(d, 3f - d) }
            val bump = (1f - (dist / 0.9f)).coerceIn(0f, 1f)
            val dotScale = 0.85f + bump * 0.40f
            val dotAlpha = 0.34f + bump * 0.66f
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                        alpha = dotAlpha
                    }
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }
    }
}

@Composable
fun SmoothKaraokeLine(
    text: String,
    isActive: Boolean,
    isPast: Boolean,
    activeColor: Color = Color.White,
    baseFontSize: TextUnit = 16.sp,
    enabled: Boolean,
    translatedText: String? = null,
    isInstrumental: Boolean = false,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.035f else 1.0f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 320f),
        label = "lyricScale"
    )
    val color by animateColorAsState(
        targetValue = when {
            isActive -> activeColor
            isPast -> Color(0x48FFFFFF)
            else -> Color(0x96FFFFFF)
        },
        animationSpec = tween(durationMillis = 300, easing = VelvetOpenEase),
        label = "lyricColor"
    )

    if (isInstrumental) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            YandexInstrumentalDots(
                isActive = isActive,
                accentColor = activeColor
            )
        }
        return
    }

    val showSub = !translatedText.isNullOrBlank() && !translatedText.equals(text, ignoreCase = true)

    val mod = Modifier
        .fillMaxWidth()
        .padding(end = 18.dp)
        .graphicsLayer {
            transformOrigin = TransformOrigin(0f, 0.5f)
            scaleX = scale
            scaleY = scale
        }
        .clip(RoundedCornerShape(8.dp))
        .clickable(enabled = enabled, onClick = onClick)

    if (showSub) {
        val subColor by animateColorAsState(
            targetValue = when {
                isActive -> Color(0xD89CEEFF)
                isPast -> Color(0x46B8C8DF)
                else -> Color(0x72C2D2E8)
            },
            animationSpec = tween(durationMillis = 300, easing = VelvetOpenEase),
            label = "lyricSubColor"
        )
        Column(modifier = mod) {
            Text(
                text = text,
                color = color,
                fontSize = baseFontSize,
                lineHeight = baseFontSize * 1.32f,
                letterSpacing = (-0.2).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = translatedText.orEmpty(),
                color = subColor,
                fontSize = baseFontSize * 0.74f,
                lineHeight = baseFontSize * 1.08f,
                fontWeight = FontWeight.Medium
            )
        }
    } else {
        Text(
            text = text,
            color = color,
            fontSize = baseFontSize,
            lineHeight = baseFontSize * 1.34f,
            letterSpacing = (-0.2).sp,
            fontWeight = FontWeight.Bold,
            modifier = mod
        )
    }
}
