package com.zmusic.mobile.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class MusicSource(
    val id: Int,
    val title: String,
    val shortBadge: String,
    val accentColor: Color,
    val requiresAuth: Boolean,
    val isCloudSource: Boolean = true
) {
    YANDEX(0, "Яндекс", "ЯМ", Color(0xFFFFDB00), requiresAuth = true),
    SOUNDCLOUD(1, "SoundCloud", "SC", Color(0xFFFF5500), requiresAuth = false),
    YOUTUBE(2, "YouTube", "YT", Color(0xFFFF2E4C), requiresAuth = false),
    SPOTIFY(3, "Spotify", "SP", Color(0xFF1ED760), requiresAuth = false),
    VK(4, "VK", "VK", Color(0xFF0077FF), requiresAuth = false),
    LOCAL(5, "На устройстве", "ЛОК", Color(0xFF34D399), requiresAuth = false, isCloudSource = false);

    companion object {
        val cloudSources: List<MusicSource> = entries.filter { it.isCloudSource }
        fun fromId(id: Int): MusicSource = entries.firstOrNull { it.id == id } ?: YANDEX
        fun fromNameOrId(raw: String?): MusicSource =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: YANDEX
    }
}

@Immutable
data class TrackItem(
    val id: String,
    val title: String,
    val artist: String,
    val albumTitle: String = "",
    val albumId: String = "",
    val durationMs: Long = 0L,
    val coverUrl: String = "",
    val thumbUrl: String = "",
    val liked: Boolean = false,
    val isDemo: Boolean = false,
    val demoFreqHz: Float = 220f,
    val queueUid: Long = 0L,
    val normGainDb: Float = 0f,
    val matchedLyricSnippet: String = "",
    val source: MusicSource = MusicSource.YANDEX,
    val sourceMeta: String = "",
    val likedAtMs: Long = 0L
)

private val ARTIST_PAREN_FEAT_REGEX = Regex("""[\(\[]\s*(?:feat\.?|ft\.?|при\s+уч\.?|при\s+участии)\s+([^\)\]]+)[\)\]]""", RegexOption.IGNORE_CASE)
private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|;|\s+/\s+|\s+&\s+|\s+[×xXхХ]\s+|\s+feat\.?\s+|\s+ft\.?\s+|\s+при\s+уч\.?\s+|\s+при\s+участии\s+|\s+prod\.?\s+by\s+|\s+prod\.?\s+)\s*""", RegexOption.IGNORE_CASE)

/**
 * Splits multi-artist strings across Yandex, VK, SoundCloud, YouTube, and Spotify
 * while preserving single-token names without spaces like `AC/DC` or `R&B`.
 */
fun splitTrackArtists(rawArtist: String): List<String> {
    val trimmed = rawArtist.trim()
    if (trimmed.isBlank()) return emptyList()
    val extracted = ArrayList<String>(4)
    var mainPart = trimmed
    ARTIST_PAREN_FEAT_REGEX.findAll(trimmed).forEach { m ->
        val inner = m.groupValues.getOrNull(1).orEmpty().trim()
        if (inner.isNotBlank()) extracted.add(inner)
    }
    mainPart = ARTIST_PAREN_FEAT_REGEX.replace(mainPart, " ").trim()

    val result = ArrayList<String>(4)
    val seen = HashSet<String>()
    fun addTokens(chunk: String) {
        chunk.split(ARTIST_SPLIT_REGEX).forEach { raw ->
            val clean = raw.trim().trim('(', ')', '[', ']', ',', ';')
            if (clean.isNotBlank() && seen.add(clean.lowercase())) {
                result.add(clean)
            }
        }
    }
    addTokens(mainPart)
    extracted.forEach { addTokens(it) }
    return result
}

@Immutable
data class LyricLine(
    val timeSec: Float,
    val text: String,
    val isInstrumental: Boolean = false
)

@Immutable
data class WaveStation(
    val id: String,
    val title: String,
    val subtitle: String,
    val accentColor: Color
)

@Immutable
data class UserProfile(
    val isAuthorized: Boolean = false,
    val uid: String = "",
    val login: String = "",
    val displayName: String = "Войти в Яндекс",
    val avatarUrl: String = "",
    val hasPlus: Boolean = false
)

@Immutable
data class SavedYandexAccount(
    val uid: String,
    val login: String,
    val displayName: String,
    val avatarUrl: String,
    val hasPlus: Boolean,
    val oauthToken: String
)

@Immutable
data class ListeningHistoryEntry(
    val track: TrackItem,
    val playedAtMs: Long
)

@Immutable
data class YearStatsSummary(
    val listenedMinutes: Int = 0,
    val tracksPlayedCount: Int = 0,
    val topArtists: List<Pair<String, Int>> = emptyList()
)

@Immutable
data class UserPlaylist(
    val id: String,
    val name: String,
    val tracks: List<TrackItem> = emptyList()
)

@Immutable
data class CurationCard(
    val key: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String = "",
    val uid: String = "",
    val kind: String = "",
    val trackCount: Int = 0,
    val isPersonalCuration: Boolean = true,
    val preloadedTracks: List<TrackItem> = emptyList()
)

@Immutable
data class SearchArtistItem(
    val id: String,
    val name: String,
    val genres: String = "",
    val coverUrl: String = ""
)

@Immutable
data class SearchAlbumItem(
    val id: String,
    val title: String,
    val artist: String,
    val year: Int = 0,
    val trackCount: Int = 0,
    val coverUrl: String = ""
)

enum class BrowseScreenMode { GENERIC, ARTIST, ALBUM }

@Immutable
data class ArtistBriefData(
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val genres: String = "",
    val monthlyListeners: Long = 0L,
    val likesCount: Int = 0,
    val topTracks: List<TrackItem> = emptyList()
)

@Immutable
data class AlbumDetailData(
    val id: String,
    val title: String,
    val artist: String = "",
    val year: Int = 0,
    val genre: String = "",
    val coverUrl: String = "",
    val likesCount: Int = 0,
    val tracks: List<TrackItem> = emptyList()
)

@Immutable
data class WaveFetchResult(
    val tracks: List<TrackItem>,
    val batchId: String = "",
    val lastTrackId: String = ""
)

@Immutable
data class AllSearchResult(
    val bestArtist: SearchArtistItem? = null,
    val artists: List<SearchArtistItem> = emptyList(),
    val albums: List<SearchAlbumItem> = emptyList(),
    val tracks: List<TrackItem> = emptyList()
)

@Immutable
data class AudioOutputDevice(
    val id: Int,
    val name: String,
    val isPhone: Boolean,
    val isBluetooth: Boolean,
    val isActive: Boolean
)

enum class RepeatMode {
    OFF, ALL, ONE
}

/**
 * Ручной выбор качества аудиопотока (пользователь сам решает баланс качества и трафика).
 */
enum class StreamQuality(val id: Int, val title: String, val shortBadge: String, val subtitle: String) {
    HIGH_320(0, "Высокое • HQ 320", "HQ 320", "Максимальная детальность (320 кбит/с)"),
    BALANCED_192(1, "Оптимальное • 192", "192 кбит/с", "Быстрый старт и умеренный трафик"),
    ECONOMY_128(2, "Экономия • 128", "128 кбит/с", "Минимум мегабайт в дороге");

    companion object {
        fun fromId(id: Int): StreamQuality = entries.firstOrNull { it.id == id } ?: HIGH_320
    }
}

/**
 * 3-уровневый конструктор «Моей волны»:
 * 1) Мотив (сверху) • 2) Характер (посередине) • 3) Язык (снизу).
 */
enum class WaveMood(
    val id: String,
    val title: String,
    val badge: String,
    val rotorEnergy: String,
    val searchHintRu: String,
    val searchHintEn: String,
    val accent: Color
) {
    ACTIVE("active", "Бодрое", "⚡", "active", "бодрый драйв хиты", "energetic upbeat hits", Color(0xFF38E8FF)),
    FUN("fun", "Весёлое", "☀", "fun", "весёлая музыка вайб", "feel good party vibe", Color(0xFFFFAE52)),
    CALM("calm", "Спокойное", "🌙", "calm", "спокойная атмосфера чилл", "chill atmospheric lofi", Color(0xFFA78BFA)),
    SAD("sad", "Грустное", "🌧", "sad", "грустная лирика меланхолия", "sad melancholic night", Color(0xFF60A5FA)),
    DRIVE("drive", "Драйв / Фонк", "🔥", "active", "фонк хард драйв бас", "drift phonk hard bass", Color(0xFFFF4D79));

    companion object {
        fun fromId(id: String?): WaveMood? = entries.firstOrNull { it.id == id }
    }
}

enum class WaveCharacter(
    val id: String,
    val title: String,
    val rotorDiversity: String
) {
    FAVORITE("favorite", "Любимое", "favorite"),
    POPULAR("popular", "Популярное", "popular"),
    UNKNOWN("unknown", "Неизвестное", "discover");

    companion object {
        fun fromId(id: String?): WaveCharacter? = entries.firstOrNull { it.id == id }
    }
}

enum class WaveLanguage(
    val id: String,
    val title: String,
    val rotorLanguage: String
) {
    RUSSIAN("russian", "Русское", "russian"),
    FOREIGN("foreign", "Иностранное", "not-russian"),
    WITHOUT_WORDS("instrumental", "Без слов", "without-words");

    companion object {
        fun fromId(id: String?): WaveLanguage? = entries.firstOrNull { it.id == id }
    }
}

@Immutable
data class WaveTuningConfig(
    val mood: WaveMood? = null,
    val character: WaveCharacter? = null,
    val language: WaveLanguage? = null,
    val dislikedIds: Set<String> = emptySet(),
    val cooldownArtists: Set<String> = emptySet()
) {
    fun summaryChipLabel(allPlatforms: Boolean = false): String {
        val parts = ArrayList<String>(3)
        if (allPlatforms) parts.add("Все ✦")
        mood?.let { parts.add(it.title) }
        character?.let { parts.add(it.title) }
        language?.let { parts.add(it.title) }
        return if (parts.isEmpty()) "Моя волна" else parts.take(2).joinToString(" • ")
    }
}

/**
 * Объединённые визуальные сцены + секретный стиль Короля-лича Артаса!
 */
enum class ZVisualTheme(
    val id: Int,
    val title: String,
    val subtitle: String,
    val accent: Color,
    val isSecret: Boolean = false
) {
    BLACK_HOLE(3, "Чёрная дыра", "Гравитационное линзирование Гаргантюа", Color(0xFF42E8FF)),
    LIQUID_CHROME(8, "Пинтерест • Жидкий Хром", "Голографическая ртуть Y2K и звёздные блики", Color(0xFFE0C3FC)),
    VINYL_SUNSET(7, "Пинтерест • Винил & Закат", "Золотой час, аналоговый свет и живой винил", Color(0xFFFFAE52)),
    YANDEX_AURA(0, "Аура Яндекс", "Светлая живая органика под обложку", Color(0xFF48F0FF)),
    CYBERPUNK(1, "Киберпанк • Найт-Сити", "Неоновая сетка, мегаполис и закат", Color(0xFF00F0FF)),
    OLED_BLACK(4, "Чистый OLED", "Абсолютный чёрный • 144 Гц", Color(0xFFFFDB00)),
    ARTHAS_SECRET(5, "⚔ Вихрь Скорби • Секрет", "Ледяной циклон Фростморна под бит", Color(0xFF3CEEFF), isSecret = true);

    companion object {
        fun fromId(id: Int): ZVisualTheme = entries.firstOrNull { it.id == id } ?: YANDEX_AURA
    }
}

/**
 * Алгоритмический 32-bit студийный мастеринг звука (работает напрямую в PCM-потоке ExoPlayer на любых наушниках и Bluetooth!).
 */
enum class StudioSoundMode(
    val id: Int,
    val title: String,
    val shortTitle: String,
    val subtitle: String
) {
    OFF(0, "Без обработки", "Выкл", "Чистый исходный сигнал"),
    HIFI_CRYSTAL(1, "Hi-Fi Кристалл ✦", "Hi-Fi ✦", "Психоакустический воздух, детальный верх и плотный низ"),
    CLUB_BASS(2, "Клубный Саб / Фонк", "Саб-Бас", "Гармонический саб-панч 65 Гц + анти-клип лимитер"),
    SPATIAL_3D(3, "3D Сцена • Широкая", "3D Сцена", "Mid/Side расширение панорамы с моно-центром баса"),
    WARM_TAPE(4, "Тёплая Лампа", "Лампа", "Мягкое аналоговое насыщение гармоник и бархатный вокал");

    companion object {
        fun fromId(id: Int): StudioSoundMode = entries.firstOrNull { it.id == id } ?: HIFI_CRYSTAL
    }
}

enum class EqPreset(val id: Int, val title: String, val bandsDb: FloatArray) {
    FLAT(0, "Чистый", floatArrayOf(0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST(1, "Бас Буст", floatArrayOf(6.0f, 4.0f, 0f, 1.0f, 2.0f)),
    PHONK_HARDTEKK(2, "Фонк / Хардтек", floatArrayOf(7.0f, 3.5f, -1.5f, 3.0f, 4.5f)),
    VOCAL(3, "Чёткий вокал", floatArrayOf(-1.5f, 1.0f, 4.5f, 3.5f, 1.5f)),
    DRIVE_ROCK(4, "Драйв", floatArrayOf(4.5f, 2.0f, -0.5f, 3.0f, 4.5f));

    companion object {
        fun fromId(id: Int): EqPreset = entries.firstOrNull { it.id == id } ?: FLAT
    }
}
