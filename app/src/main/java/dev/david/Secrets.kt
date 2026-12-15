package dev.david

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The API key and the chosen model, encrypted at rest with a key that never leaves the
 * Android keystore. Plain preferences would leave them readable by any adb-capable machine.
 */
class Secrets(
    context: Context,
) {
    private val prefs: SharedPreferences by lazy {
        val master =
            MasterKey
                .Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
        EncryptedSharedPreferences.create(
            context,
            "secrets",
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    var apiKey: String?
        get() = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY, value).apply()

    var model: String?
        get() = prefs.getString(MODEL, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString(MODEL, value).apply()

    fun media(role: String): String? = prefs.getString("media_$role", null)?.takeIf { it.isNotBlank() }

    fun setMedia(
        role: String,
        value: String?,
    ) {
        prefs.edit().putString("media_$role", value).apply()
    }

    private companion object {
        const val KEY = "api_key"
        const val MODEL = "model"
    }
}
