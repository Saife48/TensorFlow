package com.saife48.tensordiff.engine

import android.content.Context

/**
 * Feature toggles. Every optional feature can be switched on/off here and the
 * choice persists across launches and app updates.
 */
object Prefs {
    private const val FILE = "tensordiff_prefs"

    const val SHOW_PREVIEW = "show_preview"
    const val AUTO_HISTORY = "auto_history"
    const val BACKGROUND_GENERATION = "background_generation"
    const val SYSTEM_MONITOR = "system_monitor"
    const val AUTO_MODEL_PROFILES = "auto_model_profiles"
    const val SHOW_INFO_ICONS = "show_info_icons"
    const val HISTORY_LIMIT = "history_limit"
    const val MODEL_DIR = "model_dir"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getBoolean(context: Context, key: String, default: Boolean = true): Boolean =
        prefs(context).getBoolean(key, default)

    fun setBoolean(context: Context, key: String, value: Boolean) {
        prefs(context).edit().putBoolean(key, value).apply()
    }

    fun getInt(context: Context, key: String, default: Int): Int =
        prefs(context).getInt(key, default)

    fun setInt(context: Context, key: String, value: Int) {
        prefs(context).edit().putInt(key, value).apply()
    }

    fun getString(context: Context, key: String, default: String = ""): String =
        prefs(context).getString(key, default) ?: default

    fun setString(context: Context, key: String, value: String) {
        prefs(context).edit().putString(key, value).apply()
    }
}
