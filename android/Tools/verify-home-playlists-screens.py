import csv
import io
from pathlib import Path
import subprocess
import sys

from PIL import Image


def extract_lines(image_path):
    result = subprocess.run(
        ["tesseract", str(image_path), "stdout", "--psm", "11", "-l", "eng", "tsv"],
        check=True, text=True, capture_output=True,
    )
    lines = {}
    for word in csv.DictReader(io.StringIO(result.stdout), delimiter="\t"):
        if word["level"] == "5" and word["text"].strip():
            key = tuple(word[field] for field in ("block_num", "par_num", "line_num"))
            lines.setdefault(key, []).append(word)
    return {
        " ".join(word["text"] for word in words).casefold(): (
            min(int(word["left"]) for word in words),
            min(int(word["top"]) for word in words),
        )
        for words in lines.values()
    }


def cover_center(image_path, title):
    image = Image.open(image_path).convert("RGB")
    pixels = image.load()
    colors = ((49, 95, 88), (224, 170, 119))
    color_points = [[] for _ in colors]
    left, top = title
    for y in range(max(0, top - 400), top - 10, 3):
        for x in range(left, min(image.width, left + 385), 3):
            pixel = pixels[x, y]
            for color, points in zip(colors, color_points):
                if all(abs(actual - expected) <= 35 for actual, expected in zip(pixel, color)):
                    points.append((x, y))
    assert min(len(points) for points in color_points) > 500, [len(points) for points in color_points]
    points = [point for color in color_points for point in color]
    return tuple((min(axis) + max(axis)) // 2 for axis in zip(*points))


def main():
    kind, path = sys.argv[1:]
    image_path = Path(path)
    lines = extract_lines(image_path)
    image_path.with_suffix(".ocr.txt").write_text("\n".join(lines) + "\n")
    if kind == "playlist":
        assert "le tue playlist" not in lines, lines
        assert {"seconda sessione", "brezza di prova"} <= lines.keys(), lines
        return

    required = {"le tue playlist", "prima sessione", "seconda sessione"}
    assert required <= lines.keys(), lines
    heading, first, second = (lines[text] for text in ("le tue playlist", "prima sessione", "seconda sessione"))
    assert heading[1] < first[1] and first[0] < second[0], lines
    following = {
        "preferiti", "brani che ti piacciono", "accesso rapido", "il tuo mix di oggi",
        "mood", "scelti per te", "ascoltati di recente", "recenti", "concentrazione",
    } & lines.keys()
    assert following and all(lines[label][1] > heading[1] for label in following), lines
    print(*cover_center(image_path, second))


if __name__ == "__main__":
    main()
