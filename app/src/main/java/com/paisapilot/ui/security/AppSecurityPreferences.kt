package com.paisapilot.ui.security

import android.content.Context

/**
 * Non-secret UI security preferences (`FLAG_SECURE` default `ON`, App Lock default `OFF`,
 * plus per-screen swipeable intro card dismissal flags for Q2).
 */
class AppSecurityPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var flagSecureEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLAG_SECURE, true)
        set(value) = prefs.edit().putBoolean(KEY_FLAG_SECURE, value).apply()

    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK, value).apply()

    /** Default `0` seconds (Immediate) so turning App Lock ON visibly locks on every background return. */
    var lockTimeoutSeconds: Int
        get() = prefs.getInt(KEY_LOCK_TIMEOUT_SEC, 0)
        set(value) = prefs.edit().putInt(KEY_LOCK_TIMEOUT_SEC, value).apply()

    fun isIntroSeen(screenKey: String): Boolean =
        prefs.getBoolean("$KEY_INTRO_PREFIX$screenKey", false)

    fun markIntroSeen(screenKey: String) {
        prefs.edit().putBoolean("$KEY_INTRO_PREFIX$screenKey", true).apply()
    }

    fun resetAllIntros() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(KEY_INTRO_PREFIX) }.forEach { editor.remove(it) }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "paisapilot_ui_prefs"
        private const val KEY_FLAG_SECURE = "flag_secure_enabled"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_LOCK_TIMEOUT_SEC = "lock_timeout_seconds"
        private const val KEY_INTRO_PREFIX = "intro_seen_"
    }
}
