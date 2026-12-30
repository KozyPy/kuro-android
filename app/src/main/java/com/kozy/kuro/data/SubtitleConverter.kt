package com.kozy.kuro.data

import java.util.Locale

/** Converts subtitle formats that ExoPlayer cannot read directly into SubRip (SRT). */
object SubtitleConverter {

    private val ASS_INLINE_TAGS = Regex("""\{[^}]*}""")
    private val ASS_TIME = Regex("""^\s*(\d+):(\d{1,2}):(\d{1,2})[.:](\d{1,3})\s*$""")

    /**
     * Best-effort conversion of an Advanced SubStation Alpha (.ass/.ssa) script to
     * SubRip (.srt). Returns null when the script contains no dialogue lines.
     */
    fun assToSrt(input: String): String? {
        val cues = ArrayList<String>()
        var index = 1
        for (raw in input.lineSequence()) {
            val line = raw.trim()
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            // Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            val fields = line.substringAfter(':').split(',', limit = 10)
            if (fields.size < 10) continue
            val start = srtTimestamp(fields[1]) ?: continue
            val end = srtTimestamp(fields[2]) ?: continue
            val text = cleanAssText(fields[9])
            if (text.isBlank()) continue
            cues.add("$index\n$start --> $end\n$text\n")
            index++
        }
        return if (cues.isEmpty()) null else cues.joinToString("\n")
    }

    /** True when [text] already looks like SubRip or WebVTT. */
    fun isSrtOrVtt(text: String): Boolean {
        val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return trimmed.startsWith("WEBVTT", ignoreCase = true) || trimmed.contains("-->")
    }

    fun looksLikeAss(text: String): Boolean =
        text.contains("[Script Info]", ignoreCase = true) || text.contains("[Events]", ignoreCase = true)

    /** Maps provider language names like "english (usbd)" or "hin" to a short code. */
    fun languageCode(raw: String?): String {
        val token = raw.orEmpty().trim().lowercase(Locale.US)
            .substringBefore(' ').substringBefore('(').substringBefore('-').trim()
        if (token.isEmpty()) return "en"
        if (token.length in 2..3 && token.all { it.isLetter() }) return token
        return when (token) {
            "english" -> "en"
            "hindi" -> "hi"
            "japanese" -> "ja"
            "portuguese" -> "pt"
            "spanish" -> "es"
            "french" -> "fr"
            "german" -> "de"
            "arabic" -> "ar"
            "tamil" -> "ta"
            "telugu" -> "te"
            "bengali" -> "bn"
            "malayalam" -> "ml"
            "korean" -> "ko"
            "chinese" -> "zh"
            "russian" -> "ru"
            "italian" -> "it"
            "turkish" -> "tr"
            "indonesian" -> "id"
            "thai" -> "th"
            "vietnamese" -> "vi"
            "urdu" -> "ur"
            else -> token.take(8)
        }
    }

    private fun srtTimestamp(raw: String): String? {
        val m = ASS_TIME.matchEntire(raw.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val s = m.groupValues[3].toIntOrNull() ?: return null
        val frac = m.groupValues[4]
        val ms = when (frac.length) {
            1 -> frac.toInt() * 100
            2 -> frac.toInt() * 10
            else -> frac.take(3).toInt()
        }
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, min, s, ms)
    }

    private fun cleanAssText(raw: String): String =
        raw.replace(ASS_INLINE_TAGS, "")
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()
}
