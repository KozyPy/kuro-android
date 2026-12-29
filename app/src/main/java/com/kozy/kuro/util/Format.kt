package com.kozy.kuro.util

import java.util.Locale
import kotlin.math.abs

/** Pure formatting helpers (unit tested). */
object Format {

    fun time(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun score(v: Double?): String {
        if (v == null || v <= 0.0) return ""
        return String.format(Locale.US, "%.1f", v)
    }

    fun speed(v: Float): String {
        return if (abs(v - v.toInt().toFloat()) < 0.001f) "${v.toInt()}x" else "${v}x"
    }

    fun statusLabel(status: String?): String = when (status?.uppercase(Locale.US)) {
        "FINISHED" -> "Finished"
        "RELEASING", "AIRING", "CURRENT" -> "Airing"
        "NOT_YET_RELEASED", "UPCOMING" -> "Upcoming"
        "HIATUS" -> "Hiatus"
        "CANCELLED" -> "Cancelled"
        else -> status.orEmpty().lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
    }

    fun titleCase(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return ""
        return s.lowercase(Locale.US).split(Regex("[_\\s]+")).filter { it.isNotEmpty() }
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase(Locale.US) } }
    }

    fun meta(type: String?, year: Int?, episodes: Int?): String {
        val parts = mutableListOf<String>()
        type?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        year?.takeIf { it > 0 }?.let { parts.add(it.toString()) }
        episodes?.takeIf { it > 0 }?.let { parts.add("$it eps") }
        return parts.joinToString(" · ")
    }

    fun fileName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_\\- ]"), "_").replace(Regex("\\s+"), " ").trim().take(80)
}
