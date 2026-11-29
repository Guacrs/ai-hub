package com.guacrs.aihub.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.guacrs.aihub.provider.ProviderId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "aihub_settings")

data class HubSettings(
    val defaultProvider: ProviderId = ProviderId.CLAUDE,
    val hideWebViewDebug: Boolean = true,
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val flow: Flow<HubSettings> = store.data.map { prefs ->
        HubSettings(
            defaultProvider = ProviderId.fromWire(prefs[DEFAULT_PROVIDER]) ?: ProviderId.CLAUDE,
            hideWebViewDebug = prefs[HIDE_DEBUG] ?: true,
        )
    }

    suspend fun setDefault(provider: ProviderId) {
        store.edit { it[DEFAULT_PROVIDER] = provider.wire }
    }

    suspend fun setHideDebug(hide: Boolean) {
        store.edit { it[HIDE_DEBUG] = hide }
    }

    private companion object {
        val DEFAULT_PROVIDER = stringPreferencesKey("default_provider")
        val HIDE_DEBUG = booleanPreferencesKey("hide_webview_debug")
    }
}
