package com.justmcomic.app

import android.app.Application
import com.justmcomic.app.core.AppContainer

class JustMComicApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
