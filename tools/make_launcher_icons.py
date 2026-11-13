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

# The pill mark, drawn as a capsule on the diagonal to match ic_pill.
PILL_CENTRE = (54.0, 40.0)
PILL_LENGTH = 40.0
PILL_THICKNESS = 20.0

# The RC badge: a filled lozenge with the tag knocked out of it. Solid-on-solid reads far
# better than thin white text at launcher size.
BADGE_CENTRE = (54.0, 72.0)
BADGE_WIDTH = 50.0
BADGE_HEIGHT = 20.0

BACKGROUND = (0x1F, 0x5F, 0x4B, 0xFF)   # @color/ic_launcher_background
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
]


def load_font(size: int) -> ImageFont.FreeTypeFont:
    for path in FONT_CANDIDATES:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    raise SystemExit("no bold font found; install Inter, DejaVu or Liberation")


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
    """The adaptive icon foreground: pill mark plus the RC badge, on transparency."""
    scale = px / CANVAS
    # Supersample, then downscale: the capsule is rotated, and aliased edges look cheap.
    ss = 4
    size = int(px * ss)
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))

    def s(value: float) -> float:
        return value * scale * ss

    # Capsule, drawn flat then rotated onto the diagonal.
    pill_w, pill_h = int(s(PILL_LENGTH)), int(s(PILL_THICKNESS))
    pill = Image.new("RGBA", (pill_w, pill_h), (0, 0, 0, 0))
    pill_draw = ImageDraw.Draw(pill)
    pill_draw.rounded_rectangle([0, 0, pill_w - 1, pill_h - 1], radius=pill_h // 2, fill=INK)
    # The split across the middle, as in the vector mark.
    split = max(1, int(s(2.2)))
    pill_draw.line(
        [(pill_w // 2, 0), (pill_w // 2, pill_h - 1)],
        fill=(0, 0, 0, 0),
        width=split,
    )
    pill = pill.rotate(45, resample=Image.BICUBIC, expand=True)
    image.alpha_composite(
        pill,
        (int(s(PILL_CENTRE[0]) - pill.width / 2), int(s(PILL_CENTRE[1]) - pill.height / 2)),
    )

    # Badge.
    draw = ImageDraw.Draw(image)
    bx, by = s(BADGE_CENTRE[0]), s(BADGE_CENTRE[1])
    bw, bh = s(BADGE_WIDTH), s(BADGE_HEIGHT)
    draw.rounded_rectangle(
        [bx - bw / 2, by - bh / 2, bx + bw / 2, by + bh / 2],
        radius=bh / 2,
        fill=INK,
    )

    font, (tw, th, ox, oy) = fitted_font(
        draw,
        tag,
        max_width=bw * 0.80,
        max_height=bh * 0.56,
        floor=MIN_TEXT_UNITS * scale * ss,
    )
    draw.text((bx - tw / 2 - ox, by - th / 2 - oy), tag, font=font, fill=BACKGROUND)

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
        raise SystemExit(
            f"artwork reaches {ratio:.0%} of the adaptive-icon safe zone and would be clipped "
            f"by a circular mask; move the badge inwards",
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
