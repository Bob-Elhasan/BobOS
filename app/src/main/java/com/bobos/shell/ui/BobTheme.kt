package com.bobos.shell.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Bob OS Material 3 theme. Colors come from the wallpaper (Material You,
 * Android 12) when the system provides them, otherwise from Bob blue.
 * Light and dark follow the system setting.
 */
object BobTheme {
    private val Seed = Color(0xFF3D8BFF)

    private val fallbackDark = darkColorScheme(
        primary = Color(0xFFADC6FF),
        onPrimary = Color(0xFF002E69),
        primaryContainer = Color(0xFF004494),
        onPrimaryContainer = Color(0xFFD8E2FF),
        secondary = Color(0xFFBFC6DC),
        secondaryContainer = Color(0xFF3F4759),
        onSecondaryContainer = Color(0xFFDBE2F9),
        tertiary = Color(0xFFDEBCDF),
        surface = Color(0xFF111318),
        onSurface = Color(0xFFE2E2E9),
        onSurfaceVariant = Color(0xFFC4C6D0),
        surfaceContainerLowest = Color(0xFF0C0E13),
        surfaceContainerLow = Color(0xFF191C20),
        surfaceContainer = Color(0xFF1D2024),
        surfaceContainerHigh = Color(0xFF282A2F),
        surfaceContainerHighest = Color(0xFF33353A),
        outline = Color(0xFF8E9099),
        outlineVariant = Color(0xFF44474F),
    )

    private val fallbackLight = lightColorScheme(
        primary = Color(0xFF2C5EA8),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD8E2FF),
        onPrimaryContainer = Color(0xFF001A41),
        secondaryContainer = Color(0xFFDBE2F9),
        onSecondaryContainer = Color(0xFF141B2C),
        surface = Color(0xFFF9F9FF),
        onSurface = Color(0xFF191C20),
        onSurfaceVariant = Color(0xFF44474F),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF3F3FA),
        surfaceContainer = Color(0xFFEDEDF4),
        surfaceContainerHigh = Color(0xFFE7E8EE),
        surfaceContainerHighest = Color(0xFFE2E2E9),
        outline = Color(0xFF74777F),
        outlineVariant = Color(0xFFC4C6D0),
    )

    /** Material 3 shape scale. */
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

    fun isDark(context: Context) =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Wallpaper colors if the system provides them, Bob blue otherwise. */
    fun scheme(context: Context, dark: Boolean = isDark(context)): ColorScheme = runCatching {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }.getOrElse { if (dark) fallbackDark else fallbackLight }

    /** Plain ARGB colors for classic Views (dock, keyboard keys, overlays). */
    data class Palette(
        val surface: Int,
        val surfaceContainer: Int,
        val surfaceContainerHigh: Int,
        val surfaceContainerHighest: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val primary: Int,
        val onPrimary: Int,
        val primaryContainer: Int,
        val onPrimaryContainer: Int,
        val secondaryContainer: Int,
        val onSecondaryContainer: Int,
        val outlineVariant: Int,
    )

    fun palette(context: Context): Palette {
        val s = scheme(context)
        return Palette(
            s.surface.toArgb(), s.surfaceContainer.toArgb(), s.surfaceContainerHigh.toArgb(), s.surfaceContainerHighest.toArgb(),
            s.onSurface.toArgb(), s.onSurfaceVariant.toArgb(), s.primary.toArgb(), s.onPrimary.toArgb(),
            s.primaryContainer.toArgb(), s.onPrimaryContainer.toArgb(), s.secondaryContainer.toArgb(),
            s.onSecondaryContainer.toArgb(), s.outlineVariant.toArgb(),
        )
    }

    @Suppress("unused")
    val seed get() = Seed
}

/** Dark status and navigation bar icons on light screens, light icons on dark screens. */
fun android.app.Activity.matchSystemBars() {
    val dark = BobTheme.isDark(this)
    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}

@Composable
fun BobTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = BobTheme.scheme(context, dark),
        shapes = BobTheme.shapes,
        content = content,
    )
}
