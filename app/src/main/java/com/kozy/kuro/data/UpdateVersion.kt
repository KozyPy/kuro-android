package com.kozy.kuro.data

/** Semantic version helpers for tags like `v1.2.3` and version names like `1.2.2`. */
object UpdateVersion {

    /** Strips a leading `v` and pre-release/build suffixes. */
    fun normalize(raw: String?): String =
        raw.orEmpty().trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()

    /** Parses `1.2.3` into `[1, 2, 3]`; missing or non-numeric parts become 0. */
    fun parse(raw: String?): List<Int> {
        val clean = normalize(raw)
        if (clean.isEmpty()) return emptyList()
        return clean.split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    }

    /** True when [remote] is strictly newer than [local]. */
    fun isNewer(remote: String?, local: String?): Boolean {
        val a = parse(remote)
        val b = parse(local)
        if (a.isEmpty()) return false
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
