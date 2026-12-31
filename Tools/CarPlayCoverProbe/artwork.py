"""Seed one generated playlist cover and test for it in CarPlay's external viewport."""

import json
from pathlib import Path
import sys
import time

from PIL import Image, ImageChops


COLOUR = (174, 245, 34)
PLAYLIST_ID = "DDC86B66-D77C-4D7B-8ADA-69596310145D"


def seed(data):
    support = Path(data) / "Library" / "Application Support" / "Onda"
    covers = support / "Covers"
    covers.mkdir(parents=True, exist_ok=True)
    name = "cover-probe.jpg"
    Image.new("RGB", (192, 192), COLOUR).save(covers / name, quality=98, subsampling=0)
    playlist = {
        "id": PLAYLIST_ID,
        "name": "Generated Cover Probe",
        "createdAt": time.time() - 978307200,
        "coverFile": name,
        "tracks": [{"id": "DemoCover01", "videoId": "DemoCover01",
                    "title": "Generated fixture", "artist": "Seaglass", "primaryArtist": "Seaglass"}],
    }
    (support / "playlists.json").write_text(json.dumps([playlist]))
    (support / "liked.json").write_text(json.dumps(playlist["tracks"]))


def marker(image):
    red, green, blue = image.convert("RGB").split()
    maps = [channel.point(lambda value: 255 if abs(value - expected) <= 38 else 0)
            for channel, expected in zip((red, green, blue), COLOUR)]
    return ImageChops.multiply(ImageChops.multiply(*maps[:2]), maps[2])


def check(before_path, after_path, crop_path):
    with Image.open(before_path) as before, Image.open(after_path) as after:
        width, height = after.size
        if before.size != after.size or width <= height or width < 500 or height < 250:
            raise SystemExit(f"Unexpected external viewport: {before.size} then {after.size}")
        viewport = (int(width * 0.10), int(height * 0.08), int(width * 0.98), int(height * 0.56))
        before_view, after_view = (image.crop(viewport) for image in (before, after))
        before_marker, after_marker = (marker(image) for image in (before_view, after_view))
        before_count, after_count = (image.histogram()[255] for image in (before_marker, after_marker))
        bbox = after_marker.getbbox()
        print(f"CarPlay viewport {after.size}, marker pixels {before_count} → {after_count}, bbox {bbox}")
        after_view.save(crop_path)
        if before_count > 80 or after_count < 150 or bbox is None:
            raise SystemExit("Generated playlist-cover color is absent or not unique to the car app")
        span_x, span_y = bbox[2] - bbox[0], bbox[3] - bbox[1]
        if min(span_x, span_y) < 10 or after_count / (span_x * span_y) < 0.38:
            raise SystemExit("Matching pixels do not form a filled cover-sized patch")
        if bbox[2] > width * 0.35:
            raise SystemExit("The saved playlist does not occupy the first card before Liked Songs")
        print("PASS: the saved cover rendered on the first CarPlay Home card")


if __name__ == "__main__":
    if sys.argv[1] == "seed":
        seed(sys.argv[2])
    else:
        check(*sys.argv[2:])
