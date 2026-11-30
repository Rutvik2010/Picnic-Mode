package com.picnicmode.app

import android.app.Application

class PicnicModeApplication : Application() {
    lateinit var container: PicnicAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = PicnicAppContainer(this)
    }
}
