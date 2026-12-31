package com.tensorflow.ui.theme

import com.tensorflow.engine.Prefs
import android.content.Context

/** Built-in appearance presets. All are local, with no cloud dependency. */
enum class AppTheme(val id: String, val label: String) {
    SYSTEM("SYSTEM", "System default"),
    AMOLED("AMOLED", "AMOLED Black"),
    GRAPHITE("GRAPHITE", "Graphite Dark"),
    MIDNIGHT("MIDNIGHT", "Midnight Purple"),
    OCEAN("OCEAN", "Ocean Teal"),
    LIGHT("LIGHT", "Light"),
    MATERIAL_YOU("MATERIAL_YOU", "Material You (dynamic)");

    companion object {
        fun fromId(id: String?): AppTheme = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

data class ThemeConfig(
    val theme: AppTheme = AppTheme.SYSTEM,
    val accentArgb: Int? = null,
    val fontScale: Float = 1.0f,
    val highContrast: Boolean = false,
    val reducedMotion: Boolean = false,
    val compact: Boolean = false
)

object ThemeStore {
    fun load(context: Context): ThemeConfig = ThemeConfig(
        theme = AppTheme.fromId(Prefs.getString(context, Prefs.THEME_MODE, AppTheme.SYSTEM.id)),
        accentArgb = Prefs.getString(context, Prefs.ACCENT_COLOR, "").toIntOrNullRadix(),
        fontScale = Prefs.getString(context, Prefs.FONT_SCALE, "1.0").toFloatOrNull()
            ?.coerceIn(0.85f, 1.35f) ?: 1.0f,
        highContrast = Prefs.getBoolean(context, Prefs.HIGH_CONTRAST, false),
        reducedMotion = Prefs.getBoolean(context, Prefs.REDUCED_MOTION, false),
        compact = Prefs.getBoolean(context, Prefs.COMPACT_LAYOUT, false)
    )

    fun save(context: Context, config: ThemeConfig) {
        Prefs.setString(context, Prefs.THEME_MODE, config.theme.id)
        Prefs.setString(context, Prefs.ACCENT_COLOR, config.accentArgb?.toString(16) ?: "")
        Prefs.setString(context, Prefs.FONT_SCALE, config.fontScale.toString())
        Prefs.setBoolean(context, Prefs.HIGH_CONTRAST, config.highContrast)
        Prefs.setBoolean(context, Prefs.REDUCED_MOTION, config.reducedMotion)
        Prefs.setBoolean(context, Prefs.COMPACT_LAYOUT, config.compact)
    }

    private fun String.toIntOrNullRadix(): Int? =
        if (isBlank()) null else toIntOrNull(16)?.let { it or (0xFF shl 24) }
}
