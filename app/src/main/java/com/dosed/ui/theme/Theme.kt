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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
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

/** What the first screen offers, in sp. */
val TEXT_SIZE_RANGE = 16..34

/**
 * Where the slider starts, and what the app uses until it is moved: hard left, the smallest.
 *
 * Left is small and right is large, so the slider starts where the scale starts (user,
 * 2026-12-07). Nobody has to be told which way to drag it when the two ends are labelled with
 * the letters themselves.
 */
const val DEFAULT_TEXT_SP = 16

// The ramp, as multiples of the chosen size. Keeping them as ratios is the whole point: the
// person sets how big the text that matters is, and everything else stays in proportion to it
// rather than all collapsing to one size (user, 2026-12-07).
private const val HEADLINE_LARGE = 1.95
private const val HEADLINE_MEDIUM = 1.72
private const val HEADLINE_SMALL = 1.45
private const val TITLE_LARGE = 1.33
private const val TITLE_MEDIUM = 1.11
private const val BODY_SMALL = 0.89

/**
 * The type ramp, built around the size the person chose on the first screen.
 *
 * **It is a floor, not a size.** Everything that carries information sits at the chosen size or
 * above it: body text is exactly it, titles and headings are multiples of it. The three roles
 * below it, used for notes and units and supporting lines, are the only things allowed under, and
 * only by a tenth.
 *
 * The floor was a fixed 14sp, then a fixed 16sp (user, 2026-12-05), and a fixed anything is a
 * guess about somebody else's eyes. Somebody who takes a medication every day is likelier than
 * average to see badly, and the person this was built for could not read the app at all with
 * their glasses broken (user, 2026-12-07).
 *
 * Sizes are in `sp`, so the phone's own font-size setting still multiplies all of it.
 */
fun dosedTypography(baseSp: Int): Typography {
    fun style(ratio: Double, lineRatio: Double, weight: FontWeight? = null): TextStyle {
        val size = (baseSp * ratio).roundToInt()
        return TextStyle(
            fontSize = size.sp,
            lineHeight = (size * lineRatio).roundToInt().sp,
            fontWeight = weight,
        )
    }
    return Typography(
        headlineLarge = style(HEADLINE_LARGE, 1.15, FontWeight.W600),
        headlineMedium = style(HEADLINE_MEDIUM, 1.19, FontWeight.W600),
        headlineSmall = style(HEADLINE_SMALL, 1.23, FontWeight.W600),
        titleLarge = style(TITLE_LARGE, 1.25, FontWeight.W600),
        titleMedium = style(TITLE_MEDIUM, 1.35, FontWeight.W600),
        titleSmall = style(1.0, 1.33, FontWeight.W600),
        bodyLarge = style(TITLE_MEDIUM, 1.40),
        bodyMedium = style(1.0, 1.45),
        bodySmall = style(BODY_SMALL, 1.44),
        labelLarge = style(1.06, 1.37, FontWeight.W600),
        labelMedium = style(BODY_SMALL, 1.38, FontWeight.W600),
        labelSmall = style(BODY_SMALL, 1.31, FontWeight.W600),
    )
}

private val DosedShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun DosedTheme(
    baseTextSp: Int = DEFAULT_TEXT_SP,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val typography = remember(baseTextSp) {
        dosedTypography(baseTextSp.coerceIn(TEXT_SIZE_RANGE))
    }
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
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = DosedShapes) {
            content()
        }
    }
}
