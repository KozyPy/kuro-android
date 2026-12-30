package com.kozy.kuro.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Builds the description block shown for an episode in detail and player sheets. */
object EpisodeInfo {

    data class Details(
        val eyebrow: String,
        val title: String,
        val meta: String,
        val description: String,
    )

    fun build(
        episode: Episode?,
        number: Int,
        animeTitle: String,
        synopsis: String,
    ): Details {
        val epNumber = episode?.number?.takeIf { it > 0 } ?: number.coerceAtLeast(1)
        val title = episode?.title?.trim().orEmpty().ifBlank { "Episode $epNumber" }
        val aired = formatAired(episode?.aired)
        val metaParts = mutableListOf<String>()
        if (aired.isNotEmpty()) metaParts.add("Aired $aired")
        if (episode?.recap == true) metaParts.add("Recap")
        if (episode?.filler == true) metaParts.add("Filler")

        val provided = episode?.description?.trim().orEmpty()
            .ifBlank { episode?.overview?.trim().orEmpty() }
        val description = provided
            .ifBlank { synopsis.trim() }
            .ifBlank {
                val name = animeTitle.trim()
                if (name.isNotEmpty()) {
                    "Episode $epNumber of $name." + if (aired.isNotEmpty()) " Aired $aired." else ""
                } else {
                    "No description available for this episode yet."
                }
            }

        return Details(
            eyebrow = "EPISODE $epNumber",
            title = title,
            meta = metaParts.joinToString(" · "),
            description = description,
        )
    }

    /** Formats the API's ISO air date as e.g. "Oct 20, 1999"; returns blank when unparseable. */
    fun formatAired(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }
                val date = parser.parse(value) ?: continue
                return SimpleDateFormat("MMM d, yyyy", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(date)
            } catch (_: Throwable) {
                // Try the next supported ISO shape.
            }
        }
        return ""
    }
}
