package com.zmusic.mobile.player

import com.zmusic.mobile.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BugFixRegressionTest {

    @Test
    fun remapIndexAfterMove_tracksMovedAndShiftedIndices() {
        assertEquals(4, ZAudioController.remapIndexAfterMove(index = 1, fromIndex = 1, toIndex = 4))
        assertEquals(1, ZAudioController.remapIndexAfterMove(index = 2, fromIndex = 1, toIndex = 4))
        assertEquals(3, ZAudioController.remapIndexAfterMove(index = 4, fromIndex = 1, toIndex = 4))
        assertEquals(0, ZAudioController.remapIndexAfterMove(index = 0, fromIndex = 1, toIndex = 4))
        assertEquals(5, ZAudioController.remapIndexAfterMove(index = 5, fromIndex = 1, toIndex = 4))
        assertEquals(3, ZAudioController.remapIndexAfterMove(index = 2, fromIndex = 4, toIndex = 1))
        assertEquals(2, ZAudioController.remapIndexAfterMove(index = 1, fromIndex = 4, toIndex = 1))
    }

    @Test
    fun remapBackStackAfterRemove_dropsRemovedAndShiftsHigher() {
        val remapped = ZAudioController.remapBackStackAfterRemove(
            stack = listOf(0, 2, 4, 5, 9),
            removedIndex = 2,
            newQueueSize = 5
        )
        assertEquals(listOf(0, 3, 4), remapped)
        assertEquals(emptyList<Int>(), ZAudioController.remapBackStackAfterRemove(listOf(0, 1), 0, 0))
    }

    @Test
    fun redactCrashTrace_redactsOauthBearerQueryAndTelegramBotTokens() {
        val fakeRaw = """
            java.io.IOException: failed request
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secretpayload.sig
            Authorization: OAuth y0_AgAAAA_REAL_SECRET_TOKEN
            url=https://oauth.example/cb?access_token=abc123&oauth_token=xyz789
            tg=https://api.telegram.org/bot123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw/getMe
            at com.zmusic.mobile.player.ZAudioController.play(ZAudioController.kt:42)
        """.trimIndent()

        val redacted = MainActivity.redactCrashTrace(fakeRaw)
        assertFalse(redacted.contains("secretpayload"))
        assertFalse(redacted.contains("y0_AgAAAA_REAL_SECRET_TOKEN"))
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("xyz789"))
        assertFalse(redacted.contains("AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
        assertTrue(redacted.contains("OAuth [REDACTED]"))
        assertTrue(redacted.contains("access_token=[REDACTED]"))
        assertTrue(redacted.contains("oauth_token=[REDACTED]"))
        assertTrue(redacted.contains("bot[REDACTED]"))
        assertTrue(redacted.contains("ZAudioController.kt:42"))
    }
}
