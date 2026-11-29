package com.guacrs.aihub

import android.app.Application
import com.guacrs.aihub.data.HistoryDatabase
import com.guacrs.aihub.data.HistoryRepository
import com.guacrs.aihub.data.RelaySecrets
import com.guacrs.aihub.data.SettingsRepository
import com.guacrs.aihub.provider.SessionHub

class AiHubApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(application: Application) {
    val sessions = SessionHub()
    val history by lazy { HistoryRepository(HistoryDatabase.create(application).turns()) }
    val settings = SettingsRepository(application)
    val secrets = RelaySecrets(application)
}
