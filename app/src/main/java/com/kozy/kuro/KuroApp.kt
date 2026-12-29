package com.kozy.kuro

import android.app.Application
import com.kozy.kuro.data.DownloadManager

class KuroApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DownloadManager.init(this)
    }
}
