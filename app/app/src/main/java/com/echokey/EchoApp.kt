package com.echokey

import android.app.Application

class EchoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EchoAI.initialize(this)
    }
}

