package com.zmusic.mobile.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zmusic.mobile.perf.DevicePerf
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Состояние GPU-бэкдропа для ультрареалистичного преломляющего Liquid Glass.
 * Держит записанный `GraphicsLayer` фона и координаты хоста без лишних рекомпозиций.
 */
@Stable
class LiquidGlassBackdropState(val layer: GraphicsLayer) {
    var rootCoordinates: LayoutCoordinates? = null
        private set
    var rootLayoutVersion by mutableIntStateOf(0)
        private set
    private var lastRootPos = Offset.Unspecified
    private var lastRootSize = IntSize.Zero

    init {
        layer.clip = true
    }

    internal fun onRootPositioned(coords: LayoutCoordinates) {
        rootCoordinates = coords
        val pos = if (coords.isAttached) coords.positionInRoot() else Offset.Unspecified
        val sz = coords.size
        if (pos != lastRootPos || sz != lastRootSize) {
            lastRootPos = pos
            lastRootSize = sz
            rootLayoutVersion += 1
        }
    }
}

@androidx.compose.runtime.Composable
fun rememberLiquidGlassBackdropState(): LiquidGlassBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassBackdropState(layer) }
}

val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }
val LocalLiquidGlassTilt = compositionLocalOf<State<Offset>?> { null }

/**
 * Записывает фон в `GraphicsLayer` (строгий DAG: фон записывается как сиблинг,
 * стеклянные карточки читают этот слой сверху без рекурсии).
 */
fun Modifier.recordLiquidGlassBackdrop(state: LiquidGlassBackdropState): Modifier = this
    .onGloballyPositioned { state.onRootPositioned(it) }
    .drawWithContent {
        if (size.width > 0f && size.height > 0f) {
            state.layer.record {
                this@drawWithContent.drawContent()
            }
            drawLayer(state.layer)
        } else {
            drawContent()
        }
    }

internal data class GlassBackdropGeometry(
    val blurPx: Float,
    val padPx: Float,
    val recWidth: Int,
    val recHeight: Int,
    val translateX: Float,
    val translateY: Float
)

internal fun computeGlassBackdropGeometry(
    width: Float,
    height: Float,
    rawBlurPx: Float,
    boundsLeft: Float,
    boundsTop: Float
): GlassBackdropGeometry {
    val blurPx = rawBlurPx.coerceIn(8f, 20f)
    val padPx = (blurPx * 0.45f).coerceIn(4f, 9f)
    val recW = (width + padPx * 2f).roundToInt().coerceAtLeast(1)
    val recH = (height + padPx * 2f).roundToInt().coerceAtLeast(1)
    return GlassBackdropGeometry(
        blurPx = blurPx,
        padPx = padPx,
        recWidth = recW,
        recHeight = recH,
        translateX = padPx - boundsLeft,
        translateY = padPx - boundsTop
    )
}

internal fun glassBoundsChanged(previous: Rect?, current: Rect, epsilonPx: Float = 0.5f): Boolean {
    if (previous == null) return true
    return abs(previous.left - current.left) >= epsilonPx ||
        abs(previous.top - current.top) >= epsilonPx ||
        abs(previous.right - current.right) >= epsilonPx ||
        abs(previous.bottom - current.bottom) >= epsilonPx
}

internal fun extractCornerRadiusPx(outline: Outline, size: Size): Float {
    val maxR = (minOf(size.width, size.height) * 0.5f).coerceAtLeast(0f)
    return when (outline) {
        is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x.coerceIn(0f, maxR)
        is Outline.Rectangle -> 0f
        is Outline.Generic -> maxR
    }
}

/**
 * Физический AGSL-шейдер (Android 13+ / API 33+) для кристально прозрачного Liquid Glass:
 * - Точный SDF скруглённого прямоугольника и 2D-нормаль выпуклой кромки;
 * - Преломление Снеллиуса с подтяжкой пикселей изpadded-области (без чёрных краёв);
 * - Хроматическая дисперсия R/G/B на периферии линзы;
 * - Динамический свет от гироскопа: острый верхний мениск, каустика, внутренний скос и призматический кант.
 */
internal const val LIQUID_GLASS_AGSL = """
uniform shader uContent;
uniform float2 uSize;
uniform float uPad;
uniform float uRadius;
uniform float2 uTilt;
uniform float4 uTint;
uniform float4 uAccent;
uniform float uRimTop;
uniform float uRimBottom;
uniform float uBeat;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 sdRoundedBoxNormal(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    float2 sgn = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    if (q.x > 0.0 || q.y > 0.0) {
        float2 mq = max(q, float2(0.0));
        float len = max(length(mq), 0.0001);
        return (mq / len) * sgn;
    }
    return (q.x > q.y) ? float2(sgn.x, 0.0) : float2(0.0, sgn.y);
}

half4 main(float2 fragCoord) {
    float2 localPos = fragCoord - float2(uPad);
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float minDim = min(uSize.x, uSize.y);
    float r = clamp(uRadius, 0.0, minDim * 0.5);
    float2 p = localPos - halfSize;

    float d = sdRoundedBox(p, halfSize, r);
    float distIn = max(-d, 0.0);
    float2 n2 = sdRoundedBoxNormal(p, halfSize, r);

    // Выпуклый оптический профиль линзы у кромки
    float bevelW = clamp(minDim * 0.28, 10.0, 26.0);
    float rimT = clamp(1.0 - distIn / bevelW, 0.0, 1.0);
    float lensCurve = rimT * rimT * (3.0 - 2.0 * rimT);

    // Преломление Снеллиуса: мягкая центральная линза + плавное заламывание кромки
    float domeStrength = clamp(minDim * 0.10, 3.0, 9.0);
    float2 domeOffset = -n2 * (lensCurve * domeStrength);
    float2 uvNorm = clamp(localPos / max(uSize, float2(1.0)), float2(0.0), float2(1.0));
    float2 centerOff = uvNorm - float2(0.5);
    float2 subtleCenterMag = -centerOff * (1.0 - lensCurve) * 1.2;
    float2 baseRefract = domeOffset + subtleCenterMag;

    // Деликатная хроматическая дисперсия RGB на изогнутых гранях
    float dispPx = pow(rimT, 2.5) * 1.8;
    float2 minCoord = float2(uPad + 0.5);
    float2 maxCoord = max(minCoord, uSize + float2(uPad - 0.5));
    float2 uvR = clamp(fragCoord + baseRefract - n2 * dispPx, minCoord, maxCoord);
    float2 uvG = clamp(fragCoord + baseRefract, minCoord, maxCoord);
    float2 uvB = clamp(fragCoord + baseRefract + n2 * dispPx, minCoord, maxCoord);

    float cr = float(uContent.eval(uvR).r);
    float cg = float(uContent.eval(uvG).g);
    float cb = float(uContent.eval(uvB).b);
    float3 refracted = float3(cr, cg, cb);

    // Повышаем оптическую чистоту и насыщенность цветов под стеклом (без пересвета по краям)
    float luma = dot(refracted, float3(0.2126, 0.7152, 0.0722));
    refracted = mix(float3(luma), refracted, 1.18);
    refracted = clamp(refracted * 1.03 + float3(0.008), float3(0.0), float3(1.0));

    // Лёгкая физическая тонировка толщи стекла (без мутного «пластика»)
    float bodyTintA = clamp(uTint.a * 0.44, 0.08, 0.46);
    float edgeTintA = bodyTintA + lensCurve * 0.10;
    float3 glassColor = mix(refracted, uTint.rgb, edgeTintA);

    // Направление источника света с живым сдвигом от гироскопа
    float2 lightDir = normalize(float2(-0.55 + uTilt.x * 0.55, -0.83 + uTilt.y * 0.45));
    float ndl = dot(n2, lightDir);
    float oppNdl = max(-ndl, 0.0);

    // Figma 02 Inner Shadow: мягкий внутренний скос глубины + верхняя воздушная подушка света
    float distTop = max(localPos.y, 0.0);
    float topCushion = exp(-distTop / 14.0) * (0.072 + 0.032 * max(0.0, -uTilt.x * (uvNorm.x - 0.5) * 2.0));
    float botInnerBand = smoothstep(0.0, 18.0, distIn) * (1.0 - smoothstep(18.0, 34.0, distIn));
    float innerShadow = (botInnerBand * (0.055 + 0.085 * max(0.0, n2.y))) * 0.92;
    glassColor *= (1.0 - clamp(innerShadow, 0.0, 0.14));
    glassColor += float3(1.0) * topCushion;

    // Мягкая противоположная нижняя каустика внутреннего отражения + аудиореактивный пульс
    float causticBand = pow(clamp(oppNdl, 0.0, 1.0), 2.0) * pow(rimT, 2.2);
    float3 causticCol = mix(uAccent.rgb, float3(1.0), 0.35 + 0.14 * clamp(uBeat, 0.0, 1.0));
    glassColor += causticCol * (causticBand * (0.095 + 0.075 * clamp(uBeat, 0.0, 1.0)));

    // Вторичный анизотропный микро-блик по скосу линзы
    float sweepPos = clamp(dot(centerOff, lightDir) * 1.85 + uTilt.x * 0.25, -1.0, 1.0);
    float anisoSheen = exp(-sweepPos * sweepPos * 9.5) * pow(rimT, 2.4);
    glassColor += mix(float3(1.0), uAccent.rgb, 0.28) * (anisoSheen * (0.035 + 0.055 * clamp(uBeat, 0.0, 1.0)));

    // Тонкое диагональное внутреннее свечение Френеля
    float fresnel = pow(rimT, 3.4);
    float3 fresnelTint = mix(float3(1.0), uAccent.rgb, 0.22);
    glassColor += fresnelTint * (fresnel * (0.042 + 0.048 * max(ndl, 0.0) + 0.028 * clamp(uBeat, 0.0, 1.0)));

    // Figma «без визуального шума»: шёлковый сглаженный кант без жёсткой белой обводки
    float rimStroke = 1.0 - smoothstep(0.40, 1.90, distIn);
    float rimSpecular = max(0.0, ndl) * uRimTop + oppNdl * uRimBottom;
    float baseRim = 0.032 + 0.068 * rimSpecular;
    float3 prismLeft = float3(0.84, 0.94, 1.0);
    float3 prismRight = mix(uAccent.rgb, float3(1.0, 0.92, 0.98), 0.45);
    float3 rimColor = mix(prismRight, prismLeft, clamp(ndl * 0.5 + 0.5, 0.0, 1.0));
    glassColor = mix(glassColor, rimColor, clamp(rimStroke * (baseRim + 0.16 * pow(max(0.0, ndl), 1.8)), 0.0, 0.26));

    // Едва заметный блик 1px по самому гребню светлой грани
    float crispEdge = 1.0 - smoothstep(0.0, 1.05, distIn);
    glassColor += float3(1.0) * (crispEdge * pow(max(0.0, ndl), 2.6) * 0.09);

    // Треугольный 1/255 OLED анти-бандинг дизеринг (устраняет ступеньки в плавных бликах)
    float d1 = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
    float d2 = fract(52.9829189 * fract(dot(fragCoord + float2(17.13, 31.71), float2(0.06711056, 0.00583715))));
    glassColor += (d1 + d2 - 1.0) / 255.0;

    return half4(clamp(glassColor, float3(0.0), float3(1.0)), 1.0);
}
"""

@RequiresApi(Build.VERSION_CODES.S)
private object LiquidGlassLensHelper {
    class ShaderHolder {
        var shader: RuntimeShader? = null
        var disabled = false
        var cachedBlurPx = -1f
        var cachedBlurEffect: RenderEffect? = null
        var hasCachedKey = false
        var keyW = 0
        var keyH = 0
        var keyPad = 0
        var keyRadius = 0
        var keyBlurQ = 0
        var keyTiltX = 0
        var keyTiltY = 0
        var keyTintHash = 0
        var keyAccentHash = 0
        var keyRimTop = 0
        var keyRimBottom = 0
        var keyBeatQ = 0
        var lastComposeEffect: androidx.compose.ui.graphics.RenderEffect? = null
    }

    fun buildRenderEffect(
        holder: ShaderHolder,
        width: Float,
        height: Float,
        padPx: Float,
        radiusPx: Float,
        blurPx: Float,
        tilt: Offset,
        tint: Color,
        accent: Color,
        rimTop: Float,
        rimBottom: Float,
        beat: Float = 0f
    ): androidx.compose.ui.graphics.RenderEffect? {
        val safeBlur = blurPx.coerceIn(1f, 36f)
        val blurEffect = holder.cachedBlurEffect?.takeIf { abs(holder.cachedBlurPx - safeBlur) < 0.25f }
            ?: RenderEffect.createBlurEffect(safeBlur, safeBlur, Shader.TileMode.CLAMP).also {
                holder.cachedBlurPx = safeBlur
                holder.cachedBlurEffect = it
                holder.hasCachedKey = false
            }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !holder.disabled) {
            val safeW = width.coerceAtLeast(1f)
            val safeH = height.coerceAtLeast(1f)
            val safeTiltX = tilt.x.coerceIn(-1f, 1f)
            val safeTiltY = tilt.y.coerceIn(-1f, 1f)
            val safeRimTop = rimTop.coerceIn(0f, 1f)
            val safeRimBottom = rimBottom.coerceIn(0f, 1f)

            val kW = safeW.roundToInt()
            val kH = safeH.roundToInt()
            val kPad = padPx.roundToInt()
            val kRad = radiusPx.roundToInt()
            val kBlurQ = (safeBlur * 4f).roundToInt()
            val kTiltX = (safeTiltX * 40f).roundToInt()
            val kTiltY = (safeTiltY * 40f).roundToInt()
            val kTint = tint.hashCode()
            val kAccent = accent.hashCode()
            val kRimT = (safeRimTop * 100f).roundToInt()
            val kRimB = (safeRimBottom * 100f).roundToInt()
            val safeBeat = beat.coerceIn(0f, 1f)
            val kBeatQ = (safeBeat * 5f).roundToInt()

            val cached = holder.lastComposeEffect
            if (cached != null &&
                holder.hasCachedKey &&
                holder.keyW == kW &&
                holder.keyH == kH &&
                holder.keyPad == kPad &&
                holder.keyRadius == kRad &&
                holder.keyBlurQ == kBlurQ &&
                holder.keyTiltX == kTiltX &&
                holder.keyTiltY == kTiltY &&
                holder.keyTintHash == kTint &&
                holder.keyAccentHash == kAccent &&
                holder.keyRimTop == kRimT &&
                holder.keyRimBottom == kRimB &&
                holder.keyBeatQ == kBeatQ
            ) {
                return cached
            }

            return try {
                val rs = holder.shader ?: RuntimeShader(LIQUID_GLASS_AGSL).also { holder.shader = it }
                rs.setFloatUniform("uSize", safeW, safeH)
                rs.setFloatUniform("uPad", padPx)
                rs.setFloatUniform("uRadius", radiusPx)
                rs.setFloatUniform("uTilt", safeTiltX, safeTiltY)
                rs.setFloatUniform("uTint", tint.red, tint.green, tint.blue, tint.alpha)
                rs.setFloatUniform("uAccent", accent.red, accent.green, accent.blue, accent.alpha)
                rs.setFloatUniform("uRimTop", safeRimTop)
                rs.setFloatUniform("uRimBottom", safeRimBottom)
                rs.setFloatUniform("uBeat", safeBeat)
                val shaderEffect = RenderEffect.createRuntimeShaderEffect(rs, "uContent")
                RenderEffect.createChainEffect(shaderEffect, blurEffect).asComposeRenderEffect().also {
                    holder.hasCachedKey = true
                    holder.keyW = kW
                    holder.keyH = kH
                    holder.keyPad = kPad
                    holder.keyRadius = kRad
                    holder.keyBlurQ = kBlurQ
                    holder.keyTiltX = kTiltX
                    holder.keyTiltY = kTiltY
                    holder.keyTintHash = kTint
                    holder.keyAccentHash = kAccent
                    holder.keyRimTop = kRimT
                    holder.keyRimBottom = kRimB
                    holder.keyBeatQ = kBeatQ
                    holder.lastComposeEffect = it
                }
            } catch (_: Throwable) {
                holder.disabled = true
                holder.hasCachedKey = false
                holder.lastComposeEffect = null
                blurEffect.asComposeRenderEffect()
            }
        }
        return blurEffect.asComposeRenderEffect()
    }
}

private fun DrawScope.drawCrystalOpticalOverlay(
    outline: Outline,
    size: Size,
    tint: Color,
    alphaTop: Float,
    alphaBottom: Float,
    borderAlphaTop: Float,
    borderAlphaBottom: Float,
    strokePx: Float,
    accentGlow: Color,
    tilt: Offset,
    drawOpaqueBody: Boolean
) {
    val accentTint = if (accentGlow.alpha > 0.01f) accentGlow else Color(0xFF8BE8FF)
    val tiltX = tilt.x.coerceIn(-1f, 1f)
    val tiltY = tilt.y.coerceIn(-1f, 1f)

    if (drawOpaqueBody) {
        val crystalTopA = (alphaTop * 0.56f).coerceIn(0.20f, 0.60f)
        val crystalMidA = (alphaBottom * 0.44f).coerceIn(0.14f, 0.50f)
        val crystalBotA = (alphaBottom * 0.58f).coerceIn(0.20f, 0.62f)
        drawOutline(
            outline = outline,
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to blendDark(tint, Color.White, 0.12f).copy(alpha = crystalTopA),
                    0.34f to tint.copy(alpha = crystalMidA),
                    0.76f to blendDark(tint, Color.Black, 0.22f).copy(alpha = crystalMidA * 1.06f),
                    1.00f to blendDark(tint, accentTint, 0.12f).copy(alpha = crystalBotA)
                )
            )
        )
    } else {
        drawOutline(
            outline = outline,
            color = tint.copy(alpha = (alphaBottom * 0.28f).coerceIn(0.06f, 0.24f))
        )
    }

    // Figma 02 Inner Shadow: мягкая воздушная подушка сверху + объёмная глубина снизу
    drawOutline(
        outline = outline,
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.09f),
                0.16f to Color.White.copy(alpha = 0.025f),
                0.28f to Color.Transparent,
                0.76f to Color.Transparent,
                1.00f to Color.Black.copy(alpha = 0.14f)
            ),
            startY = (tiltY * 6f).coerceIn(-5f, 5f),
            endY = size.height
        )
    )

    // Деликатное диагональное призматическое преломление
    drawOutline(
        outline = outline,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.065f),
                0.24f to Color(0xFFB8ECFF).copy(alpha = 0.028f),
                0.48f to Color.Transparent,
                0.76f to Color.Transparent,
                1.00f to accentTint.copy(alpha = if (accentGlow.alpha > 0.01f) 0.075f else 0.035f)
            ),
            start = Offset(size.width * (0.05f + tiltX * 0.16f), 0f),
            end = Offset(size.width * (0.95f + tiltX * 0.12f), size.height)
        )
    )

    // Мягкий тихий призматический кант (Figma «без визуального шума»)
    val rimPeak = (borderAlphaTop * 0.58f).coerceIn(0.12f, 0.26f)
    val rimOpposite = (borderAlphaBottom * 0.90f).coerceIn(0.06f, 0.15f)
    drawOutline(
        outline = outline,
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = rimPeak),
                0.22f to blendDark(Color.White, Color(0xFFB3EFFF), 0.35f).copy(alpha = rimPeak * 0.60f),
                0.50f to Color.White.copy(alpha = 0.03f),
                0.78f to accentTint.copy(alpha = rimOpposite * 0.80f),
                1.00f to Color.White.copy(alpha = rimOpposite)
            ),
            start = Offset(size.width * (0.10f + tiltX * 0.18f), 0f),
            end = Offset(size.width * (0.90f + tiltX * 0.12f), size.height)
        ),
        style = Stroke(width = strokePx)
    )
}

private class CoordRef(var coords: LayoutCoordinates? = null)

private fun resolveBoundsInBackdrop(root: LayoutCoordinates?, target: LayoutCoordinates?): Rect? {
    if (root == null || target == null || !root.isAttached || !target.isAttached) return null
    return try {
        root.localBoundingBoxOf(target, clipBounds = false)
    } catch (_: Throwable) {
        null
    }
}

/**
 * Ультрареалистичное преломляющее жидкое стекло (iOS 26 / visionOS Crystal Liquid Glass):
 * - API 33+ (Android 13+): живой GPU-бэкдроп + Blur + AGSL-преломление Снеллиуса,
 *   RGB-дисперсия, Френель, мениск, каустика и реакция на гироскоп;
 * - API 31–32 (Android 12): живой GPU RenderEffect Blur + кристаллическая оптика;
 * - API 26–30 / Lite / без хоста: zero-allocation Crystal Optical Glass через drawWithCache.
 */
internal fun Modifier.liquidGlassImpl(
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color = Color(0xFF141620),
    alphaTop: Float = 0.80f,
    alphaBottom: Float = 0.66f,
    borderAlphaTop: Float = 0.38f,
    borderAlphaBottom: Float = 0.10f,
    borderWidth: Dp = 1.dp,
    accentGlow: Color = Color.Transparent,
    blurRadius: Dp = 14.dp
): Modifier = composed {
    val backdrop = LocalLiquidGlassBackdrop.current
    val tiltState = LocalLiquidGlassTilt.current
    val beatState = LocalLiquidGlassBeat.current

    if (backdrop == null || DevicePerf.liteMode || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return@composed this
            .clip(shape)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val strokePx = (borderWidth.toPx() * 0.85f).coerceAtLeast(0.85f)
                onDrawBehind {
                    drawCrystalOpticalOverlay(
                        outline = outline,
                        size = size,
                        tint = tint,
                        alphaTop = alphaTop,
                        alphaBottom = alphaBottom,
                        borderAlphaTop = borderAlphaTop,
                        borderAlphaBottom = borderAlphaBottom,
                        strokePx = strokePx,
                        accentGlow = accentGlow,
                        tilt = tiltState?.value ?: Offset.Zero,
                        drawOpaqueBody = true
                    )
                }
            }
    }

    val lensLayer = rememberGraphicsLayer().apply { clip = true }
    val shaderHolder = remember { LiquidGlassLensHelper.ShaderHolder() }
    val coordRef = remember { CoordRef() }
    var boundsInBackdrop by remember { mutableStateOf<Rect?>(null) }

    this
        .clip(shape)
        .onGloballyPositioned { coords ->
            coordRef.coords = coords
            val resolved = resolveBoundsInBackdrop(backdrop.rootCoordinates, coords)
            if (resolved != null && glassBoundsChanged(boundsInBackdrop, resolved)) {
                boundsInBackdrop = resolved
            }
        }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val cornerRadiusPx = extractCornerRadiusPx(outline, size)
            val strokePx = (borderWidth.toPx() * 0.85f).coerceAtLeast(0.85f)
            val blurPx = blurRadius.toPx().coerceIn(8f, 20f)
            val effectiveAccent = if (accentGlow.alpha > 0.01f) accentGlow else Color(0xFF8BE8FF)

            onDrawBehind {
                // Безусловное чтение state гарантирует подписку фазы отрисовки на смещения
                // (например, при AnimatedVisibility / slideInVertically) и изменения корня бэкдропа.
                val rootVer = backdrop.rootLayoutVersion
                val trackedBounds = boundsInBackdrop
                if (rootVer < 0) return@onDrawBehind

                val bounds = resolveBoundsInBackdrop(backdrop.rootCoordinates, coordRef.coords) ?: trackedBounds
                val tilt = tiltState?.value ?: Offset.Zero
                val qBeat = ZGraphicsPipeline.quantizeForGlassCache(beatState?.value ?: 0f)
                val backdropReady = bounds != null &&
                    size.width >= 2f &&
                    size.height >= 2f &&
                    backdrop.layer.size.width > 0 &&
                    backdrop.layer.size.height > 0

                if (backdropReady) {
                    val geom = computeGlassBackdropGeometry(
                        width = size.width,
                        height = size.height,
                        rawBlurPx = blurPx,
                        boundsLeft = bounds.left,
                        boundsTop = bounds.top
                    )
                    lensLayer.clip = true
                    lensLayer.record(size = IntSize(geom.recWidth, geom.recHeight)) {
                        clipRect(0f, 0f, geom.recWidth.toFloat(), geom.recHeight.toFloat()) {
                            translate(left = geom.translateX, top = geom.translateY) {
                                drawLayer(backdrop.layer)
                            }
                        }
                    }
                    lensLayer.renderEffect = LiquidGlassLensHelper.buildRenderEffect(
                        holder = shaderHolder,
                        width = size.width,
                        height = size.height,
                        padPx = geom.padPx,
                        radiusPx = cornerRadiusPx,
                        blurPx = geom.blurPx,
                        tilt = tilt,
                        tint = tint.copy(alpha = alphaTop.coerceIn(0.18f, 0.92f)),
                        accent = effectiveAccent,
                        rimTop = borderAlphaTop,
                        rimBottom = borderAlphaBottom,
                        beat = qBeat
                    )
                    translate(left = -geom.padPx, top = -geom.padPx) {
                        drawLayer(lensLayer)
                    }
                    // API 31–32 (или если AGSL-драйвер отказался): рисуем кристаллическую оптику поверх GPU Blur
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shaderHolder.disabled) {
                        drawCrystalOpticalOverlay(
                            outline = outline,
                            size = size,
                            tint = tint,
                            alphaTop = alphaTop,
                            alphaBottom = alphaBottom,
                            borderAlphaTop = borderAlphaTop,
                            borderAlphaBottom = borderAlphaBottom,
                            strokePx = strokePx,
                            accentGlow = accentGlow,
                            tilt = tilt,
                            drawOpaqueBody = false
                        )
                    }
                } else {
                    drawCrystalOpticalOverlay(
                        outline = outline,
                        size = size,
                        tint = tint,
                        alphaTop = alphaTop,
                        alphaBottom = alphaBottom,
                        borderAlphaTop = borderAlphaTop,
                        borderAlphaBottom = borderAlphaBottom,
                        strokePx = strokePx,
                        accentGlow = accentGlow,
                        tilt = tilt,
                        drawOpaqueBody = true
                    )
                }
            }
        }
}
