package com.dosed.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * The icon's own colours, so the app, the launcher icon and the splash are one thing. The previous
 * build's splash was indigo on white, which is the icon inverted (SPEC.md section 14).
 */
private val Indigo = Color(0xFF343B8C)
private val IndigoLight = Color(0xFF5B62B8)
private val Cream = Color(0xFFFDFBF4)
private val Ink = Color(0xFF141627)

private val LightScheme = lightColorScheme(
    primary = Indigo,
    onPrimary = Cream,
    primaryContainer = Color(0xFFDDDEF4),
    onPrimaryContainer = Indigo,
    secondary = Color(0xFF4A5068),
    onSecondary = Cream,
    background = Cream,
    onBackground = Ink,
    surface = Cream,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE6E4DA),
    onSurfaceVariant = Color(0xFF45483D),
    // A failed check is the one thing on screen that has to read as a problem at a glance.
    error = Color(0xFF9B1C1C),
    onError = Cream,
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFBFC2F0),
    onPrimary = Color(0xFF1B2061),
    primaryContainer = Color(0xFF262B74),
    onPrimaryContainer = Color(0xFFDDDEF4),
    secondary = Color(0xFFC2C6E0),
    onSecondary = Color(0xFF2B3149),
    background = Color(0xFF12131A),
    onBackground = Color(0xFFE6E4DA),
    surface = Color(0xFF12131A),
    onSurface = Color(0xFFE6E4DA),
    surfaceVariant = Color(0xFF45483D),
    onSurfaceVariant = Color(0xFFC8C7BB),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

/**
 * No dynamic colour. The brand indigo is what the icon and the splash are drawn in, and a
 * wallpaper-derived palette would pull the app away from them for no gain.
 */
@Composable
fun DosedTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = if (darkTheme) DarkScheme else LightScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // The bars are transparent and the content draws behind them; what has to be right is
            // the icon contrast against whatever ends up under them.
            val lightBars = scheme.background.luminance() > 0.5f
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
