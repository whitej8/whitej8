package com.dosed.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * The colours the screens were drawn in.
 *
 * Indigo is the icon's own colour, so the app, the launcher icon and the splash are one thing. The
 * page behind it is white in the light theme and near-black in the dark one, and it follows the
 * phone. The only screen that is black whatever the theme says is the camera, which sets its own
 * colours, because there the photograph is the screen.
 *
 * Nothing here is dynamic colour. A wallpaper-derived palette would pull the app away from the
 * icon and the splash for no gain, and it would take the contrast out of the app's own hands,
 * which it cannot afford: somebody reading this screen may not see small or low-contrast text at
 * all (SPEC.md section 14).
 */
private val Indigo = Color(0xFF343B8C)
private val IndigoDeep = Color(0xFF262B74)
private val IndigoTint = Color(0xFFDDDEF4)
private val IndigoFaint = Color(0xFFE6E9F7)
private val Ink = Color(0xFF141627)
private val InkMuted = Color(0xFF4C5270)
private val Line = Color(0xFFDCE0EF)

private val LightScheme = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = IndigoTint,
    onPrimaryContainer = IndigoDeep,
    secondary = InkMuted,
    onSecondary = Color.White,
    secondaryContainer = IndigoFaint,
    onSecondaryContainer = IndigoDeep,
    tertiary = Color(0xFFC2521F),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE4D6),
    onTertiaryContainer = Color(0xFF8A2B00),
    background = Color.White,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = IndigoFaint,
    onSurfaceVariant = Color(0xFF454B6B),
    outline = Color(0xFF8E97BD),
    outlineVariant = Line,
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFE0DC),
    onErrorContainer = Color(0xFF8C1D18),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFB9BDF0),
    onPrimary = Color(0xFF1B2061),
    primaryContainer = Color(0xFF2A2F6B),
    onPrimaryContainer = Color(0xFFDDDEF4),
    secondary = Color(0xFFB8BCD6),
    onSecondary = Color(0xFF2B3149),
    secondaryContainer = Color(0xFF242845),
    onSecondaryContainer = Color(0xFFDDDEF4),
    tertiary = Color(0xFFFFB68F),
    onTertiary = Color(0xFF4A1B00),
    tertiaryContainer = Color(0xFF42210F),
    onTertiaryContainer = Color(0xFFFFD6C0),
    background = Color(0xFF111219),
    onBackground = Color(0xFFECEDF5),
    surface = Color(0xFF111219),
    onSurface = Color(0xFFECEDF5),
    surfaceVariant = Color(0xFF232637),
    onSurfaceVariant = Color(0xFFC2C6DE),
    outline = Color(0xFF8E94B4),
    outlineVariant = Color(0xFF2E3144),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F1412),
    errorContainer = Color(0xFF4E1512),
    onErrorContainer = Color(0xFFFFDAD5),
)

/**
 * The few colours Material's own scheme has no slot for.
 *
 * The dose card is indigo with white on it in both themes, because it is the one thing on Today
 * that has to look the same whatever the phone is set to. The banners carry their own three
 * colours each, since a warning that inverts in the dark theme stops reading as a warning.
 */
data class DosedColors(
    val hero: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val onHeroDim: Color,
    val line: Color,
    val muted: Color,
    val warnBackground: Color,
    val warnEdge: Color,
    val onWarn: Color,
    val dangerBackground: Color,
    val dangerEdge: Color,
    val onDanger: Color,
    val good: Color,
    val infoBackground: Color,
    val onInfo: Color,
    /** A pill box square with nothing in it yet, which is never left blank. */
    val track: Color,
)

private val LightExtras = DosedColors(
    hero = Indigo,
    onHero = Color.White,
    onHeroMuted = Color(0xFFDDDEF4),
    onHeroDim = Color(0xFFC3C6EC),
    line = Line,
    muted = InkMuted,
    warnBackground = Color(0xFFFFE4D6),
    warnEdge = Color(0xFFC2521F),
    onWarn = Color(0xFF8A2B00),
    dangerBackground = Color(0xFFFFE0DC),
    dangerEdge = Color(0xFFB3261E),
    onDanger = Color(0xFF8C1D18),
    good = Color(0xFF2F6B3A),
    infoBackground = IndigoTint,
    onInfo = IndigoDeep,
    track = Color(0xFFEDEFF8),
)

private val DarkExtras = DosedColors(
    hero = Indigo,
    onHero = Color.White,
    onHeroMuted = Color(0xFFDDDEF4),
    onHeroDim = Color(0xFFC3C6EC),
    line = Color(0xFF2E3144),
    muted = Color(0xFFB4B9D2),
    warnBackground = Color(0xFF3B2213),
    warnEdge = Color(0xFFE2763F),
    onWarn = Color(0xFFFFD6C0),
    dangerBackground = Color(0xFF3E1917),
    dangerEdge = Color(0xFFE56A61),
    onDanger = Color(0xFFFFDAD5),
    good = Color(0xFF7FC98D),
    infoBackground = Color(0xFF242845),
    onInfo = Color(0xFFDDDEF4),
    track = Color(0xFF1E2130),
)

val LocalDosedColors: ProvidableCompositionLocal<DosedColors> =
    staticCompositionLocalOf { LightExtras }

/**
 * Nothing smaller than 14sp anywhere, and body text is 15sp and up.
 *
 * The person this app is for may not see small text well, and a reminder that cannot be read is a
 * dose that gets guessed at. So the floor is set here once rather than left to each screen, and
 * the scale is short: three sizes of heading, two of body, one label.
 */
private val DosedTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.W600),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.W600),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.W600),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.W600),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.W600),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.W600),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.W600),
    labelMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.W600),
    labelSmall = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.W600),
)

private val DosedShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun DosedTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val scheme = if (darkTheme) DarkScheme else LightScheme
    val extras = if (darkTheme) DarkExtras else LightExtras
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // The bars are transparent and the content draws behind them; what has to be right is
            // the icon contrast against whatever ends up under them.
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalDosedColors provides extras) {
        MaterialTheme(colorScheme = scheme, typography = DosedTypography, shapes = DosedShapes) {
            content()
        }
    }
}
