package com.pillcheck.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Dosed: the indigo and cream of the launcher icon, so the app and its icon are one thing.
private val Indigo = Color(0xFF343B8C)
private val IndigoLight = Color(0xFFBFC4F0)
private val Sand = Color(0xFFF5F8F6)
private val Ink = Color(0xFF17201C)
private val Amber = Color(0xFF8A5A00)
private val AmberLight = Color(0xFFFFD79A)
private val Red = Color(0xFF8C1D18)
private val RedLight = Color(0xFFFFB4AB)

private val LightScheme = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = IndigoLight,
    onPrimaryContainer = Color(0xFF151A52),
    secondary = Amber,
    onSecondary = Color.White,
    secondaryContainer = AmberLight,
    onSecondaryContainer = Color(0xFF2B1700),
    error = Red,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Sand,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE3E8E3),
    onSurfaceVariant = Color(0xFF414941),
)

private val DarkScheme = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color(0xFF151A52),
    primaryContainer = Color(0xFF00513D),
    onPrimaryContainer = Color(0xFFABF2D8),
    secondary = AmberLight,
    onSecondary = Color(0xFF462B00),
    secondaryContainer = Color(0xFF643F00),
    onSecondaryContainer = AmberLight,
    error = RedLight,
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101410),
    onBackground = Color(0xFFE1E4DE),
    surface = Color(0xFF181C18),
    onSurface = Color(0xFFE1E4DE),
    surfaceVariant = Color(0xFF414941),
    onSurfaceVariant = Color(0xFFC0C9C0),
)

/**
 * Type is a step up from the Material defaults throughout. They use this several times a day,
 * often in a hurry, sometimes without reading glasses.
 */
private val PillCheckTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontSize = 34.sp, fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 18.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 16.sp),
        labelLarge = base.labelLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun PillCheckTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = PillCheckTypography,
        content = content,
    )
}
