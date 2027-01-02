package com.tensorflow.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle

/** false when reduced-motion is enabled; UI animations should respect it. */
val LocalMotionEnabled = staticCompositionLocalOf { true }

/** Explicit surface hierarchy so cards remain distinct on pure AMOLED black. */
data class TensorFlowSurfaces(
    val card: Color,
    val cardMuted: Color,
    val outlineSubtle: Color
)

val LocalSurfaces = staticCompositionLocalOf {
    TensorFlowSurfaces(
        card = Color(0xFF101319),
        cardMuted = Color(0xFF161B22),
        outlineSubtle = Color(0xFF2A313C)
    )
}

private val Amoled = darkColorScheme(
    primary = Color(0xFF8BE9FD),
    onPrimary = Color(0xFF001014),
    primaryContainer = Color(0xFF0B3740),
    onPrimaryContainer = Color(0xFFC6F7FF),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF160B2E),
    secondaryContainer = Color(0xFF281A4A),
    onSecondaryContainer = Color(0xFFE5DDFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFE6E9EF),
    surface = Color(0xFF050608),
    onSurface = Color(0xFFE6E9EF),
    surfaceVariant = Color(0xFF101319),
    onSurfaceVariant = Color(0xFFAEB6C2),
    outline = Color(0xFF3A414D),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3B0004)
)

private val Graphite = darkColorScheme(
    primary = Color(0xFF80CBC4),
    onPrimary = Color(0xFF00201D),
    primaryContainer = Color(0xFF004D40),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFF90CAF9),
    onSecondary = Color(0xFF082C4A),
    secondaryContainer = Color(0xFF12476E),
    onSecondaryContainer = Color(0xFFD4E9FF),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE3E7EC),
    surface = Color(0xFF161B20),
    onSurface = Color(0xFFE3E7EC),
    surfaceVariant = Color(0xFF1F262D),
    onSurfaceVariant = Color(0xFFB2BCC8),
    outline = Color(0xFF414C58),
    error = Color(0xFFFF8A80)
)

private val Midnight = darkColorScheme(
    primary = Color(0xFFC4B5FD),
    onPrimary = Color(0xFF1D0F42),
    primaryContainer = Color(0xFF3B246B),
    onPrimaryContainer = Color(0xFFE9E1FF),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF134E6F),
    onSecondaryContainer = Color(0xFFDFF4FF),
    background = Color(0xFF0C0A16),
    onBackground = Color(0xFFEAE6F5),
    surface = Color(0xFF161225),
    onSurface = Color(0xFFEAE6F5),
    surfaceVariant = Color(0xFF221D35),
    onSurfaceVariant = Color(0xFFB6AED0),
    outline = Color(0xFF4A4266),
    error = Color(0xFFFF9A9E)
)

private val Ocean = darkColorScheme(
    primary = Color(0xFF4FD1C5),
    onPrimary = Color(0xFF00231F),
    primaryContainer = Color(0xFF0B4F4A),
    onPrimaryContainer = Color(0xFFC7FFF8),
    secondary = Color(0xFF81E6D9),
    onSecondary = Color(0xFF002A26),
    secondaryContainer = Color(0xFF155B55),
    onSecondaryContainer = Color(0xFFD6FFF9),
    background = Color(0xFF08151A),
    onBackground = Color(0xFFE2F2F4),
    surface = Color(0xFF0F2128),
    onSurface = Color(0xFFE2F2F4),
    surfaceVariant = Color(0xFF17323C),
    onSurfaceVariant = Color(0xFFA8C6CE),
    outline = Color(0xFF3A6572),
    error = Color(0xFFFF8A80)
)

private val Day = lightColorScheme(
    primary = Color(0xFF00695C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF1565C0),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF1B2026),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B2026),
    surfaceVariant = Color(0xFFE8EDF2),
    onSurfaceVariant = Color(0xFF4A5563),
    outline = Color(0xFF848F9C),
    error = Color(0xFFB3261E)
)

private fun highContrast(scheme: ColorScheme, dark: Boolean): ColorScheme = scheme.copy(
    outline = if (dark) Color(0xFF9AA4B2) else Color(0xFF3B434D),
    onSurfaceVariant = if (dark) Color(0xFFE3E9F0) else Color(0xFF20262E)
)

private fun relativeLuminance(c: Color): Float =
    0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

/** Derives a readable accent scheme while keeping container contrast intact. */
private fun accent(scheme: ColorScheme, argb: Int?, dark: Boolean): ColorScheme {
    if (argb == null) return scheme
    val c = Color(argb)
    val onAccent = if (relativeLuminance(c) > 0.55f) Color(0xFF000000) else Color(0xFFFFFFFF)
    val container = lerp(scheme.surfaceVariant, c, if (dark) 0.28f else 0.22f)
    val onContainer = if (dark) lerp(c, Color.White, 0.55f) else lerp(c, Color.Black, 0.55f)
    return scheme.copy(
        primary = c,
        onPrimary = onAccent,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = c,
        onSecondary = onAccent,
        secondaryContainer = container,
        onSecondaryContainer = onContainer
    )
}

/**
 * Theme font scale is an additive offset from the system text size, so a user
 * who already enlarged system text does not get multiplicative double scaling.
 */
@Composable
private fun scaledTypography(config: ThemeConfig): Typography {
    val systemScale = LocalDensity.current.fontScale.coerceAtLeast(0.5f)
    val target = (systemScale + (config.fontScale - 1f)).coerceIn(0.75f, 2.0f)
    val factor = target / systemScale
    if (factor == 1f) return Typography()
    fun TextStyle.scale() = copy(
        fontSize = fontSize * factor,
        lineHeight = lineHeight * factor
    )
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.scale(),
        displayMedium = base.displayMedium.scale(),
        displaySmall = base.displaySmall.scale(),
        headlineLarge = base.headlineLarge.scale(),
        headlineMedium = base.headlineMedium.scale(),
        headlineSmall = base.headlineSmall.scale(),
        titleLarge = base.titleLarge.scale(),
        titleMedium = base.titleMedium.scale(),
        titleSmall = base.titleSmall.scale(),
        bodyLarge = base.bodyLarge.scale(),
        bodyMedium = base.bodyMedium.scale(),
        bodySmall = base.bodySmall.scale(),
        labelLarge = base.labelLarge.scale(),
        labelMedium = base.labelMedium.scale(),
        labelSmall = base.labelSmall.scale()
    )
}

fun themeColorScheme(context: Context, config: ThemeConfig, systemDark: Boolean): ColorScheme {
    val dark = when (config.theme) {
        AppTheme.LIGHT -> false
        AppTheme.AMOLED, AppTheme.GRAPHITE, AppTheme.MIDNIGHT, AppTheme.OCEAN -> true
        AppTheme.SYSTEM, AppTheme.MATERIAL_YOU -> systemDark
    }
    val base = when (config.theme) {
        AppTheme.AMOLED -> Amoled
        AppTheme.GRAPHITE -> Graphite
        AppTheme.MIDNIGHT -> Midnight
        AppTheme.OCEAN -> Ocean
        AppTheme.LIGHT -> Day
        AppTheme.SYSTEM -> if (dark) Graphite else Day
        // Dynamic Material You colors come from the wallpaper; applying a fixed
        // accent over them would defeat the dynamic palette.
        AppTheme.MATERIAL_YOU -> if (Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else if (dark) Graphite else Day
    }
    val contrasted = if (config.highContrast) highContrast(base, dark) else base
    return if (config.theme == AppTheme.MATERIAL_YOU) contrasted else accent(contrasted, config.accentArgb, dark)
}

@Composable
fun TensorFlowTheme(
    config: ThemeConfig = ThemeStore.load(LocalContext.current),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val scheme = themeColorScheme(LocalContext.current, config, systemDark)
    val isDark = scheme.background.red + scheme.background.green + scheme.background.blue < 1.2f
    val surfaces = if (isDark) {
        TensorFlowSurfaces(
            card = lerp(scheme.surface, scheme.surfaceVariant, 0.7f),
            cardMuted = scheme.surfaceVariant,
            outlineSubtle = scheme.outline.copy(alpha = 0.45f)
        )
    } else {
        TensorFlowSurfaces(
            card = scheme.surface,
            cardMuted = scheme.surfaceVariant,
            outlineSubtle = scheme.outline.copy(alpha = 0.3f)
        )
    }
    CompositionLocalProvider(
        LocalMotionEnabled provides !config.reducedMotion,
        LocalSurfaces provides surfaces
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = scaledTypography(config),
            content = content
        )
    }
}
