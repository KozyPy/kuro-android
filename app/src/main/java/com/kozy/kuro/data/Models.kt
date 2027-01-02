package com.kozy.kuro.data

import java.util.Locale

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
    /** When set (e.g. "ravok"), the app resolves a device-bound URL from [hash]. */
    val resolver: String? = null,
    val hash: String? = null,
    /** CDN Referer required by some providers (e.g. MovieBox movie files). */
    val referer: String? = null,
)

/** True when the source can be played directly or resolved on-device before playback. */
fun StreamSource.isPlayable(): Boolean =
    url.isNotBlank() || (resolver == "ravok" && !hash.isNullOrBlank())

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
        return key!!.substringAfter("dub:").ifBlank { "english" }.lowercase(Locale.US)
    }

    fun audioParam(key: String?): String = if (isSub(key)) "sub" else "dub"

    /** Language for an audio key: "japanese" for SUB, otherwise the dub language. */
    fun languageOfKey(key: String?): String = if (isSub(key)) "japanese" else langOf(key)

    /** Normalizes ISO 639-1/639-2 codes, names and provider labels to one language key. */
    fun normalizeLanguage(raw: String?): String {
        val s = raw?.trim()?.lowercase(Locale.US).orEmpty()
        if (s.isEmpty()) return ""
        val trimmed = s.substringBefore('(').trim()
        return when {
            trimmed == "hi" || trimmed == "hin" || s.contains("hindi") || s.contains("हिन्दी") || s.contains("हिंदी") -> "hindi"
            trimmed == "ta" || trimmed == "tam" || s.contains("tamil") -> "tamil"
            trimmed == "te" || trimmed == "tel" || s.contains("telugu") -> "telugu"
            trimmed == "ml" || trimmed == "mal" || s.contains("malayalam") -> "malayalam"
            trimmed == "kn" || trimmed == "kan" || s.contains("kannada") -> "kannada"
            trimmed == "bn" || trimmed == "ben" || s.contains("bengali") || s.contains("bangla") -> "bengali"
            trimmed == "en" || trimmed == "eng" || s.contains("english") -> "english"
            trimmed == "ja" || trimmed == "jpn" || s.contains("japanese") -> "japanese"
            trimmed == "es" || trimmed == "spa" || s.contains("spanish") -> "spanish"
            trimmed == "de" || trimmed == "ger" || trimmed == "deu" || s.contains("german") -> "german"
            trimmed == "fr" || trimmed == "fre" || trimmed == "fra" || s.contains("french") -> "french"
            trimmed == "pt" || trimmed == "por" || s.contains("portuguese") -> "portuguese"
            trimmed == "ko" || trimmed == "kor" || s.contains("korean") -> "korean"
            trimmed == "ar" || trimmed == "ara" || s.contains("arabic") -> "arabic"
            trimmed == "ru" || trimmed == "rus" || s.contains("russian") -> "russian"
            trimmed == "id" || trimmed == "ind" || s.contains("indonesian") -> "indonesian"
            trimmed == "th" || trimmed == "tha" || s.contains("thai") -> "thai"
            trimmed == "vi" || trimmed == "vie" || s.contains("vietnamese") -> "vietnamese"
            trimmed == "ur" || trimmed == "urd" || s.contains("urdu") -> "urdu"
            else -> trimmed
        }
    }

    /** ISO 639-1 code used by Media3's preferred-audio-language matching. */
    fun isoCode(language: String?): String = when (normalizeLanguage(language)) {
        "hindi" -> "hi"
        "tamil" -> "ta"
        "telugu" -> "te"
        "malayalam" -> "ml"
        "kannada" -> "kn"
        "bengali" -> "bn"
        "english" -> "en"
        "japanese" -> "ja"
        "spanish" -> "es"
        "german" -> "de"
        "french" -> "fr"
        "portuguese" -> "pt"
        "korean" -> "ko"
        "arabic" -> "ar"
        "russian" -> "ru"
        "indonesian" -> "id"
        "thai" -> "th"
        "vietnamese" -> "vi"
        "urdu" -> "ur"
        else -> normalizeLanguage(language)
    }

    fun matchesLanguage(candidate: String?, wanted: String?): Boolean {
        val target = normalizeLanguage(wanted)
        if (target.isBlank()) return false
        return normalizeLanguage(candidate) == target
    }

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
