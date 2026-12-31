package com.zmusic.mobile.player

import org.junit.Assert.assertTrue
import org.junit.Test

class ZStudioDspAudioProcessorTest {

    @Test
    fun biquadStereo_recoversFromNaNAndInfinity() {
        val bq = ZStudioDspAudioProcessor.BiquadStereo().apply {
            b0 = 1.05f
            b1 = -1.80f
            b2 = 0.85f
            a1 = -1.78f
            a2 = 0.82f
        }

        val badL1 = bq.processL(Float.NaN)
        val badL2 = bq.processL(Float.POSITIVE_INFINITY)
        val badR1 = bq.processR(Float.NEGATIVE_INFINITY)
        val badR2 = bq.processR(Float.NaN)

        assertTrue(badL1.isFinite())
        assertTrue(badL2.isFinite())
        assertTrue(badR1.isFinite())
        assertTrue(badR2.isFinite())

        val samples = floatArrayOf(0.25f, -0.5f, 0.1f, 0.4f, -0.2f)
        for (s in samples) {
            assertTrue("Left output must stay finite", bq.processL(s).isFinite())
            assertTrue("Right output must stay finite", bq.processR(s).isFinite())
        }

        assertTrue(bq.z1L.isFinite() && bq.z2L.isFinite())
        assertTrue(bq.z1R.isFinite() && bq.z2R.isFinite())
    }
}
