package com.zmusic.mobile.player

import com.zmusic.mobile.model.StreamQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class OfflineDownloadHelperTest {

    @Test
    fun isLikelyHtmlOrErrorPayload_detectsErrorsAndAllowsAudioHeaders() {
        assertTrue(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload("<!DOCTYPE html><html>".toByteArray()))
        assertTrue(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload("   \n<html>403 Forbidden</html>".toByteArray()))
        assertTrue(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload("<?xml version=\"1.0\"?><Error/>".toByteArray()))
        assertTrue(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload("{\"error\":\"forbidden\"}".toByteArray()))
        assertTrue(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload("{\"message\":\"not found\"}".toByteArray()))

        val id3 = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00, 0x00, 0x00)
        val mp3Sync = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64)
        val m4aFtyp = byteArrayOf(0x00, 0x00, 0x00, 0x20, 0x66, 0x74, 0x79, 0x70)
        val ogg = "OggS\u0000\u0002".toByteArray()
        assertFalse(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload(id3))
        assertFalse(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload(mp3Sync))
        assertFalse(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload(m4aFtyp))
        assertFalse(OfflineDownloadHelper.isLikelyHtmlOrErrorPayload(ogg))
    }

    @Test
    fun isValidDownloadedAudioFile_validatesSizeAndHeader() {
        val dir = createTempDirectory("zmusic_dl_test").toFile()
        try {
            val tiny = File(dir, "tiny.mp3").apply { writeBytes(ByteArray(1024)) }
            assertFalse(OfflineDownloadHelper.isValidDownloadedAudioFile(tiny))

            val html = File(dir, "bad.mp3").apply {
                val head = "<!doctype html><html>error</html>".toByteArray()
                writeBytes(head + ByteArray(20_000))
            }
            assertFalse(OfflineDownloadHelper.isValidDownloadedAudioFile(html))

            val good = File(dir, "ok.mp3").apply {
                val head = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00)
                writeBytes(head + ByteArray(20_000))
            }
            assertTrue(OfflineDownloadHelper.isValidDownloadedAudioFile(good))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cleanupOrphanPartFiles_deletesOnlyPartFiles() {
        val dir = createTempDirectory("zmusic_part_test").toFile()
        try {
            File(dir, "1.mp3").writeText("audio")
            File(dir, "2.mp3.part").writeText("partial")
            File(dir, "3.mp3.PART").writeText("partial2")

            val deleted = OfflineDownloadHelper.cleanupOrphanPartFiles(dir)
            assertEquals(2, deleted)
            assertTrue(File(dir, "1.mp3").exists())
            assertFalse(File(dir, "2.mp3.part").exists())
            assertFalse(File(dir, "3.mp3.PART").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun formatTransferSpeed_formatsKbMbAndRejectsInvalid() {
        assertEquals("", OfflineDownloadHelper.formatTransferSpeed(0.0))
        assertEquals("", OfflineDownloadHelper.formatTransferSpeed(Double.NaN))
        assertEquals("512 КБ/с", OfflineDownloadHelper.formatTransferSpeed(512.0 * 1024.0))
        assertEquals("2.5 МБ/с", OfflineDownloadHelper.formatTransferSpeed(2.5 * 1024.0 * 1024.0))
    }

    @Test
    fun computeDownloadQualityFallbackOrder_prefersSelectedWithoutDuplicates() {
        assertEquals(
            listOf(StreamQuality.HIGH_320, StreamQuality.BALANCED_192, StreamQuality.ECONOMY_128),
            OfflineDownloadHelper.computeDownloadQualityFallbackOrder(StreamQuality.HIGH_320)
        )
        assertEquals(
            listOf(StreamQuality.BALANCED_192, StreamQuality.ECONOMY_128, StreamQuality.HIGH_320),
            OfflineDownloadHelper.computeDownloadQualityFallbackOrder(StreamQuality.BALANCED_192)
        )
        assertEquals(
            listOf(StreamQuality.ECONOMY_128, StreamQuality.BALANCED_192),
            OfflineDownloadHelper.computeDownloadQualityFallbackOrder(StreamQuality.ECONOMY_128)
        )
    }
}
