package com.kozy.kuro

import android.app.Application
import com.kozy.kuro.data.DownloadManager
import com.kozy.kuro.data.InstallNotifier

class KuroApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DownloadManager.init(this)
        InstallNotifier.notify(this)
    }
}
