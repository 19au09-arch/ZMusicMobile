package com.zmusic.mobile.player

import com.zmusic.mobile.model.MusicSource
import com.zmusic.mobile.model.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsAiToolsTest {

    private fun makeTrack(title: String, artist: String) = TrackItem(
        id = "test_1",
        title = title,
        artist = artist,
        durationMs = 180_000L,
        coverUrl = "",
        thumbUrl = "",
        source = MusicSource.YANDEX
    )

    @Test
    fun rescaleLrcByTempoFactor_scalesSlowedSpedUpAndPreservesIdentity() {
        val sample = "[00:10.00] First line\n[01:00.00] Second line\nPlain text"

        val slowed = AudioLyricsGenerator.rescaleLrcByTempoFactor(sample, 1.16)
        assertTrue("Expected [00:11.60], got: $slowed", slowed.contains("[00:11.60] First line"))
        assertTrue("Expected [01:09.60], got: $slowed", slowed.contains("[01:09.60] Second line"))
        assertTrue(slowed.contains("Plain text"))

        val spedUp = AudioLyricsGenerator.rescaleLrcByTempoFactor(sample, 0.83)
        assertTrue("Expected [00:08.30], got: $spedUp", spedUp.contains("[00:08.30] First line"))
        assertTrue("Expected [00:49.80], got: $spedUp", spedUp.contains("[00:49.80] Second line"))

        assertEquals(sample, AudioLyricsGenerator.rescaleLrcByTempoFactor(sample, 1.0))
    }

    @Test
    fun collapseRepeatedWords_removesStutterWhileKeepingDoubles() {
        assertEquals("yeah yeah baby", AudioLyricsGenerator.collapseRepeatedWords("yeah yeah yeah yeah baby"))
        assertEquals("я я хочу", AudioLyricsGenerator.collapseRepeatedWords("я я я хочу"))
        assertEquals("go go", AudioLyricsGenerator.collapseRepeatedWords("go go"))
    }

    @Test
    fun scoreAsrCandidate_prefersMatchingScriptAndRejectsHallucinations() {
        val goodRu = AudioLyricsGenerator.scoreAsrCandidate("Мы летим через ночной город", "ru-RU")
        val wrongScript = AudioLyricsGenerator.scoreAsrCandidate("we fly through night city", "ru-RU")
        val hallucination = AudioLyricsGenerator.scoreAsrCandidate("Редактор субтитров dimatorzok", "ru-RU")

        assertTrue(goodRu > wrongScript)
        assertTrue(hallucination < -500.0)
    }

    @Test
    fun splitLongPhraseTimed_splitsAtNaturalClauseBoundaries() {
        val phrase = "Я бегу по ночному городу, и свет фар горит впереди нас"
        val parts = AudioLyricsGenerator.splitLongPhraseTimed(phrase, 10.0, 22.0)

        assertTrue("Expected at least 2 parts, got ${parts.size}", parts.size >= 2)
        assertEquals(10.0, parts.first().first, 0.001)
        assertTrue(parts.last().first > parts.first().first)
        assertEquals(phrase, parts.joinToString(" ") { it.second })
    }

    @Test
    fun detectDefaultLangTag_detectsRuEnUk() {
        assertEquals("ru-RU", AudioLyricsGenerator.detectDefaultLangTag(makeTrack("Отчим", "ксб")))
        assertEquals("en-US", AudioLyricsGenerator.detectDefaultLangTag(makeTrack("Night Call", "Kavinsky")))
        assertEquals("uk-UA", AudioLyricsGenerator.detectDefaultLangTag(makeTrack("Восьмий Колір", "Скрябін")))
    }

    @Test
    fun needsRussianTranslation_distinguishesRuEnAndUk() {
        assertFalse(LyricsTranslator.needsRussianTranslation(listOf("Мы летим по небу", "♪", "Свет в ночи")))
        assertTrue(LyricsTranslator.needsRussianTranslation(listOf("I see the stars tonight", "♪")))
        assertTrue(LyricsTranslator.needsRussianTranslation(listOf("Восьмий колір неба", "Сяє для нас")))
    }

    @Test
    fun extractUniqueTranslatableLines_deduplicatesChorusAndSkipsSymbols() {
        val lines = listOf("♪", "Hello world", "Second line", "hello world", "", "!!!")
        val (unique, map) = LyricsTranslator.extractUniqueTranslatableLines(lines)

        assertEquals(listOf("Hello world", "Second line"), unique)
        assertEquals(-1, map[0])
        assertEquals(0, map[1])
        assertEquals(1, map[2])
        assertEquals(0, map[3])
        assertEquals(-1, map[4])
        assertEquals(-1, map[5])
    }

    @Test
    fun parseGoogleGtxResponse_concatenatesSegmentsAndHandlesEscapes() {
        val json = """
            [[["Привет, мир\n","Hello, world\n",null,null,10],["Новая \"строка\"","New \"line\"",null,null,10]],null,"en"]
        """.trimIndent()

        assertEquals("Привет, мир\nНовая \"строка\"", LyricsTranslator.parseGoogleGtxResponse(json))
        assertEquals("", LyricsTranslator.parseGoogleGtxResponse("invalid"))
    }

    @Test
    fun cleanTranslatedLyricLine_stripsMarkersAndExtraSpaces() {
        assertEquals("Привет мир", LyricsTranslator.cleanTranslatedLyricLine("⟪0⟫   Привет   мир  "))
        assertEquals("Новая строка", LyricsTranslator.cleanTranslatedLyricLine("[[12]] Новая строка"))
    }
}
