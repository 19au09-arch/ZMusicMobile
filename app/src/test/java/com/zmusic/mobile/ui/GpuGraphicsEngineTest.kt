package com.zmusic.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpuGraphicsEngineTest {

    @Test
    fun adaptiveFrameGovernor_throttlesOnSustainedDropsAndRecovers() {
        val governor = AdaptiveFrameGovernor()

        // 120 Hz steady 8 ms frames -> stays at full rate
        repeat(30) { governor.onFrameDeltaMs(8.0f, 120f) }
        assertFalse(governor.throttledToHalfRate)
        assertEquals(0L, governor.effectiveIntervalNanos(0L, 120f))

        // 25 consecutive slow frames (24 ms on 120 Hz) -> throttles to half rate
        repeat(25) { governor.onFrameDeltaMs(24.0f, 120f) }
        assertTrue(governor.throttledToHalfRate)
        assertTrue(governor.effectiveIntervalNanos(0L, 120f) >= 13_500_000L)

        // 55 consecutive fast frames (7.5 ms on 120 Hz) -> recovers to full rate
        repeat(55) { governor.onFrameDeltaMs(7.5f, 120f) }
        assertFalse(governor.throttledToHalfRate)

        // 60 Hz display should never throttle even under sustained drops
        val gov60 = AdaptiveFrameGovernor()
        repeat(40) { gov60.onFrameDeltaMs(32.0f, 60f) }
        assertFalse(gov60.throttledToHalfRate)
    }

    @Test
    fun atmosphericFlowAgsl_declaresRequiredUniformsAndMain() {
        val requiredTokens = listOf(
            "uniform float2 uSize;",
            "uniform float uTime;",
            "uniform float uBeat;",
            "uniform float2 uTilt;",
            "uniform float uCenterY;",
            "uniform float3 uColorA;",
            "uniform float3 uColorB;",
            "uniform float3 uColorC;",
            "uniform float uIntensity;",
            "half4 main(float2 fragCoord)"
        )
        requiredTokens.forEach { token ->
            assertTrue("Missing token in ATMOSPHERIC_FLOW_AGSL: $token", ATMOSPHERIC_FLOW_AGSL.contains(token))
        }
    }

    @Test
    fun arthasFrostVortexAgsl_declaresRequiredUniformsAndMain() {
        val requiredTokens = listOf(
            "uniform float2 uSize;",
            "uniform float uTime;",
            "uniform float uBeat;",
            "uniform float2 uTilt;",
            "uniform float uCenterY;",
            "uniform float uIntensity;",
            "half4 main(float2 fragCoord)"
        )
        requiredTokens.forEach { token ->
            assertTrue("Missing token in ARTHAS_FROST_VORTEX_AGSL: $token", ARTHAS_FROST_VORTEX_AGSL.contains(token))
        }
        assertTrue("Missing seamless rot2 helper", ARTHAS_FROST_VORTEX_AGSL.contains("float2 rot2("))
        assertTrue("Missing fbm3 turbulence helper", ARTHAS_FROST_VORTEX_AGSL.contains("float fbm3("))
        assertTrue("Missing dual-phase fract advection", ARTHAS_FROST_VORTEX_AGSL.contains("float phA = fract("))
        assertTrue("Missing counter-phase fract advection", ARTHAS_FROST_VORTEX_AGSL.contains("float phB = fract("))
        assertFalse("Polar atan() branch-cut seam must not be used", ARTHAS_FROST_VORTEX_AGSL.contains("atan("))
    }
}
