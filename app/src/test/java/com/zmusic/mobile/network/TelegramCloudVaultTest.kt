package com.zmusic.mobile.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramCloudVaultTest {

    @Test
    fun isValidBotTokenFormat_acceptsRealTokensAndRejectsInvalid() {
        assertTrue(isValidBotTokenFormat("123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw"))
        assertTrue(isValidBotTokenFormat("  9876543210:ABCdef_123-xyz456789012345  "))
        assertTrue(isValidBotTokenFormat("\"123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw\""))
        assertFalse(isValidBotTokenFormat(""))
        assertFalse(isValidBotTokenFormat("123:short"))
        assertFalse(isValidBotTokenFormat("not-a-token"))
        assertFalse(isValidBotTokenFormat("123456789:bad token with spaces 123456789"))
    }

    @Test
    fun redactBotToken_stripsTokenFromUrlsAndErrors() {
        val token = "123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw"
        val url = "GET https://api.telegram.org/bot$token/getMe failed with $token"
        val redacted = redactBotToken(url, token)
        assertFalse(redacted.contains(token))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun sanitizeAudioFileName_cleansUnsafeCharsAndAddsMp3() {
        assertEquals(
            "Daft Punk - Harder Better.mp3",
            sanitizeAudioFileName("Daft/Punk:", "Harder*Better?.mp3")
        )
        assertEquals("track.mp3", sanitizeAudioFileName("", "   ///  "))
        val longName = sanitizeAudioFileName("A".repeat(80), "B".repeat(80))
        assertTrue(longName.endsWith(".mp3"))
        assertTrue(longName.length <= 96)
    }

    @Test
    fun classifyTelegramHttpError_maps401And429Cleanly() {
        val err401 = classifyTelegramHttpError(401, "Unauthorized")
        assertTrue(err401.contains("@BotFather"))

        val err429 = classifyTelegramHttpError(429, "Too Many Requests", retryAfterSec = 17)
        assertTrue(err429.contains("17"))

        val err400Chat = classifyTelegramHttpError(400, "Bad Request: chat not found")
        assertTrue(err400Chat.contains("/start"))

        val err413 = classifyTelegramHttpError(413, "Request Entity Too Large")
        assertTrue(err413.contains("50 MB"))
    }
}
