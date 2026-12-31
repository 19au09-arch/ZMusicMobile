package com.zmusic.mobile.widget

import com.zmusic.mobile.widget.ZMusicWidgetProvider.Companion.WidgetTier
import org.junit.Assert.assertEquals
import org.junit.Test

class ZMusicWidgetProviderTest {

    @Test
    fun tierForSizeDp_selectsExpectedTier() {
        assertEquals(WidgetTier.COMPACT, ZMusicWidgetProvider.tierForSizeDp(140f, 56f))
        assertEquals(WidgetTier.COMPACT, ZMusicWidgetProvider.tierForSizeDp(219f, 64f))
        assertEquals(WidgetTier.BAR, ZMusicWidgetProvider.tierForSizeDp(220f, 64f))
        assertEquals(WidgetTier.BAR, ZMusicWidgetProvider.tierForSizeDp(250f, 114f))
        assertEquals(WidgetTier.SQUARE, ZMusicWidgetProvider.tierForSizeDp(140f, 115f))
        assertEquals(WidgetTier.SQUARE, ZMusicWidgetProvider.tierForSizeDp(229f, 180f))
        assertEquals(WidgetTier.EXPANDED, ZMusicWidgetProvider.tierForSizeDp(230f, 115f))
        assertEquals(WidgetTier.EXPANDED, ZMusicWidgetProvider.tierForSizeDp(320f, 200f))
    }

    @Test
    fun backdropDimensionsForTier_returnsAspectMatchedSizes() {
        val (cw, ch, cr) = ZMusicWidgetProvider.backdropDimensionsForTier(WidgetTier.COMPACT)
        val (bw, bh, br) = ZMusicWidgetProvider.backdropDimensionsForTier(WidgetTier.BAR)
        val (sw, sh, sr) = ZMusicWidgetProvider.backdropDimensionsForTier(WidgetTier.SQUARE)
        val (ew, eh, er) = ZMusicWidgetProvider.backdropDimensionsForTier(WidgetTier.EXPANDED)

        assertEquals(sw, sh)
        assertEquals(380, sw)
        assertEquals(true, cw > ch && cr > 0f)
        assertEquals(true, bw > bh && br > 0f)
        assertEquals(true, sr > 0f)
        assertEquals(true, ew > eh && er > 0f)
    }
}
