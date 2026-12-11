#!/usr/bin/env python3
"""Bake the tileable water-glint texture used by WaterSurfaceGlint.

Why: vanilla water's top face is a translucent blue sheet with no specular at
all; the reflected sky / sun path has to be drawn on top of it (the water
texture itself cannot be replaced on this instance - mod_resources sits at the
bottom of the resource stack). This texture is the "broken light" layer: white
sparkles with a soft gaussian falloff plus a few very faint broad patches, laid
out with wrapped distances so the 128x128 tile repeats seamlessly.

The Java side samples it in world space (8 blocks per tile), scrolls the UV
with wind, and multiplies the vertex alpha by the sun/moon reflection lobe, so
sparkles only light up along the reflected light path.

Usage: py tools/env_water_glint.py
"""

from __future__ import annotations

import math
import random
import sys
from pathlib import Path

try:
    from PIL import Image
except ImportError:  # pragma: no cover
    sys.exit("Pillow is required: python -m pip install pillow")

TARGET = Path("src/main/resources/assets/apocalypse_zombies/textures/environment/water_glint.png")
SIZE = 128
SEED = 20261211
SPARKLES = 320
BROAD_PATCHES = 6


def wrap_delta(a: float, b: float) -> float:
    d = abs(a - b)
    return min(d, SIZE - d)


def add_gaussian(alpha: list[float], cx: float, cy: float, sx: float, sy: float, peak: float) -> None:
    # Bounding box with a 3-sigma margin, wrapped over the tile edges.
    rx = int(math.ceil(sx * 3.0))
    ry = int(math.ceil(sy * 3.0))
    for oy in range(-ry, ry + 1):
        y = (int(round(cy)) + oy) % SIZE
        dy = wrap_delta(y, cy) / sy
        for ox in range(-rx, rx + 1):
            x = (int(round(cx)) + ox) % SIZE
            dx = wrap_delta(x, cx) / sx
            value = peak * math.exp(-0.5 * (dx * dx + dy * dy))
            if value > alpha[y * SIZE + x]:
                alpha[y * SIZE + x] = value


def main() -> None:
    rng = random.Random(SEED)
    alpha = [0.0] * (SIZE * SIZE)

    # Broad, very faint brightness variation: breaks the "starfield" uniformity.
    for _ in range(BROAD_PATCHES):
        add_gaussian(
            alpha,
            rng.uniform(0.0, SIZE),
            rng.uniform(0.0, SIZE),
            rng.uniform(8.0, 20.0),
            rng.uniform(8.0, 20.0),
            rng.uniform(0.006, 0.015),
        )

    # Sparkles: small, slightly wider than tall (wind-stretched ripples).
    for _ in range(SPARKLES):
        peak = rng.uniform(0.40, 1.0)
        sx = rng.uniform(1.1, 2.4)          # wind-stretched: wide, shallow highlights
        sy = rng.uniform(0.35, 0.70)
        if rng.random() < 0.10:  # occasional bigger glint
            sx *= rng.uniform(1.4, 2.0)
            sy *= rng.uniform(1.3, 1.8)
            peak *= 0.6
        add_gaussian(alpha, rng.uniform(0.0, SIZE), rng.uniform(0.0, SIZE), sx, sy, peak)

    img = Image.new("RGBA", (SIZE, SIZE))
    px = img.load()
    for y in range(SIZE):
        for x in range(SIZE):
            a = alpha[y * SIZE + x]
            if a <= 0.002:
                px[x, y] = (255, 255, 255, 0)
            else:
                px[x, y] = (255, 255, 255, min(255, int(round(a * 255.0))))
    img.save(TARGET, format="PNG")

    covered = sum(1 for a in alpha if a > 0.01) / (SIZE * SIZE)
    print(f"wrote {TARGET} ({SIZE}x{SIZE}, {SPARKLES} sparkles, "
          f"{BROAD_PATCHES} broad patches, {covered * 100:.1f}% covered)")


if __name__ == "__main__":
    main()
