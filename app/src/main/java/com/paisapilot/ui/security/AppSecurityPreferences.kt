package com.paisapilot.ui.security

import android.content.Context

/**
 * Non-secret UI security preferences (`FLAG_SECURE` default `ON`, App Lock default `OFF`).
 * No secrets or financial data are ever stored here.
 */
class AppSecurityPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var flagSecureEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLAG_SECURE, true)
        set(value) = prefs.edit().putBoolean(KEY_FLAG_SECURE, value).apply()

    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK, value).apply()

    var lockTimeoutSeconds: Int
        get() = prefs.getInt(KEY_LOCK_TIMEOUT_SEC, 60)
        set(value) = prefs.edit().putInt(KEY_LOCK_TIMEOUT_SEC, value).apply()

    companion object {
        private const val PREFS_NAME = "paisapilot_ui_prefs"
        private const val KEY_FLAG_SECURE = "flag_secure_enabled"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_LOCK_TIMEOUT_SEC = "lock_timeout_seconds"
    }
}

