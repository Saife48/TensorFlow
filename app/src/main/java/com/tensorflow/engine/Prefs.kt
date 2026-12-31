package com.tensorflow.engine

import android.content.Context

/**
 * Centralized local settings persistence. Every configurable feature is stored
 * here so toggles always reflect real behaviour and survive restarts/updates.
 */
object Prefs {
    private const val FILE = "tensordiff_prefs"
    const val SCHEMA_VERSION = 1

    // Existing toggles (keep keys for in-place data preservation where possible)
    const val SHOW_PREVIEW = "show_preview"
    const val AUTO_HISTORY = "auto_history"
    const val BACKGROUND_GEN = "background_generation"
    const val SYSTEM_MONITOR = "system_monitor"
    const val AUTO_MODEL_PROFILES = "auto_model_profiles"
    const val SHOW_INFO_ICONS = "show_info_icons"
    const val HISTORY_LIMIT = "history_limit"
    const val MODEL_DIR = "model_dir"
    const val MODEL_DIRS = "model_dirs"
    const val MODEL_FAVORITES = "model_favorites"
    const val MODEL_RECENTS = "model_recents"
    const val MODEL_SORT = "model_sort"

    // Appearance
    const val THEME_MODE = "theme_mode"
    const val ACCENT_COLOR = "accent_color"
    const val FONT_SCALE = "font_scale"
    const val HIGH_CONTRAST = "high_contrast"
    const val REDUCED_MOTION = "reduced_motion"
    const val COMPACT_LAYOUT = "compact_layout"

    // Storage
    const val GALLERY_AUTO_SAVE = "gallery_auto_save"
    const val GALLERY_DIR = "gallery_dir"

    // Generation
    const val DEFAULT_WIDTH = "default_width"
    const val DEFAULT_HEIGHT = "default_height"
    const val DEFAULT_STEPS = "default_steps"
    const val DEFAULT_CFG = "default_cfg"
    const val RANDOM_SEED = "random_seed"
    const val REMEMBER_SEED = "remember_seed"

    // Performance / monitoring
    const val MONITOR_INTERVAL_MS = "monitor_interval_ms"
    const val COMPACT_DASHBOARD = "compact_dashboard"
    const val HIGH_MEMORY_WARNINGS = "high_memory_warnings"

    // Notifications
    const val NOTIFY_COMPLETION = "notify_completion"
    const val NOTIFY_PROGRESS = "notify_progress"
    const val NOTIFY_ERROR = "notify_error"

    // Advanced / diagnostics
    const val DEVELOPER_MODE = "developer_mode"
    const val VERBOSE_LOGGING = "verbose_logging"
    const val DIAGNOSTIC_OVERLAY = "diagnostic_overlay"

    // Wizard / migration
    const val SETUP_COMPLETED = "setup_completed"
    const val SETTINGS_VERSION = "settings_version"

    val ALL_KEYS: Set<String> = setOf(
        SHOW_PREVIEW, AUTO_HISTORY, BACKGROUND_GEN, SYSTEM_MONITOR,
        AUTO_MODEL_PROFILES, SHOW_INFO_ICONS, HISTORY_LIMIT, MODEL_DIR,
        MODEL_DIRS, MODEL_FAVORITES, MODEL_RECENTS, MODEL_SORT,
        THEME_MODE, ACCENT_COLOR, FONT_SCALE, HIGH_CONTRAST, REDUCED_MOTION, COMPACT_LAYOUT,
        GALLERY_AUTO_SAVE, GALLERY_DIR,
        DEFAULT_WIDTH, DEFAULT_HEIGHT, DEFAULT_STEPS, DEFAULT_CFG, RANDOM_SEED, REMEMBER_SEED,
        MONITOR_INTERVAL_MS, COMPACT_DASHBOARD, HIGH_MEMORY_WARNINGS,
        NOTIFY_COMPLETION, NOTIFY_PROGRESS, NOTIFY_ERROR,
        DEVELOPER_MODE, VERBOSE_LOGGING, DIAGNOSTIC_OVERLAY,
        SETUP_COMPLETED, SETTINGS_VERSION
    )

    val CATEGORIES: Map<String, Set<String>> = mapOf(
        "Appearance" to setOf(
            THEME_MODE, ACCENT_COLOR, FONT_SCALE, HIGH_CONTRAST, REDUCED_MOTION, COMPACT_LAYOUT,
            SHOW_INFO_ICONS
        ),
        "Models" to setOf(MODEL_DIR, MODEL_DIRS, MODEL_FAVORITES, MODEL_RECENTS, MODEL_SORT, AUTO_MODEL_PROFILES),
        "Generation" to setOf(
            DEFAULT_WIDTH, DEFAULT_HEIGHT, DEFAULT_STEPS, DEFAULT_CFG, RANDOM_SEED, REMEMBER_SEED
        ),
        "Storage" to setOf(AUTO_HISTORY, HISTORY_LIMIT, GALLERY_AUTO_SAVE, GALLERY_DIR, SHOW_PREVIEW),
        "Performance" to setOf(
            SYSTEM_MONITOR, MONITOR_INTERVAL_MS, COMPACT_DASHBOARD, HIGH_MEMORY_WARNINGS,
            BACKGROUND_GEN
        ),
        "Notifications" to setOf(NOTIFY_COMPLETION, NOTIFY_PROGRESS, NOTIFY_ERROR),
        "Advanced" to setOf(DEVELOPER_MODE, VERBOSE_LOGGING, DIAGNOSTIC_OVERLAY, SETUP_COMPLETED),
        "About" to emptySet()
    )

    fun getBoolean(context: Context, key: String, default: Boolean): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(key, default)

    fun setBoolean(context: Context, key: String, value: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()
    }

    fun getInt(context: Context, key: String, default: Int): Int =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(key, default)

    fun setInt(context: Context, key: String, value: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(key, value).apply()
    }

    fun getString(context: Context, key: String, default: String = ""): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(key, default) ?: default

    fun setString(context: Context, key: String, value: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }

    fun all(context: Context): Map<String, Any?> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).all.filterKeys { it in ALL_KEYS }

    fun clearCategory(context: Context, category: String) {
        val keys = CATEGORIES[category] ?: return
        val e = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        keys.forEach { e.remove(it) }
        e.apply()
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
