package com.erfanbagheri.yap

import android.app.Application
import com.erfanbagheri.yap.data.AppContainer

class YapApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (container.prefs.token != null) container.repo.start()
    }
}
