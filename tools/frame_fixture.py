#!/usr/bin/env python3
"""Turn a screenshot off the phone into a test fixture the vision tests can read.

Unit tests compile against `android.jar`, where `java.awt` and `ImageIO` do not exist, so a
fixture cannot be a PNG. This writes raw ARGB with an 8-byte header (width, height, both
big-endian int32), which `RealFrameTest` reads with a `DataInputStream`.

The crop is the camera preview with the overlay cut away, scaled to the width `onFrame` works
at. What the gates see in the app is the analysis frame rather than the preview, so a fixture is
close to that and not identical: the preview is cropped to the screen's shape and the analyser's
frame is not. It is near enough to measure thresholds against, which is the point -- every other
fixture in the suite is a synthetic shape drawn to pass them.

Usage:
    python tools/frame_fixture.py shot.png app/src/test/resources/frames/name.argb \\
        [--top 150] [--bottom 1398] [--width 320]
"""
from __future__ import annotations

import argparse
import os
import struct

from PIL import Image

ANALYSIS_WIDTH = 320


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("source")
    parser.add_argument("destination")
    parser.add_argument("--top", type=int, default=0, help="first row of preview, in the shot")
    parser.add_argument("--bottom", type=int, default=0, help="last row, 0 for the full height")
    parser.add_argument("--width", type=int, default=ANALYSIS_WIDTH)
    args = parser.parse_args()

    image = Image.open(args.source).convert("RGBA")
    bottom = args.bottom or image.height
    image = image.crop((0, args.top, image.width, bottom))
    height = max(1, round(args.width * image.height / image.width))
    image = image.resize((args.width, height), Image.LANCZOS)

    os.makedirs(os.path.dirname(os.path.abspath(args.destination)), exist_ok=True)
    with open(args.destination, "wb") as out:
        out.write(struct.pack(">ii", image.width, image.height))
        rgba = image.tobytes()
        argb = bytearray(len(rgba))
        for i in range(0, len(rgba), 4):
            argb[i] = rgba[i + 3]
            argb[i + 1] = rgba[i]
            argb[i + 2] = rgba[i + 1]
            argb[i + 3] = rgba[i + 2]
        out.write(bytes(argb))

    print(f"wrote {args.destination}: {image.width}x{image.height}")


if __name__ == "__main__":
    main()
