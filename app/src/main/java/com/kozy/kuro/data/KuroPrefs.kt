package com.kozy.kuro.data

import android.content.Context

/** Process-wide access to the preferences store (initialized lazily). */
object KuroPrefs {
    @Volatile
    private var instance: PrefsStore? = null

    fun get(context: Context): PrefsStore {
        val existing = instance
        if (existing != null) return existing
        return synchronized(this) {
            instance ?: PrefsStore(context.applicationContext).also { instance = it }
        }
    }
}
