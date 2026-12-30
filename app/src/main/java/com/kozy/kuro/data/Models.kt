package com.kozy.kuro.data

/** A compact anime card used by rows, grids, search results and recommendations. */
data class AnimeCard(
    val id: String = "",
    val title: String = "",
    val image: String = "",
    val type: String? = null,
    val year: Int? = null,
    val episodes: Int? = null,
    val score: Double? = null,
    val audio: List<String>? = null,
    val relation: String? = null,
)

data class HeroSlide(
    val id: String = "",
    val title: String = "",
    val banner: String = "",
    val mobileBanner: String? = null,
    val logo: String? = null,
    val description: String = "",
    val genres: List<String> = emptyList(),
    val score: Double? = null,
    val episodes: Int? = null,
    val type: String? = null,
)

data class Top10Item(
    val id: String = "",
    val title: String = "",
    val image: String = "",
    val rank: Int = 0,
    val score: Double? = null,
    val type: String? = null,
)

data class Genre(
    val id: String = "",
    val name: String = "",
)

data class SeeAll(
    val sort: String? = null,
    val genres: List<String>? = null,
)

data class HomeSection(
    val id: String = "",
    val title: String = "",
    val items: List<AnimeCard> = emptyList(),
    val seeAll: SeeAll? = null,
)

data class HomeResponse(
    val hero: List<HeroSlide> = emptyList(),
    val sections: List<HomeSection> = emptyList(),
    val top10: List<Top10Item> = emptyList(),
    val genres: List<Genre> = emptyList(),
)

data class BrowseResponse(
    val items: List<AnimeCard> = emptyList(),
    val page: Int = 1,
    val hasNext: Boolean = false,
    val maxPage: Int = 1,
    val sort: String = "trending",
    val seed: String = "",
    val genres: List<String> = emptyList(),
    val type: String? = null,
    val year: Int? = null,
    val q: String? = null,
)

data class SearchResponse(
    val query: String = "",
    val results: List<AnimeCard> = emptyList(),
)

data class Character(
    val name: String = "",
    val role: String? = null,
    val image: String = "",
    val voice: String? = null,
)

data class Episode(
    val number: Int = 0,
    val title: String? = null,
    val aired: String? = null,
    val thumbnail: String? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val description: String? = null,
    val overview: String? = null,
)

data class Trailer(
    val id: String? = null,
    val site: String? = null,
    val url: String? = null,
)

data class AnimeDetail(
    val id: String = "",
    val title: String = "",
    val titleEnglish: String? = null,
    val titleRomaji: String? = null,
    val titleJapanese: String? = null,
    val synopsis: String = "",
    val poster: String = "",
    val cover: String = "",
    val score: Double? = null,
    val status: String? = null,
    val type: String? = null,
    val year: Int? = null,
    val season: String? = null,
    val duration: String? = null,
    val rating: String? = null,
    val totalEpisodes: Int = 0,
    val genres: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val characters: List<Character> = emptyList(),
    val recommendations: List<AnimeCard> = emptyList(),
    val relations: List<AnimeCard> = emptyList(),
    val trailer: Trailer? = null,
    val episodes: List<Episode> = emptyList(),
)

data class SkipRange(
    val start: Double = 0.0,
    val end: Double = 0.0,
)

data class SubtitleTrack(
    val label: String = "",
    val lang: String = "",
    val url: String = "",
    val default: Boolean = false,
)

data class StreamSource(
    val id: String = "",
    val provider: String? = null,
    val server: String = "",
    val detail: String? = null,
    val kind: String = "hls",
    val url: String = "",
    val language: String? = null,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val intro: SkipRange? = null,
    val outro: SkipRange? = null,
    val embedUrl: String? = null,
)

data class AudioLanguage(
    val key: String = "",
    val label: String = "",
    val servers: List<String> = emptyList(),
)

data class StreamResponse(
    val id: String = "",
    val malId: String? = null,
    val episode: Int = 0,
    val audio: String = "sub",
    val lang: String = "",
    val languages: List<AudioLanguage> = emptyList(),
    val sources: List<StreamSource> = emptyList(),
)

/** Audio mode key stored in prefs: "sub" or "dub:<language>". */
object AudioMode {
    const val SUB = "sub"

    fun dubKey(lang: String): String = "dub:${lang.lowercase()}"

    fun isSub(key: String?): Boolean = key.isNullOrBlank() || key == SUB

    /** Language sent to /api/stream for dub keys (defaults to English). */
    fun langOf(key: String?): String {
        if (isSub(key)) return "japanese"
        return key!!.substringAfter("dub:").ifBlank { "english" }
    }

    fun audioParam(key: String?): String = if (isSub(key)) "sub" else "dub"

    fun label(key: String?): String {
        if (isSub(key)) return "SUB"
        val lang = langOf(key)
        return lang.replaceFirstChar { it.uppercase() } + " DUB"
    }

    fun shortLabel(key: String?): String {
        if (isSub(key)) return "SUB"
        val lang = langOf(key)
        return when (lang) {
            "english" -> "ENG DUB"
            "hindi" -> "HINDI"
            "tamil" -> "TAMIL"
            "telugu" -> "TELUGU"
            "malayalam" -> "MALAYALAM"
            "kannada" -> "KANNADA"
            "bengali" -> "BENGALI"
            else -> lang.uppercase()
        }
    }
}

/** One normalized tab in the Audio & Language sheet. */
data class AudioTab(
    val key: String,
    val label: String,
    val badge: String,
)
