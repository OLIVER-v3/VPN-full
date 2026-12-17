package com.zyro.vpn.utils

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Encrypted preferences (AES-256) used for configurations and credentials. */
object SecurePrefs {
    @Volatile private var inst: SharedPreferences? = null

    fun get(ctx: Context): SharedPreferences = inst ?: synchronized(this) {
        inst ?: create(ctx.applicationContext).also { inst = it }
    }

    private fun create(app: Context): SharedPreferences {
        fun make() = EncryptedSharedPreferences.create(
            app, "zyro_secure",
            MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        return try { make() } catch (e: Exception) {
            // Keystore invalidated (e.g. restored backup): data is unreadable, start clean.
            app.deleteSharedPreferences("zyro_secure"); make()
        }
    }
}
