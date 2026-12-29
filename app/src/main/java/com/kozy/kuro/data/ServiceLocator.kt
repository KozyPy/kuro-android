package com.kozy.kuro.data

/** Process-wide repository so every screen shares the same caches. */
object ServiceLocator {
    val repository: AnimeRepository by lazy { AnimeRepository() }
}
