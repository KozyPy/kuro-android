package com.kozy.kuro.data

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** Single source of truth for catalog + stream calls with small in-memory caches. */
class AnimeRepository(private val api: ApiClient = ApiClient()) {

    private val homeCache = AtomicReference<HomeResponse?>(null)
    private val animeCache = ConcurrentHashMap<String, AnimeDetail>()

    fun cachedHome(): HomeResponse? = homeCache.get()

    suspend fun home(force: Boolean = false): HomeResponse {
        if (!force) homeCache.get()?.let { return it }
        val fresh = api.home()
        homeCache.set(fresh)
        return fresh
    }

    fun cachedAnime(id: String): AnimeDetail? = animeCache[id]

    suspend fun anime(id: String, force: Boolean = false): AnimeDetail {
        if (!force) animeCache[id]?.let { return it }
        val fresh = api.anime(id)
        animeCache[id] = fresh
        return fresh
    }

    suspend fun browse(sort: String, genres: List<String>, page: Int, seed: String): BrowseResponse =
        api.browse(sort, genres, page, seed)

    suspend fun movies(type: String, page: Int): BrowseResponse = api.movies(type, page)

    suspend fun search(query: String): List<AnimeCard> = api.search(query).results

    suspend fun suggest(query: String): List<AnimeCard> = api.suggest(query).results

    suspend fun stream(
        animeId: String,
        episode: Int,
        audioKey: String,
        malId: String? = null,
    ): StreamResponse = api.stream(
        id = animeId,
        ep = episode,
        audio = AudioMode.audioParam(audioKey),
        lang = AudioMode.langOf(audioKey),
        mal = malId,
    )
}
