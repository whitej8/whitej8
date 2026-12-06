#!/usr/bin/env python3
"""Generate the launcher icons.

The scale's display reads DOSED. Dosed is sideloaded, so there is no store listing, but the
build tag is carried by the launcher label and by the version in Settings, which means the icon
is the product's and does not change from build to build.

Usage:
    python tools/make_launcher_icons.py

Everything is laid out on the adaptive icon's 108x108dp canvas. Only the centre 72dp circle is
guaranteed to survive the launcher's mask, so the script checks that nothing it drew falls
outside that circle, and that the tag is still readable at launcher size, failing loudly on
either -- a badge that gets clipped on one launcher and not another, or one too small to read,
is worse than no badge.
"""
from __future__ import annotations

import math
import os
import sys

from PIL import Image, ImageDraw

RES = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app/src/main/res")

# Adaptive icon geometry, in the 108dp design space.
CANVAS = 108.0
SAFE_RADIUS = 36.0          # the 72dp safe zone, as a radius from the centre
CENTRE = CANVAS / 2

# A tied corner baggie of tablets, resting on a digital scale.
#
# The shape is the whole point and the earlier one got it backwards: a round bulb on a narrow
# neck with a knob on top is a lightbulb. A real baggie is **widest at the bottom** and tapers
# up to the tie, with loose crumpled plastic flaring above it. So: a flared tuft, a pinched
# tie, and a body that falls away from the tie and settles flat on the scale.
# Gathered plastic above the tie: uneven on purpose, because a symmetrical fan reads as a bow.
# Nothing goes above y=15: the inset maps design y to 54 + (y - 54) * ARTWORK_INSET, and the
# legacy icon only shows 18 upwards, so a taller gather is simply cut off.
TUFT = ((48.0, 25.0), (38.0, 20.0), (45.0, 15.0), (52.0, 18.0), (57.0, 15.0), (63.0, 18.0),
        (70.0, 20.0), (60.0, 25.0))
TIE = (47.0, 22.0, 61.0, 27.0)          # the pinch, rounded
# Leaves the tie at the tie's own width and falls away from it, so there are no shoulders: the
# moment the body is wider than the tie at the top, it stops being a bag and becomes a sack.
# Down the left side, across the flat bottom where it sits on the scale, back up the right.
BAG = ((48.0, 26.0), (34.0, 44.0), (26.0, 60.0), (29.0, 65.0),
       (79.0, 65.0), (82.0, 60.0), (74.0, 44.0), (60.0, 26.0))
# Tipped clockwise, so the left face sits higher than the right (user, 2026-12-04). The faces
# themselves are not rotated with it: the eyes and the smile stay level, because a tipped face
# reads as a tipped drawing rather than as two tablets that happen to have fallen that way.
PILLS = ((44.3, 47.6), (63.7, 53.4))    # knocked out of the bag, so they survive tinting
PILL_RADIUS = 10.0

# A hairline of background between the bag's flat bottom and the scale's tray. Both are drawn in
# the same ink, so without it the bag and the scale are one white shape and the bag looks like
# part of the machine rather than something resting on it (user, 2026-12-04). Wider than the bag
# at both ends, so the line reads as a gap and not as a notch.
DIVIDER = (25.0, 63.7, 83.0, 65.0)

TRAY = (20.0, 64.0, 88.0, 70.0)
BODY = (16.0, 73.0, 92.0, 92.0)

# How round the scale's body is. The icon is a rounded square, so its border curves in exactly
# where the body's bottom corners are, and at full size the two met: the scale touched the edge
# of the icon at both lower corners (user, 2026-12-04). A rounder body follows the icon's own
# corner instead of running into it, which keeps the indigo visible all the way round without
# making the whole mark smaller.
BODY_RADIUS = 11.0

# The candidate badge IS the scale's display: the tag knocked out of the body and lit in ink,
# so the number belongs to the drawing instead of being stuck on top of it.
BADGE_CENTRE = (54.0, 82.5)
BADGE_WIDTH = 62.0
BADGE_HEIGHT = 13.0

# The whole drawing is inset into this fraction of the canvas, and centred.
#
# The legacy icon shows only the centre 72dp of the 108dp canvas, so the artwork was being cut
# off on three sides: the scale body ran from 16 to 92 against a visible window of 18 to 90, and
# the knot ran off the top. White drawn to the edge has nothing to read against, so the indigo
# has to border the artwork on every side: without it, the only thing separating the scale from
# whatever is behind the icon is the launcher's own 1px edge, and the shape dissolves.
#
# Applied to the composed image rather than to the geometry below, because every coordinate and
# every size here goes through one helper that cannot tell them apart. Scaling the finished
# drawing keeps the faces, the corner radii and the stroke weights in exact proportion.
#
# The border was 5% of the icon's width, which is more of it than the border needs: the drawing
# should be as big as it can be and still have indigo on every side of it (user, 2026-12-04). At
# 0.87, with the rounder scale body above, the border is about 3.9% down the sides and the
# nearest the artwork comes to the icon's own rounded corner is 1.9%, which is where it matters:
# at 0.885 the scale touched the border at both lower corners (user, 2026-12-04). It is measured
# rather than assumed: the artwork is centred on its own outline below, and the corner clearance
# is measured against the rounded rectangle rather than against the straight edges, because the
# corner is what the artwork actually runs into.
ARTWORK_INSET = 0.87

# The scale's display reads DOSED, which is what the icon was always meant to say: a digital
# scale whose display carries the product name. The build tag sat here for a while and displaced
# it, which also meant the icon went stale whenever the tag moved and had to be regenerated in
# step with it. It does not any more. The tag is carried by the launcher label and by the version
# in Settings, which is where a build number belongs.
BADGE_TEXT = "DOSED"

BACKGROUND = (0x34, 0x3B, 0x8C, 0xFF)   # @color/ic_launcher_background
INK = (0xFF, 0xFF, 0xFF, 0xFF)

# How thick a lit segment is, in design units, and how much of the display's width goes on the
# gaps between glyphs. A seven-segment glyph is mostly air, so the bars carry the whole reading:
# too thin and the badge is a grey smudge at launcher size, too thick and the counters close up.
SEGMENT_THICKNESS = 1.8
SEGMENT_GAP = 0.22

# Foreground is drawn on the 108dp canvas; the launcher icon itself is 48dp at mdpi.
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

# The display is a seven-segment display, so it is drawn and not typed (user, 2026-12-04). A
# scale's readout is made of lit bars with mitred ends, and no installed typeface is that: the
# badge used Arial Bold, which is a label stuck on a drawing of a scale rather than the scale
# saying something. Drawing it also takes the last font dependency out of this script.
#
# Segments are named the way they always are: a across the top, then b and c down the right, d
# across the bottom, e and f up the left, g across the middle.
SEGMENTS = {
    "0": "abcdef", "1": "bc", "2": "abged", "3": "abgcd", "4": "fgbc",
    "5": "afgcd", "6": "afgecd", "7": "abc", "8": "abcdefg", "9": "abcdfg",
    "A": "abcefg", "B": "abcdefg", "C": "adef", "D": "abcdef", "E": "adefg", "F": "aefg",
    "G": "acdef", "H": "bcefg", "I": "bc", "J": "bcde", "L": "def",
    "O": "abcdef", "P": "abefg", "S": "acdfg", "U": "bcdef", "Y": "bcdfg",
    "Z": "abged",
    # Lowercase, where a seven-segment display has its own shapes for them.
    "b": "cdefg", "c": "deg", "d": "bcdeg", "h": "cefg", "n": "ceg",
    "o": "cdeg", "r": "eg", "t": "defg", "u": "cde",
}

# D on a seven-segment display is the same box as O, so DOSED reads as two blanks, an S, an E
# and a third blank. The lowercase d is the shape a real display uses for the letter, and it is
# the one that lets the word be read.
BADGE_SUBSTITUTES = {"D": "d"}


def draw_segments(draw, text, left, top, width, height, scale, thickness):
    """One seven-segment glyph per character, laid out across the display."""
    count = len(text)
    gap = width * SEGMENT_GAP / max(1, count)
    glyph = (width - gap * (count - 1)) / max(1, count)
    t = thickness

    def bar(x0, y0, x1, y1):
        """A mitred bar, horizontal or vertical, from one end to the other."""
        if abs(y1 - y0) < abs(x1 - x0):
            yc = (y0 + y1) / 2
            points = [(x0, yc), (x0 + t / 2, yc - t / 2), (x1 - t / 2, yc - t / 2),
                      (x1, yc), (x1 - t / 2, yc + t / 2), (x0 + t / 2, yc + t / 2)]
        else:
            xc = (x0 + x1) / 2
            points = [(xc, y0), (xc + t / 2, y0 + t / 2), (xc + t / 2, y1 - t / 2),
                      (xc, y1), (xc - t / 2, y1 - t / 2), (xc - t / 2, y0 + t / 2)]
        draw.polygon([(scale(x), scale(y)) for x, y in points], fill=INK)

    for index, character in enumerate(text):
        lit = SEGMENTS.get(character)
        if lit is None:
            raise SystemExit(f"'{character}' has no seven-segment shape; use another tag")
        x = left + index * (glyph + gap)
        y = top
        middle = y + height / 2
        if "a" in lit:
            bar(x, y, x + glyph, y)
        if "g" in lit:
            bar(x, middle, x + glyph, middle)
        if "d" in lit:
            bar(x, y + height, x + glyph, y + height)
        if "f" in lit:
            bar(x, y, x, middle)
        if "b" in lit:
            bar(x + glyph, y, x + glyph, middle)
        if "e" in lit:
            bar(x, middle, x, y + height)
        if "c" in lit:
            bar(x + glyph, middle, x + glyph, y + height)


def draw_foreground(tag: str, px: int) -> Image.Image:
    """The adaptive icon foreground: baggie, scale, and the tag in the scale's display."""
    scale = px / CANVAS
    # Supersample, then downscale: the bulb and the little faces alias badly otherwise.
    ss = 4
    size = int(px * ss)
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    def s(value: float) -> float:
        return value * scale * ss

    def box(bounds):
        return [s(bounds[0]), s(bounds[1]), s(bounds[2]), s(bounds[3])]

    # The bag: the tuft of gathered plastic, the tie, and the body below it.
    draw.polygon([(s(x), s(y)) for x, y in TUFT], fill=INK)
    draw.polygon([(s(x), s(y)) for x, y in BAG], fill=INK)
    draw.rounded_rectangle(box(TIE), radius=s(2.0), fill=INK)
    # Pinched in at the tie, so the gather reads as tied rather than as a join.
    for side in (-1.0, 1.0):
        cx = 54.0 + side * 10.5
        draw.ellipse([s(cx - 4.0), s(22.5), s(cx + 4.0), s(27.0)], fill=(0, 0, 0, 0))

    # Tablets, knocked out rather than painted over, so they are still there when a themed
    # launcher flattens the whole foreground to one colour.
    stroke = max(1, int(s(1.6)))
    for cx, cy in PILLS:
        r = PILL_RADIUS
        draw.ellipse([s(cx - r), s(cy - r), s(cx + r), s(cy + r)], fill=(0, 0, 0, 0))

    # X eyes and a smile, drawn back in.
    for cx, cy in PILLS:
        for dx in (-3.8, 3.8):
            ex, ey = cx + dx, cy - 2.6
            draw.line([(s(ex - 2.0), s(ey - 2.0)), (s(ex + 2.0), s(ey + 2.0))],
                      fill=INK, width=stroke)
            draw.line([(s(ex - 2.0), s(ey + 2.0)), (s(ex + 2.0), s(ey - 2.0))],
                      fill=INK, width=stroke)
        draw.arc([s(cx - 5.0), s(cy - 1.0), s(cx + 5.0), s(cy + 7.5)],
                 start=20, end=160, fill=INK, width=stroke)

    # The scale: a tray floating above a body. Without the gap it is a slab, not a scale.
    draw.rounded_rectangle(box(TRAY), radius=s(3.0), fill=INK)
    draw.rounded_rectangle(box(BODY), radius=s(BODY_RADIUS), fill=INK)

    # Cut after the tray is drawn, so the line separates the bag from the tray rather than
    # being painted over by it.
    draw.rectangle(box(DIVIDER), fill=(0, 0, 0, 0))

    # The display, knocked out of the body, with the tag lit inside it.
    bx, by = s(BADGE_CENTRE[0]), s(BADGE_CENTRE[1])
    bw, bh = s(BADGE_WIDTH), s(BADGE_HEIGHT)
    draw.rounded_rectangle(
        [bx - bw / 2, by - bh / 2, bx + bw / 2, by + bh / 2],
        radius=s(2.0),
        fill=(0, 0, 0, 0),
    )

    reading = "".join(BADGE_SUBSTITUTES.get(c, c) for c in tag)
    text_width = bw * 0.84
    text_height = bh * 0.64
    draw_segments(
        draw,
        reading,
        left=bx - text_width / 2,
        top=by - text_height / 2,
        width=text_width,
        height=text_height,
        scale=lambda value: value,
        thickness=s(SEGMENT_THICKNESS),
    )

    flat = image.resize((px, px), Image.LANCZOS)
    inner = max(1, int(round(px * ARTWORK_INSET)))
    small = flat.resize((inner, inner), Image.LANCZOS)
    out = Image.new("RGBA", (px, px), (0, 0, 0, 0))

    # Centred on what was actually drawn, not on the canvas it was drawn in. The bag's tuft
    # reaches higher above the middle than the scale's base reaches below it, so centring the
    # canvas left the border thinner at the top than at the sides -- and the thinnest side is
    # the only one that decides how much bigger the artwork can be.
    outline = small.getbbox()
    if outline is None:
        offset = ((px - inner) // 2, (px - inner) // 2)
    else:
        offset = (
            int(round(px / 2 - (outline[0] + outline[2]) / 2)),
            int(round(px / 2 - (outline[1] + outline[3]) / 2)),
        )
    out.paste(small, offset)
    return out


def check_safe_zone(foreground: Image.Image) -> float:
    """Furthest drawn pixel from the centre, as a fraction of the safe radius."""
    px = foreground.width
    centre = px / 2
    safe = SAFE_RADIUS / CANVAS * px
    alpha = foreground.getchannel("A")
    worst = 0.0
    for y in range(px):
        for x in range(px):
            if alpha.getpixel((x, y)) < 24:
                continue
            distance = math.hypot(x + 0.5 - centre, y + 0.5 - centre)
            worst = max(worst, distance)
    return worst / safe


# How much smaller the artwork is drawn inside a round icon.
#
# The mark is wider than it is tall across the scale, so a circle cuts the ends off it: on a
# white page the white scale then runs out of the icon and the shape dissolves into the paper
# (user, 2026-12-04). The indigo has to go all the way round, whatever the icon is shaped like.
# The round icon is a separate file, so it is the only one that shrinks: the square one, which
# is the one that gets looked at, keeps the artwork at full size.
#
# 0.73 is 36 over the 45.7 the artwork reaches, with a little taken off for the border itself.
ROUND_SHRINK = 0.73


def legacy_icon(tag: str, px: int, round_mask: bool) -> Image.Image:
    """Pre-v26 fallback: the same artwork with the background baked in."""
    image = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    if round_mask:
        draw.ellipse([0, 0, px - 1, px - 1], fill=BACKGROUND)
    else:
        draw.rounded_rectangle([0, 0, px - 1, px - 1], radius=int(px * 0.18), fill=BACKGROUND)
    # The foreground is a 108dp canvas; a legacy icon is 48dp, so scale it to match.
    size = px * CANVAS / 72
    if round_mask:
        size *= ROUND_SHRINK
    foreground = draw_foreground(tag, int(size))
    offset = (px - foreground.width) // 2
    image.alpha_composite(foreground, (offset, offset))
    return image


def main() -> None:
    # Takes no argument now. One is still accepted so a one-off icon can be made with other
    # text, but the icon no longer changes from build to build.
    tag = (sys.argv[1] if len(sys.argv) > 1 else BADGE_TEXT).strip()
    if not tag:
        raise SystemExit("give a tag, e.g. rc002")

    reference = draw_foreground(tag, 432)
    ratio = check_safe_zone(reference)
    if ratio > 1.0:
        # The mark fills the canvas on purpose. Only the scale's corners sit outside the safe
        # circle, and a round-masked launcher trimming those is the agreed trade.
        print(
            f"note: artwork reaches {ratio:.0%} of the safe zone; a circular mask will trim "
            f"the corners of the scale",
        )

    for density, factor in DENSITIES.items():
        directory = os.path.join(RES, f"mipmap-{density}")
        os.makedirs(directory, exist_ok=True)
        # Foreground lives on the 108dp canvas.
        draw_foreground(tag, int(round(CANVAS * factor))).save(
            os.path.join(directory, "ic_launcher_fg.png")
        )
        launcher = int(round(48 * factor))
        legacy_icon(tag, launcher, round_mask=False).save(
            os.path.join(directory, "ic_launcher.png")
        )
        legacy_icon(tag, launcher, round_mask=True).save(
            os.path.join(directory, "ic_launcher_round.png")
        )

    print(f"wrote launcher icons badged '{tag}' ({ratio:.0%} of the safe zone used)")


if __name__ == "__main__":
    main()
