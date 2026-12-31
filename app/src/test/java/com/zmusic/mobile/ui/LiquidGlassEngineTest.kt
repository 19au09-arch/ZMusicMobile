package com.zmusic.mobile.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassEngineTest {

    @Test
    fun extractCornerRadiusPx_handlesAllOutlineKinds() {
        val sz = Size(200f, 60f)

        assertEquals(0f, extractCornerRadiusPx(Outline.Rectangle(Rect(0f, 0f, 200f, 60f)), sz), 0.001f)

        val rounded = Outline.Rounded(RoundRect(0f, 0f, 200f, 60f, CornerRadius(18f, 18f)))
        assertEquals(18f, extractCornerRadiusPx(rounded, sz), 0.001f)

        val pillClamped = Outline.Rounded(RoundRect(0f, 0f, 200f, 60f, CornerRadius(999f, 999f)))
        assertEquals(30f, extractCornerRadiusPx(pillClamped, sz), 0.001f)

        val generic = Outline.Generic(Path())
        assertEquals(30f, extractCornerRadiusPx(generic, sz), 0.001f)
    }

    @Test
    fun liquidGlassShader_declaresExpectedUniformsAndMain() {
        val required = listOf(
            "uniform shader uContent;",
            "uniform float2 uSize;",
            "uniform float uPad;",
            "uniform float uRadius;",
            "uniform float2 uTilt;",
            "uniform float4 uTint;",
            "uniform float4 uAccent;",
            "uniform float uRimTop;",
            "uniform float uRimBottom;",
            "half4 main(float2 fragCoord)"
        )
        for (token in required) {
            assertTrue("Missing AGSL declaration: $token", LIQUID_GLASS_AGSL.contains(token))
        }
    }

    @Test
    fun computeGlassBackdropGeometry_alignsCoordinatesAndBoundsBlurPad() {
        val geom = computeGlassBackdropGeometry(
            width = 1000f,
            height = 180f,
            rawBlurPx = 42f,
            boundsLeft = 40f,
            boundsTop = 1950f
        )

        assertEquals(20f, geom.blurPx, 0.001f)
        assertEquals(9f, geom.padPx, 0.001f)
        assertEquals(1018, geom.recWidth)
        assertEquals(198, geom.recHeight)
        assertEquals(geom.padPx, geom.translateX + 40f, 0.001f)
        assertEquals(geom.padPx, geom.translateY + 1950f, 0.001f)

        val minGeom = computeGlassBackdropGeometry(
            width = 200f,
            height = 60f,
            rawBlurPx = 2f,
            boundsLeft = 10f,
            boundsTop = 100f
        )
        assertEquals(8f, minGeom.blurPx, 0.001f)
        assertEquals(4f, minGeom.padPx, 0.001f)
        assertEquals(208, minGeom.recWidth)
        assertEquals(68, minGeom.recHeight)
        assertEquals(minGeom.padPx, minGeom.translateX + 10f, 0.001f)
        assertEquals(minGeom.padPx, minGeom.translateY + 100f, 0.001f)
    }

    @Test
    fun glassBoundsChanged_detectsNullSlideAndIgnoresSubPixelJitter() {
        val base = Rect(left = 40f, top = 1950f, right = 1040f, bottom = 2130f)

        assertTrue(glassBoundsChanged(null, base))
        assertFalse(glassBoundsChanged(base, Rect(40.2f, 1950.3f, 1040.1f, 2129.8f)))
        assertTrue(glassBoundsChanged(base, Rect(40f, 1740f, 1040f, 1920f)))
    }
}
