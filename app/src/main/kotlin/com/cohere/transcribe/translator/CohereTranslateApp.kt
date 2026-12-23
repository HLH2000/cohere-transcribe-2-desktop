package com.cohere.transcribe.translator

import android.app.Application
import com.cohere.transcribe.translator.service.AppEngineHub

class CohereTranslateApp : Application() {
    lateinit var engineHub: AppEngineHub
        private set

    override fun onCreate() {
        super.onCreate()
        engineHub = AppEngineHub(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        engineHub.release()
    }
}
