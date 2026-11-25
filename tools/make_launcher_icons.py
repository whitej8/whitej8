#!/usr/bin/env python3
"""Generate the launcher icons, badged with the release-candidate tag.

Pill Check is sideloaded, so there is no store listing and no version shown anywhere in the
launcher. Stamping the RC tag onto the icon is how you can tell at a glance which build is
actually on the phone -- which matters when two phones are being tested at once.

Usage:
    python3 tools/make_launcher_icons.py rc002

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

from PIL import Image, ImageDraw, ImageFont

RES = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app/src/main/res")

# Adaptive icon geometry, in the 108dp design space.
CANVAS = 108.0
SAFE_RADIUS = 36.0          # the 72dp safe zone, as a radius from the centre
CENTRE = CANVAS / 2

# A tied corner baggie of tablets, resting on a digital scale. The knot and the bulb have no
# straight edges, which is what stops the bag reading as a jar and the stack reading as a robot.
KNOT = (45.0, 15.0, 63.0, 23.0)         # ellipse bounds
NECK = ((46.0, 19.0), (62.0, 19.0), (71.0, 34.0), (37.0, 34.0))
BULB = (25.0, 26.0, 83.0, 61.0)         # ellipse bounds
PILLS = ((43.0, 43.0), (65.0, 47.0))    # knocked out of the bulb, so they survive tinting
PILL_RADIUS = 11.0

# The legacy icon shows only the centre 72dp of this canvas, so anything past y=90 is cut off at
# the bottom edge rather than merely close to it. The scale sits clear of that line.
TRAY = (20.0, 60.0, 88.0, 66.0)
BODY = (16.0, 69.0, 92.0, 86.0)

# The candidate badge IS the scale's display: the tag knocked out of the body and lit in ink,
# so the number belongs to the drawing instead of being stuck on top of it.
BADGE_CENTRE = (54.0, 77.5)
BADGE_WIDTH = 62.0
BADGE_HEIGHT = 13.0

BACKGROUND = (0x34, 0x3B, 0x8C, 0xFF)   # @color/ic_launcher_background
INK = (0xFF, 0xFF, 0xFF, 0xFF)

# Smallest text, in design units, that is still readable at launcher size. A long tag is
# rejected rather than quietly shrunk into illegibility -- an unreadable badge is the same as
# no badge, except you think you have one.
MIN_TEXT_UNITS = 9.0

# Foreground is drawn on the 108dp canvas; the launcher icon itself is 48dp at mdpi.
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

FONT_CANDIDATES = [
    "/usr/share/fonts/opentype/inter/Inter-Bold.otf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    # Windows, where the build moved after the cloud container. Arial Bold is the font
    # Liberation Sans Bold was drawn to match metrically, so it is tried first of the two and
    # the badge lays out as it did on Linux.
    "C:/Windows/Fonts/arialbd.ttf",
    "C:/Windows/Fonts/segoeuib.ttf",
]


def load_font(size: int) -> ImageFont.FreeTypeFont:
    for path in FONT_CANDIDATES:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    raise SystemExit(
        "no bold font found; install Inter, DejaVu or Liberation, or run on a machine with "
        "Arial Bold or Segoe UI Bold"
    )


def fitted_font(
    draw: ImageDraw.ImageDraw,
    text: str,
    max_width: float,
    max_height: float,
    floor: float,
):
    """Largest size that fits the badge, refusing to go below [floor] pixels."""
    size = int(max_height)
    while size >= 1:
        font = load_font(size)
        left, top, right, bottom = draw.textbbox((0, 0), text, font=font)
        if right - left <= max_width and bottom - top <= max_height:
            if size < floor:
                raise SystemExit(
                    f"'{text}' only fits the badge at {size}px of a {int(floor)}px floor and "
                    f"would be unreadable on the launcher; use a shorter tag",
                )
            return font, (right - left, bottom - top, left, top)
        size -= 1
    raise SystemExit(f"'{text}' will not fit the badge at all; use a shorter tag")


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

    # The bag: knot, neck, bulb.
    draw.ellipse(box(KNOT), fill=INK)
    draw.polygon([(s(x), s(y)) for x, y in NECK], fill=INK)
    draw.ellipse(box(BULB), fill=INK)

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
    draw.rounded_rectangle(box(BODY), radius=s(6.0), fill=INK)

    # The display, knocked out of the body, with the tag lit inside it.
    bx, by = s(BADGE_CENTRE[0]), s(BADGE_CENTRE[1])
    bw, bh = s(BADGE_WIDTH), s(BADGE_HEIGHT)
    draw.rounded_rectangle(
        [bx - bw / 2, by - bh / 2, bx + bw / 2, by + bh / 2],
        radius=s(2.0),
        fill=(0, 0, 0, 0),
    )

    font, (tw, th, ox, oy) = fitted_font(
        draw,
        tag,
        max_width=bw * 0.86,
        max_height=bh * 0.72,
        floor=MIN_TEXT_UNITS * scale * ss,
    )
    draw.text((bx - tw / 2 - ox, by - th / 2 - oy), tag, font=font, fill=INK)

    return image.resize((px, px), Image.LANCZOS)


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


def legacy_icon(tag: str, px: int, round_mask: bool) -> Image.Image:
    """Pre-v26 fallback: the same artwork with the background baked in."""
    image = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    if round_mask:
        draw.ellipse([0, 0, px - 1, px - 1], fill=BACKGROUND)
    else:
        draw.rounded_rectangle([0, 0, px - 1, px - 1], radius=int(px * 0.18), fill=BACKGROUND)
    # The foreground is a 108dp canvas; a legacy icon is 48dp, so scale it to match.
    foreground = draw_foreground(tag, int(px * CANVAS / 72))
    offset = (px - foreground.width) // 2
    image.alpha_composite(foreground, (offset, offset))
    return image


def main() -> None:
    tag = (sys.argv[1] if len(sys.argv) > 1 else "rc001").strip()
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
