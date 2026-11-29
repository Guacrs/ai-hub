package com.guacrs.aihub.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

data class SavedRelay(val url: String, val token: String)

/**
 * Relay URL and bearer token. Encrypted with the Android keystore.
 * Nothing here is written to logcat.
 */
class RelaySecrets(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences? by lazy { open() }

    fun load(): SavedRelay? {
        val stored = prefs ?: return null
        val url = stored.getString(KEY_URL, "").orEmpty().trim()
        val token = stored.getString(KEY_TOKEN, "").orEmpty()
        if (url.isBlank() || token.isBlank()) return null
        return SavedRelay(url, token)
    }

    fun save(url: String, token: String) {
        val stored = prefs ?: return
        stored.edit().putString(KEY_URL, url.trim()).putString(KEY_TOKEN, token).apply()
    }

    fun clear() {
        prefs?.edit()?.remove(KEY_URL)?.remove(KEY_TOKEN)?.apply()
    }

    private fun open(): SharedPreferences? = try {
        val alias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        EncryptedSharedPreferences.create(
            FILE,
            alias,
            appContext,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val FILE = "aihub_relay"
        const val KEY_URL = "relay_url"
        const val KEY_TOKEN = "relay_token"
    }
}
