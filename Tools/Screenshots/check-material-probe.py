"""Validate the visible Material You palette in the generated-media iPhone scenes."""

from collections import Counter
from pathlib import Path
import sys

from PIL import Image, ImageChops

directory = Path(sys.argv[1])
palettes = {
    "light": ("f5fbf6", "e9f0ea", "bcefd8", "396a58", "d2e8da"),
    "dark": ("101613", "1c2720", "23513f", "9dd0ba", "364d42"),
}

for mode, palette in palettes.items():
    expected = [tuple(bytes.fromhex(value)) for value in palette]
    captures = {}
    for scene in ("home", "library", "playlist", "settings", "player", "lyrics"):
        with Image.open(directory / f"{scene}-{mode}.png") as screenshot:
            screenshot = screenshot.convert("RGB")
            width, height = screenshot.size
            assert width >= 600 and height > width, (scene, mode, screenshot.size)
            interior = screenshot.crop((0, height // 10, width, height * 9 // 10)).resize((100, 160))
        colors = Counter(interior.getdata())
        assert len(colors) >= 70, f"{scene} {mode} did not render useful content"
        matches = sum(count for rgb, count in colors.items()
                      if any(max(abs(a - b) for a, b in zip(rgb, target)) <= 10 for target in expected))
        assert matches >= interior.width * interior.height * 0.015, f"{scene} {mode} lacks the Material You palette"
        captures[scene] = interior
        print(f"{scene} {mode}: {matches} sampled Material You pixels")
    for first, second in [("home", "settings"), ("library", "playlist"), ("player", "lyrics")]:
        difference = ImageChops.difference(captures[first], captures[second])
        assert difference.getbbox(), f"{first} and {second} show the same viewport in {mode} mode"
