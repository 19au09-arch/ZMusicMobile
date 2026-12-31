package com.zmusic.mobile.ui

import android.content.Context
import android.graphics.Bitmap as AndroidBitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.RadialGradient as AndroidRadialGradient
import android.graphics.Shader as AndroidShader
import android.graphics.SweepGradient as AndroidSweepGradient
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zmusic.mobile.model.ZVisualTheme
import com.zmusic.mobile.network.YandexMusicApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object YandexColors {
    val Yellow = Color(0xFFFFDB00)
    val YellowSoft = Color(0xFFFFE14D)
    val OledBlack = Color(0xFF000000)
    val DeepCharcoal = Color(0xFF09090D)
    val SurfaceDark = Color(0xFF141418)
    val CardActive = Color(0xFF1A1A20)
    val PlayerNavyTop = Color(0xFF10182E)
    val PlayerNavyBottom = Color(0xFF090D1A)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF8C92A4)
    val CoralHeart = Color(0xFFFF4B3E)
    val WarmTerracotta = Color(0xFFB83A1E)
    val WarmWine = Color(0xFF6B1E45)
    val GreenCheck = Color(0xFF34D399)
    val NavInactive = Color(0xFF8E909A)
}

fun contentColorOnAccent(accent: Color): Color {
    val lum = 0.299f * accent.red + 0.587f * accent.green + 0.114f * accent.blue
    return if (lum > 0.52f) Color.Black else Color.White
}

fun formatTimeMs(ms: Long): String {
    val totalSec = max(0L, ms / 1000L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}

fun blendDark(base: Color, tint: Color, amount: Float): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = base.red * (1f - t) + tint.red * t,
        green = base.green * (1f - t) + tint.green * t,
        blue = base.blue * (1f - t) + tint.blue * t,
        alpha = 1f
    )
}

internal fun shiftHueWarmComplement(src: Color): Color {
    val r = (src.red * 0.72f + src.blue * 0.36f + 0.14f).coerceIn(0.10f, 0.96f)
    val g = (src.green * 0.58f + src.red * 0.16f + 0.04f).coerceIn(0.05f, 0.78f)
    val b = (src.blue * 0.62f + src.green * 0.24f + 0.10f).coerceIn(0.08f, 0.92f)
    return Color(r, g, b, 1f)
}

fun themePreviewColors(theme: ZVisualTheme, auraColor: Color): List<Color> = when (theme) {
    ZVisualTheme.YANDEX_AURA -> listOf(
        blendDark(Color(0xFF286088), auraColor, 0.58f),
        blendDark(Color(0xFF42D6F0), auraColor, 0.45f),
        Color(0xFF102032)
    )
    ZVisualTheme.VINYL_SUNSET -> listOf(Color(0xFF2C1115), Color(0xFFFF9A44), Color(0xFF12080B))
    ZVisualTheme.LIQUID_CHROME -> listOf(Color(0xFF100E20), Color(0xFFE9D5FF), Color(0xFF7DD3FC))
    ZVisualTheme.CYBERPUNK -> listOf(Color(0xFF061120), Color(0xFF00F0FF), Color(0xFFFF2A85))
    ZVisualTheme.ARTHAS_SECRET -> listOf(Color(0xFF04142E), Color(0xFF1EC4FF), Color(0xFF8CF8FF))
    ZVisualTheme.BLACK_HOLE -> listOf(Color(0xFF050816), Color(0xFF7CB8FF), Color(0xFF03040A))
    ZVisualTheme.OLED_BLACK -> listOf(Color(0xFF151822), Color(0xFF050507), Color.Black)
}

fun playerGradientForTheme(theme: ZVisualTheme, auraColor: Color): Pair<Color, Color> = when (theme) {
    ZVisualTheme.OLED_BLACK -> Color(0xFF060609) to Color(0xFF000000)
    ZVisualTheme.CYBERPUNK -> Color(0xFF061120) to Color(0xFF02040A)
    ZVisualTheme.ARTHAS_SECRET -> Color(0xFF051836) to Color(0xFF020714)
    ZVisualTheme.BLACK_HOLE -> Color(0xFF060916) to Color(0xFF020308)
    ZVisualTheme.VINYL_SUNSET ->
        blendDark(Color(0xFF2A1214), auraColor, 0.22f) to Color(0xFF080406)
    ZVisualTheme.LIQUID_CHROME -> Color(0xFF121022) to Color(0xFF05050B)
    ZVisualTheme.YANDEX_AURA ->
        blendDark(Color(0xFF1D3E5C), auraColor, 0.52f) to
            blendDark(Color(0xFF0A1624), auraColor, 0.22f)
}

private fun hash01(seed: Int): Float {
    var x = seed * 747796405 - 1403630843
    x = ((x ushr ((x ushr 28) + 4)) xor x) * 277803737
    x = (x ushr 22) xor x
    return ((x and 0x00FFFFFF).toFloat()) / 0x01000000.toFloat()
}

private fun smoothStep01(edge0: Float, edge1: Float, x: Float): Float {
    val denom = edge1 - edge0
    if (abs(denom) < 1e-6f) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / denom).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Предрендерит идеально гладкую, мягкую, НЕ ребристую текстуру газово-плазменного вихря
 * один раз в drawWithCache с помощью квадратичных кривых Безье (quadTo) и настоящего BlurMaskFilter!
 * На каждом кадре рисуется всего 1-2 повернутых текстуры на GPU (< 0.1 мс/кадр, 120/144 FPS).
 *
 * @param layerKind 0 = глубокое туманное облако вихря; 1 = яркие скоростные струи и гребни; 2 = пламя душ ARTHAS_SECRET.
 */
private fun buildBlurredVortexBitmap(texSize: Int = 400, layerKind: Int = 0): ImageBitmap {
    val bmp = AndroidBitmap.createBitmap(texSize, texSize, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = texSize * 0.5f
    val cy = texSize * 0.5f
    val maxR = texSize * 0.47f
    val minR = texSize * 0.085f

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    fun buildSmoothSpiralAndroidPath(
        baseAng: Float,
        r0: Float,
        r1: Float,
        wrapRad: Float,
        cwDir: Float = -1f,
        steps: Int = 36
    ): AndroidPath {
        val xs = FloatArray(steps + 1)
        val ys = FloatArray(steps + 1)
        for (s in 0..steps) {
            val t = s.toFloat() / steps.toFloat()
            val r = lerpF(r0, r1, t.pow(1.08f))
            val ang = baseAng + cwDir * (1f - t).pow(0.82f) * wrapRad
            xs[s] = cx + cos(ang) * r
            ys[s] = cy + sin(ang) * r
        }
        return AndroidPath().apply {
            moveTo(xs[0], ys[0])
            for (i in 1 until steps) {
                val mx = (xs[i] + xs[i + 1]) * 0.5f
                val my = (ys[i] + ys[i + 1]) * 0.5f
                quadTo(xs[i], ys[i], mx, my)
            }
            lineTo(xs[steps], ys[steps])
        }
    }

    fun buildChromeIceRibbon(baseRadius: Float, lobes: Int, amp: Float, phaseShift: Float): AndroidPath {
        val path = AndroidPath()
        val steps = 144
        for (s in 0..steps) {
            val a = (s.toFloat() / steps.toFloat()) * (2f * PI.toFloat())
            val w1 = sin(a * lobes + phaseShift) * amp
            val w2 = cos(a * (lobes + 2) - phaseShift * 0.8f) * (amp * 0.48f)
            val r = baseRadius * (1f + w1 + w2)
            val x = cx + cos(a) * r
            val y = cy + sin(a) * r
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    val frostChromeShader = AndroidSweepGradient(
        cx, cy,
        intArrayOf(
            0xFFF0FAFF.toInt(),
            0xFF38E8FF.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF2563EB.toInt(),
            0xFF7DD3FC.toInt(),
            0xFFFFFFFF.toInt(),
            0xFFF0FAFF.toInt()
        ),
        floatArrayOf(0f, 0.17f, 0.33f, 0.50f, 0.68f, 0.85f, 1f)
    )

    val frostCycloneShader = AndroidSweepGradient(
        cx, cy,
        intArrayOf(
            0xFF0B4EC9.toInt(),
            0xFF18A8FF.toInt(),
            0xFF5EEFFF.toInt(),
            0xFFE4FEFF.toInt(),
            0xFF1478EE.toInt(),
            0xFF4EE4FF.toInt(),
            0xFF0B4EC9.toInt()
        ),
        floatArrayOf(0f, 0.16f, 0.34f, 0.50f, 0.68f, 0.85f, 1f)
    )

    when (layerKind) {
        0 -> {
            // Хромированный ледяной вихрь Артаса (слой 0): скульптурное ледяное кольцо жидкого хрома + 10 зеркальных спиральных клинков
            val ringOuter = buildChromeIceRibbon(texSize * 0.355f, lobes = 3, amp = 0.115f, phaseShift = 0.25f)
            paint.shader = frostChromeShader
            paint.strokeWidth = texSize * 0.056f
            paint.alpha = 115
            paint.maskFilter = BlurMaskFilter(texSize * 0.044f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(ringOuter, paint)

            paint.strokeWidth = texSize * 0.022f
            paint.alpha = 220
            paint.maskFilter = BlurMaskFilter(texSize * 0.009f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(ringOuter, paint)

            paint.shader = null
            paint.color = 0xF5FFFFFF.toInt()
            paint.strokeWidth = (texSize * 0.0062f).coerceAtLeast(1.8f)
            paint.maskFilter = BlurMaskFilter(texSize * 0.0028f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(ringOuter, paint)

            val arms = 10
            for (i in 0 until arms) {
                val baseA = (2.0 * PI * i / arms).toFloat()
                val sp = buildSmoothSpiralAndroidPath(baseA, minR * 0.95f, maxR, 4.9f, steps = 42)
                paint.shader = frostChromeShader
                paint.strokeWidth = texSize * 0.028f
                paint.alpha = 128
                paint.maskFilter = BlurMaskFilter(texSize * 0.022f, BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(sp, paint)

                paint.shader = null
                paint.color = 0xE6E0F8FF.toInt()
                paint.strokeWidth = texSize * 0.0048f
                paint.maskFilter = BlurMaskFilter(texSize * 0.0032f, BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(sp, paint)
            }
        }
        1 -> {
            // Хромированный ледяной вихрь Артаса (слой 1 — быстрый внутренний): острое зеркальное кольцо Фростморна + скоростные ледяные лезвия
            val ringInner = buildChromeIceRibbon(texSize * 0.285f, lobes = 4, amp = 0.125f, phaseShift = 1.35f)
            paint.shader = frostChromeShader
            paint.strokeWidth = texSize * 0.019f
            paint.alpha = 210
            paint.maskFilter = BlurMaskFilter(texSize * 0.008f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(ringInner, paint)

            paint.shader = null
            paint.color = 0xFAFFFFFF.toInt()
            paint.strokeWidth = (texSize * 0.0058f).coerceAtLeast(1.7f)
            paint.maskFilter = BlurMaskFilter(texSize * 0.0025f, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(ringInner, paint)

            val arms = 14
            for (i in 0 until arms) {
                val seed = hash01(i * 29 + 7)
                val baseA = (2.0 * PI * i / arms).toFloat() + seed * 0.16f
                val sp = buildSmoothSpiralAndroidPath(baseA, minR * 0.85f, maxR * (0.82f + 0.16f * seed), 5.4f, steps = 42)
                paint.shader = frostChromeShader
                paint.strokeWidth = texSize * 0.014f
                paint.alpha = 165
                paint.maskFilter = BlurMaskFilter(texSize * 0.010f, BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(sp, paint)

                paint.shader = null
                paint.color = 0xF2FFFFFF.toInt()
                paint.strokeWidth = (texSize * 0.0042f).coerceAtLeast(1.4f)
                paint.maskFilter = BlurMaskFilter(texSize * 0.0024f, BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(sp, paint)
            }
        }
        2, 3 -> {
            // «⚔ Вихрь Скорби • Секрет» — 1:1 порт DrawTaperedTornadoArm + SampleVortexPalette из PC WaveStyle_Pulsar.cpp:
            // объёмные полупрозрачные конусные рукава с тёмными ложбинами теней (#020716), без неоновых проволок!
            fun sampleVortexPaletteArgb(tRaw: Float, alphaRaw: Int): Int {
                val t = tRaw.coerceIn(0f, 1f)
                val a = alphaRaw.coerceIn(0, 255)
                val r: Float
                val g: Float
                val b: Float
                when {
                    t < 0.24f -> {
                        val k = t / 0.24f
                        r = lerpF(245f, 34f, k)
                        g = lerpF(253f, 226f, k)
                        b = lerpF(255f, 248f, k)
                    }
                    t < 0.62f -> {
                        val k = (t - 0.24f) / 0.38f
                        r = lerpF(34f, 18f, k)
                        g = lerpF(226f, 112f, k)
                        b = lerpF(248f, 226f, k)
                    }
                    else -> {
                        val k = (t - 0.62f) / 0.38f
                        r = lerpF(18f, 8f, k)
                        g = lerpF(112f, 24f, k)
                        b = lerpF(226f, 78f, k)
                    }
                }
                return android.graphics.Color.argb(a, r.roundToInt().coerceIn(0, 255), g.roundToInt().coerceIn(0, 255), b.roundToInt().coerceIn(0, 255))
            }

            val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.FILL
            }
            val crestPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.ROUND
                strokeJoin = AndroidPaint.Join.ROUND
                strokeWidth = (texSize * 0.0032f).coerceAtLeast(1.1f)
                maskFilter = BlurMaskFilter((texSize * 0.0018f).coerceAtLeast(0.8f), BlurMaskFilter.Blur.NORMAL)
            }
            val quadPath = AndroidPath()

            val shadowBlur = BlurMaskFilter((texSize * 0.018f).coerceAtLeast(2f), BlurMaskFilter.Blur.NORMAL)
            val bloomBlur = BlurMaskFilter((texSize * 0.024f).coerceAtLeast(2.5f), BlurMaskFilter.Blur.NORMAL)
            val mistBlur = BlurMaskFilter((texSize * 0.011f).coerceAtLeast(1.5f), BlurMaskFilter.Blur.NORMAL)
            val bodyBlur = BlurMaskFilter((texSize * 0.0045f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)

            fun drawTaperedTornadoArm(
                baseAng: Float,
                r0: Float,
                r1: Float,
                wrapRad: Float,
                maxHalfWidth: Float,
                alphaScale: Float,
                wobbleAmp: Float,
                wobbleFreq: Float,
                wobblePhase: Float,
                steps: Int = 44
            ) {
                val xs = FloatArray(steps + 1)
                val ys = FloatArray(steps + 1)
                val nxs = FloatArray(steps + 1)
                val nys = FloatArray(steps + 1)
                val hws = FloatArray(steps + 1)

                for (s in 0..steps) {
                    val t = s.toFloat() / steps.toFloat()
                    val persp = 1f / (1f + 0.55f * (1f - t).pow(1.55f))
                    val wobble = sin(t * wobbleFreq * PI.toFloat() + wobblePhase) * wobbleAmp * sin(t * PI.toFloat())
                    val r = lerpF(r0, r1, t.pow(1.06f)) * (1f + wobble * 0.25f)
                    val ang = baseAng - (1f - t).pow(0.84f) * wrapRad + wobble
                    xs[s] = cx + cos(ang) * r
                    ys[s] = cy + sin(ang) * r

                    val shape = sin(t.pow(0.70f) * PI.toFloat()).coerceAtLeast(0f)
                    val taper = shape.pow(0.76f)
                    hws[s] = maxHalfWidth * taper * (0.42f + 0.58f * persp)
                }

                for (s in 0..steps) {
                    val i0 = (s - 1).coerceAtLeast(0)
                    val i1 = (s + 1).coerceAtMost(steps)
                    val dx = xs[i1] - xs[i0]
                    val dy = ys[i1] - ys[i0]
                    val len = hypot(dx, dy).coerceAtLeast(0.001f)
                    // Нормаль направленная наружу от касательной
                    nxs[s] = -dy / len
                    nys[s] = dx / len
                }

                fun drawRibbonPass(
                    offsetLeftMul: Float,
                    offsetRightMul: Float,
                    blur: BlurMaskFilter,
                    stops: FloatArray,
                    colors: IntArray
                ) {
                    val rMax = maxOf(r0 + 1f, r1)
                    fillPaint.maskFilter = blur
                    fillPaint.color = android.graphics.Color.WHITE
                    fillPaint.shader = android.graphics.RadialGradient(
                        cx,
                        cy,
                        rMax,
                        colors,
                        stops,
                        android.graphics.Shader.TileMode.CLAMP
                    )
                    quadPath.reset()
                    var started = false
                    for (s in 0..steps) {
                        val hw = hws[s]
                        val lx = xs[s] + nxs[s] * (hw * offsetLeftMul)
                        val ly = ys[s] + nys[s] * (hw * offsetLeftMul)
                        if (!started) {
                            quadPath.moveTo(lx, ly)
                            started = true
                        } else {
                            quadPath.lineTo(lx, ly)
                        }
                    }
                    for (s in steps downTo 0) {
                        val hw = hws[s]
                        val rx = xs[s] + nxs[s] * (hw * offsetRightMul)
                        val ry = ys[s] + nys[s] * (hw * offsetRightMul)
                        quadPath.lineTo(rx, ry)
                    }
                    quadPath.close()
                    canvas.drawPath(quadPath, fillPaint)
                    fillPaint.shader = null
                }

                val rMax = maxOf(r0 + 1f, r1)
                val rStart = (r0 / rMax).coerceIn(0f, 0.72f)
                val rFadeIn = lerpF(rStart, 1f, 0.14f)
                val rMid = lerpF(rStart, 1f, 0.50f)
                val rFadeOut = lerpF(rStart, 1f, 0.84f)
                val stopArr = floatArrayOf(rStart, rFadeIn, rMid, rFadeOut, 1f)

                // 1. Тёмная ложбина тени (#020716) — непрерывный гладкий шлейф без швов
                val shadowPeakA = (88f * alphaScale).roundToInt().coerceIn(0, 255)
                drawRibbonPass(
                    offsetLeftMul = 0.85f,
                    offsetRightMul = 2.85f,
                    blur = shadowBlur,
                    stops = stopArr,
                    colors = intArrayOf(
                        android.graphics.Color.argb(0, 2, 7, 22),
                        android.graphics.Color.argb((shadowPeakA * 0.70f).roundToInt(), 2, 7, 22),
                        android.graphics.Color.argb(shadowPeakA, 2, 7, 22),
                        android.graphics.Color.argb((shadowPeakA * 0.55f).roundToInt(), 2, 7, 22),
                        android.graphics.Color.argb(0, 2, 7, 22)
                    )
                )

                // 2. Мягкое широкое сияние (Wide Bloom)
                drawRibbonPass(
                    offsetLeftMul = -3.1f,
                    offsetRightMul = 3.1f,
                    blur = bloomBlur,
                    stops = stopArr,
                    colors = intArrayOf(
                        sampleVortexPaletteArgb(0.45f, 0),
                        sampleVortexPaletteArgb(0.52f, (26f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.68f, (34f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.84f, (20f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.95f, 0)
                    )
                )

                // 3. Полупрозрачная внешняя дымка (Outer Mist)
                drawRibbonPass(
                    offsetLeftMul = -2.05f,
                    offsetRightMul = 2.05f,
                    blur = mistBlur,
                    stops = stopArr,
                    colors = intArrayOf(
                        sampleVortexPaletteArgb(0.32f, 0),
                        sampleVortexPaletteArgb(0.42f, (58f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.62f, (76f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.82f, (42f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.96f, 0)
                    )
                )

                // 4. Шелковистое полупрозрачное тело рукава (Core Body)
                drawRibbonPass(
                    offsetLeftMul = -1.0f,
                    offsetRightMul = 1.0f,
                    blur = bodyBlur,
                    stops = stopArr,
                    colors = intArrayOf(
                        sampleVortexPaletteArgb(0.08f, 0),
                        sampleVortexPaletteArgb(0.22f, (118f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.44f, (142f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.68f, (88f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.84f, 0)
                    )
                )

                // 5. Единый непрерывный гребень без сегментных стыков
                quadPath.reset()
                quadPath.moveTo(xs[0], ys[0])
                for (s in 1..steps) {
                    quadPath.lineTo(xs[s], ys[s])
                }
                crestPaint.color = android.graphics.Color.WHITE
                crestPaint.shader = android.graphics.RadialGradient(
                    cx,
                    cy,
                    rMax,
                    intArrayOf(
                        sampleVortexPaletteArgb(0.0f, 0),
                        sampleVortexPaletteArgb(0.14f, (152f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.36f, (172f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.60f, (92f * alphaScale).roundToInt()),
                        sampleVortexPaletteArgb(0.78f, 0)
                    ),
                    stopArr,
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawPath(quadPath, crestPaint)
                crestPaint.shader = null
            }

            if (layerKind == 2) {
                // Слой 2: глубокие облака турбулентности (8) + широкие скульптурные внешние рукава (10)
                val deepArms = 8
                for (i in 0 until deepArms) {
                    val seed = hash01(i * 19 + 3)
                    val baseA = (2.0 * PI * i / deepArms).toFloat() + seed * 0.28f
                    drawTaperedTornadoArm(
                        baseAng = baseA,
                        r0 = minR * 0.90f,
                        r1 = maxR * 1.02f,
                        wrapRad = 3.7f,
                        maxHalfWidth = texSize * (0.044f + 0.006f * seed),
                        alphaScale = 0.62f,
                        wobbleAmp = 0.08f,
                        wobbleFreq = 2.0f,
                        wobblePhase = seed * 6.28f,
                        steps = 44
                    )
                }
                val outerArms = 10
                for (i in 0 until outerArms) {
                    val seed = hash01(i * 31 + 5)
                    val baseA = (2.0 * PI * i / outerArms).toFloat() + seed * 0.18f
                    drawTaperedTornadoArm(
                        baseAng = baseA,
                        r0 = minR * 0.78f,
                        r1 = maxR * (0.94f + 0.06f * seed),
                        wrapRad = 4.5f,
                        maxHalfWidth = texSize * (0.032f + 0.005f * seed),
                        alphaScale = 0.80f,
                        wobbleAmp = 0.065f,
                        wobbleFreq = 2.6f,
                        wobblePhase = seed * 6.28f + 1.1f,
                        steps = 44
                    )
                }
            } else {
                // Слой 3: основные светоносные рукава (12) + деликатные внутренние вуали (10)
                val mainArms = 12
                for (i in 0 until mainArms) {
                    val seed = hash01(i * 41 + 9)
                    val baseA = (2.0 * PI * i / mainArms).toFloat() + seed * 0.20f
                    drawTaperedTornadoArm(
                        baseAng = baseA,
                        r0 = minR * 0.68f,
                        r1 = maxR * (0.86f + 0.12f * seed),
                        wrapRad = 5.1f,
                        maxHalfWidth = texSize * (0.020f + 0.005f * seed),
                        alphaScale = 0.88f,
                        wobbleAmp = 0.055f,
                        wobbleFreq = 3.0f,
                        wobblePhase = seed * 6.28f + 0.4f,
                        steps = 44
                    )
                }
                val wisps = 10
                for (i in 0 until wisps) {
                    val seed = hash01(i * 53 + 17)
                    val baseA = (2.0 * PI * i / wisps).toFloat() + seed * 0.30f
                    drawTaperedTornadoArm(
                        baseAng = baseA,
                        r0 = minR * 0.64f,
                        r1 = maxR * (0.68f + 0.22f * seed),
                        wrapRad = 5.6f,
                        maxHalfWidth = texSize * (0.010f + 0.003f * seed),
                        alphaScale = 0.66f,
                        wobbleAmp = 0.075f,
                        wobbleFreq = 3.4f,
                        wobblePhase = seed * 6.28f + 2.2f,
                        steps = 44
                    )
                }
            }
        }
    }

    // Мягкая радиальная альфа-маска (плавно растворяет внутреннее отверстие под обложкой и внешние края текстуры)
    val maskPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader = AndroidRadialGradient(
            cx,
            cy,
            texSize * 0.50f,
            intArrayOf(
                android.graphics.Color.argb(20, 0, 0, 0),
                android.graphics.Color.argb(195, 0, 0, 0),
                android.graphics.Color.argb(255, 0, 0, 0),
                android.graphics.Color.argb(180, 0, 0, 0),
                android.graphics.Color.argb(0, 0, 0, 0)
            ),
            floatArrayOf(0.04f, 0.16f, 0.48f, 0.80f, 0.99f),
            AndroidShader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, texSize.toFloat(), texSize.toFloat(), maskPaint)
    return bmp.asImageBitmap()
}

/**
 * Предрендерит текстуру гравитационного линзирования Гаргантюа (порт `WaveStyle_Space.cpp` с ПК!):
 * верхний и нижний гравитационные нимбы, чёрная тень горизонта событий, ослепительное фотонное кольцо
 * и наклонённый S-образный релятивистский аккреционный диск, проходящий ПЕРЕД чёрной дырой.
 */
private fun buildGargantuaBitmap(texSize: Int = 440): ImageBitmap {
    val bmp = AndroidBitmap.createBitmap(texSize, texSize, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = texSize * 0.5f
    val cy = texSize * 0.5f
    val rHole = texSize * 0.168f
    val rollRad = -0.235f
    val csD = cos(rollRad)
    val snD = sin(rollRad)
    val diskAspect = 0.185f

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)

    fun rotX(lx: Float, ly: Float): Float = cx + (lx * csD - ly * snD)
    fun rotY(lx: Float, ly: Float): Float = cy + (lx * snD + ly * csD)

    // 0. Мягкое сапфирово-фиолетовое космическое гало
    paint.style = AndroidPaint.Style.FILL
    paint.shader = AndroidRadialGradient(
        cx, cy, rHole * 2.85f,
        intArrayOf(
            android.graphics.Color.argb(110, 145, 195, 255),
            android.graphics.Color.argb(68, 126, 118, 245),
            android.graphics.Color.argb(26, 98, 66, 195),
            android.graphics.Color.argb(0, 10, 12, 28)
        ),
        floatArrayOf(0.32f, 0.54f, 0.78f, 1.0f),
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawCircle(cx, cy, rHole * 2.85f, paint)
    paint.shader = null

    fun plasmaColor(u: Float, alpha: Int): Int {
        val t = u.coerceIn(0f, 1f)
        val r: Float
        val g: Float
        val b: Float
        when {
            t < 0.16f -> {
                val k = smoothStep01(0f, 0.16f, t)
                r = lerpF(1.00f, 0.74f, k)
                g = lerpF(0.99f, 0.90f, k)
                b = 1.00f
            }
            t < 0.48f -> {
                val k = smoothStep01(0.16f, 0.48f, t)
                r = lerpF(0.74f, 0.54f, k)
                g = lerpF(0.90f, 0.72f, k)
                b = 1.00f
            }
            t < 0.78f -> {
                val k = smoothStep01(0.48f, 0.78f, t)
                r = lerpF(0.54f, 0.82f, k)
                g = lerpF(0.72f, 0.56f, k)
                b = 1.00f
            }
            else -> {
                val k = smoothStep01(0.78f, 1.0f, t)
                r = lerpF(0.82f, 0.96f, k)
                g = lerpF(0.56f, 0.64f, k)
                b = lerpF(0.98f, 0.66f, k)
            }
        }
        return android.graphics.Color.argb(
            alpha.coerceIn(0, 255),
            (r * 255f).roundToInt().coerceIn(0, 255),
            (g * 255f).roundToInt().coerceIn(0, 255),
            (b * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    paint.style = AndroidPaint.Style.STROKE
    paint.strokeCap = AndroidPaint.Cap.ROUND
    paint.strokeJoin = AndroidPaint.Join.ROUND

    // 1. Верхний и нижний гравитационно-линзированные купола (как EvalTopCircularArchPos / EvalBottomCircularArchPos)
    val bandCount = 15
    val segs = 64
    for (bIdx in bandCount downTo 0) {
        val u = bIdx.toFloat() / bandCount.toFloat()
        val env = smoothStep01(0f, 0.08f, u) * (1f - u).pow(1.22f)
        val strokeW = texSize * (0.012f + 0.024f * u)
        paint.strokeWidth = strokeW
        paint.maskFilter = BlurMaskFilter(texSize * (0.008f + 0.018f * u), BlurMaskFilter.Blur.NORMAL)

        // Верхняя линзированная дуга
        val topPath = AndroidPath()
        for (s in 0..segs) {
            val phi = (-PI * 1.08 + (PI * 1.16) * (s.toFloat() / segs)).toFloat()
            val cs = cos(phi)
            val sn = sin(phi)
            val upFactor = (-sn).coerceIn(0f, 1f)
            val smoothUp = upFactor * upFactor * (3f - 2f * upFactor)
            val rCircle = rHole * (1.03f + u.pow(0.95f) * 0.74f)
            val rDisk = rHole * (1.03f + u.pow(1.12f) * 2.55f)
            val lx = cs * lerpF(rDisk, rCircle, smoothUp * 0.90f)
            val ly = lerpF(sn * rDisk * diskAspect, sn * rCircle, smoothUp)
            val px = rotX(lx, ly)
            val py = rotY(lx, ly)
            if (s == 0) topPath.moveTo(px, py) else topPath.lineTo(px, py)
        }
        paint.color = plasmaColor(u, ((38f + 168f * env)).roundToInt())
        canvas.drawPath(topPath, paint)

        // Нижняя линзированная дуга
        val botPath = AndroidPath()
        for (s in 0..segs) {
            val phi = (PI * 0.06 + (PI * 0.88) * (s.toFloat() / segs)).toFloat()
            val cs = cos(phi)
            val sn = sin(phi)
            val rArch = rHole * (1.03f + u.pow(0.94f) * 0.54f)
            val flareX = 1.01f + 0.04f * u * cs * cs
            val px = rotX(cs * rArch * flareX, sn * rArch)
            val py = rotY(cs * rArch * flareX, sn * rArch)
            if (s == 0) botPath.moveTo(px, py) else botPath.lineTo(px, py)
        }
        paint.color = plasmaColor(u, ((32f + 148f * env)).roundToInt())
        canvas.drawPath(botPath, paint)
    }

    // 2. Абсолютно чёрная сфера горизонта событий + ослепительное фотонное кольцо
    paint.maskFilter = null
    paint.style = AndroidPaint.Style.FILL
    paint.color = android.graphics.Color.rgb(1, 2, 5)
    canvas.drawCircle(cx, cy, rHole * 0.995f, paint)

    paint.style = AndroidPaint.Style.STROKE
    paint.color = android.graphics.Color.argb(175, 130, 205, 255)
    paint.strokeWidth = texSize * 0.018f
    paint.maskFilter = BlurMaskFilter(texSize * 0.015f, BlurMaskFilter.Blur.NORMAL)
    canvas.drawCircle(cx, cy, rHole * 1.02f, paint)

    paint.color = android.graphics.Color.argb(242, 246, 252, 255)
    paint.strokeWidth = texSize * 0.0055f
    paint.maskFilter = BlurMaskFilter(texSize * 0.003f, BlurMaskFilter.Blur.NORMAL)
    canvas.drawCircle(cx, cy, rHole * 1.005f, paint)

    // 3. Передний экваториальный аккреционный диск с гравитационным сжатием (проходит ПЕРЕД чёрной дырой!)
    for (bIdx in bandCount downTo 0) {
        val u = bIdx.toFloat() / bandCount.toFloat()
        val env = smoothStep01(0f, 0.06f, u) * (1f - u).pow(1.18f)
        paint.strokeWidth = texSize * (0.010f + 0.022f * u)
        paint.maskFilter = BlurMaskFilter(texSize * (0.006f + 0.016f * u), BlurMaskFilter.Blur.NORMAL)

        val frontPath = AndroidPath()
        for (s in 0..segs) {
            val phi = (-0.24 + (PI + 0.48) * (s.toFloat() / segs)).toFloat()
            val cs = cos(phi)
            val sn = sin(phi)
            val rFlat = rHole * (1.025f + u.pow(1.12f) * 2.68f)
            val xEq = cs * rFlat
            val pinchX = xEq / (rHole * 1.28f)
            val gravPinch = 1f - 0.12f * kotlin.math.exp(-pinchX * pinchX) * (1f - u * 0.45f)
            val coneFlare = 1f + 0.14f * u * smoothStep01(0f, 0.85f, sn)
            val yEq = sn * rFlat * diskAspect * gravPinch * coneFlare
            val px = rotX(xEq, yEq)
            val py = rotY(xEq, yEq)
            if (s == 0) frontPath.moveTo(px, py) else frontPath.lineTo(px, py)
        }
        val hotBoost = if (u < 0.12f) 45 else 0
        paint.color = plasmaColor(u, ((44f + 178f * env) + hotBoost).roundToInt())
        canvas.drawPath(frontPath, paint)
    }

    return bmp.asImageBitmap()
}

private fun DrawScope.drawCosmicSparkle(center: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.02f || radius <= 0.5f) return
    val c = color.copy(alpha = alpha.coerceIn(0f, 1f))
    val glow = color.copy(alpha = (alpha * 0.28f).coerceIn(0f, 1f))
    drawCircle(glow, radius = radius * 1.45f, center = center)
    drawLine(c, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), strokeWidth = 1.15f, cap = StrokeCap.Round)
    drawLine(c, Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), strokeWidth = 1.15f, cap = StrokeCap.Round)
    val d = radius * 0.58f
    drawLine(c.copy(alpha = c.alpha * 0.72f), Offset(center.x - d, center.y - d), Offset(center.x + d, center.y + d), strokeWidth = 0.9f, cap = StrokeCap.Round)
    drawLine(c.copy(alpha = c.alpha * 0.72f), Offset(center.x - d, center.y + d), Offset(center.x + d, center.y - d), strokeWidth = 0.9f, cap = StrokeCap.Round)
    drawCircle(Color.White.copy(alpha = (alpha * 0.95f).coerceIn(0f, 1f)), radius = (radius * 0.22f).coerceAtLeast(1.0f), center = center)
}
private fun buildHalftoneMatrixBitmap(widthPx: Int, heightPx: Int, tint: Color): ImageBitmap {
    val safeW = widthPx.coerceIn(64, 1440)
    val safeH = heightPx.coerceIn(64, 1800)
    val bmp = AndroidBitmap.createBitmap(safeW, safeH, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
    }

    val rCol = (tint.red * 255f).roundToInt().coerceIn(0, 255)
    val gCol = (tint.green * 255f).roundToInt().coerceIn(0, 255)
    val bCol = (tint.blue * 255f).roundToInt().coerceIn(0, 255)

    val w = safeW.toFloat()
    val h = safeH.toFloat()
    val stepPx = max(12f, w / 34f)
    val cols = (w / stepPx).toInt() + 1
    val rows = (h / stepPx).toInt()
    val focusX = w * 0.52f
    val focusY = h * 0.40f
    val focusRadius = max(w * 0.68f, h * 0.56f)

    for (r in 1 until rows) {
        val py = r * stepPx
        val yNorm = (py / h).coerceIn(0f, 1f)
        val vFade = sin(yNorm * PI).toFloat().coerceIn(0f, 1f)
        if (vFade < 0.08f) continue
        for (c in 0 until cols) {
            val px = c * stepPx + stepPx * 0.5f
            val dist = hypot(px - focusX, py - focusY)
            val radialMask = (1f - (dist / focusRadius)).coerceIn(0f, 1f)
            val strength = (radialMask * 0.78f + vFade * 0.22f) * vFade
            if (strength < 0.12f) continue
            val dotSize = (stepPx * (0.20f + 0.24f * strength)).coerceIn(2.0f, stepPx * 0.44f)
            val alphaInt = ((0.04f + 0.16f * strength) * 255f).roundToInt().coerceIn(6, 56)
            paint.color = android.graphics.Color.argb(alphaInt, rCol, gCol, bCol)
            val half = dotSize * 0.5f
            val cr = dotSize * 0.28f
            canvas.drawRoundRect(px - half, py - half, px + half, py + half, cr, cr, paint)
        }
    }
    return bmp.asImageBitmap()
}

private val STROKE_1_1 = Stroke(width = 1.1f)
private val STROKE_1_35 = Stroke(width = 1.35f)
private val STROKE_3_2 = Stroke(width = 3.2f)
private val STROKE_1_2 = Stroke(width = 1.2f)
private val STROKE_1_3_MITER = Stroke(width = 1.3f, join = StrokeJoin.Miter)
private val STROKE_1_35_MITER = Stroke(width = 1.35f, join = StrokeJoin.Miter)
private val STROKE_1_55_MITER = Stroke(width = 1.55f, join = StrokeJoin.Miter)

private val PHOTON_RING_STROKES = Array(17) { i ->
    Stroke(width = 1.6f + (i / 16f) * 1.25f)
}
private val PLASMA_STROKES_0 = Array(17) { i ->
    Stroke(width = 2.3f + (i / 16f) * 0.95f, cap = StrokeCap.Round)
}
private val PLASMA_STROKES_1 = Array(17) { i ->
    Stroke(width = 1.85f + (i / 16f) * 0.95f, cap = StrokeCap.Round)
}
private val FRAME_GLOW_STROKES = Array(17) { i ->
    Stroke(width = 4.2f + (i / 16f) * 1.8f)
}
private val BROW_MID_STROKES = Array(17) { i ->
    Stroke(width = 1.6f + (i / 16f) * 0.8f, join = StrokeJoin.Miter)
}

private val DOT_HEART_MASK = arrayOf(
    "011000110",
    "111101111",
    "111111111",
    "111111111",
    "011111110",
    "001111100",
    "000111000",
    "000010000"
)

private fun DrawScope.drawAtmosphericOverlayIfSupported(
    holder: Any?,
    liteMode: Boolean,
    colorA: Color,
    colorB: Color,
    colorC: Color,
    timeSec: Float,
    beat: Float,
    tilt: Offset,
    centerYFraction: Float,
    intensity: Float
) {
    if (liteMode || holder == null) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val h = holder as? GpuAtmosphericShaderDrawer.Holder ?: return
        GpuAtmosphericShaderDrawer.draw(
            scope = this,
            colorA = colorA,
            colorB = colorB,
            colorC = colorC,
            timeSec = timeSec,
            beat = beat,
            tilt = tilt,
            centerYFraction = centerYFraction,
            intensity = intensity,
            holder = h
        )
    }
}

private fun DrawScope.drawArthasFrostOverlayIfSupported(
    holder: Any?,
    liteMode: Boolean,
    timeSec: Float,
    beat: Float,
    tilt: Offset,
    centerYFraction: Float,
    intensity: Float
): Boolean {
    if (liteMode || holder == null) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val h = holder as? GpuArthasFrostShaderDrawer.Holder ?: return false
        return GpuArthasFrostShaderDrawer.draw(
            scope = this,
            timeSec = timeSec,
            beat = beat,
            tilt = tilt,
            centerYFraction = centerYFraction,
            intensity = intensity,
            holder = h
        )
    }
    return false
}

/**
 * Глобальный кэш предрендеренных текстур тем (0 мс при открытии полноэкранного плеера и переключении тем,
 * отсутствие дубликатов текстур между главным экраном и плеером).
 * Синхронизируется только доступ к LRU-карте; генерация bitmap выполняется вне блокировки на Dispatchers.Default.
 */
private object ThemeTextureCache {
    private val map = object : LinkedHashMap<String, ImageBitmap>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 10
    }

    private fun getCached(key: String): ImageBitmap? = synchronized(map) { map[key] }

    private fun putAndReturn(key: String, bmp: ImageBitmap): ImageBitmap = synchronized(map) {
        map[key] ?: bmp.also { map[key] = it }
    }

    private suspend inline fun loadOrBuild(key: String, crossinline builder: () -> ImageBitmap): ImageBitmap? {
        getCached(key)?.let { return it }
        return try {
            val built = withContext(Dispatchers.Default) { builder() }
            putAndReturn(key, built)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    fun peekVortex(texSize: Int, layerKind: Int): ImageBitmap? =
        getCached("v_${layerKind}_${texSize.coerceIn(180, 512)}")

    suspend fun loadVortex(texSize: Int, layerKind: Int): ImageBitmap? {
        val safeSize = texSize.coerceIn(180, 512)
        return loadOrBuild("v_${layerKind}_$safeSize") { buildBlurredVortexBitmap(safeSize, layerKind) }
    }

    fun peekGargantua(texSize: Int): ImageBitmap? =
        getCached("g_${texSize.coerceIn(200, 520)}")

    suspend fun loadGargantua(texSize: Int): ImageBitmap? {
        val safeSize = texSize.coerceIn(200, 520)
        return loadOrBuild("g_$safeSize") { buildGargantuaBitmap(safeSize) }
    }

    fun peekOrganicSilk(texSize: Int, layerKind: Int): ImageBitmap? =
        getCached("org_${layerKind}_${texSize.coerceIn(220, 480)}")

    suspend fun loadOrganicSilk(texSize: Int, layerKind: Int): ImageBitmap? {
        val safeSize = texSize.coerceIn(220, 480)
        return loadOrBuild("org_${layerKind}_$safeSize") { buildOrganicSilkBitmap(safeSize, layerKind) }
    }

    fun peekCyberpunkCity(wPx: Int, hPx: Int, scale: Float): ImageBitmap? {
        val bw = (wPx * scale).roundToInt().coerceIn(240, 560)
        val bh = (hPx * scale).roundToInt().coerceIn(420, 1020)
        return getCached("cp2_${bw}x$bh")
    }

    suspend fun loadCyberpunkCity(wPx: Int, hPx: Int, scale: Float): ImageBitmap? {
        val bw = (wPx * scale).roundToInt().coerceIn(240, 560)
        val bh = (hPx * scale).roundToInt().coerceIn(420, 1020)
        return loadOrBuild("cp2_${bw}x$bh") { buildCyberpunkCityBitmap(bw, bh) }
    }

    fun peekVinylDisc(texSize: Int): ImageBitmap? =
        getCached("vinyl_${texSize.coerceIn(240, 520)}")

    suspend fun loadVinylDisc(texSize: Int): ImageBitmap? {
        val safeSize = texSize.coerceIn(240, 520)
        return loadOrBuild("vinyl_$safeSize") { buildVinylDiscBitmap(safeSize) }
    }

    fun peekLiquidChrome(texSize: Int, layerKind: Int): ImageBitmap? =
        getCached("chrome_${layerKind}_${texSize.coerceIn(220, 500)}")

    suspend fun loadLiquidChrome(texSize: Int, layerKind: Int): ImageBitmap? {
        val safeSize = texSize.coerceIn(220, 500)
        return loadOrBuild("chrome_${layerKind}_$safeSize") { buildLiquidChromeBitmap(safeSize, layerKind) }
    }
}

/**
 * Предрендерит фотореалистичную полупрозрачную виниловую пластинку (Pinterest Lo-Fi / Golden Hour):
 * конический анизотропный блик света на дорожках, тонкие микро-бороздки и тёплое янтарное свечение края.
 */
private fun buildVinylDiscBitmap(texSize: Int = 440): ImageBitmap {
    val bmp = AndroidBitmap.createBitmap(texSize, texSize, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = texSize * 0.5f
    val cy = texSize * 0.5f
    val outerR = texSize * 0.455f

    // 1. Мягкий тёплый янтарный ореол вокруг пластинки
    val glowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FF943D
        maskFilter = BlurMaskFilter(texSize * 0.036f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawCircle(cx, cy, outerR, glowPaint)

    // 2. Тёмное эспрессо-обсидиановое тело пластинки
    val bodyPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidRadialGradient(
            cx, cy, outerR,
            intArrayOf(0xF0181214.toInt(), 0xF50E0A0C.toInt(), 0xFA090708.toInt()),
            floatArrayOf(0f, 0.72f, 1f),
            AndroidShader.TileMode.CLAMP
        )
    }
    canvas.drawCircle(cx, cy, outerR, bodyPaint)

    // 3. Двойной анизотропный конический блик света по винилу (как от тёплой лампы)
    val sheenPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidSweepGradient(
            cx, cy,
            intArrayOf(
                0x00FFFFFF,
                0x3BFFCFA0,
                0x58FFE8CC,
                0x14FF9F55,
                0x00FFFFFF,
                0x00FFFFFF,
                0x34FFCFA0,
                0x50FFE6C8,
                0x12FF9F55,
                0x00FFFFFF
            ),
            floatArrayOf(0.0f, 0.09f, 0.14f, 0.21f, 0.30f, 0.50f, 0.59f, 0.64f, 0.71f, 0.82f)
        )
    }
    canvas.drawCircle(cx, cy, outerR - 1.5f, sheenPaint)

    // 4. Микро-дорожки винила
    val groovePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = (texSize * 0.0024f).coerceAtLeast(0.85f)
    }
    val innerLabelR = outerR * 0.38f
    val grooveCount = 26
    for (i in 1 until grooveCount) {
        val t = i.toFloat() / grooveCount.toFloat()
        val r = innerLabelR + (outerR - innerLabelR - 3f) * t
        val major = (i % 6 == 0)
        groovePaint.color = if (major) 0x36FFD7AD else 0x1AFFFFFF
        canvas.drawCircle(cx, cy, r, groovePaint)
    }

    // 5. Тёплое золотистое центральное яблоко и кромка пластинки
    val rimPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = (texSize * 0.0055f).coerceAtLeast(1.6f)
        shader = AndroidLinearGradient(
            0f, 0f, texSize.toFloat(), texSize.toFloat(),
            intArrayOf(0xAAFFBC6E.toInt(), 0x33FFFFFF, 0x88FF8243.toInt()),
            null,
            AndroidShader.TileMode.CLAMP
        )
    }
    canvas.drawCircle(cx, cy, outerR - 1f, rimPaint)

    val labelPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidRadialGradient(
            cx - innerLabelR * 0.2f, cy - innerLabelR * 0.2f, innerLabelR * 1.2f,
            intArrayOf(0xFFFFB566.toInt(), 0xFFD96B38.toInt(), 0xFF7A281D.toInt()),
            floatArrayOf(0f, 0.62f, 1f),
            AndroidShader.TileMode.CLAMP
        )
    }
    canvas.drawCircle(cx, cy, innerLabelR * 0.92f, labelPaint)

    val holePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0608.toInt() }
    canvas.drawCircle(cx, cy, outerR * 0.055f, holePaint)

    return bmp.asImageBitmap()
}

/**
 * Предрендерит Y2K / Pinterest кольцо жидкого хрома и голографического перламутра:
 * 3-проходный рендер с мягким голографическим свечением, металлическим телом и острым зеркальным бликом.
 */
private fun buildLiquidChromeBitmap(texSize: Int = 420, layerKind: Int = 0): ImageBitmap {
    val bmp = AndroidBitmap.createBitmap(texSize, texSize, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = texSize * 0.5f
    val cy = texSize * 0.5f
    val baseR = texSize * (if (layerKind == 0) 0.34f else 0.285f)

    fun buildChromeRibbonPath(lobeCount: Int, amp: Float, phaseShift: Float): AndroidPath {
        val path = AndroidPath()
        val steps = 140
        for (s in 0..steps) {
            val a = (s.toFloat() / steps.toFloat()) * (2f * PI.toFloat())
            val w1 = sin(a * lobeCount + phaseShift) * amp
            val w2 = cos(a * (lobeCount + 1) - phaseShift * 0.7f) * (amp * 0.52f)
            val r = baseR * (1f + w1 + w2)
            val x = cx + cos(a) * r
            val y = cy + sin(a) * r
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    val holoShader = AndroidSweepGradient(
        cx, cy,
        intArrayOf(
            0xFFF5E6FF.toInt(),
            0xFF93E5FF.toInt(),
            0xFFF8FAFC.toInt(),
            0xFFF9A8D4.toInt(),
            0xFFC4B5FD.toInt(),
            0xFFF8FAFC.toInt(),
            0xFFF5E6FF.toInt()
        ),
        floatArrayOf(0f, 0.18f, 0.34f, 0.52f, 0.70f, 0.86f, 1f)
    )

    val lobes = if (layerKind == 0) 3 else 4
    val pathA = buildChromeRibbonPath(lobes, 0.13f, if (layerKind == 0) 0.3f else 1.4f)
    val pathB = buildChromeRibbonPath(lobes + 1, 0.09f, if (layerKind == 0) 1.9f else 0.6f)

    // 1. Мягкий голографический ореол вокруг ртутного кольца
    val outerGlow = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = texSize * 0.055f
        shader = holoShader
        alpha = 110
        maskFilter = BlurMaskFilter(texSize * 0.045f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawPath(pathA, outerGlow)

    // 2. Плотное жидкое металлическое тело
    val chromeBody = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = texSize * 0.024f
        shader = holoShader
        alpha = 215
        maskFilter = BlurMaskFilter(texSize * 0.010f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawPath(pathA, chromeBody)
    chromeBody.strokeWidth = texSize * 0.015f
    chromeBody.alpha = 165
    canvas.drawPath(pathB, chromeBody)

    // 3. Острый зеркальный блик жидкого серебра поверх хрома
    val specular = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = (texSize * 0.0065f).coerceAtLeast(1.8f)
        color = 0xF2FFFFFF.toInt()
        maskFilter = BlurMaskFilter(texSize * 0.003f, BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawPath(pathA, specular)

    return bmp.asImageBitmap()
}

/**
 * Предрендерит объёмную биолюминесцентную шёлковую волну для «Ауры Яндекс • Органика» (как на ПК-фото #1!):
 * многослойное мягкое BlurMaskFilter-свечение + светящиеся шёлковые гребни без резких векторных линий.
 * Нейтральная бело-циановая палитра тонируется на GPU через ColorFilter под цвет обложки каждого трека!
 */
private fun buildOrganicSilkBitmap(texSize: Int = 400, layerKind: Int = 0): ImageBitmap {
    val bmp = AndroidBitmap.createBitmap(texSize, texSize, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val cx = texSize * 0.5f
    val cy = texSize * 0.5f
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    val ribbons = if (layerKind == 0) 4 else 3
    val segs = 72
    val xs = FloatArray(segs)
    val ys = FloatArray(segs)

    for (rIdx in 0 until ribbons) {
        val baseR = texSize * (if (layerKind == 0) (0.285f + rIdx * 0.042f) else (0.255f + rIdx * 0.048f))
        val phase = rIdx * 1.48f + layerKind * 2.15f
        val eccX = 1.0f + (if (rIdx % 2 == 0) 0.13f else -0.09f)
        val eccY = 1.0f + (if (rIdx % 2 == 0) -0.08f else 0.12f)
        val amp = 0.065f + rIdx * 0.015f

        for (s in 0 until segs) {
            val a = (2.0 * PI * s / segs).toFloat()
            val w1 = sin(a * 2f + phase) * 0.58f
            val w2 = cos(a * 3f - phase * 1.35f) * 0.30f
            val w3 = sin(a * 5f + phase * 0.8f) * 0.12f
            val r = baseR * (1f + (w1 + w2 + w3) * amp)
            xs[s] = cx + cos(a) * r * eccX
            ys[s] = cy + sin(a) * r * eccY
        }

        val path = AndroidPath().apply {
            moveTo((xs[segs - 1] + xs[0]) * 0.5f, (ys[segs - 1] + ys[0]) * 0.5f)
            for (s in 0 until segs) {
                val nxt = (s + 1) % segs
                quadTo(xs[s], ys[s], (xs[s] + xs[nxt]) * 0.5f, (ys[s] + ys[nxt]) * 0.5f)
            }
            close()
        }

        val fade = 1f - rIdx * 0.14f
        // 1. Широкая шёлковая аура (атмосферный ореол)
        paint.color = android.graphics.Color.argb((68 * fade).roundToInt(), 110, 232, 255)
        paint.strokeWidth = texSize * (0.068f - rIdx * 0.006f)
        paint.maskFilter = BlurMaskFilter(texSize * 0.048f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(path, paint)

        // 2. Объёмная светящаяся лента плазмы
        paint.color = android.graphics.Color.argb((122 * fade).roundToInt(), 175, 246, 255)
        paint.strokeWidth = texSize * (0.022f - rIdx * 0.002f)
        paint.maskFilter = BlurMaskFilter(texSize * 0.016f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(path, paint)

        // 3. Нежный стеклянный гребень волны (с лёгким blur — без жёстких проволок!)
        paint.color = android.graphics.Color.argb((198 * fade).roundToInt(), 242, 252, 255)
        paint.strokeWidth = texSize * 0.0052f
        paint.maskFilter = BlurMaskFilter(texSize * 0.0042f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(path, paint)
    }

    return bmp.asImageBitmap()
}

/**
 * Предрендерит кинематографичный ночной мегаполис Найт-Сити в гладком ARGB_8888 (без бандинга неба!):
 * мягкое свечение закатного солнца + атмосферные кольца + 3 слоя небоскрёбов со скошенными крышами
 * и мягким неоновым BlurMaskFilter-свечением вывесок (как на ПК-фото #4).
 */
private fun buildCyberpunkCityBitmap(bw: Int, bh: Int): ImageBitmap {
    val bmp = AndroidBitmap.createBitmap(bw, bh, AndroidBitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val w = bw.toFloat()
    val h = bh.toFloat()
    val horizonY = h * 0.60f
    val sunR = min(w * 0.30f, h * 0.155f)
    val sunCx = w * 0.5f
    val sunCy = horizonY - sunR * 0.52f
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
    val scale = (h / 960f).coerceAtLeast(0.55f)

    // 1. Бархатное киберпанк-небо (гладкий 32-битный градиент без ступенек)
    paint.style = AndroidPaint.Style.FILL
    paint.shader = android.graphics.LinearGradient(
        0f, 0f, 0f, horizonY,
        intArrayOf(
            android.graphics.Color.rgb(4, 2, 14),
            android.graphics.Color.rgb(18, 6, 40),
            android.graphics.Color.rgb(54, 11, 74),
            android.graphics.Color.rgb(104, 19, 88)
        ),
        floatArrayOf(0f, 0.38f, 0.74f, 1f),
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, horizonY + 1f, paint)

    // 2. Земля под 3D-сеткой
    paint.shader = android.graphics.LinearGradient(
        0f, horizonY, 0f, h,
        intArrayOf(
            android.graphics.Color.rgb(24, 6, 44),
            android.graphics.Color.rgb(9, 3, 20),
            android.graphics.Color.rgb(2, 1, 6)
        ),
        floatArrayOf(0f, 0.36f, 1f),
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawRect(0f, horizonY, w, h, paint)

    // 3. Мягкие концентрические ореолы и объёмный bloom вокруг солнца (как на фото #4!)
    paint.shader = AndroidRadialGradient(
        sunCx, sunCy, sunR * 2.55f,
        intArrayOf(
            android.graphics.Color.argb(148, 255, 68, 138),
            android.graphics.Color.argb(68, 255, 118, 36),
            android.graphics.Color.argb(18, 155, 32, 118),
            android.graphics.Color.argb(0, 20, 6, 38)
        ),
        floatArrayOf(0f, 0.42f, 0.74f, 1f),
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawCircle(sunCx, sunCy, sunR * 2.55f, paint)
    paint.shader = null
    paint.style = AndroidPaint.Style.STROKE
    paint.strokeWidth = 1.1f * scale
    for (ring in 1..3) {
        paint.color = android.graphics.Color.argb(42 - ring * 9, 255, 92, 168)
        canvas.drawCircle(sunCx, sunCy, sunR * (1.18f + ring * 0.24f), paint)
    }

    // Диск солнца с тёплым свечением и тонкими атмосферными полосами только у основания
    paint.style = AndroidPaint.Style.FILL
    paint.shader = android.graphics.LinearGradient(
        0f, sunCy - sunR, 0f, sunCy + sunR,
        intArrayOf(
            android.graphics.Color.rgb(255, 246, 112),
            android.graphics.Color.rgb(255, 158, 48),
            android.graphics.Color.rgb(255, 58, 128)
        ),
        floatArrayOf(0f, 0.56f, 1f),
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawCircle(sunCx, sunCy, sunR, paint)
    paint.shader = null
    paint.color = android.graphics.Color.argb(185, 64, 14, 72)
    for (s in 0 until 4) {
        val sy = sunCy + sunR * (0.34f + s * 0.145f)
        val sh = (1.1f + s * 0.75f) * scale
        canvas.drawRect(sunCx - sunR * 1.02f, sy, sunCx + sunR * 1.02f, sy + sh, paint)
    }

    // 4. Дальний дымчатый слой мегаполиса (со скошенными крышами и шпилями)
    for (i in 0 until 10) {
        val tw = w * (0.085f + 0.045f * hash01(i * 19 + 3))
        val th = h * (0.10f + 0.15f * hash01(i * 37 + 7))
        val tx = (w / 9.2f) * i - tw * 0.18f
        val ty = horizonY - th
        val slant = if (i % 3 == 0) th * 0.12f else if (i % 3 == 1) -th * 0.09f else 0f
        val bPath = AndroidPath().apply {
            moveTo(tx, horizonY)
            lineTo(tx, ty + max(0f, slant))
            lineTo(tx + tw, ty + max(0f, -slant))
            lineTo(tx + tw, horizonY)
            close()
        }
        paint.style = AndroidPaint.Style.FILL
        paint.color = android.graphics.Color.rgb(22, 11, 42)
        canvas.drawPath(bPath, paint)
    }

    // Неоновая дымка между слоями зданий
    paint.shader = android.graphics.LinearGradient(
        0f, horizonY - h * 0.10f, 0f, horizonY + h * 0.06f,
        intArrayOf(
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.argb(72, 255, 42, 133),
            android.graphics.Color.argb(56, 0, 229, 255),
            android.graphics.Color.TRANSPARENT
        ),
        null,
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawRect(0f, horizonY - h * 0.10f, w, horizonY + h * 0.06f, paint)
    paint.shader = null

    // 5. Передний архитектурный силуэт Найт-Сити (оставляем центр открытым под солнце!)
    val rimW = max(1.2f, 1.8f * scale)
    val specs = arrayOf(
        floatArrayOf(-0.01f, 0.145f, 0.23f, 1f),
        floatArrayOf(0.12f, 0.135f, 0.175f, -1f),
        floatArrayOf(0.245f, 0.115f, 0.115f, 0f),
        floatArrayOf(0.64f, 0.115f, 0.135f, 0f),
        floatArrayOf(0.745f, 0.135f, 0.24f, 1f),
        floatArrayOf(0.87f, 0.145f, 0.195f, -1f)
    )
    specs.forEachIndexed { idx, sp ->
        val tx = w * sp[0]
        val tw = w * sp[1]
        val th = h * sp[2]
        val ty = horizonY - th
        val roofSlope = sp[3] * th * 0.09f
        val bPath = AndroidPath().apply {
            moveTo(tx, horizonY)
            lineTo(tx, ty + max(0f, roofSlope))
            lineTo(tx + tw, ty + max(0f, -roofSlope))
            lineTo(tx + tw, horizonY)
            close()
        }
        paint.style = AndroidPaint.Style.FILL
        paint.color = android.graphics.Color.rgb(7, 8, 17)
        canvas.drawPath(bPath, paint)

        // Неоновая кромка со стороны солнца
        val rightSide = (tx + tw * 0.5f) > w * 0.5f
        val rimX = if (rightSide) tx else tx + tw - rimW
        val rimTopY = ty + if (rightSide) max(0f, roofSlope) else max(0f, -roofSlope)
        paint.color = if (rightSide) android.graphics.Color.argb(128, 255, 86, 152) else android.graphics.Color.argb(128, 0, 232, 255)
        canvas.drawRect(rimX, rimTopY, rimX + rimW, horizonY, paint)

        // Аккуратная сетка окон (деликатные тёплые и бирюзовые огоньки)
        val cols = 4
        val rows = 12
        val pad = 4.5f * scale
        val cw = (tw - pad * 2f) / cols
        val rh = (th * 0.84f) / rows
        val winStartY = ty + abs(roofSlope) + pad
        for (r in 0 until rows) {
            if (r == 4 || r == 8) continue
            val warm = hash01(idx * 71 + r * 17) > 0.42f
            for (c in 0 until cols) {
                val hv = hash01(idx * 193 + r * 31 + c * 13)
                if (hv < 0.60f) continue
                paint.color = when {
                    hv > 0.93f -> android.graphics.Color.argb(205, 0, 240, 255)
                    warm -> android.graphics.Color.argb(168, 255, 206, 134)
                    else -> android.graphics.Color.argb(130, 172, 214, 255)
                }
                val wx = tx + pad + c * cw
                val wy = winStartY + r * rh
                if (wy + rh * 0.35f < horizonY - 3f) {
                    canvas.drawRect(wx, wy, wx + max(1.4f, cw - 2.6f * scale), wy + max(1.2f, rh * 0.32f), paint)
                }
            }
        }
    }

    // 6. Мягко светящиеся голографические вертикальные вывески с BlurMaskFilter (как на фото #4)
    val signSpecs = arrayOf(
        floatArrayOf(0.095f, 0.165f, 0.020f, 0.068f, 1f),
        floatArrayOf(0.242f, 0.096f, 0.017f, 0.044f, 0f),
        floatArrayOf(0.758f, 0.195f, 0.021f, 0.072f, 0f),
        floatArrayOf(0.892f, 0.145f, 0.019f, 0.054f, 1f)
    )
    val cr = 3f * scale
    for (sp in signSpecs) {
        val sx = w * sp[0]
        val sy = horizonY - h * sp[1]
        val sw = w * sp[2]
        val sh = h * sp[3]
        val isCyan = sp[4] > 0.5f
        val glowCol = if (isCyan) android.graphics.Color.argb(150, 0, 240, 255) else android.graphics.Color.argb(150, 255, 42, 133)
        val coreCol = if (isCyan) android.graphics.Color.argb(235, 130, 250, 255) else android.graphics.Color.argb(235, 255, 128, 186)

        paint.style = AndroidPaint.Style.FILL
        paint.color = glowCol
        paint.maskFilter = BlurMaskFilter(5.5f * scale, BlurMaskFilter.Blur.NORMAL)
        canvas.drawRoundRect(sx - 1.5f * scale, sy - 1.5f * scale, sx + sw + 1.5f * scale, sy + sh + 1.5f * scale, cr, cr, paint)

        paint.maskFilter = null
        paint.color = android.graphics.Color.rgb(7, 6, 18)
        canvas.drawRoundRect(sx, sy, sx + sw, sy + sh, cr, cr, paint)
        paint.style = AndroidPaint.Style.STROKE
        paint.strokeWidth = max(1f, 1.15f * scale)
        paint.color = coreCol
        canvas.drawRoundRect(sx, sy, sx + sw, sy + sh, cr, cr, paint)
        for (g in 0 until 4) {
            val gy = sy + sh * (0.18f + g * 0.21f)
            canvas.drawLine(sx + sw * 0.24f, gy, sx + sw * 0.76f, gy, paint)
        }
    }

    return bmp.asImageBitmap()
}

@Composable
private fun rememberIsLifecycleResumed(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return isResumed
}

/**
 * Плавный 60/120 FPS интерполятор BPM-ударов баса для обложки и оверлеев:
 * устраняет ступеньки декодирования аудио-буферов (20–45 мс), обеспечивая мгновенную атаку бочки
 * и жидкое затухание на каждом VSync-кадре. При enabled = false или в фоне стоит 0% CPU.
 */
@Composable
fun rememberSmoothBeatPulse(
    bpmPulseFlow: StateFlow<Float>?,
    enabled: Boolean
): State<Float> {
    val smoothState = remember { mutableFloatStateOf(0f) }
    val isResumed = rememberIsLifecycleResumed()
    LaunchedEffect(bpmPulseFlow, enabled, isResumed) {
        if (!enabled || !isResumed || bpmPulseFlow == null) {
            if (!enabled || bpmPulseFlow == null) smoothState.floatValue = 0f
            return@LaunchedEffect
        }
        var lastNs = 0L
        var cur = smoothState.floatValue
        while (true) {
            withFrameNanos { nowNs ->
                val dt = if (lastNs == 0L) 0.016f else ((nowNs - lastNs) * 1e-9f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                val raw = com.zmusic.mobile.player.BeatSyncEngine.sampleActive(
                    nowMs = android.os.SystemClock.elapsedRealtime(),
                    fallback = bpmPulseFlow.value
                )
                val target = if (raw.isFinite()) raw.coerceIn(0f, 1f) else 0f
                val rate = if (target > cur) 72f else 15f
                val alpha = (dt * rate).coerceIn(0.04f, 0.94f)
                cur += (target - cur) * alpha
                if (cur < 0.002f && target == 0f) cur = 0f
                if (abs(cur - smoothState.floatValue) >= 0.0025f || (cur == 0f && smoothState.floatValue != 0f)) {
                    smoothState.floatValue = cur
                }
            }
        }
    }
    return smoothState
}

/**
 * 3D-гироскоп / акселерометр для параллакс-наклона обложки (Motion Covers, #16).
 * Всегда использует SENSOR_DELAY_GAME (~50 Гц) с плавной фильтрацией для честных 60 FPS без рывков.
 */
@Composable
fun rememberDeviceTiltOffset(enabled: Boolean): State<Offset> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val tiltState = remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(enabled, lifecycleOwner) {
        if (!enabled) {
            tiltState.value = Offset.Zero
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }

        var calibrated = false
        var baseX = 0f
        var baseY = 0f
        var smoothX = 0f
        var smoothY = 0f
        var registered = false
        val isRotationVec = sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR
        val rotMat = FloatArray(9)
        val orient = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val v = event?.values ?: return
                if (v.size < 2) return
                val rawX: Float
                val rawY: Float
                if (isRotationVec && v.size >= 3) {
                    SensorManager.getRotationMatrixFromVector(rotMat, v)
                    SensorManager.getOrientation(rotMat, orient)
                    // Roll (orient[2]) и Pitch (orient[1]) независимы от азимута/поворота тела (yaw)!
                    rawX = (orient[2] / 0.55f).coerceIn(-2.5f, 2.5f)
                    rawY = (orient[1] / 0.55f).coerceIn(-2.5f, 2.5f)
                } else {
                    rawX = (-v[0] / 6.0f).coerceIn(-2.5f, 2.5f)
                    rawY = (v[1] / 6.0f).coerceIn(-2.5f, 2.5f)
                }
                if (!calibrated) {
                    baseX = rawX
                    baseY = rawY
                    calibrated = true
                } else {
                    baseX += 0.012f * (rawX - baseX)
                    baseY += 0.012f * (rawY - baseY)
                }
                val rawDx = (rawX - baseX).coerceIn(-1f, 1f)
                val rawDy = (rawY - baseY).coerceIn(-1f, 1f)
                val dx = if (abs(rawDx) < 0.018f) 0f else rawDx
                val dy = if (abs(rawDy) < 0.018f) 0f else rawDy
                smoothX += 0.11f * (dx - smoothX)
                smoothY += 0.11f * (dy - smoothY)
                if (abs(smoothX - tiltState.value.x) > 0.0025f || abs(smoothY - tiltState.value.y) > 0.0025f) {
                    tiltState.value = Offset(smoothX, smoothY)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        fun registerSensor() {
            if (!registered) {
                try {
                    sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
                    registered = true
                } catch (_: Exception) {}
            }
        }

        fun unregisterSensor() {
            if (registered) {
                try { sm.unregisterListener(listener) } catch (_: Exception) {}
                registered = false
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> registerSensor()
                Lifecycle.Event.ON_PAUSE -> unregisterSensor()
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            registerSensor()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterSensor()
        }
    }
    return tiltState
}

@Composable
fun TrackCoverImage(
    url: String,
    size: Dp? = null,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier,
    preloaded: ImageBitmap? = null
) {
    val wasCached = remember(url, preloaded) {
        preloaded != null || YandexMusicApi.getCachedImage(url) != null
    }
    var img by remember(url, preloaded) {
        mutableStateOf(preloaded ?: YandexMusicApi.getCachedImage(url))
    }
    LaunchedEffect(url, preloaded) {
        if (preloaded != null) {
            img = preloaded
        } else if (img == null && url.isNotBlank()) {
            var (loaded, _) = YandexMusicApi.loadCoverImage(url)
            if (loaded == null) {
                // Если первый запрос попал в холодный старт ByeDPI или переключение Wi-Fi/LTE — пробуем ещё раз
                kotlinx.coroutines.delay(650L)
                loaded = YandexMusicApi.loadCoverImage(url).first
            }
            if (loaded != null) img = loaded
        }
    }
    val coverAlpha by animateFloatAsState(
        targetValue = if (img != null) 1f else 0f,
        animationSpec = if (wasCached) tween(0) else tween(durationMillis = 220, easing = SilkEase),
        label = "coverFadeIn"
    )

    val shape = RoundedCornerShape(cornerRadius)
    val finalModifier = if (size != null) modifier.size(size).clip(shape) else modifier.clip(shape)
    val safeBitmap = img
    if (safeBitmap != null) {
        Image(
            bitmap = safeBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = finalModifier.graphicsLayer { alpha = coverAlpha }
        )
    } else {
        Box(
            modifier = finalModifier
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF151822), Color(0xFF0D0F16))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color(0x44FFFFFF),
                modifier = Modifier.size(((size ?: 120.dp) * 0.36f).coerceIn(20.dp, 56.dp))
            )
        }
    }
}

/**
 * Атмосферное верхнее свечение для экранов Чарта, Поиска и Коллекции.
 */
@Composable
fun ScreenAmbientHeaderGlow(
    auraColor: Color,
    modifier: Modifier = Modifier
) {
    val smoothAura by animateColorAsState(
        targetValue = auraColor,
        animationSpec = tween(durationMillis = 1150, easing = SilkEase),
        label = "screenHeaderGlow"
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w < 2f || h < 2f) {
                    return@drawWithCache onDrawBehind {}
                }
                val warmTone = shiftHueWarmComplement(smoothAura)
                val primaryGlow = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to blendDark(smoothAura, YandexColors.WarmWine, 0.30f).copy(alpha = 0.38f),
                        0.24f to blendDark(smoothAura, YandexColors.WarmWine, 0.36f).copy(alpha = 0.23f),
                        0.50f to blendDark(warmTone, Color(0xFF141018), 0.48f).copy(alpha = 0.10f),
                        0.76f to blendDark(warmTone, Color(0xFF0A090D), 0.65f).copy(alpha = 0.03f),
                        1.00f to Color.Transparent
                    ),
                    center = Offset(w * 0.22f, h * 0.04f),
                    radius = w * 1.05f
                )
                val secondaryGlow = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to warmTone.copy(alpha = 0.26f),
                        0.32f to warmTone.copy(alpha = 0.12f),
                        0.66f to warmTone.copy(alpha = 0.03f),
                        1.00f to Color.Transparent
                    ),
                    center = Offset(w * 0.85f, h * 0.10f),
                    radius = w * 0.90f
                )
                val baseFade = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0xFF0A090E),
                        0.22f to Color(0xFF07070B),
                        0.46f to Color(0xFF040407),
                        0.70f to Color(0xFF010102),
                        1.00f to Color.Black
                    )
                )
                onDrawBehind {
                    drawRect(baseFade)
                    drawRect(primaryGlow)
                    drawRect(secondaryGlow)
                }
            }
    )
}

/**
 * Сверхбыстрый (120/144 FPS) движок обоев главного экрана:
 * - ARTHAS_SECRET: полноэкранный ледяной циклон «Вихрь Скорби» (как на видео!) с разгоном под бит и вьюгой;
 * - YANDEX_AURA: Liquid Mesh-градиент + кэшированная в ImageBitmap точечная матрица (1 drawImage вместо 700 drawRoundRect!).
 */
@Composable
fun HomeWaveAuraBackground(
    auraColor: Color,
    isPlaying: Boolean,
    visualTheme: ZVisualTheme = ZVisualTheme.YANDEX_AURA,
    paused: Boolean = false,
    bpmPulseFlow: StateFlow<Float>? = null,
    centerYFraction: Float = 0.345f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val displayHz = remember(context) { queryDisplayRefreshHz(context) }
    val isResumed = rememberIsLifecycleResumed()
    val smoothAura by animateColorAsState(
        targetValue = auraColor,
        animationSpec = tween(durationMillis = 1150, easing = SilkEase),
        label = "auraColor"
    )

    // Глобальный асинхронный кэш текстур между главным экраном и плеером (0 блокировок Main Thread!)
    val liteMode = com.zmusic.mobile.perf.DevicePerf.liteMode
    val imgFilter = if (liteMode) FilterQuality.Low else FilterQuality.Medium
    val texScale = com.zmusic.mobile.perf.DevicePerf.textureScale()
    val tiltState = LocalLiquidGlassTilt.current
    val gpuShaderHolder: Any? = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            GpuAtmosphericShaderDrawer.Holder()
        } else {
            null
        }
    }
    val arthasShaderHolder: Any? = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            GpuArthasFrostShaderDrawer.Holder()
        } else {
            null
        }
    }
    val cyberpunkShaderHolder: Any? = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            GpuCyberpunkShaderDrawer.Holder()
        } else {
            null
        }
    }
    var boxIntSize by remember { mutableStateOf(IntSize.Zero) }

    val useGpuArthasVortex = !liteMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val useGpuCyberpunk = !liteMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val needLegacyArthasTex = visualTheme == ZVisualTheme.ARTHAS_SECRET && !useGpuArthasVortex

    val secretCycloneOuterTex by produceState(
        initialValue = if (needLegacyArthasTex) ThemeTextureCache.peekVortex((500 * texScale).toInt(), layerKind = 2) else null,
        needLegacyArthasTex,
        liteMode
    ) {
        value = if (needLegacyArthasTex) ThemeTextureCache.loadVortex((500 * texScale).toInt(), layerKind = 2) else null
    }
    val secretCycloneInnerTex by produceState(
        initialValue = if (needLegacyArthasTex) ThemeTextureCache.peekVortex((480 * texScale).toInt(), layerKind = 3) else null,
        needLegacyArthasTex,
        liteMode
    ) {
        value = if (needLegacyArthasTex) ThemeTextureCache.loadVortex((480 * texScale).toInt(), layerKind = 3) else null
    }
    val gargantuaTex by produceState(
        initialValue = if (visualTheme == ZVisualTheme.BLACK_HOLE) ThemeTextureCache.peekGargantua((440 * texScale).toInt()) else null,
        visualTheme == ZVisualTheme.BLACK_HOLE,
        liteMode
    ) {
        value = if (visualTheme == ZVisualTheme.BLACK_HOLE) ThemeTextureCache.loadGargantua((440 * texScale).toInt()) else null
    }
    val organicOuterTex by produceState(
        initialValue = if (visualTheme == ZVisualTheme.YANDEX_AURA) ThemeTextureCache.peekOrganicSilk((400 * texScale).toInt(), layerKind = 0) else null,
        visualTheme == ZVisualTheme.YANDEX_AURA,
        liteMode
    ) {
        value = if (visualTheme == ZVisualTheme.YANDEX_AURA) ThemeTextureCache.loadOrganicSilk((400 * texScale).toInt(), layerKind = 0) else null
    }
    val organicInnerTex by produceState(
        initialValue = if (visualTheme == ZVisualTheme.YANDEX_AURA) ThemeTextureCache.peekOrganicSilk((380 * texScale).toInt(), layerKind = 1) else null,
        visualTheme == ZVisualTheme.YANDEX_AURA,
        liteMode
    ) {
        value = if (visualTheme == ZVisualTheme.YANDEX_AURA) ThemeTextureCache.loadOrganicSilk((380 * texScale).toInt(), layerKind = 1) else null
    }
    val vinylDiscTex by produceState(
        initialValue = if (visualTheme == ZVisualTheme.VINYL_SUNSET) ThemeTextureCache.peekVinylDisc((440 * texScale).toInt()) else null,
        visualTheme == ZVisualTheme.VINYL_SUNSET,
        liteMode
    ) {
        value = if (visualTheme == ZVisualTheme.VINYL_SUNSET) ThemeTextureCache.loadVinylDisc((440 * texScale).toInt()) else null
    }
    val chromeOuterTex by produceState(
        initialValue = if (visualTheme == ZVisualTheme.LIQUID_CHROME) ThemeTextureCache.peekLiquidChrome((420 * texScale).toInt(), layerKind = 0) else null,
        visualTheme == ZVisualTheme.LIQUID_CHROME,
        liteMode
    ) {
        value = if (visualTheme == ZVisualTheme.LIQUID_CHROME) ThemeTextureCache.loadLiquidChrome((420 * texScale).toInt(), layerKind = 0) else null
    }
    val chromeInnerTex by produceState(
        initialValue = if (visualTheme == ZVisualTheme.LIQUID_CHROME) ThemeTextureCache.peekLiquidChrome((390 * texScale).toInt(), layerKind = 1) else null,
        visualTheme == ZVisualTheme.LIQUID_CHROME,
        liteMode
    ) {
        value = if (visualTheme == ZVisualTheme.LIQUID_CHROME) ThemeTextureCache.loadLiquidChrome((390 * texScale).toInt(), layerKind = 1) else null
    }
    val needLegacyCyberpunkTex = visualTheme == ZVisualTheme.CYBERPUNK && !useGpuCyberpunk
    val cpScale = if (liteMode) 0.48f else 0.58f
    val cyberpunkCityTex by produceState(
        initialValue = if (needLegacyCyberpunkTex && boxIntSize.width > 0 && boxIntSize.height > 0) {
            ThemeTextureCache.peekCyberpunkCity(boxIntSize.width.coerceAtLeast(240), boxIntSize.height.coerceAtLeast(420), cpScale)
        } else {
            null
        },
        needLegacyCyberpunkTex,
        boxIntSize,
        liteMode
    ) {
        value = if (needLegacyCyberpunkTex && boxIntSize.width > 0 && boxIntSize.height > 0) {
            ThemeTextureCache.loadCyberpunkCity(boxIntSize.width.coerceAtLeast(240), boxIntSize.height.coerceAtLeast(420), cpScale)
        } else {
            null
        }
    }

    // Единый lifecycle-aware VSync-интегратор фазы + плавной 60/120 FPS огибающей баса + адаптивный регулятор герцовки
    val phaseAnimState = remember { mutableFloatStateOf(0f) }
    val smoothBeatAnimState = remember { mutableFloatStateOf(0f) }
    val latestPlaying by rememberUpdatedState(isPlaying)
    val frameGovernor = remember { AdaptiveFrameGovernor() }
    LaunchedEffect(paused, isResumed, visualTheme, liteMode, bpmPulseFlow, displayHz) {
        if (paused || !isResumed || visualTheme == ZVisualTheme.OLED_BLACK) return@LaunchedEffect
        frameGovernor.reset()
        var lastNanos = 0L
        var lastPublishNanos = 0L
        var pendingPhase = phaseAnimState.floatValue
        var curBeat = smoothBeatAnimState.floatValue
        var curOmega = 0.84f
        val baseMinFrameNs = com.zmusic.mobile.perf.DevicePerf.frameIntervalNanos(displayHz)
        while (true) {
            withFrameNanos { nowNanos ->
                val rawDtMs = if (lastNanos == 0L) 16f else (nowNanos - lastNanos) * 1e-6f
                if (lastNanos != 0L) frameGovernor.onFrameDeltaMs(rawDtMs, displayHz)
                val dt = if (lastNanos == 0L) 0.016f else ((nowNanos - lastNanos) * 1e-9f).coerceIn(0.001f, 0.05f)
                lastNanos = nowNanos
                val rawBeat = if (latestPlaying) {
                    com.zmusic.mobile.player.BeatSyncEngine.sampleActive(
                        nowMs = android.os.SystemClock.elapsedRealtime(),
                        fallback = bpmPulseFlow?.value ?: 0f
                    )
                } else 0f
                val targetBeat = if (rawBeat.isFinite()) rawBeat.coerceIn(0f, 1f) else 0f
                val rate = if (targetBeat > curBeat) 52f else 9.5f
                curBeat += (targetBeat - curBeat) * (dt * rate).coerceIn(0.04f, 0.90f)
                if (curBeat < 0.002f && targetBeat == 0f) curBeat = 0f

                val beatAccel = when (visualTheme) {
                    ZVisualTheme.ARTHAS_SECRET -> curBeat * 1.15f
                    ZVisualTheme.CYBERPUNK -> curBeat * 1.10f
                    ZVisualTheme.LIQUID_CHROME -> curBeat * 1.25f
                    ZVisualTheme.YANDEX_AURA -> curBeat * 1.15f
                    ZVisualTheme.VINYL_SUNSET -> curBeat * 0.85f
                    ZVisualTheme.BLACK_HOLE -> curBeat * 1.05f
                    ZVisualTheme.OLED_BLACK -> 0f
                }
                // Плавная физическая инерция скорости: при переключении трека волна НЕ замирает и НЕ дёргается!
                val targetBase = if (latestPlaying) 0.86f else 0.50f
                val targetOmega = targetBase + (if (latestPlaying) beatAccel else 0f)
                val omegaLerp = if (targetOmega > curOmega) (dt * 14f).coerceIn(0.04f, 0.65f) else (dt * 2.4f).coerceIn(0.015f, 0.22f)
                curOmega += (targetOmega - curOmega) * omegaLerp

                pendingPhase += dt * curOmega
                if (pendingPhase > 6283.185f) pendingPhase -= 6283.185f
                val effMinNs = frameGovernor.effectiveIntervalNanos(baseMinFrameNs, displayHz)
                if (effMinNs == 0L || nowNanos - lastPublishNanos >= effMinNs) {
                    lastPublishNanos = nowNanos
                    phaseAnimState.floatValue = pendingPhase
                    smoothBeatAnimState.floatValue = curBeat
                }
            }
        }
    }
    val phaseState: State<Float>? = if (!paused && visualTheme != ZVisualTheme.OLED_BLACK) phaseAnimState else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { if (it != boxIntSize) boxIntSize = it }
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w < 2f || h < 2f) {
                    return@drawWithCache onDrawBehind {}
                }

                when (visualTheme) {
                    ZVisualTheme.CYBERPUNK -> {
                        val horizonY = h * 0.60f
                        val sunR = min(w * 0.30f, h * 0.155f)
                        val sunCenter = Offset(w * 0.5f, horizonY - sunR * 0.52f)
                        val cityTex = cyberpunkCityTex
                        val cityDstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))

                        val sunBeatGlow = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x66FF4088),
                                0.52f to Color(0x2AFF8A28),
                                1.0f to Color.Transparent
                            ),
                            center = sunCenter,
                            radius = sunR * 2.65f
                        )
                        val gridFloorGlow = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x4A00F0FF),
                                0.42f to Color(0x28FF2A85),
                                1.0f to Color.Transparent
                            ),
                            center = Offset(w * 0.5f, horizonY + (h - horizonY) * 0.08f),
                            radius = w * 0.72f
                        )
                        // Градиент лучей сетки: мягко растворяется у горизонта, ярко светится ближе к пользователю
                        val verticalGridBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x2200F0FF),
                                0.35f to Color(0x5A00F0FF),
                                1.0f to Color(0x90FF2A85)
                            ),
                            startY = horizonY,
                            endY = h
                        )

                        val starCount = if (liteMode) 20 else 34
                        data class Star(val x: Float, val y: Float, val r: Float, val a: Float)
                        val stars = Array(starCount) { i ->
                            Star(
                                x = w * hash01(i * 29 + 7),
                                y = horizonY * (0.04f + 0.56f * hash01(i * 61 + 13)),
                                r = 0.8f + 1.3f * hash01(i * 17 + 3),
                                a = 0.24f + 0.52f * hash01(i * 83 + 5)
                            )
                        }

                        val verticalGridPath = Path().apply {
                            for (idx in 0 until 13) {
                                val t = (idx - 6) / 6f
                                moveTo(w * 0.5f + t * w * 0.44f, horizonY)
                                lineTo(w * 0.5f + t * w * 1.92f, h)
                            }
                        }

                        onDrawBehind {
                            val p = phaseState?.value ?: 0f
                            val beat = smoothBeatAnimState.floatValue

                            if (useGpuCyberpunk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cyberpunkShaderHolder is GpuCyberpunkShaderDrawer.Holder) {
                                val drawn = GpuCyberpunkShaderDrawer.draw(
                                    scope = this,
                                    timeSec = p,
                                    beat = beat,
                                    tilt = tiltState?.value ?: Offset.Zero,
                                    intensity = 1.0f,
                                    holder = cyberpunkShaderHolder
                                )
                                if (drawn) {
                                    // Subtle foreground bokeh raindrops & anamorphic glint over the rendered city
                                    for (i in 0 until 8) {
                                        val bx = w * hash01(i * 43 + 11)
                                        val by = ((h * hash01(i * 71 + 19)) + p * (28f + 16f * hash01(i * 13))) % h
                                        val br = 2.4f + 4.8f * hash01(i * 31 + 5)
                                        val bCol = if (i % 2 == 0) Color(0x2800F0FF) else Color(0x22FF2A85)
                                        drawCircle(bCol, radius = br, center = Offset(bx, by))
                                    }
                                    return@onDrawBehind
                                }
                            }

                            if (cityTex != null) {
                                drawImage(
                                    image = cityTex,
                                    dstSize = cityDstSize,
                                    filterQuality = imgFilter
                                )
                            } else {
                                drawRect(Color(0xFF0A0416))
                            }

                            drawAtmosphericOverlayIfSupported(
                                holder = gpuShaderHolder,
                                liteMode = liteMode,
                                colorA = Color(0xFF1A0630),
                                colorB = Color(0xFFFF2A85),
                                colorC = Color(0xFF00F0FF),
                                timeSec = p,
                                beat = beat,
                                tilt = tiltState?.value ?: Offset.Zero,
                                centerYFraction = centerYFraction,
                                intensity = 0.28f
                            )

                            for (st in stars) {
                                val tw = 0.60f + 0.40f * sin(p * 1.4f + st.x * 0.02f)
                                drawCircle(Color(0xFFEAF4FF).copy(alpha = st.a * tw), radius = st.r, center = Offset(st.x, st.y))
                            }

                            if (beat > 0.02f) {
                                drawCircle(
                                    brush = sunBeatGlow,
                                    radius = sunR * (2.35f + beat * 0.45f),
                                    center = sunCenter,
                                    alpha = (beat * 0.85f).coerceAtMost(0.95f)
                                )
                            }

                            drawCircle(
                                brush = gridFloorGlow,
                                radius = w * (0.66f + beat * 0.14f),
                                center = Offset(w * 0.5f, horizonY + (h - horizonY) * 0.08f),
                                alpha = (0.58f + beat * 0.42f).coerceAtMost(1f)
                            )

                            drawPath(verticalGridPath, brush = verticalGridBrush, style = STROKE_1_35)

                            val scrollFrac = (p * 0.88f) % 1f
                            val gridSpan = h - horizonY
                            for (r in 0 until 10) {
                                val lin = ((r + scrollFrac) * 0.1f).coerceIn(0.001f, 1f)
                                val ry = horizonY + (lin * lin) * gridSpan
                                val fadeA = (smoothStep01(0.04f, 0.34f, lin) * (0.52f + beat * 0.30f)).coerceIn(0f, 0.88f)
                                val col = if (r % 2 == 0) Color(0xFFFF2A85).copy(alpha = fadeA) else Color(0xFF00F0FF).copy(alpha = fadeA * 0.90f)
                                drawLine(col, Offset(0f, ry), Offset(w, ry), strokeWidth = 0.9f + lin * 1.3f)
                            }

                            val pulse = (0.76f + 0.22f * sin(p) + beat * 0.34f).coerceIn(0.48f, 1f)
                            drawLine(
                                Color(0xFF00F0FF).copy(alpha = 0.26f * pulse),
                                Offset(0f, horizonY),
                                Offset(w, horizonY),
                                strokeWidth = 10f + beat * 6f
                            )
                            drawLine(
                                Color(0xFF9DF8FF).copy(alpha = 0.88f * pulse),
                                Offset(0f, horizonY),
                                Offset(w, horizonY),
                                strokeWidth = 2.0f + beat * 1.8f
                            )
                        }
                    }

                    ZVisualTheme.ARTHAS_SECRET -> {
                        // «⚔ Вихрь Скорби • Секрет» — 1:1 порт PC WaveStyle_Pulsar.cpp + WidgetUI_Draw.cpp:
                        // глубокий объёмный циклон, мягкое полупрозрачное ядро, руническая аура (тающая внизу),
                        // прозрачная ледяная бахрома сверху и тончайшая морозная пыль как единая картина!
                        val center = Offset(w * 0.5f, h * centerYFraction)
                        val minDim = min(w, h)
                        val coverHalf = minDim * 0.185f
                        val safeCoverR = coverHalf * 1.54f
                        val bgRadius = hypot(max(center.x, w - center.x), max(center.y, h - center.y)) * 1.08f
                        val vortexRadius = max(bgRadius * 0.98f, minDim * 0.98f)
                        val vortexDstSize = (vortexRadius * 2.04f).roundToInt()
                        val vortexHalfInt = vortexDstSize / 2

                        val bgBrush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.00f to Color(0xFF061B3E),
                                0.38f to Color(0xFF031026),
                                0.74f to Color(0xFF020916),
                                1.00f to Color(0xFF01040B)
                            ),
                            center = center,
                            radius = bgRadius
                        )
                        val coreGlowBrush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.00f to Color(0x7A48DCFF),
                                0.30f to Color(0x4A1886EB),
                                0.65f to Color(0x1C0A3890),
                                1.00f to Color.Transparent
                            ),
                            center = center,
                            radius = safeCoverR * 2.25f
                        )
                        val topFrostCrust = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color(0x52C8F2FF),
                                0.35f to Color(0x2258C8FF),
                                1.00f to Color.Transparent
                            ),
                            startY = 0f,
                            endY = 14.dp.toPx()
                        )
                        val bottomDepthVeil = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                1.00f to Color(0x55020814)
                            ),
                            startY = h * 0.74f,
                            endY = h
                        )
                        val rimVignette = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Transparent,
                                0.62f to Color.Transparent,
                                1.00f to Color(0xBF01040C)
                            ),
                            center = center,
                            radius = bgRadius
                        )

                        // Предвычисленная полупрозрачная бахрома сосулек (0 аллокаций в onDrawBehind!)
                        data class CachedIcicle(
                            val leftPath: Path,
                            val rightPath: Path,
                            val edgeStart: Offset,
                            val edgeEnd: Offset,
                            val baseAlpha: Float
                        )
                        val maxIcicleLen = 26.dp.toPx()
                        val icicles = ArrayList<CachedIcicle>(40)
                        run {
                            var xPos = 3.dp.toPx()
                            var idx = 0
                            while (xPos < w - 3.dp.toPx()) {
                                val rW = hash01(idx * 17 + 3)
                                val rL = hash01(idx * 31 + 11)
                                val rS = hash01(idx * 47 + 19)
                                val halfW = lerpF(2.0.dp.toPx(), 4.8.dp.toPx(), rW)
                                if (xPos + halfW > w) break
                                val cluster = 0.62f + 0.38f * sin((xPos / w) * 14f + 0.7f)
                                val lenFactor = 0.28f + 0.72f * rL.pow(1.25f)
                                val len = (maxIcicleLen * lenFactor * cluster).coerceAtLeast(6.dp.toPx())
                                val tipShift = (rS - 0.5f) * halfW * 0.9f
                                val tipX = xPos + tipShift
                                val midTopX = xPos
                                val midBotX = xPos + tipShift * 0.55f
                                val midY = len * 0.55f

                                val leftPath = Path().apply {
                                    moveTo(xPos - halfW, 0f)
                                    lineTo(midTopX, 0f)
                                    lineTo(tipX, len)
                                    lineTo(midBotX - halfW * 0.36f, midY)
                                    close()
                                }
                                val rightPath = Path().apply {
                                    moveTo(midTopX, 0f)
                                    lineTo(xPos + halfW, 0f)
                                    lineTo(midBotX + halfW * 0.36f, midY)
                                    lineTo(tipX, len)
                                    close()
                                }
                                icicles.add(
                                    CachedIcicle(
                                        leftPath = leftPath,
                                        rightPath = rightPath,
                                        edgeStart = Offset(xPos - halfW * 0.85f, 0f),
                                        edgeEnd = Offset(tipX, len * 0.88f),
                                        baseAlpha = (0.42f + 0.26f * lenFactor) * 0.54f
                                    )
                                )
                                xPos += halfW * 1.9f + lerpF(2.dp.toPx(), 7.dp.toPx(), hash01(idx * 61 + 29))
                                idx++
                            }
                        }
                        val icicleLeftBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x98D8F6FF),
                                0.55f to Color(0x5288DCFF),
                                1.0f to Color.Transparent
                            ),
                            startY = 0f,
                            endY = maxIcicleLen
                        )
                        val icicleRightBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x6E70D0FF),
                                0.55f to Color(0x362C96E8),
                                1.0f to Color.Transparent
                            ),
                            startY = 0f,
                            endY = maxIcicleLen
                        )

                        val moteCount = if (liteMode) 18 else 42
                        data class FrostMote(val s1: Float, val s2: Float, val s3: Float, val s4: Float, val streak: Boolean, val glint: Boolean, val wisp: Boolean)
                        val frostMotes = Array(moteCount) { i ->
                            FrostMote(
                                s1 = hash01(i * 17 + 3),
                                s2 = hash01(i * 31 + 7),
                                s3 = hash01(i * 53 + 11),
                                s4 = hash01(i * 71 + 19),
                                streak = (i % 3 == 0),
                                glint = (i % 6 == 0),
                                wisp = (i % 5 == 0)
                            )
                        }
                        val tiltMaxPx = 14.dp.toPx()
                        val topMistH = 14.dp.toPx()

                        onDrawBehind {
                            val p = phaseState?.value ?: 0f
                            val beat = smoothBeatAnimState.floatValue
                            val deg = (p * 180f / PI.toFloat())
                            val vortexScale = 1f + beat * 0.068f
                            val tilt = tiltState?.value ?: Offset.Zero
                            val tiltPx = Offset(tilt.x * tiltMaxPx, tilt.y * tiltMaxPx)
                            val vortexCenter = center + tiltPx
                            val haloCenter = center + tiltPx * 0.45f

                            drawRect(bgBrush)
                            // 1. Живой процедурный AGSL-вихрь (Android 13+, !liteMode): без статичной текстуры и без сегментов
                            val gpuVortexDrawn = drawArthasFrostOverlayIfSupported(
                                holder = arthasShaderHolder,
                                liteMode = liteMode,
                                timeSec = p,
                                beat = beat,
                                tilt = tilt,
                                centerYFraction = centerYFraction,
                                intensity = 1.0f
                            )

                            // Фоллбэк для API 26–32 / liteMode: гладкие бесшовные текстуры циклона
                            if (!gpuVortexDrawn) {
                                translate(vortexCenter.x, vortexCenter.y) {
                                    scale(scaleX = vortexScale, scaleY = vortexScale * 0.94f, pivot = Offset.Zero) {
                                        secretCycloneOuterTex?.let { tex ->
                                            rotate(degrees = -deg * 0.56f, pivot = Offset.Zero) {
                                                drawImage(
                                                    image = tex,
                                                    dstOffset = IntOffset(-vortexHalfInt, -vortexHalfInt),
                                                    dstSize = IntSize(vortexDstSize, vortexDstSize),
                                                    alpha = (0.88f + beat * 0.08f).coerceAtMost(0.96f),
                                                    filterQuality = imgFilter
                                                )
                                            }
                                        }
                                        secretCycloneInnerTex?.let { tex ->
                                            rotate(degrees = -deg * 1.08f, pivot = Offset.Zero) {
                                                drawImage(
                                                    image = tex,
                                                    dstOffset = IntOffset(-vortexHalfInt, -vortexHalfInt),
                                                    dstSize = IntSize(vortexDstSize, vortexDstSize),
                                                    alpha = (0.78f + beat * 0.14f).coerceAtMost(0.92f),
                                                    filterQuality = imgFilter
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Мягкое полупрозрачное свечение душ за обложкой (без слепящего белого пятна)
                            drawCircle(
                                brush = coreGlowBrush,
                                radius = safeCoverR * (1.88f + beat * 0.24f),
                                center = haloCenter,
                                alpha = (0.86f + beat * 0.14f).coerceAtMost(1f)
                            )

                            val twoPi = (2.0 * PI).toFloat()

                            // Фоллбэк ударной волны баса (на API 33+ её органично подсвечивает сам AGSL-шейдер по гребням)
                            if (!gpuVortexDrawn && beat > 0.06f) {
                                val waveFrac = (p * 0.48f) % 1f
                                val waveR = safeCoverR + waveFrac * (coverHalf * 0.95f)
                                val waveA = ((1f - waveFrac) * beat * 0.34f).coerceIn(0f, 0.36f)
                                drawCircle(
                                    color = Color(0xFF72EEFF).copy(alpha = waveA),
                                    radius = waveR,
                                    center = haloCenter,
                                    style = STROKE_1_1
                                )
                            }

                            // 3. 42 разноглубинных частиц вьюги: хвостатые духи-огоньки, ледяные полосы ветра и блики
                            val normP = p * (1f / twoPi)
                            for (i in frostMotes.indices) {
                                val fm = frostMotes[i]
                                val rawLife = (normP * (0.28f + 0.36f * fm.s1) + fm.s2) % 1f
                                val rCur = lerpF(safeCoverR * 0.84f, vortexRadius * 0.90f, lerpF(0.16f, 0.98f, rawLife))
                                val ang = -p * (0.34f + 0.28f * fm.s3) + twoPi * fm.s2
                                val mx = vortexCenter.x + cos(ang) * rCur
                                val my = vortexCenter.y + sin(ang) * rCur * 0.94f
                                val fadeEdge = smoothStep01(0f, 0.16f, rawLife) * (1f - smoothStep01(0.78f, 1f, rawLife))
                                val shimmer = 0.50f + 0.50f * (0.5f + 0.5f * sin(p * (1.8f + 1.4f * fm.s4) + i * 2.1f))
                                val moteA = (0.68f * fadeEdge * shimmer * (0.90f + 0.14f * beat)).coerceIn(0f, 0.78f)
                                if (moteA <= 0.03f) continue
                                val mPos = Offset(mx, my)
                                if (fm.wisp) {
                                    // Trailing Soul-Wisp: luminous cyan-white orb head + 2 tapered curved tail segments
                                    val ang1 = ang + 0.08f
                                    val ang2 = ang + 0.18f
                                    val r1 = rCur * 1.012f
                                    val r2 = rCur * 1.028f
                                    val t1 = Offset(vortexCenter.x + cos(ang1) * r1, vortexCenter.y + sin(ang1) * r1 * 0.94f)
                                    val t2 = Offset(vortexCenter.x + cos(ang2) * r2, vortexCenter.y + sin(ang2) * r2 * 0.94f)
                                    drawLine(Color(0xFF42DCFF).copy(alpha = moteA * 0.50f), mPos, t1, strokeWidth = 2.6f, cap = StrokeCap.Round)
                                    drawLine(Color(0xFF1A96FF).copy(alpha = moteA * 0.26f), t1, t2, strokeWidth = 1.4f, cap = StrokeCap.Round)
                                    val headR = (1.6.dp.toPx() + 1.0.dp.toPx() * fm.s3) * (1f + beat * 0.10f)
                                    drawCircle(Color(0xFF44ECFF).copy(alpha = moteA * 0.34f), radius = headR * 2.4f, center = mPos)
                                    drawCircle(Color(0xFFEAFEFF).copy(alpha = moteA), radius = headR, center = mPos)
                                } else if (fm.glint) {
                                    drawCosmicSparkle(
                                        center = mPos,
                                        radius = (3.2.dp.toPx() + 2.8.dp.toPx() * fm.s3) * (1f + beat * 0.10f),
                                        color = Color(0xFFD6F9FF),
                                        alpha = moteA * 0.92f
                                    )
                                } else if (fm.streak) {
                                    val tx = -sin(ang)
                                    val ty = cos(ang) * 0.94f
                                    val streakLen = (6.dp.toPx() + 8.dp.toPx() * fm.s4) * (1f + beat * 0.14f)
                                    drawLine(
                                        color = Color(0xFF96EEFF).copy(alpha = moteA * 0.52f),
                                        start = Offset(mx - tx * streakLen * 0.5f, my - ty * streakLen * 0.5f),
                                        end = Offset(mx + tx * streakLen * 0.5f, my + ty * streakLen * 0.5f),
                                        strokeWidth = 1.0f + fm.s3 * 0.7f,
                                        cap = StrokeCap.Round
                                    )
                                } else {
                                    val rDot = (0.9.dp.toPx() + 1.1.dp.toPx() * fm.s3) * (1f + beat * 0.08f)
                                    drawCircle(Color(0xFF3CC8FF).copy(alpha = moteA * 0.24f), radius = rDot * 2.1f, center = mPos)
                                    drawCircle(Color(0xFFE8FAFF).copy(alpha = moteA), radius = rDot, center = mPos)
                                }
                            }

                            // 5. Ледяная бахрома сосулек Цитадели с переливом граней
                            drawRect(topFrostCrust, size = Size(w, topMistH))
                            drawLine(Color(0x5CE0F8FF), Offset(0f, 0.5f), Offset(w, 0.5f), strokeWidth = 1.dp.toPx())
                            for (idx in icicles.indices) {
                                val ic = icicles[idx]
                                val icGlint = 0.72f + 0.28f * sin(p * 1.6f + idx * 0.85f)
                                drawPath(ic.leftPath, icicleLeftBrush, alpha = ic.baseAlpha)
                                drawPath(ic.rightPath, icicleRightBrush, alpha = ic.baseAlpha)
                                drawLine(
                                    Color(0xA8ECFCFF).copy(alpha = (ic.baseAlpha * 1.1f * icGlint).coerceAtMost(0.92f)),
                                    ic.edgeStart,
                                    ic.edgeEnd,
                                    strokeWidth = 0.85f
                                )
                            }

                            drawRect(bottomDepthVeil)
                            drawRect(rimVignette)
                        }
                    }

                    ZVisualTheme.BLACK_HOLE -> {
                        // ЧЁРНАЯ ДЫРА ГАРГАНТЮА (60–144 FPS): предвычисленная гравитационная геометрия + доплеровские струи плазмы!
                        val center = Offset(w * 0.5f, h * centerYFraction)
                        val minDim = min(w, h)
                        val gargDstSize = (minDim * 1.18f).roundToInt()
                        val gargHalf = gargDstSize / 2
                        val holeR = gargDstSize * 0.168f
                        val rollRad = -0.235f
                        val csD = cos(rollRad)
                        val snD = sin(rollRad)

                        val bgBrush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xFF0A1026),
                                0.45f to Color(0xFF040712),
                                0.85f to Color(0xFF020308),
                                1.0f to Color(0xFF010104)
                            ),
                            center = center,
                            radius = max(w, h) * 0.85f
                        )
                        val coreHaloBrush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.42f to Color(0x4478B8FF),
                                0.68f to Color(0x249B6BFF),
                                1.0f to Color.Transparent
                            ),
                            center = center,
                            radius = holeR * 2.55f
                        )

                        // Звёзды фильтруются за пределами горизонта событий ОДИН раз в drawWithCache (0 hypot на кадр!)
                        data class SpaceStar(val x: Float, val y: Float, val r: Float, val a: Float, val sparkle: Boolean)
                        val rawStarCount = if (liteMode) 36 else 58
                        val stars = ArrayList<SpaceStar>(rawStarCount)
                        for (i in 0 until rawStarCount) {
                            val sx = w * hash01(i * 43 + 11)
                            val sy = h * (0.03f + 0.90f * hash01(i * 79 + 3))
                            if (hypot(sx - center.x, sy - center.y) > holeR * 1.12f) {
                                stars.add(
                                    SpaceStar(
                                        x = sx,
                                        y = sy,
                                        r = 0.8f + 1.6f * hash01(i * 23 + 7),
                                        a = 0.22f + 0.58f * hash01(i * 59 + 17),
                                        sparkle = (!liteMode && i % 6 == 0)
                                    )
                                )
                            }
                        }

                        // Предвычисляем 3 траектории экваториальных релятивистских дуг (0 вызовов exp()/cos()/sin() вершин на кадр!)
                        val arcLutSize = 48
                        val streamCount = 3
                        val lutX = Array(streamCount) { FloatArray(arcLutSize) }
                        val lutY = Array(streamCount) { FloatArray(arcLutSize) }
                        for (sIdx in 0 until streamCount) {
                            val u = 0.13f + sIdx * 0.24f
                            val rFlat = holeR * (1.04f + u * 2.15f)
                            for (k in 0 until arcLutSize) {
                                val phi = (-0.22 + (PI + 0.44) * (k.toFloat() / (arcLutSize - 1))).toFloat()
                                val xEq = cos(phi) * rFlat
                                val pinchX = xEq / (holeR * 1.28f)
                                val gravPinch = 1f - 0.12f * kotlin.math.exp(-pinchX * pinchX)
                                val yEq = sin(phi) * rFlat * 0.185f * gravPinch
                                lutX[sIdx][k] = xEq * csD - yEq * snD
                                lutY[sIdx][k] = xEq * snD + yEq * csD
                            }
                        }
                        val plasmaFlowPath = Path()

                        onDrawBehind {
                            val p = phaseState?.value ?: 0f
                            val beat = smoothBeatAnimState.floatValue

                            drawRect(bgBrush)
                            drawAtmosphericOverlayIfSupported(
                                holder = gpuShaderHolder,
                                liteMode = liteMode,
                                colorA = Color(0xFF050814),
                                colorB = Color(0xFF1A3A72),
                                colorC = Color(0xFFBFE6FF),
                                timeSec = p,
                                beat = beat,
                                tilt = tiltState?.value ?: Offset.Zero,
                                centerYFraction = centerYFraction,
                                intensity = 0.24f
                            )

                            for (st in stars) {
                                val tw = 0.62f + 0.38f * sin(p * 1.4f + st.x * 0.025f + st.y * 0.015f)
                                val pos = Offset(st.x, st.y)
                                if (st.sparkle) {
                                    drawCosmicSparkle(pos, radius = st.r * 3.4f, color = Color(0xFFD8EEFF), alpha = st.a * tw)
                                } else {
                                    drawCircle(Color(0xFFEAF4FF).copy(alpha = st.a * tw), radius = st.r, center = pos)
                                }
                            }

                            drawCircle(
                                brush = coreHaloBrush,
                                radius = holeR * (2.45f + beat * 0.36f),
                                center = center,
                                alpha = (0.78f + beat * 0.22f).coerceAtMost(1f)
                            )

                            val bhScale = 1f + beat * 0.058f + 0.012f * sin(p * 0.9f)
                            val wobbleDeg = sin(p * 0.55f) * 1.6f
                            gargantuaTex?.let { tex ->
                                translate(center.x, center.y) {
                                    rotate(degrees = wobbleDeg, pivot = Offset.Zero) {
                                        scale(scaleX = bhScale, scaleY = bhScale, pivot = Offset.Zero) {
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-gargHalf, -gargHalf),
                                                dstSize = IntSize(gargDstSize, gargDstSize),
                                                alpha = (0.93f + beat * 0.07f).coerceAtMost(1f),
                                                filterQuality = imgFilter
                                            )
                                        }
                                    }
                                }
                            }

                            // Пульс фотонного кольца + бегущие доплеровские струи плазмы по предвычисленной LUT
                            val bhBeatIdx = (beat * 16f).roundToInt().coerceIn(0, 16)
                            drawCircle(
                                color = Color(0xFFE8FAFF).copy(alpha = (0.50f + beat * 0.40f).coerceAtMost(0.96f)),
                                radius = holeR * 1.006f * bhScale,
                                center = center,
                                style = PHOTON_RING_STROKES[bhBeatIdx]
                            )

                            for (sIdx in 0 until streamCount) {
                                plasmaFlowPath.reset()
                                val xs = lutX[sIdx]
                                val ys = lutY[sIdx]
                                val phaseOff = p * (1.42f - sIdx * 0.26f) + sIdx * 1.7f
                                val sweepCenter = (0.46f - 0.26f * sin(phaseOff)).coerceIn(0.16f, 0.84f)
                                val halfSpan = 0.22f + 0.08f * beat
                                val kStart = ((sweepCenter - halfSpan) * (arcLutSize - 1)).toInt().coerceIn(0, arcLutSize - 3)
                                val kEnd = ((sweepCenter + halfSpan) * (arcLutSize - 1)).toInt().coerceIn(kStart + 2, arcLutSize - 1)
                                for (k in kStart..kEnd) {
                                    val px = center.x + xs[k] * bhScale
                                    val py = center.y + ys[k] * bhScale
                                    if (k == kStart) plasmaFlowPath.moveTo(px, py) else plasmaFlowPath.lineTo(px, py)
                                }
                                // Релятивистское доплеровское усиление яркости на приближающемся крыле диска
                                val doppler = (1.15f - sweepCenter * 0.45f).coerceIn(0.65f, 1.15f)
                                val streamCol = if (sIdx == 0) Color(0xDDEEF9FF) else Color(0x948CC8FF)
                                drawPath(
                                    path = plasmaFlowPath,
                                    color = streamCol.copy(alpha = (streamCol.alpha * doppler * (0.68f + 0.34f * beat)).coerceIn(0f, 0.96f)),
                                    style = if (sIdx == 0) PLASMA_STROKES_0[bhBeatIdx] else PLASMA_STROKES_1[bhBeatIdx]
                                )
                            }
                        }
                    }

                    ZVisualTheme.OLED_BLACK -> {
                        val bg = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to blendDark(Color(0xFF0E1018), smoothAura, 0.12f),
                                0.24f to Color(0xFF040407),
                                0.52f to Color.Black,
                                1.0f to Color.Black
                            )
                        )
                        onDrawBehind { drawRect(bg) }
                    }

                    ZVisualTheme.VINYL_SUNSET -> {
                        // «ПИНТЕРЕСТ • ВИНИЛ & ЗАКАТ»: тёплый золотой час, ламповый закатный ореол
                        // и фотореалистичная вращающаяся виниловая пластинка за обложкой!
                        val center = Offset(w * 0.5f, h * centerYFraction)
                        val minDim = min(w, h)
                        val discSize = (minDim * 0.98f).roundToInt()
                        val discHalf = discSize / 2

                        val sunsetGold = Color(0xFFFFA94D)
                        val sunsetRose = blendDark(Color(0xFFFF5E62), smoothAura, 0.30f)
                        val warmBg = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to blendDark(Color(0xFF2B1214), smoothAura, 0.24f),
                                0.36f to Color(0xFF3A1813),
                                0.72f to Color(0xFF14090B),
                                1.00f to Color(0xFF070406)
                            )
                        )
                        val sunbeamGlow = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to sunsetGold.copy(alpha = 0.46f),
                                0.45f to sunsetRose.copy(alpha = 0.24f),
                                0.82f to Color(0x18FF8C42),
                                1.0f to Color.Transparent
                            ),
                            center = center,
                            radius = minDim * 0.74f
                        )
                        val cornerWarmth = Brush.radialGradient(
                            listOf(Color(0x40FFB05C), Color.Transparent),
                            center = Offset(w * 0.15f, h * 0.12f),
                            radius = w * 0.90f
                        )

                        val dustCount = if (liteMode) 14 else 24
                        data class WarmMote(val xF: Float, val yF: Float, val sz: Float, val spd: Float)
                        val motes = Array(dustCount) { i ->
                            WarmMote(
                                xF = 0.08f + 0.84f * hash01(i * 31 + 9),
                                yF = 0.06f + 0.80f * hash01(i * 47 + 15),
                                sz = 1.5f + 2.6f * hash01(i * 73 + 5),
                                spd = 0.35f + 0.65f * hash01(i * 19 + 21)
                            )
                        }

                        onDrawBehind {
                            val p = phaseState?.value ?: 0f
                            val beat = smoothBeatAnimState.floatValue
                            val spinDeg = (p * 180f / PI.toFloat()) * 0.46f

                            drawRect(warmBg)
                            drawRect(cornerWarmth)
                            drawAtmosphericOverlayIfSupported(
                                holder = gpuShaderHolder,
                                liteMode = liteMode,
                                colorA = Color(0xFF28100A),
                                colorB = Color(0xFFC45B2A),
                                colorC = Color(0xFFFFCA76),
                                timeSec = p,
                                beat = beat,
                                tilt = tiltState?.value ?: Offset.Zero,
                                centerYFraction = centerYFraction,
                                intensity = 0.28f
                            )

                            val glowScale = 1f + 0.03f * sin(p * 1.1f) + beat * 0.13f
                            drawCircle(sunbeamGlow, radius = minDim * 0.74f * glowScale, center = center)

                            // Вращающийся виниловый диск прямо за обложкой трека
                            vinylDiscTex?.let { tex ->
                                translate(center.x, center.y) {
                                    val sc = 1f + beat * 0.045f
                                    scale(sc, sc, pivot = Offset.Zero) {
                                        rotate(degrees = spinDeg, pivot = Offset.Zero) {
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-discHalf, -discHalf),
                                                dstSize = IntSize(discSize, discSize),
                                                alpha = 0.95f,
                                                filterQuality = imgFilter
                                            )
                                        }
                                    }
                                }
                            }

                            // Тёплая золотая пыль в лучах заката
                            for (i in motes.indices) {
                                val m = motes[i]
                                val mx = w * m.xF + sin(p * 0.5f * m.spd + i * 1.5f) * 16f
                                val driftY = ((m.yF - (p * 0.016f * m.spd)) % 1f + 1f) % 1f
                                val my = h * (0.05f + driftY * 0.84f)
                                val tw = 0.45f + 0.55f * (0.5f + 0.5f * sin(p * (1.4f + m.spd) + i * 2.7f))
                                val a = (0.68f * tw * (0.85f + beat * 0.30f)).coerceIn(0f, 0.88f)
                                val pos = Offset(mx, my)
                                drawCircle(sunsetGold.copy(alpha = a * 0.28f), radius = m.sz * 3.0f, center = pos)
                                drawCircle(Color(0xFFFFE8C8).copy(alpha = a), radius = m.sz, center = pos)
                            }
                        }
                    }

                    ZVisualTheme.LIQUID_CHROME -> {
                        // «ПИНТЕРЕСТ • ЖИДКИЙ ХРОМ (Y2K)»: голографическая жидкая ртуть,
                        // переливающийся перламутр и острые 4-лучевые звёздные блики!
                        val center = Offset(w * 0.5f, h * centerYFraction)
                        val minDim = min(w, h)
                        val chromeSize = (minDim * 1.18f).roundToInt()
                        val chromeHalf = chromeSize / 2

                        val holoLilac = Color(0xFFE9D5FF)
                        val holoIce = Color(0xFF7DD3FC)
                        val holoPink = Color(0xFFF9A8D4)

                        val darkChromeBg = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to blendDark(Color(0xFF141226), smoothAura, 0.20f),
                                0.42f to Color(0xFF0C0B18),
                                0.80f to Color(0xFF06060D),
                                1.00f to Color(0xFF030307)
                            )
                        )
                        val holoCore = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to holoLilac.copy(alpha = 0.34f),
                                0.48f to holoIce.copy(alpha = 0.18f),
                                0.82f to holoPink.copy(alpha = 0.07f),
                                1.0f to Color.Transparent
                            ),
                            center = center,
                            radius = minDim * 0.68f
                        )
                        val topSheen = Brush.radialGradient(
                            listOf(holoIce.copy(alpha = 0.20f), Color.Transparent),
                            center = Offset.Zero,
                            radius = w * 0.75f
                        )
                        val sideSheen = Brush.radialGradient(
                            listOf(holoPink.copy(alpha = 0.18f), Color.Transparent),
                            center = Offset.Zero,
                            radius = w * 0.72f
                        )

                        val starCount = if (liteMode) 12 else 20
                        data class Y2KStar(val xF: Float, val yF: Float, val sz: Float, val spd: Float)
                        val stars = Array(starCount) { i ->
                            Y2KStar(
                                xF = 0.08f + 0.84f * hash01(i * 37 + 11),
                                yF = 0.07f + 0.78f * hash01(i * 61 + 7),
                                sz = 4.5f + 7.5f * hash01(i * 29 + 17),
                                spd = 0.55f + 0.85f * hash01(i * 43 + 3)
                            )
                        }

                        onDrawBehind {
                            val p = phaseState?.value ?: 0f
                            val beat = smoothBeatAnimState.floatValue
                            val deg = (p * 180f / PI.toFloat())

                            drawRect(darkChromeBg)
                            drawAtmosphericOverlayIfSupported(
                                holder = gpuShaderHolder,
                                liteMode = liteMode,
                                colorA = Color(0xFF141828),
                                colorB = Color(0xFF6A80B8),
                                colorC = Color(0xFFE8F4FF),
                                timeSec = p,
                                beat = beat,
                                tilt = tiltState?.value ?: Offset.Zero,
                                centerYFraction = centerYFraction,
                                intensity = 0.32f
                            )
                            translate(w * (0.22f + 0.10f * sin(p * 0.45f)), h * 0.18f) {
                                drawCircle(topSheen, radius = w * 0.75f, center = Offset.Zero)
                            }
                            translate(w * (0.80f + 0.08f * cos(p * 0.40f)), h * 0.52f) {
                                drawCircle(sideSheen, radius = w * 0.72f, center = Offset.Zero)
                            }

                            val breath = 1f + 0.035f * sin(p * 1.2f) + beat * 0.15f
                            drawCircle(holoCore, radius = minDim * 0.68f * breath, center = center)

                            translate(center.x, center.y) {
                                chromeOuterTex?.let { tex ->
                                    val sx = breath * (1f + 0.06f * sin(p * 0.68f))
                                    val sy = breath * (1f + 0.06f * cos(p * 0.58f))
                                    scale(sx, sy, pivot = Offset.Zero) {
                                        rotate(degrees = deg * 0.48f, pivot = Offset.Zero) {
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-chromeHalf, -chromeHalf),
                                                dstSize = IntSize(chromeSize, chromeSize),
                                                alpha = (0.92f + beat * 0.08f).coerceAtMost(1f),
                                                filterQuality = imgFilter
                                            )
                                        }
                                    }
                                }
                                chromeInnerTex?.let { tex ->
                                    val sx2 = breath * (0.96f + 0.07f * cos(p * 0.62f))
                                    val sy2 = breath * (0.96f + 0.07f * sin(p * 0.52f))
                                    scale(sx2, sy2, pivot = Offset.Zero) {
                                        rotate(degrees = -deg * 0.72f, pivot = Offset.Zero) {
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-chromeHalf, -chromeHalf),
                                                dstSize = IntSize(chromeSize, chromeSize),
                                                alpha = (0.84f + beat * 0.16f).coerceAtMost(1f),
                                                filterQuality = imgFilter
                                            )
                                        }
                                    }
                                }
                            }

                            // Острые 4-лучевые звёздные блики Y2K / Pinterest
                            for (i in stars.indices) {
                                val st = stars[i]
                                val sx = w * st.xF + sin(p * 0.42f * st.spd + i * 1.6f) * 12f
                                val sy = h * st.yF + cos(p * 0.36f * st.spd + i * 2.1f) * 10f
                                val tw = (0.5f + 0.5f * sin(p * (1.8f + st.spd) + i * 2.4f)).pow(1.6f)
                                val a = (0.85f * tw * (0.80f + beat * 0.45f)).coerceIn(0f, 0.96f)
                                if (a > 0.08f) {
                                    val col = if (i % 3 == 0) holoIce else if (i % 3 == 1) holoLilac else Color.White
                                    drawCosmicSparkle(
                                        center = Offset(sx, sy),
                                        radius = st.sz * (0.85f + beat * 0.35f),
                                        color = col,
                                        alpha = a
                                    )
                                }
                            }
                        }
                    }

                    ZVisualTheme.YANDEX_AURA -> {
                        // «АУРА ЯНДЕКС • ОРГАНИКА» (как на ПК-фото #1 — мягкие объёмные шёлковые плазменные волны на GPU!):
                        // Вместо жёстких векторных обводок — 2 многослойные BlurMaskFilter-текстуры + цвет обложки (60–144 FPS!)
                        val center = Offset(w * 0.5f, h * centerYFraction)
                        val minDim = min(w, h)
                        val baseRingR = minDim * 0.32f
                        val auraDstSize = (minDim * 1.24f).roundToInt()
                        val auraHalf = auraDstSize / 2

                        val bioCyan = Color(0xFF4CF0FF)
                        val bioAqua = Color(0xFF66FFDA)
                        val auraMain = Color(
                            red = (smoothAura.red * 0.48f + bioCyan.red * 0.52f).coerceIn(0.28f, 1.0f),
                            green = (smoothAura.green * 0.44f + bioCyan.green * 0.56f).coerceIn(0.58f, 1.0f),
                            blue = (smoothAura.blue * 0.44f + bioCyan.blue * 0.56f).coerceIn(0.68f, 1.0f),
                            alpha = 1f
                        )
                        val auraCrest = Color(
                            red = (auraMain.red * 0.35f + 0.65f).coerceIn(0f, 1f),
                            green = (auraMain.green * 0.32f + 0.68f).coerceIn(0f, 1f),
                            blue = 1f,
                            alpha = 1f
                        )
                        val auraSecondary = Color(
                            red = (smoothAura.red * 0.52f + bioAqua.red * 0.48f).coerceIn(0.26f, 0.99f),
                            green = (smoothAura.green * 0.46f + bioAqua.green * 0.54f).coerceIn(0.54f, 1.0f),
                            blue = (smoothAura.blue * 0.48f + 0.46f).coerceIn(0.55f, 1.0f),
                            alpha = 1f
                        )
                        val outerTintFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                            auraMain,
                            androidx.compose.ui.graphics.BlendMode.Modulate
                        )
                        val innerTintFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                            auraSecondary,
                            androidx.compose.ui.graphics.BlendMode.Modulate
                        )
                        val crestTintFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                            auraCrest,
                            androidx.compose.ui.graphics.BlendMode.Modulate
                        )

                        // Заметно более светлый, воздушный фон «Ауры Яндекс» под цвет обложки!
                        val baseGradient = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to blendDark(Color(0xFF214A6E), auraMain, 0.56f),
                                0.42f to blendDark(Color(0xFF173552), auraSecondary, 0.46f),
                                0.78f to blendDark(Color(0xFF0C1C2E), auraMain, 0.24f),
                                1.00f to Color(0xFF060C16)
                            )
                        )
                        val coreBloom = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to auraCrest.copy(alpha = 0.48f),
                                0.28f to auraMain.copy(alpha = 0.56f),
                                0.62f to auraSecondary.copy(alpha = 0.30f),
                                1.0f to Color.Transparent
                            ),
                            center = center,
                            radius = baseRingR * 2.55f
                        )
                        val ambientLeft = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to auraSecondary.copy(alpha = 0.42f),
                                1.0f to Color.Transparent
                            ),
                            center = Offset.Zero,
                            radius = w * 0.85f
                        )
                        val ambientRight = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to auraMain.copy(alpha = 0.40f),
                                1.0f to Color.Transparent
                            ),
                            center = Offset.Zero,
                            radius = w * 0.82f
                        )

                        val moteCount = if (liteMode) 16 else 26
                        data class OrganicDust(val xF: Float, val yF: Float, val spd: Float, val sz: Float, val star: Boolean)
                        val dustMotes = Array(moteCount) { i ->
                            OrganicDust(
                                xF = 0.08f + 0.84f * hash01(i * 29 + 5),
                                yF = 0.08f + 0.78f * hash01(i * 53 + 11),
                                spd = 0.45f + 0.75f * hash01(i * 71 + 3),
                                sz = 1.4f + 2.4f * hash01(i * 37 + 17),
                                star = (i % 4 == 0)
                            )
                        }

                        onDrawBehind {
                            val p = phaseState?.value ?: 0f
                            val beat = smoothBeatAnimState.floatValue
                            val deg = (p * 180f / PI.toFloat())

                            drawRect(baseGradient)
                            drawAtmosphericOverlayIfSupported(
                                holder = gpuShaderHolder,
                                liteMode = liteMode,
                                colorA = auraSecondary,
                                colorB = auraMain,
                                colorC = auraCrest,
                                timeSec = p,
                                beat = beat * 0.55f,
                                tilt = tiltState?.value ?: Offset.Zero,
                                centerYFraction = centerYFraction,
                                intensity = 0.34f
                            )

                            translate(w * (0.20f + 0.08f * sin(p * 0.45f)), h * (0.24f + 0.05f * cos(p * 0.38f))) {
                                drawCircle(ambientLeft, radius = w * 0.78f, center = Offset.Zero)
                            }
                            translate(w * (0.80f + 0.08f * cos(p * 0.42f)), h * (0.50f + 0.06f * sin(p * 0.36f))) {
                                drawCircle(ambientRight, radius = w * 0.76f, center = Offset.Zero)
                            }

                            val breath = 1f + 0.042f * sin(p * 1.45f) + beat * 0.10f
                            drawCircle(
                                brush = coreBloom,
                                radius = baseRingR * 2.48f * breath,
                                center = center
                            )

                            // Мягкие шёлковые волны с деликатным ритмичным откликом под бит (без стробоскопа)
                            translate(center.x, center.y) {
                                organicOuterTex?.let { tex ->
                                    val sx = breath * (1.0f + 0.085f * sin(p * 0.78f))
                                    val sy = breath * (1.0f + 0.085f * cos(p * 0.68f))
                                    scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) {
                                        rotate(degrees = deg * 0.68f, pivot = Offset.Zero) {
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-auraHalf, -auraHalf),
                                                dstSize = IntSize(auraDstSize, auraDstSize),
                                                alpha = 0.94f,
                                                colorFilter = outerTintFilter,
                                                filterQuality = imgFilter
                                            )
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-auraHalf, -auraHalf),
                                                dstSize = IntSize(auraDstSize, auraDstSize),
                                                alpha = (0.18f + beat * 0.11f).coerceAtMost(0.34f),
                                                colorFilter = crestTintFilter,
                                                blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
                                                filterQuality = imgFilter
                                            )
                                        }
                                    }
                                }
                                organicInnerTex?.let { tex ->
                                    val sx2 = breath * (0.98f + 0.095f * cos(p * 0.72f))
                                    val sy2 = breath * (0.98f + 0.095f * sin(p * 0.62f))
                                    scale(scaleX = sx2, scaleY = sy2, pivot = Offset.Zero) {
                                        rotate(degrees = -deg * 0.94f, pivot = Offset.Zero) {
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-auraHalf, -auraHalf),
                                                dstSize = IntSize(auraDstSize, auraDstSize),
                                                alpha = 0.90f,
                                                colorFilter = innerTintFilter,
                                                filterQuality = imgFilter
                                            )
                                            drawImage(
                                                image = tex,
                                                dstOffset = IntOffset(-auraHalf, -auraHalf),
                                                dstSize = IntSize(auraDstSize, auraDstSize),
                                                alpha = (0.15f + beat * 0.09f).coerceAtMost(0.28f),
                                                colorFilter = crestTintFilter,
                                                blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
                                                filterQuality = imgFilter
                                            )
                                        }
                                    }
                                }
                            }

                            for (i in dustMotes.indices) {
                                val dm = dustMotes[i]
                                val mx = w * dm.xF + sin(p * 0.55f * dm.spd + i * 1.7f) * 18f
                                val driftY = ((dm.yF - (p * 0.022f * dm.spd)) % 1f + 1f) % 1f
                                val my = h * (0.06f + driftY * 0.80f)
                                val tw = 0.42f + 0.58f * (0.5f + 0.5f * sin(p * (1.7f + dm.spd) + i * 2.3f))
                                val a = (0.66f * tw * (0.86f + 0.18f * beat)).coerceIn(0f, 0.86f)
                                val pos = Offset(mx, my)
                                if (dm.star) {
                                    drawCosmicSparkle(pos, radius = dm.sz * 3.1f * (1f + beat * 0.25f), color = auraCrest, alpha = a)
                                } else {
                                    drawCircle(auraMain.copy(alpha = a * 0.26f), radius = dm.sz * 2.9f, center = pos)
                                    drawCircle(auraCrest.copy(alpha = a), radius = dm.sz, center = pos)
                                }
                            }
                        }
                    }
                }
            }
    )
}

private data class BladeSpireGeo(
    val litPath: Path,
    val midPath: Path?,
    val darkPath: Path,
    val leftEdge: Path,
    val rightEdge: Path,
    val ridgeStart: Offset,
    val ridgeEnd: Offset,
    val runeStart: Offset?,
    val runeEnd: Offset?,
    val isBackPlate: Boolean
)

/**
 * Брутальный саронитовый Шлем Господства Артаса (Король-Лич) поверх обложки
 * (порт DrawSculptedGlacialCrown + DrawLichKingBladeSpire из ПК-версии ZMusic).
 */
@Composable
fun ArthasHelmCrownOverlay(
    secretMode: Boolean = false,
    onCrownTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    bpmPulseFlow: StateFlow<Float>? = null,
    animate: Boolean = true,
    alphaProvider: (() -> Float)? = null
) {
    val pulseState = rememberSmoothBeatPulse(bpmPulseFlow, enabled = animate && bpmPulseFlow != null)
    val breathPhaseState: State<Float>? = if (animate) {
        val breathTransition = rememberInfiniteTransition(label = "helmBreath")
        breathTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "helmBreathPhase"
        )
    } else null

    val tapMod = if (onCrownTap != null) {
        modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onCrownTap
        )
    } else modifier

    Box(
        modifier = tapMod.drawWithCache {
            val w = size.width
            val h = size.height
            if (w < 2f || h < 2f) {
                return@drawWithCache onDrawBehind {}
            }
            val cx = w * 0.5f

            val coverW = w / 0.96f
            val coverHalf = coverW * 0.5f
            val coverLeftX = cx - coverHalf
            val coverTopY = h * 0.56f
            val coverRounding = coverW * 0.135f
            val halfW = coverHalf * 0.96f
            val baseY = coverTopY + 1.0f
            val mainH = h * 0.78f

            fun evalHelmBrowY(u: Float): Float {
                val au = abs(u)
                val centralPeakDip = (1f - au).coerceIn(0f, 1f).pow(1.55f) * (coverHalf * 0.125f)
                val browArch = (1f - au) * (coverHalf * 0.018f)
                return baseY - 2.0f + centralPeakDip - browArch
            }

            fun buildBladeSpire(
                u: Float,
                baseHalfWFrac: Float,
                tipDxFrac: Float,
                heightMul: Float,
                isBackPlate: Boolean,
                hasBarbs: Boolean,
                hasRuneSlit: Boolean
            ): BladeSpireGeo {
                val baseCenter = Offset(cx + u * halfW, evalHelmBrowY(u) - if (isBackPlate) 2f else 0f)
                val baseHalfW = halfW * baseHalfWFrac
                val tipDx = halfW * tipDxFrac
                val tipDy = -mainH * heightMul
                val tip = Offset(baseCenter.x + tipDx, baseCenter.y + tipDy)
                val len = max(4f, hypot(tipDx, tipDy))
                val ux = tipDx / len
                val uy = tipDy / len
                val nx = -tipDy / len
                val ny = tipDx / len

                fun ptAlong(frac: Float, sideOff: Float): Offset = Offset(
                    baseCenter.x + ux * (len * frac) + nx * sideOff,
                    baseCenter.y + uy * (len * frac) + ny * sideOff
                )

                val baseL = ptAlong(0f, -baseHalfW)
                val baseR = ptAlong(0f, +baseHalfW)

                val litPath = Path()
                var midPath: Path? = null
                val darkPath = Path()
                val leftEdge = Path()
                val rightEdge = Path()

                if (hasBarbs) {
                    val lowL = ptAlong(0.30f, -baseHalfW * 0.72f)
                    val lowR = ptAlong(0.30f, +baseHalfW * 0.72f)
                    val barbL = ptAlong(0.45f, -baseHalfW * 1.10f)
                    val barbR = ptAlong(0.45f, +baseHalfW * 1.10f)
                    val notchL = ptAlong(0.49f, -baseHalfW * 0.56f)
                    val notchR = ptAlong(0.49f, +baseHalfW * 0.56f)
                    val midC = ptAlong(0.46f, 0f)

                    litPath.apply {
                        moveTo(baseL.x, baseL.y)
                        lineTo(lowL.x, lowL.y)
                        lineTo(barbL.x, barbL.y)
                        lineTo(midC.x, midC.y)
                        lineTo(baseCenter.x, baseCenter.y)
                        close()
                        moveTo(notchL.x, notchL.y)
                        lineTo(tip.x, tip.y)
                        lineTo(midC.x, midC.y)
                        close()
                    }
                    midPath = Path().apply {
                        moveTo(barbL.x, barbL.y)
                        lineTo(notchL.x, notchL.y)
                        lineTo(midC.x, midC.y)
                        close()
                        moveTo(barbR.x, barbR.y)
                        lineTo(midC.x, midC.y)
                        lineTo(notchR.x, notchR.y)
                        close()
                    }
                    darkPath.apply {
                        moveTo(baseCenter.x, baseCenter.y)
                        lineTo(midC.x, midC.y)
                        lineTo(barbR.x, barbR.y)
                        lineTo(lowR.x, lowR.y)
                        lineTo(baseR.x, baseR.y)
                        close()
                        moveTo(midC.x, midC.y)
                        lineTo(tip.x, tip.y)
                        lineTo(notchR.x, notchR.y)
                        close()
                    }
                    leftEdge.apply {
                        moveTo(baseL.x, baseL.y)
                        lineTo(lowL.x, lowL.y)
                        lineTo(barbL.x, barbL.y)
                        lineTo(notchL.x, notchL.y)
                        lineTo(tip.x, tip.y)
                    }
                    rightEdge.apply {
                        moveTo(tip.x, tip.y)
                        lineTo(notchR.x, notchR.y)
                        lineTo(barbR.x, barbR.y)
                        lineTo(lowR.x, lowR.y)
                        lineTo(baseR.x, baseR.y)
                    }
                } else {
                    val elbowL = ptAlong(0.38f, -baseHalfW * 0.66f)
                    val elbowR = ptAlong(0.38f, +baseHalfW * 0.66f)
                    val midC = ptAlong(0.40f, 0f)

                    litPath.apply {
                        moveTo(baseL.x, baseL.y)
                        lineTo(elbowL.x, elbowL.y)
                        lineTo(tip.x, tip.y)
                        lineTo(midC.x, midC.y)
                        lineTo(baseCenter.x, baseCenter.y)
                        close()
                    }
                    midPath = Path().apply {
                        moveTo(midC.x, midC.y)
                        lineTo(tip.x, tip.y)
                        lineTo(elbowR.x, elbowR.y)
                        close()
                    }
                    darkPath.apply {
                        moveTo(baseCenter.x, baseCenter.y)
                        lineTo(midC.x, midC.y)
                        lineTo(elbowR.x, elbowR.y)
                        lineTo(baseR.x, baseR.y)
                        close()
                    }
                    leftEdge.apply {
                        moveTo(baseL.x, baseL.y)
                        lineTo(elbowL.x, elbowL.y)
                        lineTo(tip.x, tip.y)
                    }
                    rightEdge.apply {
                        moveTo(tip.x, tip.y)
                        lineTo(elbowR.x, elbowR.y)
                        lineTo(baseR.x, baseR.y)
                    }
                }

                val r0 = if (hasRuneSlit && !isBackPlate) ptAlong(0.12f, 0f) else null
                val r1 = if (hasRuneSlit && !isBackPlate) ptAlong(0.68f, 0f) else null

                return BladeSpireGeo(
                    litPath = litPath,
                    midPath = midPath,
                    darkPath = darkPath,
                    leftEdge = leftEdge,
                    rightEdge = rightEdge,
                    ridgeStart = baseCenter,
                    ridgeEnd = tip,
                    runeStart = r0,
                    runeEnd = r1,
                    isBackPlate = isBackPlate
                )
            }

            val backTeeth = listOf(
                buildBladeSpire(-0.68f, 0.080f, -0.15f, 0.56f, true, false, false),
                buildBladeSpire(-0.25f, 0.088f, -0.05f, 0.66f, true, false, false),
                buildBladeSpire(+0.25f, 0.088f, +0.05f, 0.66f, true, false, false),
                buildBladeSpire(+0.68f, 0.080f, +0.15f, 0.56f, true, false, false)
            )

            data class WebPlate(
                val leftPath: Path,
                val rightPath: Path,
                val topL: Offset,
                val dip: Offset,
                val topR: Offset,
                val seamTop: Offset,
                val seamBot: Offset
            )
            val anchors = floatArrayOf(-0.88f, -0.46f, 0.00f, 0.46f, 0.88f)
            val webPlates = List(4) { k ->
                val uL = anchors[k]
                val uR = anchors[k + 1]
                val xL = cx + uL * halfW
                val xR = cx + uR * halfW
                val xM = (xL + xR) * 0.5f
                val yL = evalHelmBrowY(uL)
                val yR = evalHelmBrowY(uR)
                val yM = evalHelmBrowY((uL + uR) * 0.5f)
                val wallH = if (k == 1 || k == 2) mainH * 0.30f else mainH * 0.22f
                val dipY = yM - wallH * 0.50f
                val pL = Path().apply {
                    moveTo(xL, yL + 1f); lineTo(xL, yL - wallH); lineTo(xM, dipY); lineTo(xM, yM + 1f); close()
                }
                val pR = Path().apply {
                    moveTo(xM, yM + 1f); lineTo(xM, dipY); lineTo(xR, yR - wallH); lineTo(xR, yR + 1f); close()
                }
                WebPlate(
                    leftPath = pL,
                    rightPath = pR,
                    topL = Offset(xL, yL - wallH),
                    dip = Offset(xM, dipY),
                    topR = Offset(xR, yR - wallH),
                    seamTop = Offset(xM, dipY + 3f),
                    seamBot = Offset(xM, yM - 1f)
                )
            }

            val mainSpires = listOf(
                buildBladeSpire(-0.90f, 0.115f, -0.28f, 0.72f, false, false, false),
                buildBladeSpire(+0.90f, 0.115f, +0.28f, 0.72f, false, false, false),
                buildBladeSpire(-0.46f, 0.138f, -0.10f, 0.90f, false, true, true),
                buildBladeSpire(+0.46f, 0.138f, +0.10f, 0.90f, false, true, true),
                buildBladeSpire(0.00f, 0.175f, 0.00f, 1.14f, false, true, true)
            )

            val browSegs = 20
            val browThick = (coverHalf * 0.115f).coerceIn(8.5f, 16.0f)
            val browTopFace = Path()
            val browBotFace = Path()
            val browTopLine = Path()
            val browMidLine = Path()
            val browBotLine = Path()

            val topPts = Array(browSegs + 1) { s ->
                val u = -1f + 2f * (s.toFloat() / browSegs)
                val x = cx + u * halfW
                val y = evalHelmBrowY(u)
                val bh = browThick * (0.68f + 0.46f * (1f - abs(u)))
                Offset(x, y - bh * 0.50f)
            }
            val midPts = Array(browSegs + 1) { s ->
                val u = -1f + 2f * (s.toFloat() / browSegs)
                val x = cx + u * halfW
                val y = evalHelmBrowY(u)
                val bh = browThick * (0.68f + 0.46f * (1f - abs(u)))
                Offset(x, y + bh * 0.05f)
            }
            val botPts = Array(browSegs + 1) { s ->
                val u = -1f + 2f * (s.toFloat() / browSegs)
                val x = cx + u * halfW
                val y = evalHelmBrowY(u)
                val bh = browThick * (0.68f + 0.46f * (1f - abs(u)))
                Offset(x, y + bh * 0.58f)
            }

            browTopFace.apply {
                moveTo(topPts[0].x, topPts[0].y)
                for (i in 1..browSegs) lineTo(topPts[i].x, topPts[i].y)
                for (i in browSegs downTo 0) lineTo(midPts[i].x, midPts[i].y)
                close()
            }
            browBotFace.apply {
                moveTo(midPts[0].x, midPts[0].y)
                for (i in 1..browSegs) lineTo(midPts[i].x, midPts[i].y)
                for (i in browSegs downTo 0) lineTo(botPts[i].x, botPts[i].y)
                close()
            }
            browTopLine.apply {
                moveTo(topPts[0].x, topPts[0].y)
                for (i in 1..browSegs) lineTo(topPts[i].x, topPts[i].y)
            }
            browMidLine.apply {
                moveTo(midPts[0].x, midPts[0].y)
                for (i in 1..browSegs) lineTo(midPts[i].x, midPts[i].y)
            }
            browBotLine.apply {
                moveTo(botPts[0].x, botPts[0].y)
                for (i in 1..browSegs) lineTo(botPts[i].x, botPts[i].y)
            }

            val cheekGuards = listOf(-1f, 1f).map { side ->
                val edgeX = cx + side * (coverHalf + 1.5f)
                val guardH = (coverHalf * 0.25f).coerceIn(16f, 30f)
                Path().apply {
                    moveTo(edgeX - side * 5.5f, coverTopY - 2f)
                    lineTo(edgeX + side * 4.5f, coverTopY + 5f)
                    lineTo(edgeX + side * 2.0f, coverTopY + guardH)
                    lineTo(edgeX - side * 2.2f, coverTopY + guardH * 0.72f)
                    close()
                }
            }

            val cc = Offset(cx, evalHelmBrowY(0f) + 1.0f)
            val sw = browThick * 1.15f
            val sh = browThick * 1.55f
            val shieldPath = Path().apply {
                moveTo(cc.x, cc.y - sh * 0.92f)
                lineTo(cc.x + sw * 0.85f, cc.y - sh * 0.28f)
                lineTo(cc.x + sw * 0.65f, cc.y + sh * 0.42f)
                lineTo(cc.x, cc.y + sh * 1.05f)
                lineTo(cc.x - sw * 0.65f, cc.y + sh * 0.42f)
                lineTo(cc.x - sw * 0.85f, cc.y - sh * 0.28f)
                close()
            }
            val slitPath = Path().apply {
                val slitH = sh * 0.72f
                val slitW = sw * 0.30f
                moveTo(cc.x, cc.y - slitH)
                lineTo(cc.x + slitW, cc.y)
                lineTo(cc.x, cc.y + slitH)
                lineTo(cc.x - slitW, cc.y)
                close()
            }

            val behindSteelGlow = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0x662DD4FF),
                    0.55f to Color(0x28083EA5),
                    1.0f to Color.Transparent
                ),
                center = Offset(cx, baseY - mainH * 0.42f),
                radius = halfW * 1.24f
            )
            val shieldGlow = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xCC48E4FF),
                    0.50f to Color(0x44108AFF),
                    1.0f to Color.Transparent
                ),
                center = cc,
                radius = sw * 2.5f
            )
            val topShadowBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xA8020610),
                    0.55f to Color(0x42020610),
                    1.0f to Color.Transparent
                ),
                startY = coverTopY,
                endY = coverTopY + coverW * 0.14f
            )

            val leftEye = Offset(cx - halfW * 0.34f, evalHelmBrowY(-0.34f) + browThick * 0.96f)
            val rightEye = Offset(cx + halfW * 0.34f, evalHelmBrowY(0.34f) + browThick * 0.96f)
            val eyeGlowR = 13f
            val leftEyeGlow = Brush.radialGradient(
                colorStops = arrayOf(0.0f to Color(0xEE72F6FF), 0.45f to Color(0x661EC8FF), 1.0f to Color.Transparent),
                center = leftEye,
                radius = eyeGlowR + 4f
            )
            val rightEyeGlow = Brush.radialGradient(
                colorStops = arrayOf(0.0f to Color(0xEE72F6FF), 0.45f to Color(0x661EC8FF), 1.0f to Color.Transparent),
                center = rightEye,
                radius = eyeGlowR + 4f
            )
            val leftEyeSlitPath = Path().apply {
                moveTo(leftEye.x - 8.5f, leftEye.y - 2.4f)
                lineTo(leftEye.x + 6.8f, leftEye.y + 1.5f)
                lineTo(leftEye.x + 2.2f, leftEye.y + 2.8f)
                lineTo(leftEye.x - 7.0f, leftEye.y - 0.1f)
                close()
            }
            val rightEyeSlitPath = Path().apply {
                moveTo(rightEye.x + 8.5f, rightEye.y - 2.4f)
                lineTo(rightEye.x - 6.8f, rightEye.y + 1.5f)
                lineTo(rightEye.x - 2.2f, rightEye.y + 2.8f)
                lineTo(rightEye.x + 7.0f, rightEye.y - 0.1f)
                close()
            }

            // Кованые титаново-обсидиановые градиенты в стиле новой иконки шлема (0 аллокаций на кадре!)
            val steelLitBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF425D7D), Color(0xFF21344D), Color(0xFF101C2E)),
                start = Offset(cx - halfW, baseY - mainH),
                end = Offset(cx + halfW * 0.4f, baseY)
            )
            val steelMidBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF283D58), Color(0xFF121F33), Color(0xFF0A1322)),
                start = Offset(cx, baseY - mainH),
                end = Offset(cx, baseY)
            )
            val steelDarkBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF121E30), Color(0xFF070E1A), Color(0xFF040812)),
                start = Offset(cx - halfW * 0.2f, baseY - mainH),
                end = Offset(cx + halfW, baseY)
            )
            val backSteelLitBrush = Brush.verticalGradient(
                colors = listOf(Color(0xFF253952), Color(0xFF101B2D)),
                startY = baseY - mainH,
                endY = baseY
            )
            val browSteelBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF2A415E), Color(0xFF1A2A40), Color(0xFF0E192A)),
                start = Offset(cx - halfW, coverTopY),
                end = Offset(cx + halfW, coverTopY + browThick)
            )
            val bladeFrostTipGlow = Brush.radialGradient(
                colors = listOf(Color(0x554CEEFF), Color.Transparent),
                center = Offset(cx, baseY - mainH * 1.05f),
                radius = mainH * 0.42f
            )

            val strokeJoin = Stroke(width = 1.5f, join = StrokeJoin.Miter)
            val bladeLeftStroke = Stroke(width = 1.55f, cap = StrokeCap.Round, join = StrokeJoin.Miter)
            val bladeRightStroke = Stroke(width = 1.25f, cap = StrokeCap.Round, join = StrokeJoin.Miter)
            val backLeftStroke = Stroke(width = 1.05f, cap = StrokeCap.Round, join = StrokeJoin.Miter)
            val backRightStroke = Stroke(width = 0.90f, cap = StrokeCap.Round, join = StrokeJoin.Miter)

            fun DrawScope.drawBlade(sp: BladeSpireGeo, beat: Float, pulse: Float) {
                val bevelBright = Color(0xFFB2E8FF).copy(alpha = if (sp.isBackPlate) 0.52f else 0.90f)
                val bevelCool = Color(0xFF4E98CD).copy(alpha = if (sp.isBackPlate) 0.45f else 0.74f)
                val ridgeCol = Color(0xFF87D0F8).copy(alpha = if (sp.isBackPlate) 0.38f else 0.78f)

                drawPath(sp.litPath, if (sp.isBackPlate) backSteelLitBrush else steelLitBrush)
                sp.midPath?.let { drawPath(it, steelMidBrush) }
                drawPath(sp.darkPath, steelDarkBrush)
                drawPath(sp.leftEdge, bevelBright, style = if (sp.isBackPlate) backLeftStroke else bladeLeftStroke)
                drawPath(sp.rightEdge, bevelCool, style = if (sp.isBackPlate) backRightStroke else bladeRightStroke)
                drawLine(ridgeCol, sp.ridgeStart, sp.ridgeEnd, strokeWidth = if (sp.isBackPlate) 0.85f else 1.2f)

                if (sp.runeStart != null && sp.runeEnd != null) {
                    val g = (0.72f + 0.25f * pulse + 0.42f * beat).coerceIn(0.55f, 1.35f)
                    drawLine(
                        color = Color(0xFF14C3FF).copy(alpha = (0.55f * g).coerceAtMost(0.90f)),
                        start = sp.runeStart,
                        end = sp.runeEnd,
                        strokeWidth = 5.4f + beat * 2.4f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFFC3FAFF).copy(alpha = (0.92f * g).coerceAtMost(1.0f)),
                        start = sp.runeStart,
                        end = sp.runeEnd,
                        strokeWidth = 1.85f + beat * 0.6f,
                        cap = StrokeCap.Round
                    )
                }
            }

            val fadeLayerPaint = androidx.compose.ui.graphics.Paint()
            val fadeLayerBounds = androidx.compose.ui.geometry.Rect(
                left = -w * 0.40f,
                top = -h * 0.85f,
                right = w * 1.40f,
                bottom = coverTopY + coverW + 24f
            )

            onDrawBehind {
                val masterAlpha = alphaProvider?.invoke()?.coerceIn(0f, 1f) ?: 1f
                if (masterAlpha <= 0.01f) return@onDrawBehind
                val useFadeLayer = masterAlpha < 0.995f
                if (useFadeLayer) {
                    fadeLayerPaint.alpha = masterAlpha
                    drawContext.canvas.saveLayer(fadeLayerBounds, fadeLayerPaint)
                }
                try {
                val beat = pulseState.value
                val breath = if (breathPhaseState != null) 0.5f + 0.5f * sin(breathPhaseState.value) else 0.45f

                val frameTopLeft = Offset(coverLeftX - 1.5f, coverTopY - 1.5f)
                val frameSize = Size(coverW + 3f, coverW + 3f)
                val rr = CornerRadius(coverRounding + 1.5f, coverRounding + 1.5f)
                val helmBeatIdx = (beat * 16f).roundToInt().coerceIn(0, 16)
                drawRoundRect(
                    color = Color(0xFF1CB9FF).copy(alpha = (0.24f + 0.28f * beat + 0.08f * breath).coerceAtMost(0.68f)),
                    topLeft = Offset(frameTopLeft.x - 2.4f, frameTopLeft.y - 2.4f),
                    size = Size(frameSize.width + 4.8f, frameSize.height + 4.8f),
                    cornerRadius = CornerRadius(coverRounding + 3.8f, coverRounding + 3.8f),
                    style = FRAME_GLOW_STROKES[helmBeatIdx]
                )
                drawRoundRect(
                    color = Color(0xFF080F1C),
                    topLeft = frameTopLeft,
                    size = frameSize,
                    cornerRadius = rr,
                    style = STROKE_3_2
                )
                drawRoundRect(
                    color = Color(0xFF76CEF5).copy(alpha = 0.80f),
                    topLeft = frameTopLeft,
                    size = frameSize,
                    cornerRadius = rr,
                    style = STROKE_1_2
                )

                drawRoundRect(
                    brush = topShadowBrush,
                    topLeft = Offset(coverLeftX + 2f, coverTopY),
                    size = Size(coverW - 4f, coverW * 0.14f),
                    cornerRadius = CornerRadius(coverRounding, coverRounding)
                )
                drawCircle(
                    brush = behindSteelGlow,
                    radius = halfW * (1.20f + beat * 0.14f),
                    center = Offset(cx, baseY - mainH * 0.42f),
                    alpha = (0.80f + 0.20f * beat).coerceAtMost(1f)
                )
                drawCircle(
                    brush = bladeFrostTipGlow,
                    radius = mainH * (0.42f + beat * 0.12f),
                    center = Offset(cx, baseY - mainH * 1.05f),
                    alpha = (0.65f + 0.35f * beat).coerceAtMost(1f)
                )

                for (bt in backTeeth) {
                    drawBlade(bt, beat, breath)
                }

                val seamAlpha = (0.48f + 0.34f * beat + 0.12f * breath).coerceAtMost(0.95f)
                for (wp in webPlates) {
                    drawPath(wp.leftPath, Color(0xFF101A2C))
                    drawPath(wp.rightPath, Color(0xFF09101E))
                    drawLine(Color(0xC88ED6FA), wp.topL, wp.dip, strokeWidth = 1.4f)
                    drawLine(Color(0xB860B2E4), wp.dip, wp.topR, strokeWidth = 1.3f)
                    drawLine(Color(0xFF22CAFF).copy(alpha = seamAlpha), wp.seamTop, wp.seamBot, strokeWidth = 1.5f, cap = StrokeCap.Round)
                }

                for (sp in mainSpires) {
                    drawBlade(sp, beat, breath)
                }

                drawPath(browTopFace, browSteelBrush)
                drawPath(browBotFace, Color(0xFF080F1C))
                drawPath(browTopLine, Color(0xFFA5E0FC), style = strokeJoin)
                drawPath(
                    browMidLine,
                    Color(0xFF24C6FF).copy(alpha = (0.56f + 0.40f * beat + 0.12f * breath).coerceAtMost(1.0f)),
                    style = BROW_MID_STROKES[helmBeatIdx]
                )
                drawPath(browBotLine, Color(0xFF040912), style = strokeJoin)

                for (cg in cheekGuards) {
                    drawPath(cg, Color(0xFF0C1626))
                    drawPath(cg, Color(0xCC7DCEFA), style = STROKE_1_3_MITER)
                }

                drawPath(shieldPath, Color(0xFF0A1220))
                drawPath(shieldPath, Color(0xFFAFE8FF), style = STROKE_1_55_MITER)
                drawCircle(
                    brush = shieldGlow,
                    radius = sw * (2.3f + beat * 0.55f),
                    center = cc,
                    alpha = (0.76f + 0.24f * beat).coerceAtMost(1f)
                )
                drawPath(slitPath, Color(0xFFC6FCFF))
                drawPath(slitPath, Color(0xFF24CEFF), style = STROKE_1_35_MITER)

                if (secretMode) {
                    val eyeAlpha = (0.78f + 0.22f * beat).coerceAtMost(1f)
                    val plumeLen = (11f + 9f * beat + 4f * breath)
                    val plumeSway = sin((breathPhaseState?.value ?: 0f) * 2.0f) * 3.8f
                    // Spectral Lich-Fire eye plumes drifting upward from the Helm of Domination
                    drawLine(
                        Color(0xFF28D6FF).copy(alpha = 0.42f * eyeAlpha),
                        leftEye,
                        Offset(leftEye.x - 5.5f + plumeSway, leftEye.y - plumeLen),
                        strokeWidth = 4.2f + beat * 1.4f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        Color(0xFFBFFAFF).copy(alpha = 0.58f * eyeAlpha),
                        leftEye,
                        Offset(leftEye.x - 3.6f + plumeSway * 0.7f, leftEye.y - plumeLen * 0.72f),
                        strokeWidth = 1.8f + beat * 0.6f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        Color(0xFF28D6FF).copy(alpha = 0.42f * eyeAlpha),
                        rightEye,
                        Offset(rightEye.x + 5.5f - plumeSway, rightEye.y - plumeLen),
                        strokeWidth = 4.2f + beat * 1.4f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        Color(0xFFBFFAFF).copy(alpha = 0.58f * eyeAlpha),
                        rightEye,
                        Offset(rightEye.x + 3.6f - plumeSway * 0.7f, rightEye.y - plumeLen * 0.72f),
                        strokeWidth = 1.8f + beat * 0.6f,
                        cap = StrokeCap.Round
                    )
                    // Crown gem cold flame wisp
                    drawLine(
                        Color(0xFF3CEEFF).copy(alpha = 0.36f * eyeAlpha),
                        cc,
                        Offset(cc.x + plumeSway * 0.5f, cc.y - plumeLen * 0.68f),
                        strokeWidth = 2.8f + beat * 0.8f,
                        cap = StrokeCap.Round
                    )

                    drawCircle(leftEyeGlow, radius = eyeGlowR + beat * 4f, center = leftEye, alpha = eyeAlpha)
                    drawCircle(rightEyeGlow, radius = eyeGlowR + beat * 4f, center = rightEye, alpha = eyeAlpha)
                    drawPath(leftEyeSlitPath, Color(0xFF3CEEFF).copy(alpha = eyeAlpha))
                    drawPath(rightEyeSlitPath, Color(0xFF3CEEFF).copy(alpha = eyeAlpha))
                    drawLine(
                        Color(0xFFE8FFFF),
                        Offset(leftEye.x - 6.8f, leftEye.y - 1.5f),
                        Offset(leftEye.x + 5.6f, leftEye.y + 1.5f),
                        strokeWidth = 2.0f + beat * 0.5f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        Color(0xFFE8FFFF),
                        Offset(rightEye.x - 5.6f, rightEye.y + 1.5f),
                        Offset(rightEye.x + 6.8f, rightEye.y - 1.5f),
                        strokeWidth = 2.0f + beat * 0.5f,
                        cap = StrokeCap.Round
                    )
                }
                } finally {
                    if (useFadeLayer) {
                        drawContext.canvas.restore()
                    }
                }
            }
        }
    )
}

@Composable
fun YandexStarburstIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(26.dp)
) {
    Box(
        modifier = modifier.drawWithCache {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val outerR = size.minDimension * 0.48f
            val innerR = size.minDimension * 0.15f
            val rays = 9
            val path = Path().apply {
                for (i in 0 until rays * 2) {
                    val r = if (i % 2 == 0) outerR * (if (i % 4 == 0) 1f else 0.84f) else innerR
                    val ang = (PI * i / rays - PI / 2.0).toFloat()
                    val x = cx + cos(ang) * r
                    val y = cy + sin(ang) * r
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            onDrawBehind {
                drawPath(path, color = tint)
            }
        }
    )
}

@Composable
fun DotMatrixHeartIcon(
    tint: Color = Color.White,
    modifier: Modifier = Modifier.size(30.dp)
) {
    Canvas(modifier = modifier) {
        val mask = DOT_HEART_MASK
        val rows = mask.size
        val cols = mask[0].length
        val cell = min(size.width / cols, size.height / rows)
        val offsetX = (size.width - cell * cols) * 0.5f
        val offsetY = (size.height - cell * rows) * 0.5f
        val dotSz = cell * 0.72f
        val pad = (cell - dotSz) * 0.5f
        val cr = CornerRadius(dotSz * 0.28f, dotSz * 0.28f)

        for (r in 0 until rows) {
            val rowStr = mask[r]
            for (c in 0 until cols) {
                if (rowStr[c] == '1') {
                    val edgeBoost = if (r == 0 || r == rows - 1) 0.86f else 1f
                    drawRoundRect(
                        color = tint.copy(alpha = tint.alpha * edgeBoost),
                        topLeft = Offset(offsetX + c * cell + pad, offsetY + r * cell + pad),
                        size = Size(dotSz, dotSz),
                        cornerRadius = cr
                    )
                }
            }
        }
    }
}

@Composable
fun YandexLikedHeartBadge(modifier: Modifier = Modifier.size(50.dp)) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFFF6D3F),
                        0.55f to Color(0xFFC83418),
                        1.0f to Color(0xFF4E140B)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color(0x55FFFFFF), Color(0x10FFFFFF))
                ),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        DotMatrixHeartIcon(
            tint = Color.White,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
fun YandexYear2026Badge(
    size: Dp = 50.dp,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(width = if (compact) 28.dp else size, height = if (compact) 32.dp else size)
            .clip(RoundedCornerShape(if (compact) 8.dp else 14.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFFFF8C00), Color(0xFFFF1E56), Color(0xFF5B1FFF))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "20",
                color = Color(0xFFFFEB3B),
                fontSize = if (compact) 9.sp else 16.sp,
                lineHeight = if (compact) 10.sp else 16.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "26",
                color = Color(0xFFFFEB3B),
                fontSize = if (compact) 9.sp else 16.sp,
                lineHeight = if (compact) 10.sp else 16.sp,
                fontWeight = FontWeight.Black
            )
        }
    }
}

private fun buildSnowflakeSprites(): Array<ImageBitmap> {
    fun drawBranchPair(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        ang: Float,
        startDist: Float,
        branchLen: Float,
        spreadRad: Float,
        paint: AndroidPaint
    ) {
        val bx = cx + cos(ang) * startDist
        val by = cy + sin(ang) * startDist
        val aL = ang - spreadRad
        val aR = ang + spreadRad
        canvas.drawLine(bx, by, bx + cos(aL) * branchLen, by + sin(aL) * branchLen, paint)
        canvas.drawLine(bx, by, bx + cos(aR) * branchLen, by + sin(aR) * branchLen, paint)
    }

    fun newGlowPaint(cx: Float, cy: Float, r: Float, alphaTop: Int): AndroidPaint =
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            shader = AndroidRadialGradient(
                cx,
                cy,
                r,
                intArrayOf(
                    (alphaTop shl 24) or 0xE6F8FF,
                    ((alphaTop * 3 / 5) shl 24) or 0xB8ECFF,
                    0x00A6E4FF
                ),
                floatArrayOf(0f, 0.45f, 1f),
                AndroidShader.TileMode.CLAMP
            )
        }

    fun strokePaint(colorInt: Int, width: Float): AndroidPaint =
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.STROKE
            strokeCap = AndroidPaint.Cap.ROUND
            strokeJoin = AndroidPaint.Join.ROUND
            strokeWidth = width
            color = colorInt
        }

    fun fillPaint(colorInt: Int): AndroidPaint =
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.FILL
            color = colorInt
        }

    val twoPi = (PI * 2.0).toFloat()
    val step60 = twoPi / 6f

    // Sprite 0 (96x96): Classic 6-Arm Stellar Dendrite
    val s0 = AndroidBitmap.createBitmap(96, 96, AndroidBitmap.Config.ARGB_8888).also { bmp ->
        val c = AndroidCanvas(bmp)
        val cx = 48f
        val cy = 48f
        val armR = 39f
        c.drawCircle(cx, cy, 42f, newGlowPaint(cx, cy, 42f, 0x36))

        val halo = strokePaint(0x528BE4FF.toInt(), 5.2f)
        val core = strokePaint(0xF5F6FCFF.toInt(), 2.2f)
        val branchCore = strokePaint(0xE8F2FAFF.toInt(), 1.85f)
        val branchHalo = strokePaint(0x448BE4FF.toInt(), 4.0f)
        val spread = (55.0 * PI / 180.0).toFloat()

        for (k in 0 until 6) {
            val ang = k * step60
            val ex = cx + cos(ang) * armR
            val ey = cy + sin(ang) * armR
            c.drawLine(cx, cy, ex, ey, halo)
            drawBranchPair(c, cx, cy, ang, armR * 0.42f, armR * 0.28f, spread, branchHalo)
            drawBranchPair(c, cx, cy, ang, armR * 0.72f, armR * 0.20f, spread, branchHalo)
        }
        for (k in 0 until 6) {
            val ang = k * step60
            val ex = cx + cos(ang) * armR
            val ey = cy + sin(ang) * armR
            c.drawLine(cx, cy, ex, ey, core)
            drawBranchPair(c, cx, cy, ang, armR * 0.42f, armR * 0.28f, spread, branchCore)
            drawBranchPair(c, cx, cy, ang, armR * 0.72f, armR * 0.20f, spread, branchCore)
        }
        val hexR = armR * 0.22f
        val hexHalo = strokePaint(0x448BE4FF.toInt(), 3.6f)
        val hexCore = strokePaint(0xEBF6FCFF.toInt(), 1.6f)
        for (k in 0 until 6) {
            val a0 = k * step60
            val a1 = (k + 1) * step60
            c.drawLine(cx + cos(a0) * hexR, cy + sin(a0) * hexR, cx + cos(a1) * hexR, cy + sin(a1) * hexR, hexHalo)
            c.drawLine(cx + cos(a0) * hexR, cy + sin(a0) * hexR, cx + cos(a1) * hexR, cy + sin(a1) * hexR, hexCore)
        }
        c.drawCircle(cx, cy, 4.2f, fillPaint(0xFFFFFFFF.toInt()))
    }

    // Sprite 1 (96x96): Faceted Star Crystal
    val s1 = AndroidBitmap.createBitmap(96, 96, AndroidBitmap.Config.ARGB_8888).also { bmp ->
        val c = AndroidCanvas(bmp)
        val cx = 48f
        val cy = 48f
        val armR = 37f
        val subR = armR * 0.42f
        c.drawCircle(cx, cy, 40f, newGlowPaint(cx, cy, 40f, 0x3A))

        val halo = strokePaint(0x5084E0FF.toInt(), 5.0f)
        val core = strokePaint(0xF6F8FCFF.toInt(), 2.3f)
        val subHalo = strokePaint(0x3E7DD8FF.toInt(), 3.8f)
        val subCore = strokePaint(0xE2F0FAFF.toInt(), 1.7f)
        val spread = (52.0 * PI / 180.0).toFloat()

        for (k in 0 until 6) {
            val ang = k * step60
            val subAng = ang + step60 * 0.5f
            c.drawLine(cx, cy, cx + cos(ang) * armR, cy + sin(ang) * armR, halo)
            drawBranchPair(c, cx, cy, ang, armR * 0.62f, armR * 0.25f, spread, halo)
            c.drawLine(cx, cy, cx + cos(subAng) * subR, cy + sin(subAng) * subR, subHalo)
        }
        for (k in 0 until 6) {
            val ang = k * step60
            val subAng = ang + step60 * 0.5f
            c.drawLine(cx, cy, cx + cos(ang) * armR, cy + sin(ang) * armR, core)
            drawBranchPair(c, cx, cy, ang, armR * 0.62f, armR * 0.25f, spread, core)
            c.drawLine(cx, cy, cx + cos(subAng) * subR, cy + sin(subAng) * subR, subCore)
        }
        c.drawCircle(cx, cy, 4.6f, fillPaint(0xFFF6FCFF.toInt()))
        c.drawCircle(cx, cy, 2.4f, fillPaint(0xFFFFFFFF.toInt()))
    }

    // Sprite 2 (64x64): Mid-Distance Crisp Snowflake
    val s2 = AndroidBitmap.createBitmap(64, 64, AndroidBitmap.Config.ARGB_8888).also { bmp ->
        val c = AndroidCanvas(bmp)
        val cx = 32f
        val cy = 32f
        val armR = 24f
        c.drawCircle(cx, cy, 27f, newGlowPaint(cx, cy, 27f, 0x3C))

        val halo = strokePaint(0x528AE4FF.toInt(), 4.2f)
        val core = strokePaint(0xF5F8FCFF.toInt(), 1.95f)
        val spread = (55.0 * PI / 180.0).toFloat()

        for (k in 0 until 6) {
            val ang = k * step60
            c.drawLine(cx, cy, cx + cos(ang) * armR, cy + sin(ang) * armR, halo)
            drawBranchPair(c, cx, cy, ang, armR * 0.58f, armR * 0.28f, spread, halo)
        }
        for (k in 0 until 6) {
            val ang = k * step60
            c.drawLine(cx, cy, cx + cos(ang) * armR, cy + sin(ang) * armR, core)
            drawBranchPair(c, cx, cy, ang, armR * 0.58f, armR * 0.28f, spread, core)
        }
        c.drawCircle(cx, cy, 3.0f, fillPaint(0xFFFFFFFF.toInt()))
    }

    // Sprite 3 (48x48): Soft Atmospheric Bokeh Snow Puff
    val s3 = AndroidBitmap.createBitmap(48, 48, AndroidBitmap.Config.ARGB_8888).also { bmp ->
        val c = AndroidCanvas(bmp)
        val puffPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            shader = AndroidRadialGradient(
                24f,
                24f,
                22f,
                intArrayOf(
                    0xE8F6FCFF.toInt(),
                    0x90D8F4FF.toInt(),
                    0x28A6E4FF,
                    0x00A6E4FF
                ),
                floatArrayOf(0f, 0.34f, 0.72f, 1f),
                AndroidShader.TileMode.CLAMP
            )
        }
        c.drawCircle(24f, 24f, 22f, puffPaint)
    }

    return arrayOf(s0.asImageBitmap(), s1.asImageBitmap(), s2.asImageBitmap(), s3.asImageBitmap())
}

private class SnowFlakeField(val count: Int) {
    val xNorm = FloatArray(count)
    val yNorm = FloatArray(count)
    val sizeDp = FloatArray(count)
    val speed = FloatArray(count)
    val swayAmp = FloatArray(count)
    val swayFreq = FloatArray(count)
    val swayPhase = FloatArray(count)
    val alpha = FloatArray(count)
    val depth = FloatArray(count)
    val rotDeg = FloatArray(count)
    val rotSpeed = FloatArray(count)
    val spriteIdx = IntArray(count)

    init {
        var seed = 0x2026_1231L
        fun nextRand(): Float {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val bits = ((seed ushr 16) and 0x7FFF_FFFFL).toInt()
            return bits.toFloat() / Int.MAX_VALUE.toFloat()
        }
        fun lerpRange(lo: Float, hi: Float): Float = lo + (hi - lo) * nextRand()
        fun randomSign(): Float = if (nextRand() < 0.5f) -1f else 1f

        for (i in 0 until count) {
            xNorm[i] = lerpRange(-0.04f, 1.04f)
            yNorm[i] = lerpRange(-0.06f, 1.06f)
            swayPhase[i] = lerpRange(0f, (PI * 2.0).toFloat())
            swayFreq[i] = lerpRange(0.45f, 1.15f)
            rotDeg[i] = lerpRange(0f, 360f)
            when {
                i < 20 -> {
                    spriteIdx[i] = if (i % 2 == 0) 3 else 2
                    sizeDp[i] = lerpRange(4.0f, 7.2f)
                    speed[i] = lerpRange(0.028f, 0.046f)
                    swayAmp[i] = lerpRange(0.008f, 0.017f)
                    alpha[i] = lerpRange(0.26f, 0.44f)
                    depth[i] = lerpRange(0.35f, 0.55f)
                    rotSpeed[i] = randomSign() * lerpRange(8f, 18f)
                }
                i < 44 -> {
                    spriteIdx[i] = if (i % 2 == 0) 1 else 2
                    sizeDp[i] = lerpRange(9.0f, 14.0f)
                    speed[i] = lerpRange(0.048f, 0.076f)
                    swayAmp[i] = lerpRange(0.014f, 0.028f)
                    alpha[i] = lerpRange(0.46f, 0.68f)
                    depth[i] = lerpRange(0.62f, 0.86f)
                    rotSpeed[i] = randomSign() * lerpRange(14f, 32f)
                }
                else -> {
                    spriteIdx[i] = if (i % 2 == 0) 0 else 1
                    sizeDp[i] = lerpRange(15.0f, 21.5f)
                    speed[i] = lerpRange(0.074f, 0.104f)
                    swayAmp[i] = lerpRange(0.018f, 0.034f)
                    alpha[i] = lerpRange(0.56f, 0.80f)
                    depth[i] = lerpRange(0.90f, 1.18f)
                    rotSpeed[i] = randomSign() * lerpRange(10f, 24f)
                }
            }
        }
    }

    fun step(dt: Float, elapsed: Float, tiltX: Float) {
        val globalWind = sin(elapsed * 0.32f) * 0.011f
        for (i in 0 until count) {
            var y = yNorm[i] + speed[i] * dt
            if (y > 1.06f) {
                y -= 1.12f
            }
            val sway = sin(elapsed * swayFreq[i] + swayPhase[i]) * swayAmp[i]
            var x = xNorm[i] + (globalWind + sway + tiltX * 0.045f * depth[i]) * dt
            if (x > 1.06f) {
                x -= 1.12f
            } else if (x < -0.06f) {
                x += 1.12f
            }
            yNorm[i] = y
            xNorm[i] = x
            rotDeg[i] = (rotDeg[i] + rotSpeed[i] * dt) % 360f
        }
    }
}

/**
 * Плавный 144 Гц неинтерактивный оверлей снегопада с предрендеренными кристаллическими снежинками.
 * При выключении полностью останавливает цикл кадров и не создаёт спрайты (0% CPU/GPU/RAM).
 */
@Composable
fun NewYearSnowfallOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val masterAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (visible) 650 else 520, easing = SilkEase),
        label = "snowMasterAlpha"
    )
    if (!visible && masterAlpha <= 0.002f) return

    val isResumed = rememberIsLifecycleResumed()
    val tiltState = LocalLiquidGlassTilt.current
    val sprites = remember { buildSnowflakeSprites() }
    val field = remember { SnowFlakeField(58) }
    var frameTick by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isResumed) {
        if (!isResumed) return@LaunchedEffect
        var prevNanos = 0L
        var elapsed = frameTick
        while (true) {
            withFrameNanos { now ->
                if (prevNanos != 0L) {
                    val dt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                    elapsed += dt
                    field.step(dt, elapsed, tiltState?.value?.x ?: 0f)
                    frameTick = elapsed
                }
                prevNanos = now
            }
        }
    }

    Canvas(modifier = modifier) {
        // Читаем frameTick для инвалидации только фазы отрисовки без рекомпозиции
        if (frameTick < 0f) return@Canvas
        val w = size.width
        val h = size.height
        val globalAlpha = masterAlpha
        if (w <= 0f || h <= 0f || globalAlpha <= 0.002f) return@Canvas

        for (i in 0 until field.count) {
            val a = field.alpha[i] * globalAlpha
            if (a <= 0.003f) continue
            val cx = field.xNorm[i] * w
            val cy = field.yNorm[i] * h
            val pxSize = (field.sizeDp[i] * density).roundToInt().coerceAtLeast(2)
            val half = pxSize / 2
            val spriteIdx = field.spriteIdx[i]
            val dstOffset = IntOffset(cx.roundToInt() - half, cy.roundToInt() - half)
            val dstSize = IntSize(pxSize, pxSize)

            if (spriteIdx == 3) {
                drawImage(
                    image = sprites[3],
                    dstOffset = dstOffset,
                    dstSize = dstSize,
                    alpha = a,
                    filterQuality = FilterQuality.Low
                )
            } else {
                rotate(degrees = field.rotDeg[i], pivot = Offset(cx, cy)) {
                    drawImage(
                        image = sprites[spriteIdx],
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                        alpha = a,
                        filterQuality = FilterQuality.Low
                    )
                }
            }
        }
    }
}
