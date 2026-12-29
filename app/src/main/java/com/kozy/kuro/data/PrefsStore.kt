package com.kozy.kuro.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * Local persistence: watchlist, continue-watching progress, recent searches,
 * player preferences and per-anime source/language memory.
 */
class PrefsStore(context: Context) {

    data class Progress(
        val id: String = "",
        val title: String = "",
        val poster: String = "",
        val episode: Int = 1,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val updatedAt: Long = 0,
        val audioKey: String = "sub",
        val type: String? = null,
        val year: Int? = null,
        val score: Double? = null,
        val totalEpisodes: Int = 0,
    )

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("kuro_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    // ------------------------------------------------------------ watchlist

    fun watchlist(): List<AnimeCard> {
        val json = sp.getString(KEY_WATCHLIST, null) ?: return emptyList()
        return try {
            gson.fromJson<List<AnimeCard>>(json, object : TypeToken<List<AnimeCard>>() {}.type) ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun inWatchlist(id: String): Boolean = watchlist().any { it.id == id }

    /** Adds or removes [card]. Returns true when the anime is now in the watchlist. */
    fun toggleWatchlist(card: AnimeCard): Boolean {
        val current = watchlist().toMutableList()
        val existing = current.indexOfFirst { it.id == card.id }
        val added: Boolean
        if (existing >= 0) {
            current.removeAt(existing)
            added = false
        } else {
            current.add(0, card)
            added = true
        }
        saveList(KEY_WATCHLIST, current)
        return added
    }

    fun removeWatchlist(id: String) {
        saveList(KEY_WATCHLIST, watchlist().filterNot { it.id == id })
    }

    // ----------------------------------------------------- continue watching

    fun progressList(): List<Progress> {
        val json = sp.getString(KEY_PROGRESS, null) ?: return emptyList()
        return try {
            gson.fromJson<List<Progress>>(json, object : TypeToken<List<Progress>>() {}.type) ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun progressFor(id: String): Progress? = progressList().firstOrNull { it.id == id }

    fun saveProgress(progress: Progress) {
        val current = progressList().filterNot { it.id == progress.id }.toMutableList()
        current.add(0, progress.copy(updatedAt = System.currentTimeMillis()))
        saveList(KEY_PROGRESS, current.take(40))
    }

    fun removeProgress(id: String) {
        saveList(KEY_PROGRESS, progressList().filterNot { it.id == id })
    }

    // ------------------------------------------------------- recent searches

    fun recentSearches(): List<String> {
        val json = sp.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        return try {
            gson.fromJson<List<String>>(json, object : TypeToken<List<String>>() {}.type) ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val current = recentSearches().filterNot { it.equals(q, ignoreCase = true) }.toMutableList()
        current.add(0, q)
        saveList(KEY_RECENT_SEARCHES, current.take(10))
    }

    fun clearRecentSearches() {
        sp.edit().remove(KEY_RECENT_SEARCHES).apply()
    }

    // ------------------------------------------- per-anime stream preferences

    fun preferredLang(animeId: String): String? = sp.getString("lang_$animeId", null)

    fun setPreferredLang(animeId: String, key: String) {
        sp.edit().putString("lang_$animeId", key).apply()
    }

    fun preferredSource(animeId: String): String? = sp.getString("source_$animeId", null)

    fun setPreferredSource(animeId: String, sourceId: String) {
        sp.edit().putString("source_$animeId", sourceId).apply()
    }

    // ------------------------------------------------------ player settings

    var ccEnabled: Boolean
        get() = sp.getBoolean(KEY_CC, true)
        set(value) = sp.edit().putBoolean(KEY_CC, value).apply()

    var speed: Float
        get() = sp.getFloat(KEY_SPEED, 1f)
        set(value) = sp.edit().putFloat(KEY_SPEED, value).apply()

    var landscape: Boolean
        get() = sp.getBoolean(KEY_LANDSCAPE, true)
        set(value) = sp.edit().putBoolean(KEY_LANDSCAPE, value).apply()

    var dimScreen: Boolean
        get() = sp.getBoolean(KEY_DIM, false)
        set(value) = sp.edit().putBoolean(KEY_DIM, value).apply()

    var autoNext: Boolean
        get() = sp.getBoolean(KEY_AUTO_NEXT, true)
        set(value) = sp.edit().putBoolean(KEY_AUTO_NEXT, value).apply()

    private fun <T> saveList(key: String, list: List<T>) {
        sp.edit().putString(key, gson.toJson(list)).apply()
    }

    companion object {
        private const val KEY_WATCHLIST = "watchlist"
        private const val KEY_PROGRESS = "progress"
        private const val KEY_RECENT_SEARCHES = "recent_searches"
        private const val KEY_CC = "player_cc"
        private const val KEY_SPEED = "player_speed"
        private const val KEY_LANDSCAPE = "player_landscape"
        private const val KEY_DIM = "player_dim"
        private const val KEY_AUTO_NEXT = "player_auto_next"
    }
}
