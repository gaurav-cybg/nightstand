package com.mkasberg.nightstand

import android.app.Application
import com.mkasberg.nightstand.background.UnsplashClient

class NightstandApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        UnsplashClient.init(applicationContext)
        container = AppContainer(applicationContext)
        container.start()
    }
}
