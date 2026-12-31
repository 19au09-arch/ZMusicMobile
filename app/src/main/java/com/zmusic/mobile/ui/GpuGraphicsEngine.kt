package com.zmusic.mobile.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max

/**
 * Pure-Kotlin adaptive refresh governor for high-refresh (90/120/144 Hz) animated backgrounds.
 * Throttles animation updates to half refresh rate on sustained frame drops and smoothly recovers
 * once frame pacing stabilizes, preventing thermal throttling and battery drain.
 */
internal class AdaptiveFrameGovernor {
    private var emaFrameMs: Float = 8.3f
    private var slowStreak: Int = 0
    private var fastStreak: Int = 0

    var throttledToHalfRate: Boolean = false
        private set

    val currentEmaMs: Float
        get() = emaFrameMs

    fun reset() {
        emaFrameMs = 8.3f
        slowStreak = 0
        fastStreak = 0
        throttledToHalfRate = false
    }

    fun onFrameDeltaMs(dtMs: Float, displayHz: Float) {
        if (!dtMs.isFinite() || dtMs <= 0f || dtMs >= 85f) return
        if (!displayHz.isFinite() || displayHz < 75f) {
            throttledToHalfRate = false
            slowStreak = 0
            fastStreak = 0
            emaFrameMs = emaFrameMs * 0.85f + dtMs * 0.15f
            return
        }

        val targetMs = 1000f / displayHz.coerceIn(75f, 240f)
        emaFrameMs = emaFrameMs * 0.85f + dtMs * 0.15f

        if (dtMs > targetMs * 1.45f) {
            slowStreak++
            fastStreak = 0
            if (!throttledToHalfRate && slowStreak >= SLOW_STREAK_THRESHOLD) {
                throttledToHalfRate = true
                slowStreak = 0
            }
        } else if (dtMs <= targetMs * 1.12f) {
            fastStreak++
            slowStreak = 0
            if (throttledToHalfRate && fastStreak >= FAST_STREAK_THRESHOLD) {
                throttledToHalfRate = false
                fastStreak = 0
            }
        } else {
            if (slowStreak > 0) slowStreak--
            if (fastStreak > 0) fastStreak--
        }
    }

    fun effectiveIntervalNanos(baseMinIntervalNs: Long, displayHz: Float): Long {
        if (!throttledToHalfRate || !displayHz.isFinite() || displayHz < 75f) {
            return baseMinIntervalNs
        }
        val halfHz = (displayHz.coerceIn(75f, 240f)) * 0.5
        val halfRateIntervalNs = ((1_000_000_000.0 / halfHz) * 0.90).toLong().coerceAtLeast(13_500_000L)
        return max(baseMinIntervalNs, halfRateIntervalNs)
    }

    companion object {
        private const val SLOW_STREAK_THRESHOLD = 18
        private const val FAST_STREAK_THRESHOLD = 45
    }
}

/**
 * Queries the active display refresh rate using API 30+ safe APIs with a fallback for API 26-29.
 */
internal fun queryDisplayRefreshHz(context: Context): Float {
    val rawHz: Float? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val fromContext = try {
            context.display?.refreshRate
        } catch (_: Throwable) {
            null
        }
        fromContext ?: try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate
        } catch (_: Throwable) {
            null
        }
    } else {
        queryLegacyRefreshHz(context)
    }
    return if (rawHz != null && rawHz.isFinite() && rawHz > 0f) {
        rawHz.coerceIn(30f, 240f)
    } else {
        60f
    }
}

@Suppress("DEPRECATION")
private fun queryLegacyRefreshHz(context: Context): Float? {
    return try {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        wm?.defaultDisplay?.refreshRate
    } catch (_: Throwable) {
        null
    }
}

/**
 * AGSL fragment shader for atmospheric fluid wave lighting, radial beat pulse,
 * gyroscopic light sheen, and OLED-safe triangular anti-banding dithering.
 * All intermediate math stays in full-precision float to avoid half-float banding/drift.
 */
internal const val ATMOSPHERIC_FLOW_AGSL: String = """
uniform float2 uSize;
uniform float uTime;
uniform float uBeat;
uniform float2 uTilt;
uniform float uCenterY;
uniform float3 uColorA;
uniform float3 uColorB;
uniform float3 uColorC;
uniform float uIntensity;

float ignHash(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

half4 main(float2 fragCoord) {
    float safeW = max(uSize.x, 1.0);
    float safeH = max(uSize.y, 1.0);
    float2 uv = fragCoord / float2(safeW, safeH);
    float aspect = safeW / safeH;

    // Centered aspect-corrected coordinates anchored around wave center Y.
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - uCenterY);
    p += uTilt * 0.085;

    // 2-octave domain-warped sine fluid field.
    float t = uTime * 0.42;
    float2 q = p * 2.15;
    float2 warp1 = float2(
        sin(q.y * 1.45 + t * 0.90) + cos(q.x * 1.15 - t * 0.65),
        cos(q.x * 1.35 + t * 0.78) - sin(q.y * 1.25 + t * 0.58)
    );
    float2 q2 = q + warp1 * 0.52;
    float f1 = 0.5 + 0.5 * sin(q2.x * 1.55 + q2.y * 1.10 - t * 0.85);
    float f2 = 0.5 + 0.5 * cos(q2.y * 2.10 - q2.x * 1.30 + t * 1.08 + warp1.x * 0.65);
    float fluid = clamp(f1 * 0.62 + f2 * 0.38, 0.0, 1.0);

    // Dual-octave silk caustic filaments for richer 144 Hz depth & highlight contrast.
    float silkRidge = 1.0 - abs(f1 - f2);
    float causticSilk = pow(clamp(silkRidge, 0.0, 1.0), 4.0) * (0.28 + 0.24 * clamp(uBeat, 0.0, 1.5));

    // Radial BPM pulse wave radiating from wave center.
    float dist = length(p);
    float coreGlow = exp(-dist * 2.45) * (0.55 + 0.45 * clamp(uBeat, 0.0, 1.5));
    float pulsePhase = dist * 7.8 - uTime * 1.65;
    float pulseRing = pow(max(0.0, 0.5 + 0.5 * sin(pulsePhase)), 3.0)
        * exp(-dist * 1.95)
        * clamp(uBeat, 0.0, 1.5) * 0.58;

    // Gyroscopic diagonal light ray / specular sweep.
    float2 rayDir = normalize(float2(0.72 + uTilt.x * 0.45, -0.68 + uTilt.y * 0.45));
    float rayProj = dot(p, rayDir);
    float rayBand = exp(-rayProj * rayProj * 11.0) * smoothstep(1.35, 0.05, dist);
    float rayShimmer = 0.55 + 0.45 * sin(uv.x * 5.0 - uv.y * 3.5 + t * 1.4);
    float lightRay = rayBand * rayShimmer * 0.42;

    // Blend three theme colors smoothly across the fluid field, silk caustics, and pulse.
    float3 baseCol = mix(uColorA, uColorB, smoothstep(0.18, 0.82, fluid));
    float3 hiTint = mix(uColorC, float3(1.0), 0.16);
    baseCol = mix(baseCol, hiTint, clamp(coreGlow * 0.65 + pulseRing * 0.85 + lightRay * 0.70 + causticSilk * 0.80, 0.0, 1.0));

    // Edge vignette so edges stay calm for overlaid UI & glass.
    float vignette = smoothstep(1.25, 0.12, dist);
    float alpha = clamp((fluid * 0.34 + causticSilk * 0.32 + coreGlow * 0.44 + pulseRing * 0.48 + lightRay * 0.32) * vignette * uIntensity, 0.0, 0.76);

    // Triangular 1/255 OLED anti-banding dither (zero-mean).
    float d1 = ignHash(fragCoord);
    float d2 = ignHash(fragCoord + float2(17.13, 31.71));
    float triDither = (d1 + d2 - 1.0) / 255.0;

    float3 rgb = clamp(baseCol * alpha + float3(triDither), 0.0, 1.0);
    return half4(half3(rgb), half(clamp(alpha, 0.0, 1.0)));
}
"""

/**
 * Zero-allocation API 33+ wrapper around [ATMOSPHERIC_FLOW_AGSL].
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object GpuAtmosphericShaderDrawer {
    class Holder {
        var shader: RuntimeShader? = null
        val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var disabled: Boolean = false
    }

    fun draw(
        scope: DrawScope,
        colorA: Color,
        colorB: Color,
        colorC: Color,
        timeSec: Float,
        beat: Float,
        tilt: Offset,
        centerYFraction: Float,
        intensity: Float,
        holder: Holder
    ) {
        if (holder.disabled || intensity <= 0.005f) return
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 1f || h <= 1f) return

        try {
            val shader = holder.shader ?: RuntimeShader(ATMOSPHERIC_FLOW_AGSL).also {
                holder.shader = it
                holder.paint.shader = it
            }
            shader.setFloatUniform("uSize", w, h)
            shader.setFloatUniform("uTime", timeSec)
            shader.setFloatUniform("uBeat", beat.coerceIn(0f, 1.5f))
            shader.setFloatUniform("uTilt", tilt.x.coerceIn(-1f, 1f), tilt.y.coerceIn(-1f, 1f))
            shader.setFloatUniform("uCenterY", centerYFraction.coerceIn(0.05f, 0.95f))
            shader.setFloatUniform("uColorA", colorA.red, colorA.green, colorA.blue)
            shader.setFloatUniform("uColorB", colorB.red, colorB.green, colorB.blue)
            shader.setFloatUniform("uColorC", colorC.red, colorC.green, colorC.blue)
            shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1f))

            scope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, holder.paint)
            }
        } catch (_: Throwable) {
            holder.disabled = true
            holder.paint.shader = null
            holder.shader = null
        }
    }
}

/**
 * Dedicated AGSL shader for ZVisualTheme.ARTHAS_SECRET («Вихрь Скорби»):
 * seamless Cartesian volumetric fluid cyclone using Rankine differential shear twist,
 * dual-phase continuous flow advection (zero polar atan seams, zero rigid rotation),
 * 3D gyroscopic depth parallax, organic bass-reactive ridge surges, Northern Icecrown
 * aurora curtain, and zero-mean 1/255 OLED anti-banding dithering.
 */
internal const val ARTHAS_FROST_VORTEX_AGSL: String = """
uniform float2 uSize;
uniform float uTime;
uniform float uBeat;
uniform float2 uTilt;
uniform float uCenterY;
uniform float uIntensity;

float arthasIgnHash(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float2 rot2(float2 p, float ang) {
    float s = sin(ang);
    float c = cos(ang);
    return float2(p.x * c - p.y * s, p.x * s + p.y * c);
}

float fbm3(float2 p) {
    float sum = 0.0;
    float amp = 0.52;
    float2 q = p;
    sum += amp * vnoise(q);
    q = rot2(q * 2.03 + float2(13.7, 9.2), 0.58);
    amp *= 0.50;
    sum += amp * vnoise(q);
    q = rot2(q * 2.06 + float2(27.3, 19.8), -0.64);
    amp *= 0.50;
    sum += amp * vnoise(q);
    return sum;
}

float2 sampleVortexFlow(float2 p, float r, float ph, float t) {
    float centeredPh = ph - 0.5;
    float shear = 2.85 * exp(-r * 1.15) - r * 1.35 - centeredPh * (1.15 + 1.90 * exp(-r * 1.55)) - t * 0.24;
    float radialScale = exp(centeredPh * 0.65);
    float2 swirl = rot2(p, shear) * radialScale;

    float2 warp = float2(
        fbm3(swirl * 1.75 + float2(t * 0.08, -t * 0.06)),
        fbm3(swirl * 1.75 + float2(5.2 - t * 0.07, 1.9 + t * 0.09))
    );
    float n = fbm3(swirl * 2.35 + (warp - float2(0.5)) * 1.85);
    float mist = smoothstep(0.20, 0.88, n);
    float ridge = pow(clamp(1.0 - abs(2.0 * n - 1.0), 0.0, 1.0), 2.35);
    return float2(mist, ridge);
}

half4 main(float2 fragCoord) {
    float safeW = max(uSize.x, 1.0);
    float safeH = max(uSize.y, 1.0);
    float2 uv = fragCoord / float2(safeW, safeH);
    float aspect = safeW / safeH;

    float t = uTime;
    float beat = clamp(uBeat, 0.0, 1.5);
    float2 pBase = float2((uv.x - 0.5) * aspect, uv.y - uCenterY);

    // 3D gyroscopic depth parallax planes
    float2 pDeep = pBase + uTilt * 0.035;
    float2 pMid = pBase + uTilt * 0.075;
    float2 pFore = pBase + uTilt * 0.125;

    float rDeep = length(pDeep);
    float rMid = length(pMid);
    float rFore = length(pFore);

    // Dual-phase continuous advection (morphs endlessly without jumping or rigid spinning)
    float phA = fract(t * 0.14);
    float phB = fract(t * 0.14 + 0.5);
    float wA = 1.0 - abs(2.0 * phA - 1.0);
    float wB = 1.0 - wA;

    float2 flowA = sampleVortexFlow(pMid, rMid, phA, t);
    float2 flowB = sampleVortexFlow(pMid * 1.06, rMid * 1.06, phB, t + 2.3);
    float2 flow = flowA * wA + flowB * wB;

    // Deep abyssal fog layer for rich shadow valleys
    float deepTw = 1.95 * exp(-rDeep * 0.95) - rDeep * 0.85 + t * 0.08;
    float2 deepCoord = rot2(pDeep, deepTw) * 1.45;
    float deepMist = smoothstep(0.18, 0.86, fbm3(deepCoord + float2(t * 0.04, -t * 0.05)));

    // Counter-drifting foreground micro-wisps (morphing shear threads)
    float foreTw = 3.10 * exp(-rFore * 1.35) - rFore * 1.65 - t * 0.34;
    float2 foreCoord = rot2(pFore, foreTw) * 2.95;
    float2 foreWarp = float2(
        fbm3(foreCoord + float2(-t * 0.11, t * 0.07)),
        fbm3(foreCoord + float2(3.7 + t * 0.09, -4.1 - t * 0.08))
    );
    float foreN = fbm3(foreCoord * 1.25 + (foreWarp - float2(0.5)) * 1.60);
    float foreRidge = pow(clamp(1.0 - abs(2.0 * foreN - 1.0), 0.0, 1.0), 2.85);

    // Frostmourne soul-stream filaments: razor-sharp counter-spiraling spectral wisps
    float soulFilament = pow(clamp(1.0 - abs(2.0 * foreN - 1.0), 0.0, 1.0), 5.0) * smoothstep(0.10, 0.85, flow.x);

    // Smooth radial envelope carving the eye behind the cover while spanning the full screen
    float cycloneEnv = smoothstep(1.42, 0.06, rMid) * smoothstep(0.015, 0.18, rMid);
    float mistField = (flow.x * 0.72 + deepMist * 0.42) * cycloneEnv;
    float ridgeField = (flow.y * 0.78 + foreRidge * 0.54) * cycloneEnv * (0.74 + 0.24 * beat);
    float filamentField = soulFilament * cycloneEnv * (0.68 + 0.34 * beat);

    // Glacial core glow
    float core = exp(-rMid * 2.55) * (0.48 + 0.26 * beat);

    // Double-crested Frostmourne runic shockwave rippling through the fluid ridges
    float surgePhase = fract(t * 0.28);
    float surgeR = 0.12 + surgePhase * 0.94;
    float surgeFade = (1.0 - surgePhase) * smoothstep(0.0, 0.10, surgePhase);
    float primaryWave = exp(-pow((rMid - surgeR) * 9.5, 2.0)) * surgeFade;
    float echoR = max(0.08, surgeR - 0.13);
    float echoWave = exp(-pow((rMid - echoR) * 12.0, 2.0)) * surgeFade * 0.55;
    float surgeWave = (primaryWave + echoWave) * (0.20 + 0.44 * beat);
    float ridgeSurge = surgeWave * (0.34 + 0.76 * ridgeField + 0.42 * filamentField);

    // Northern Icecrown aurora curtain + vertical cathedral light pillars shifting with gyro
    float auroraBand = smoothstep(0.36, 0.0, uv.y);
    float auroraDrift = fbm3(float2(uv.x * 3.8 + t * 0.09 + uTilt.x * 0.18, uv.y * 4.5 - t * 0.12));
    float pillarShimmer = 0.55 + 0.45 * sin((uv.x + uTilt.x * 0.08) * 19.0 + t * 0.55 + auroraDrift * 3.2);
    float auroraCurtain = smoothstep(0.30, 0.85, auroraDrift) * auroraBand * (0.36 + 0.28 * beat) * (0.72 + 0.36 * pillarShimmer);

    // Deep abyssal saronite-indigo valleys -> glacial blue -> Frostmourne soul-cyan -> ice-white crests
    float3 abyss = float3(0.003, 0.016, 0.048);
    float3 valleyBlue = float3(0.020, 0.118, 0.335);
    float3 glacialBlue = float3(0.055, 0.425, 0.880);
    float3 frostCyan = float3(0.260, 0.925, 1.000);
    float3 soulCyan = float3(0.320, 0.960, 1.000);
    float3 crestWhite = float3(0.920, 0.992, 1.000);

    float3 col = mix(abyss, valleyBlue, clamp(mistField * 0.96 + core * 0.36, 0.0, 1.0));
    col = mix(col, glacialBlue, clamp(pow(mistField, 1.32) * 0.94 + core * 0.56 + auroraCurtain * 0.50, 0.0, 1.0));
    col = mix(col, frostCyan, clamp(ridgeField * 0.90 + core * 0.44 + auroraCurtain * 0.68, 0.0, 1.0));
    col = mix(col, soulCyan, clamp(filamentField * 0.92, 0.0, 1.0));
    col = mix(col, crestWhite, clamp(ridgeSurge * 0.58 + pow(ridgeField, 2.35) * 0.42 + pow(filamentField, 1.75) * 0.44 + pow(core, 2.65) * 0.24, 0.0, 1.0));

    float vignette = smoothstep(1.42, 0.08, rMid);
    float edgeMask = max(vignette, auroraBand * 0.78);
    float alpha = clamp((mistField * 0.60 + ridgeField * 0.74 + filamentField * 0.52 + core * 0.46 + ridgeSurge * 0.58 + auroraCurtain * 0.40) * edgeMask * uIntensity, 0.0, 0.93);

    float d1 = arthasIgnHash(fragCoord);
    float d2 = arthasIgnHash(fragCoord + float2(17.13, 31.71));
    float triDither = (d1 + d2 - 1.0) / 255.0;

    float3 rgb = clamp(col * alpha + float3(triDither), 0.0, 1.0);
    return half4(half3(rgb), half(alpha));
}
"""

/**
 * Zero-allocation API 33+ wrapper around [ARTHAS_FROST_VORTEX_AGSL].
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object GpuArthasFrostShaderDrawer {
    class Holder {
        var shader: RuntimeShader? = null
        val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var disabled: Boolean = false
    }

    fun draw(
        scope: DrawScope,
        timeSec: Float,
        beat: Float,
        tilt: Offset,
        centerYFraction: Float,
        intensity: Float,
        holder: Holder
    ): Boolean {
        if (holder.disabled || intensity <= 0.005f) return false
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 1f || h <= 1f) return false

        return try {
            val shader = holder.shader ?: RuntimeShader(ARTHAS_FROST_VORTEX_AGSL).also {
                holder.shader = it
                holder.paint.shader = it
            }
            shader.setFloatUniform("uSize", w, h)
            shader.setFloatUniform("uTime", timeSec)
            shader.setFloatUniform("uBeat", beat.coerceIn(0f, 1.5f))
            shader.setFloatUniform("uTilt", tilt.x.coerceIn(-1f, 1f), tilt.y.coerceIn(-1f, 1f))
            shader.setFloatUniform("uCenterY", centerYFraction.coerceIn(0.05f, 0.95f))
            shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1f))

            scope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, holder.paint)
            }
            true
        } catch (_: Throwable) {
            holder.disabled = true
            holder.paint.shader = null
            holder.shader = null
            false
        }
    }
}

/**
 * Photorealistic Night-City AGSL ray-marched / layered perspective shader (API 33+):
 * - Deep smoggy sky with cyan/magenta/sodium-amber volumetric bounce light;
 * - 3-layer gyro-parallax brutalist megastructure skyline with lit window grids, neon signs & aviation beacons;
 * - Sweeping atmospheric searchlight beams reacting softly to audio beat;
 * - Wet rain-slicked boulevard below horizon with vertically smeared neon puddle reflections & moving hover-traffic trails;
 * - Diagonal illuminated falling rain streaks + triangular IGN dithering (zero OLED banding).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private const val CYBERPUNK_RAY_CITY_AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform float uBeat;
uniform float2 uTilt;
uniform float uIntensity;

float cpHash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float cpIgn(float2 p) {
    return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

float cpNoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = cpHash(i);
    float b = cpHash(i + float2(1.0, 0.0));
    float c = cpHash(i + float2(0.0, 1.0));
    float d = cpHash(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float cpFbm(float2 p) {
    float s = 0.0;
    float a = 0.52;
    s += a * cpNoise(p);
    p = p * 2.04 + float2(11.3, 7.1);
    a *= 0.50;
    s += a * cpNoise(p);
    p = p * 2.07 + float2(23.7, 15.9);
    a *= 0.50;
    s += a * cpNoise(p);
    return s;
}

float3 cpBuildingLayer(float x, float yFromHorizon, float density, float seed, float maxH, float haze, float time, float beat) {
    float colIdx = floor(x * density);
    float lx = fract(x * density);
    float hRand = cpHash(float2(colIdx, seed));
    float gap = cpHash(float2(colIdx, seed + 17.3));
    if (gap < 0.14) return float3(0.0);

    float bHeight = maxH * (0.28 + 0.72 * pow(hRand, 0.78));
    float padL = 0.04 + 0.08 * cpHash(float2(colIdx, seed + 3.1));
    float padR = 0.04 + 0.08 * cpHash(float2(colIdx, seed + 8.7));
    if (lx < padL || lx > 1.0 - padR || yFromHorizon < 0.0 || yFromHorizon > bHeight) {
        return float3(0.0);
    }

    float bx = (lx - padL) / max(0.05, 1.0 - padL - padR);
    float by = yFromHorizon / max(0.05, bHeight);

    float3 facade = float3(0.012, 0.018, 0.036);
    // Subtle vertical rim bounce from city neon haze
    float leftRim = smoothstep(0.18, 0.0, bx);
    float rightRim = smoothstep(0.82, 1.0, bx);
    float edgeTint = cpHash(float2(colIdx, seed + 41.2));
    float3 rimCol = edgeTint > 0.5 ? float3(0.0, 0.72, 0.95) : float3(0.95, 0.16, 0.52);
    facade += rimCol * (leftRim * 0.14 + rightRim * 0.10) * (1.0 - haze * 0.55);

    // Lit architectural window grid
    float wx = bx * (4.0 + floor(cpHash(float2(colIdx, seed + 19.0)) * 4.0));
    float wy = yFromHorizon * (75.0 + 35.0 * seed * 0.1);
    float2 wi = floor(float2(wx, wy));
    float2 wf = fract(float2(wx, wy));
    float winMask = step(0.24, wf.x) * step(wf.x, 0.76) * step(0.32, wf.y) * step(wf.y, 0.74);
    float winLit = step(0.62 + 0.16 * haze, cpHash(wi + float2(colIdx * 13.7, seed * 5.3)));
    float winHue = cpHash(wi + float2(7.3, colIdx * 3.1));
    float3 winCol = winHue < 0.42
        ? float3(0.15, 0.86, 1.00)
        : (winHue < 0.72 ? float3(1.00, 0.72, 0.36) : float3(1.00, 0.24, 0.58));
    facade += winCol * winMask * winLit * (0.42 + 0.18 * (1.0 - by)) * (1.0 - haze * 0.45);

    // Vertical holographic neon strip signage on hero facades
    float signSeed = cpHash(float2(colIdx, seed + 71.0));
    if (signSeed > 0.62 && by > 0.18 && by < 0.84) {
        float sx = 0.20 + 0.60 * cpHash(float2(colIdx, seed + 83.0));
        float strip = exp(-abs(bx - sx) * 34.0);
        float flick = 0.84 + 0.16 * sin(time * (3.5 + signSeed * 5.0) + colIdx * 2.1);
        float3 sCol = signSeed > 0.81 ? float3(0.05, 0.96, 1.00) : float3(1.00, 0.14, 0.56);
        facade += sCol * strip * flick * (0.68 + 0.35 * beat);
    }

    // Rooftop red aviation beacon
    if (yFromHorizon > bHeight - 0.012 && hRand > 0.45) {
        float blink = pow(max(0.0, sin(time * 2.2 + colIdx * 1.7)), 8.0);
        float beacon = exp(-abs(bx - 0.5) * 16.0);
        facade += float3(1.0, 0.12, 0.18) * beacon * (0.28 + 0.95 * blink);
    }

    float3 hazeCol = float3(0.05, 0.11, 0.22);
    return mix(facade, hazeCol, haze * 0.72);
}

float3 cpSampleSkyAndCity(float2 uv, float horizonY, float time, float beat, float2 tilt) {
    float skyY = clamp((horizonY - uv.y) / max(horizonY, 0.05), 0.0, 1.0);
    // Deep wet obsidian night sky -> polluted horizon glow
    float3 zenith = float3(0.006, 0.012, 0.028);
    float3 midSky = float3(0.022, 0.036, 0.088);
    float3 horSky = float3(0.068, 0.052, 0.135);
    float3 col = mix(horSky, midSky, smoothstep(0.0, 0.48, skyY));
    col = mix(col, zenith, smoothstep(0.35, 1.0, skyY));

    // Volumetric smog clouds lit from below by city neon
    float cl1 = cpFbm(float2(uv.x * 3.1 + time * 0.018 + tilt.x * 0.08, uv.y * 4.6 - time * 0.008));
    float cl2 = cpFbm(float2(uv.x * 5.8 - time * 0.025 + tilt.x * 0.14, uv.y * 6.5));
    float cloudMask = smoothstep(0.28, 0.82, cl1 * 0.65 + cl2 * 0.35) * (1.0 - smoothstep(0.55, 0.98, skyY));
    float3 bounceLeft = float3(0.02, 0.48, 0.72) * smoothstep(0.95, 0.05, uv.x);
    float3 bounceRight = float3(0.68, 0.10, 0.42) * smoothstep(0.05, 0.95, uv.x);
    float3 bounceCenter = float3(0.85, 0.36, 0.14) * exp(-pow((uv.x - 0.5) * 3.2, 2.0)) * (1.0 - smoothstep(0.0, 0.52, skyY));
    col += (bounceLeft + bounceRight + bounceCenter) * cloudMask * (0.34 + 0.22 * beat);

    // Sweeping volumetric searchlights piercing smog
    float b1Ang = sin(time * 0.31) * 0.36 - 0.18;
    float b2Ang = cos(time * 0.23 + 1.4) * 0.34 + 0.18;
    float dx1 = (uv.x - 0.24) - (horizonY - uv.y) * b1Ang;
    float dx2 = (uv.x - 0.78) - (horizonY - uv.y) * b2Ang;
    float beam1 = exp(-dx1 * dx1 * 210.0) * smoothstep(0.0, 0.12, skyY) * smoothstep(1.0, 0.25, skyY);
    float beam2 = exp(-dx2 * dx2 * 240.0) * smoothstep(0.0, 0.12, skyY) * smoothstep(1.0, 0.25, skyY);
    col += float3(0.08, 0.85, 1.00) * beam1 * (0.12 + 0.12 * beat);
    col += float3(1.00, 0.20, 0.58) * beam2 * (0.10 + 0.11 * beat);

    // 3 parallax skyline layers
    float yFromHor = max(0.0, horizonY - uv.y);
    float3 farCity = cpBuildingLayer(uv.x + tilt.x * 0.018 + 0.12, yFromHor, 13.0, 1.0, horizonY * 0.62, 0.68, time, beat);
    if (farCity.x + farCity.y + farCity.z > 0.001) col = farCity;

    float3 midCity = cpBuildingLayer(uv.x + tilt.x * 0.036 + 0.41, yFromHor, 9.5, 2.0, horizonY * 0.48, 0.36, time, beat);
    if (midCity.x + midCity.y + midCity.z > 0.001) col = midCity;

    float3 nearCity = cpBuildingLayer(uv.x + tilt.x * 0.062 + 0.73, yFromHor, 6.2, 3.0, horizonY * 0.34, 0.10, time, beat);
    if (nearCity.x + nearCity.y + nearCity.z > 0.001) col = nearCity;

    // Anamorphic street-level neon fog band right along horizon
    float horFog = exp(-pow(yFromHor * 9.0, 2.0));
    float3 horFogCol = mix(float3(0.02, 0.82, 0.98), float3(1.00, 0.20, 0.56), smoothstep(0.2, 0.8, uv.x));
    col += horFogCol * horFog * (0.30 + 0.14 * beat);
    return col;
}

half4 main(float2 fragCoord) {
    float safeW = max(uSize.x, 1.0);
    float safeH = max(uSize.y, 1.0);
    float2 uv = fragCoord / float2(safeW, safeH);
    float t = uTime;
    float beat = clamp(uBeat, 0.0, 1.5);
    float horizonY = 0.61 + uTilt.y * 0.025;

    float3 col;
    if (uv.y <= horizonY) {
        col = cpSampleSkyAndCity(uv, horizonY, t, beat, uTilt);
    } else {
        // Wet rain-slicked asphalt boulevard with perspective puddle reflections
        float dy = max(0.001, uv.y - horizonY);
        float z = 1.0 / dy;
        float roadX = (uv.x - 0.5) * z * 0.22;

        float puddle = cpFbm(float2(roadX * 0.55 + uTilt.x * 0.2, z * 0.28 + t * 0.04));
        float roughRipple = (cpNoise(float2(uv.x * 38.0, dy * 140.0 - t * 3.2)) - 0.5) * 0.012 * (0.4 + 0.6 * puddle);
        float2 reflUv = float2(clamp(uv.x + roughRipple * 1.4, 0.01, 0.99), clamp(horizonY - dy * 0.92, 0.01, horizonY));
        float3 refl = cpSampleSkyAndCity(reflUv, horizonY, t, beat, uTilt);

        // Fresnel wet sheen: stronger reflection near horizon and in puddles
        float fresnel = smoothstep(0.45, 0.0, dy) * 0.68 + smoothstep(0.32, 0.78, puddle) * 0.34;
        float3 asphalt = float3(0.010, 0.012, 0.022) + float3(0.012, 0.018, 0.032) * puddle;
        col = mix(asphalt, refl * (0.95 + 0.35 * beat), clamp(fresnel * 0.85, 0.14, 0.88));

        // Subtle wet lane markers converging at horizon
        float lane = exp(-abs(fract(roadX * 0.5 + 0.5) - 0.5) * 52.0) * smoothstep(0.0, 0.06, dy);
        float laneDash = step(0.42, fract(z * 0.42 + t * 1.15));
        col += float3(0.08, 0.82, 0.98) * lane * laneDash * (0.28 + 0.20 * beat);

        // Moving perspective hover-traffic light streaks (red taillights + cyan headlights)
        for (int i = 0; i < 4; i++) {
            float fi = float(i);
            float lanePos = (i < 2) ? (-0.28 - fi * 0.16) : (0.14 + (fi - 2.0) * 0.16);
            float speed = (i < 2) ? (1.3 + fi * 0.45) : (-1.1 - (fi - 2.0) * 0.40);
            float zCar = fract(t * speed * 0.14 + fi * 0.29);
            float carY = horizonY + 0.012 + (1.0 - zCar) * (1.0 - zCar) * (1.0 - horizonY) * 0.92;
            float perspScale = smoothstep(0.0, 0.45, carY - horizonY);
            float carX = 0.5 + lanePos * (0.16 + 1.35 * perspScale) + uTilt.x * 0.03;
            float dx = uv.x - carX;
            float dyy = uv.y - carY;
            float streak = exp(-dx * dx * (950.0 / (0.25 + perspScale)) - dyy * dyy * 3200.0);
            float3 tCol = (i < 2) ? float3(1.0, 0.18, 0.28) : float3(0.18, 0.94, 1.0);
            col += tCol * streak * (0.55 + 0.45 * beat) * perspScale;
        }
    }

    // Crisp anamorphic horizon lens bloom
    float hLine = exp(-pow((uv.y - horizonY) * 65.0, 2.0));
    col += mix(float3(0.04, 0.88, 1.0), float3(1.0, 0.22, 0.58), smoothstep(0.25, 0.75, uv.x)) * hLine * (0.18 + 0.14 * beat);

    // Multi-depth diagonal falling neon rain streaks
    float2 rUv1 = float2(uv.x * 58.0 + uv.y * 8.0, uv.y * 9.5 - t * 3.1);
    float rCell1 = cpHash(floor(rUv1));
    float2 rf1 = fract(rUv1);
    float rain1 = step(0.92, rCell1) * exp(-abs(rf1.x - 0.5) * 28.0) * smoothstep(0.0, 0.3, rf1.y) * smoothstep(1.0, 0.45, rf1.y);

    float2 rUv2 = float2(uv.x * 92.0 + uv.y * 12.0 + 7.1, uv.y * 13.0 - t * 4.4);
    float rCell2 = cpHash(floor(rUv2));
    float2 rf2 = fract(rUv2);
    float rain2 = step(0.94, rCell2) * exp(-abs(rf2.x - 0.5) * 32.0) * smoothstep(0.0, 0.35, rf2.y) * smoothstep(1.0, 0.4, rf2.y);

    float3 rainTint = mix(float3(0.32, 0.88, 1.0), float3(1.0, 0.42, 0.78), smoothstep(0.3, 0.8, uv.x));
    col += rainTint * (rain1 * 0.20 + rain2 * 0.12);

    // Soft cinematic vignette + tone mapping
    float2 vc = uv - float2(0.5, 0.48);
    float vig = clamp(1.0 - dot(vc, vc) * 0.85, 0.22, 1.0);
    col = col * vig;
    col = col / (col + float3(0.82));
    col = pow(clamp(col, 0.0, 1.0), float3(0.94));

    float triDither = (cpIgn(fragCoord) + cpIgn(fragCoord + float2(17.13, 31.71)) - 1.0) / 255.0;
    float3 rgb = clamp(col * uIntensity + float3(triDither), 0.0, 1.0);
    return half4(half3(rgb), half(1.0));
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object GpuCyberpunkShaderDrawer {
    class Holder {
        var shader: RuntimeShader? = null
        val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var disabled: Boolean = false
    }

    fun draw(
        scope: DrawScope,
        timeSec: Float,
        beat: Float,
        tilt: Offset,
        intensity: Float,
        holder: Holder
    ): Boolean {
        if (holder.disabled || intensity <= 0.005f) return false
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 1f || h <= 1f) return false

        return try {
            val shader = holder.shader ?: RuntimeShader(CYBERPUNK_RAY_CITY_AGSL).also {
                holder.shader = it
                holder.paint.shader = it
            }
            shader.setFloatUniform("uSize", w, h)
            shader.setFloatUniform("uTime", timeSec)
            shader.setFloatUniform("uBeat", beat.coerceIn(0f, 1.5f))
            shader.setFloatUniform("uTilt", tilt.x.coerceIn(-1f, 1f), tilt.y.coerceIn(-1f, 1f))
            shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1f))

            scope.drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, holder.paint)
            }
            true
        } catch (_: Throwable) {
            holder.disabled = true
            holder.paint.shader = null
            holder.shader = null
            false
        }
    }
}
