"""Require a single wide area of the fixture's cover pixels near the top of each Home."""
from pathlib import Path
import sys

from PIL import Image

directory = Path(sys.argv[1])
expected = (217, 20, 143)
for theme in ("seaglass", "classic", "onda"):
    with Image.open(directory / f"{theme}.png") as screenshot:
        screenshot = screenshot.convert("RGB")
        width, height = screenshot.size
        top_left = screenshot.crop((0, height // 10, width // 2, height // 2)).resize((100, 160))
    matches = sum(max(abs(channel - reference) for channel, reference in zip(rgb, expected)) <= 9
                  for rgb in top_left.getdata())
    assert matches >= 1200, f"{theme}: saved cover pixels missing ({matches})"
    print(f"{theme}: {matches} sampled saved cover pixels")
