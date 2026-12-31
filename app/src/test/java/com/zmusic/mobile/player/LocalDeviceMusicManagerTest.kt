package com.zmusic.mobile.player

import com.zmusic.mobile.model.splitTrackArtists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDeviceMusicManagerTest {

    @Test
    fun isAudioFileName_acceptsSupportedAudioAndRejectsOthers() {
        assertTrue(LocalDeviceMusicManager.isAudioFileName("track.mp3"))
        assertTrue(LocalDeviceMusicManager.isAudioFileName("Album.FLAC"))
        assertTrue(LocalDeviceMusicManager.isAudioFileName("voice.m4a"))
        assertTrue(LocalDeviceMusicManager.isAudioFileName("song.aac"))
        assertTrue(LocalDeviceMusicManager.isAudioFileName("mix.wav"))
        assertTrue(LocalDeviceMusicManager.isAudioFileName("demo.ogg"))
        assertTrue(LocalDeviceMusicManager.isAudioFileName("clip.opus"))

        assertFalse(LocalDeviceMusicManager.isAudioFileName("cover.jpg"))
        assertFalse(LocalDeviceMusicManager.isAudioFileName("app.apk"))
        assertFalse(LocalDeviceMusicManager.isAudioFileName("notes.txt"))
        assertFalse(LocalDeviceMusicManager.isAudioFileName("video.mp4"))
        assertFalse(LocalDeviceMusicManager.isAudioFileName("noextension"))
    }

    @Test
    fun isExcludedSystemOrVoicePath_filtersJunkAndKeepsMusicFolders() {
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("/storage/emulated/0/WhatsApp/Media/WhatsApp Voice Notes/PTT.opus"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/Sent/AUD.mp3"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("/storage/emulated/0/Recordings/Call/call_123.m4a"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Recordings/CallRecordings/rec.mp3"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Ringtones/classic.ogg"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("/storage/emulated/0/Notifications/ping.ogg"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Alarms/morning.wav"))
        assertTrue(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("/storage/emulated/0/Android/data/com.example/cache/a.mp3"))

        assertFalse(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Music/ZMusic/Artist - Track.mp3"))
        assertFalse(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Download/Telegram/song.flac"))
        assertFalse(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("/storage/emulated/0/Download/track.mp3"))
        assertFalse(LocalDeviceMusicManager.isExcludedSystemOrVoicePath("Documents/audio.m4a"))
    }

    @Test
    fun splitArtistTitleFallback_parsesSeparatorsAndPreservesExplicitTags() {
        assertEquals(
            "Miyagi" to "Minor",
            LocalDeviceMusicManager.splitArtistTitleFallback("", "", "Miyagi - Minor.mp3")
        )
        assertEquals(
            "Skryptonite" to "Положение",
            LocalDeviceMusicManager.splitArtistTitleFallback("Skryptonite — Положение", "<unknown>", "x.mp3")
        )
        assertEquals(
            "Artist" to "Song",
            LocalDeviceMusicManager.splitArtistTitleFallback("Artist – Song", "   ", "fallback.flac")
        )
        assertEquals(
            "Real Artist" to "Artist - Track",
            LocalDeviceMusicManager.splitArtistTitleFallback("Artist - Track", "Real Artist", "file.mp3")
        )
        assertEquals(
            "На устройстве" to "solo_track",
            LocalDeviceMusicManager.splitArtistTitleFallback("", "", "solo_track.ogg")
        )
    }

    @Test
    fun isWithinLocalDurationLimit_filtersTooShortAndLongTracks() {
        assertFalse(LocalDeviceMusicManager.isWithinLocalDurationLimit(0L, 210_000L))
        assertFalse(LocalDeviceMusicManager.isWithinLocalDurationLimit(12_000L, 210_000L))
        assertFalse(LocalDeviceMusicManager.isWithinLocalDurationLimit(44_999L, 210_000L))
        assertFalse(LocalDeviceMusicManager.isWithinLocalDurationLimit(44_999L, 0L))
        assertTrue(LocalDeviceMusicManager.isWithinLocalDurationLimit(45_000L, 210_000L))
        assertTrue(LocalDeviceMusicManager.isWithinLocalDurationLimit(180_000L, 210_000L))
        assertTrue(LocalDeviceMusicManager.isWithinLocalDurationLimit(210_000L, 210_000L))
        assertFalse(LocalDeviceMusicManager.isWithinLocalDurationLimit(210_001L, 210_000L))
        assertFalse(LocalDeviceMusicManager.isWithinLocalDurationLimit(900_000L, 210_000L))
        assertTrue(LocalDeviceMusicManager.isWithinLocalDurationLimit(900_000L, 0L))
    }

    @Test
    fun splitTrackArtists_handlesVkSeparatorsAndPreservesBandNames() {
        assertEquals(listOf("Miyagi", "Эндшпиль"), splitTrackArtists("Miyagi & Эндшпиль"))
        assertEquals(listOf("Macan", "Scirena"), splitTrackArtists("Macan feat. Scirena"))
        assertEquals(listOf("A", "B", "C"), splitTrackArtists("A, B (ft. C)"))
        assertEquals(listOf("Big Baby Tape", "kizaru"), splitTrackArtists("Big Baby Tape x kizaru"))
        assertEquals(listOf("Скриптонит", "Баста"), splitTrackArtists("Скриптонит при уч. Баста"))
        assertEquals(listOf("Артист 1", "Артист 2"), splitTrackArtists("Артист 1 / Артист 2"))
        assertEquals(listOf("AC/DC"), splitTrackArtists("AC/DC"))
    }
}
