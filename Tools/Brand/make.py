"""Draws Seaglass's logo and writes every copy of it: the app icons (iPhone, iPad, Mac, Android and,
on the windows branch, Windows), the website's and the account page's icons, and the banners.

    python3 Tools/Brand/make.py

Run it from the repository root. It needs Pillow, Node with Playwright (a global one, or the
website's after `npm ci` in site/) and, for the banners' lettering, the Inter font.

The logo is a dark music note whose flag is a wave, cut out of a round badge in Seaglass's colours
(coral, pink, violet) on near-black: one flat shape that reads as music at any size, down to a
16-pixel favicon. Every copy is drawn from BADGE and NOTE below, so a change there changes them all.
"""

import io
import json
import math
import os
import subprocess
import sys
import tempfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))

# Colours: the near-black of the icon's background and of the note, and the badge's gradient
# (the app's accent, #ff4f99, in the middle).
INK = "#121212"
GRADIENT = [(0.0, "#ff8a5c"), (0.5, "#ff4f99"), (1.0, "#9a5cf0")]

# Everything is drawn on a 1024 grid, the size of the iPhone icon.
BADGE = (512.0, 512.0, 360.0)  # centre x, centre y, radius


def _place(x, y):
    """The note was drawn at its own size; this scales it by 8% and centres it in the badge."""
    return (1.08 * (x - 534) + 512, 1.08 * (y - 512) + 512)


NOTE = {
    # The head: an ellipse tilted as in printed music.
    "head": {"centre": _place(450, 640), "rx": 1.08 * 114, "ry": 1.08 * 86, "angle": -24.0},
    # The stem and the wave of the flag, one stroke: it leaves the head at the head's rightmost
    # point, so the two meet without a step.
    "stroke": {"points": [_place(523, 621), _place(523, 330), _place(589, 290), _place(629, 412), _place(703, 382)],
               "width": 1.08 * 74},
    # The flag's round end.
    "tip": {"centre": _place(703, 382), "r": 1.08 * 37},
}


def _number(value):
    text = f"{value:.2f}".rstrip("0").rstrip(".")
    return "0" if text == "-0" else text


def note_paths(scale=1.0, dx=0.0, dy=0.0):
    """The note's parts as path data (head, tip, stroke) and the stroke's width, scaled by `scale`
    and then moved by (dx, dy). SVG and Android's VectorDrawable read the same path data."""
    def point(p):
        return f"{_number(p[0] * scale + dx)},{_number(p[1] * scale + dy)}"

    head = NOTE["head"]
    angle = math.radians(head["angle"])
    cx, cy = head["centre"]
    ex, ey = head["rx"] * math.cos(angle), head["rx"] * math.sin(angle)
    start, end = (cx + ex, cy + ey), (cx - ex, cy - ey)
    radii = f"{_number(head['rx'] * scale)},{_number(head['ry'] * scale)} {_number(head['angle'])}"
    # VectorDrawable has no ellipse, so the head is two half-ellipse arcs.
    head_path = f"M{point(start)} A{radii} 1,1 {point(end)} A{radii} 1,1 {point(start)} Z"

    tip = NOTE["tip"]
    (tx, ty), r = tip["centre"], tip["r"]
    left, right = (tx - r, ty), (tx + r, ty)
    arc = f"{_number(r * scale)},{_number(r * scale)} 0"
    tip_path = f"M{point(left)} A{arc} 1,1 {point(right)} A{arc} 1,1 {point(left)} Z"

    p = NOTE["stroke"]["points"]
    stroke_path = f"M{point(p[0])} L{point(p[1])} C{point(p[2])} {point(p[3])} {point(p[4])}"
    return head_path, tip_path, stroke_path, NOTE["stroke"]["width"] * scale


def note_bounds():
    """The note's bounding box on the 1024 grid (left, top, right, bottom), measured by tracing it."""
    xs, ys = [], []
    head = NOTE["head"]
    angle = math.radians(head["angle"])
    for i in range(720):
        t = 2 * math.pi * i / 720
        x, y = head["rx"] * math.cos(t), head["ry"] * math.sin(t)
        xs.append(head["centre"][0] + x * math.cos(angle) - y * math.sin(angle))
        ys.append(head["centre"][1] + x * math.sin(angle) + y * math.cos(angle))
    (tx, ty), r = NOTE["tip"]["centre"], NOTE["tip"]["r"]
    xs += [tx - r, tx + r]
    ys += [ty - r, ty + r]
    p = NOTE["stroke"]["points"]
    half = NOTE["stroke"]["width"] / 2
    line = [p[0], p[1]]
    for i in range(101):
        t = i / 100
        line.append(tuple((1 - t) ** 3 * p[1][k] + 3 * (1 - t) ** 2 * t * p[2][k] + 3 * (1 - t) * t * t * p[3][k] + t ** 3 * p[4][k]
                          for k in range(2)))
    # A square around each point of the stroke: a little wider than the stroke on its diagonals,
    # which only leaves the fitted note a hair smaller.
    for x, y in line:
        xs += [x - half, x + half]
        ys += [y - half, y + half]
    return min(xs), min(ys), max(xs), max(ys)


def note_svg(colour):
    head, tip, stroke, width = note_paths()
    return (f'<path d="{head}" fill="{colour}"/><path d="{tip}" fill="{colour}"/>'
            f'<path d="{stroke}" fill="none" stroke="{colour}" stroke-width="{_number(width)}" stroke-linejoin="round"/>')


def logo_svg(view, background=None):
    """The badge with the note, as SVG. `view` is the part of the 1024 grid to show (x, y, size);
    `background` fills it, or None leaves it transparent."""
    x, y, size = view
    cx, cy, r = BADGE
    stops = "".join(f'<stop offset="{offset}" stop-color="{colour}"/>' for offset, colour in GRADIENT)
    # The gradient runs from the badge's upper left to its lower right.
    gradient = (f'<linearGradient id="seaglass" gradientUnits="userSpaceOnUse" x1="{_number(cx - 0.70 * r)}" '
                f'y1="{_number(cy - 0.80 * r)}" x2="{_number(cx + 0.70 * r)}" y2="{_number(cy + 0.90 * r)}">{stops}</linearGradient>')
    fill = f'<rect x="{_number(x)}" y="{_number(y)}" width="{_number(size)}" height="{_number(size)}" fill="{background}"/>' if background else ""
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{_number(x)} {_number(y)} {_number(size)} {_number(size)}">'
            f'<defs>{gradient}</defs>{fill}'
            f'<circle cx="{_number(cx)}" cy="{_number(cy)}" r="{_number(r)}" fill="url(#seaglass)"/>{note_svg(INK)}</svg>')


# The views used below.
FULL = (0, 0, 1024)                              # the iPhone icon: the badge on near-black
BADGE_ONLY = (BADGE[0] - BADGE[2], BADGE[1] - BADGE[2], 2 * BADGE[2])
# Android shows 72 of an adaptive icon's 108 dp, and the badge takes the same share of that as of
# the iPhone icon (720 of 1024): so 1536 units of the grid span the 108 dp.
ANDROID = (-256, -256, 1536)


def page(svg, style=""):
    return (f'<!doctype html><html><head><meta charset="utf-8"><style>html,body{{margin:0;width:100%;height:100%;'
            f'overflow:hidden}}svg{{display:block;width:100%;height:100%}}{style}</style></head><body>{svg}</body></html>')


def banner(width, height):
    """A wide banner: the badge, the name and the line under it, on near-black with a soft glow."""
    # The badge, the gap and the name take about 200 units across: a narrower banner scales them by
    # its width so they keep a margin.
    unit = min(height / 100, width / 270)
    badge = logo_svg(BADGE_ONLY)
    style = f"""
      body {{ background: {INK}; font-family: "Inter Display", Inter, system-ui, sans-serif; color: #fff;
              display: flex; align-items: center; justify-content: center; position: relative; }}
      .glow {{ position: absolute; inset: 0; background:
               radial-gradient(circle at 24% 50%, rgba(255, 79, 153, 0.30), transparent {34 * height / width:.1f}%),
               radial-gradient(circle at 80% 15%, rgba(154, 92, 240, 0.22), transparent 38%),
               radial-gradient(circle at 70% 95%, rgba(255, 138, 92, 0.14), transparent 34%); }}
      .row {{ position: relative; display: flex; align-items: center; gap: {9 * unit:.1f}px; }}
      .badge {{ width: {62 * unit:.1f}px; height: {62 * unit:.1f}px; filter: drop-shadow(0 {2 * unit:.1f}px {7 * unit:.1f}px rgba(255, 79, 153, 0.45)); }}
      .badge svg {{ width: 100%; height: 100%; }}
      h1 {{ margin: 0; font-weight: 800; font-size: {29 * unit:.1f}px; letter-spacing: -0.02em; line-height: 1; }}
      p {{ margin: {3.4 * unit:.1f}px 0 0; font-weight: 500; font-size: {8.2 * unit:.1f}px; color: rgba(255, 255, 255, 0.72);
           letter-spacing: 0.01em; }}
    """
    body = f'<div class="glow"></div><div class="row"><div class="badge">{badge}</div><div><h1>Seaglass</h1><p>Your music, in motion</p></div></div>'
    return (f'<!doctype html><html><head><meta charset="utf-8"><style>html,body{{margin:0;width:100%;height:100%;overflow:hidden}}'
            f'{style}</style></head><body>{body}</body></html>')


def vector(viewport, paths, comment):
    """An Android VectorDrawable of the note in white (the system tints it)."""
    head, tip, stroke, width = paths
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {comment} Made by Tools/Brand/make.py: change it there. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{viewport}dp" android:height="{viewport}dp" android:viewportWidth="{viewport}" android:viewportHeight="{viewport}">
    <path android:fillColor="#FFFFFFFF" android:pathData="{head}" />
    <path android:fillColor="#FFFFFFFF" android:pathData="{tip}" />
    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="{_number(width)}" android:strokeLineJoin="round"
        android:pathData="{stroke}" />
</vector>
"""


def fitted_note(viewport, height):
    """The note's paths scaled to `height` and centred in a square `viewport`."""
    left, top, right, bottom = note_bounds()
    scale = height / (bottom - top)
    return note_paths(scale, viewport / 2 - scale * (left + right) / 2, viewport / 2 - scale * (top + bottom) / 2)


def render(jobs):
    """Draws each (html, width, height, transparent) with Chromium; returns the images."""
    with tempfile.TemporaryDirectory() as folder:
        listed = []
        for index, (html, width, height, transparent) in enumerate(jobs):
            listed.append({"html": html, "width": width, "height": height, "transparent": transparent,
                           "out": os.path.join(folder, f"{index}.png")})
        with open(os.path.join(folder, "jobs.json"), "w") as file:
            json.dump(listed, file)
        environment = dict(os.environ)
        try:
            root = subprocess.run(["npm", "root", "-g"], capture_output=True, text=True, check=True).stdout.strip()
            environment["NODE_PATH"] = os.pathsep.join(filter(None, [environment.get("NODE_PATH"), root]))
        except (OSError, subprocess.CalledProcessError):
            pass
        subprocess.run(["node", os.path.join(HERE, "render.cjs"), os.path.join(folder, "jobs.json")], check=True, env=environment)
        images = []
        for job in listed:
            with Image.open(job["out"]) as image:
                image.load()
                images.append(image.copy())
        return images


def save(image, path, **options):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    image.save(path, **options)
    print("wrote", path)


def write(path, text):
    with open(path, "w") as file:
        file.write(text)
    print("wrote", path)


def main():
    if not os.path.isdir("Seaglass"):
        sys.exit("Run this from the repository root.")

    android_sizes = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
    jobs = {
        "icon": (page(logo_svg(FULL, INK)), 1024, 1024, False),
        "badge": (page(logo_svg(BADGE_ONLY)), 1024, 1024, True),
        "android": (page(logo_svg(ANDROID)), 432, 432, True),
        "banner": (banner(2048, 768), 2048, 768, False),
        "social": (banner(1200, 630), 1200, 630, False),
        "github": (banner(1280, 640), 1280, 640, False),
    }
    for name, size in android_sizes.items():
        jobs[f"android-{name}"] = (page(logo_svg(ANDROID)), size, size, True)
    names = list(jobs)
    images = dict(zip(names, render([jobs[name] for name in names])))

    def badge(size):
        return images["badge"].resize((size, size), Image.LANCZOS)

    # The vectors the other files are cut from, for anyone who needs the logo.
    write(os.path.join(HERE, "icon.svg"), logo_svg(FULL, INK) + "\n")
    write(os.path.join(HERE, "badge.svg"), logo_svg(BADGE_ONLY) + "\n")

    # iPhone, iPad and Mac. The icon must be an RGB PNG (Tools/check_images.py); the Mac sizes are
    # made from it by make_mac_icon.py.
    save(images["icon"].convert("RGB"), "Seaglass/Assets.xcassets/AppIcon.appiconset/AppIcon.png", optimize=True)
    subprocess.run([sys.executable, "Tools/make_mac_icon.py"], check=True)
    print("wrote the Mac icons")
    # In the app: the account's welcome screen.
    save(badge(360), "Seaglass/Assets.xcassets/Logo.imageset/Logo.png", optimize=True)

    # Android: the badge as the adaptive icon's foreground (over icon_background, the same
    # near-black), the note alone for themed icons, and the note for the playback notification.
    res = "android/app/src/main/res"
    for name in android_sizes:
        save(images[f"android-{name}"], f"{res}/mipmap-{name}/ic_launcher_foreground.png", optimize=True)
    write(f"{res}/drawable/ic_launcher_monochrome.xml",
          vector(108, fitted_note(108, 46), "The note alone, for Android's themed icons."))
    write(f"{res}/drawable/ic_notification.xml",
          vector(24, fitted_note(24, 20), "The note, for the playback notification's small icon."))

    # The website.
    save(badge(64), "site/assets/favicon.png", optimize=True)
    save(images["icon"].convert("RGB").resize((180, 180), Image.LANCZOS), "site/assets/apple-touch-icon.png", optimize=True)
    save(badge(256), "site/assets/icon-256.webp", quality=92, method=6)
    save(badge(600), "site/assets/note.webp", quality=90, method=6)
    save(images["social"].convert("RGB"), "site/assets/social.jpg", quality=88, optimize=True, progressive=True)

    # The account page.
    save(badge(64), "server/account/public/favicon.png", optimize=True)
    save(badge(128), "server/account/public/logo.png", optimize=True)

    # The README's banner (also AltStore's header) and GitHub's social preview, which is uploaded by
    # hand in the repository's settings.
    save(images["banner"].convert("RGB"), "docs/images/seaglass-banner.jpg", quality=88, optimize=True, progressive=True)
    save(images["github"].convert("RGB"), "docs/images/social-preview.jpg", quality=90, optimize=True, progressive=True)

    # Windows (on the windows branch only): the badge on transparency, as Windows shows app icons.
    windows = "windows/app/src/main/resources"
    if os.path.isdir(windows):
        save(badge(256), f"{windows}/icon.png", optimize=True)
        save(badge(32), f"{windows}/tray.png", optimize=True)
        sizes = [16, 20, 24, 32, 40, 48, 64, 128, 256]
        save(badge(256), f"{windows}/icon.ico", sizes=[(s, s) for s in sizes])


if __name__ == "__main__":
    main()
