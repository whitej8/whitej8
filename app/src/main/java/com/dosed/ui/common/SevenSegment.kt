package com.dosed.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Words in the lettering of the app's own icon: a seven-segment display, drawn and not typed.
 *
 * The icon's badge is lit bars with mitred ends, because a scale's readout is, and no installed
 * typeface is that (`tools/make_launcher_icons.py`, user 2026-12-04). So the one place in the app
 * that wants to be in the icon's lettering (user, 2026-12-07) draws it the same way, from the
 * same segment table and the same geometry, rather than shipping a lookalike font.
 *
 * **D is the same box as O on a real display**, so DOSED would read as two blanks, an S, an E and
 * a third blank. The lowercase d is the shape a display actually uses for the letter, and it is
 * the one that lets the word be read: hence dOSEd, as the icon has always spelled it.
 */
@Composable
fun SevenSegmentText(
    text: String,
    height: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val glyphs = text.map { SUBSTITUTES[it] ?: it }
    val drawable = glyphs.count { it != ' ' }
    if (drawable == 0) return

    // A glyph is three units tall and two wide, which is the proportion the icon's badge uses.
    val width = height * ((glyphs.size * GLYPH_UNITS) + (glyphs.size - 1) * GAP_UNITS) / 3f

    Canvas(
        modifier = modifier
            .size(width = width, height = height)
            .semantics { contentDescription = text },
    ) {
        val glyphWidth = size.height * GLYPH_UNITS / 3f
        val gap = size.height * GAP_UNITS / 3f
        val thickness = size.height * THICKNESS_UNITS / 3f

        /** A lit bar with mitred ends, horizontal or vertical, exactly as the icon draws one. */
        fun bar(x0: Float, y0: Float, x1: Float, y1: Float) {
            val t = thickness
            val points = if (abs(y1 - y0) < abs(x1 - x0)) {
                val yc = (y0 + y1) / 2
                listOf(
                    Offset(x0, yc),
                    Offset(x0 + t / 2, yc - t / 2),
                    Offset(x1 - t / 2, yc - t / 2),
                    Offset(x1, yc),
                    Offset(x1 - t / 2, yc + t / 2),
                    Offset(x0 + t / 2, yc + t / 2),
                )
            } else {
                val xc = (x0 + x1) / 2
                listOf(
                    Offset(xc, y0),
                    Offset(xc + t / 2, y0 + t / 2),
                    Offset(xc + t / 2, y1 - t / 2),
                    Offset(xc, y1),
                    Offset(xc - t / 2, y1 - t / 2),
                    Offset(xc - t / 2, y0 + t / 2),
                )
            }
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, color)
        }

        // Inset by half a bar so the outermost segments are not clipped by the canvas edge.
        val top = thickness / 2
        val bottom = size.height - thickness / 2
        val middle = size.height / 2

        glyphs.forEachIndexed { index, character ->
            val lit = SEGMENTS[character] ?: return@forEachIndexed
            val x = index * (glyphWidth + gap) + thickness / 2
            val right = x + glyphWidth - thickness
            if ('a' in lit) bar(x, top, right, top)
            if ('g' in lit) bar(x, middle, right, middle)
            if ('d' in lit) bar(x, bottom, right, bottom)
            if ('f' in lit) bar(x, top, x, middle)
            if ('b' in lit) bar(right, top, right, middle)
            if ('e' in lit) bar(x, middle, x, bottom)
            if ('c' in lit) bar(right, middle, right, bottom)
        }
    }
}

/** Whether every character can be lit, so a caller never draws half a word. */
fun isSevenSegmentable(text: String): Boolean =
    text.all { it == ' ' || (SUBSTITUTES[it] ?: it) in SEGMENTS }

private const val GLYPH_UNITS = 2f
private const val GAP_UNITS = 0.44f
private const val THICKNESS_UNITS = 0.34f

/** D on a real display is the same box as O, so the letter is drawn with the shape for d. */
private val SUBSTITUTES = mapOf('D' to 'd')

// Named the way they always are: a across the top, b and c down the right, d across the bottom,
// e and f up the left, g across the middle. The same table as the icon's.
private val SEGMENTS = mapOf(
    '0' to "abcdef", '1' to "bc", '2' to "abged", '3' to "abgcd", '4' to "fgbc",
    '5' to "afgcd", '6' to "afgecd", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg",
    'A' to "abcefg", 'B' to "abcdefg", 'C' to "adef", 'E' to "adefg", 'F' to "aefg",
    'G' to "acdef", 'H' to "bcefg", 'I' to "bc", 'J' to "bcde", 'L' to "def",
    'O' to "abcdef", 'P' to "abefg", 'S' to "acdfg", 'U' to "bcdef", 'Y' to "bcdfg",
    'Z' to "abged",
    // Lowercase, where a display has its own shapes for them. The lowercase e is the same lit
    // segments as the capital, which is what a real readout does with it.
    'b' to "cdefg", 'c' to "deg", 'd' to "bcdeg", 'e' to "adefg", 'h' to "cefg", 'n' to "ceg",
    'o' to "cdeg", 'r' to "eg", 't' to "defg", 'u' to "cde",
)
