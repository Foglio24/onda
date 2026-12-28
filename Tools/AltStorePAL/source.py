#!/usr/bin/env python3
"""Writes the source AltStore PAL reads, from a notarized package (ADP) downloaded from AltStore's API:

    python3 Tools/AltStorePAL/source.py ADP_FOLDER --info Info.plist --entitlements FILE.entitlements \\
        --marketplace-id 1234567890 --release pal-v1.55.4 --date 2026-12-28 --notes notes.txt

It publishes nothing. It prints the files to attach to that GitHub release and writes altstore-pal-source.json.

GitHub's releases have no folders, so each file of the package is given its own address (`assetURLs`). The files
are never touched: Apple signs the package, and a changed byte, even in how manifest.json is spaced, breaks it.
The source is a file of its own, apart from AltStore Classic's: the two apps differ (no downloads here).
"""

import argparse
import datetime
import json
import plistlib
import re
import sys
from pathlib import Path

BUNDLE = "com.onda.player"
RAW = "https://raw.githubusercontent.com/Foglio24/onda/main"
RELEASES = "https://github.com/Foglio24/onda/releases/download"
ABOUT = (
    "Seaglass is an independent music player for iPhone and iPad using the YouTube Music catalogue, with background "
    "playback, a personal library, synced lyrics and AutoMix (beta).\n\nThis version streams only: it doesn't save "
    "songs on the device. Requires iOS or iPadOS 26 or later. Seaglass is an unofficial independent project, not "
    "affiliated with Google, YouTube, Spotify or Apple."
)


def package_files(folder):
    """The package's files by the name AltStore looks them up with (without the extension)."""
    files = {}
    for path in sorted(p for p in Path(folder).rglob("*") if p.is_file() and not p.name.startswith(".")):
        # GitHub renames an attachment with other characters in its name, and its address would be wrong.
        if not re.fullmatch(r"[A-Za-z0-9._-]+", path.name):
            raise ValueError(f"GitHub would rename this file: {path.name}")
        key = path.stem if path.suffix else path.name
        if key in files:
            raise ValueError(f"Two files of the package are called {key}")
        files[key] = path
    for needed in ("manifest", "signature"):
        if needed not in files:
            raise ValueError(f"The package has no {needed}: is this the whole folder?")
    json.loads(files["manifest"].read_bytes())
    if not any(path.suffix == ".ipa" for path in files.values()):
        raise ValueError("The package has no .ipa")
    return files


def build(files, info, entitlements, marketplace_id, release, date, notes, old=None):
    if info.get("CFBundleIdentifier") != BUNDLE:
        raise ValueError("This isn't Seaglass's Info.plist")
    if info.get("SeaglassDistribution") != "testflight":
        raise ValueError("Only Apple's version goes to AltStore PAL, not the whole app (Seaglass/Services/Distribution.swift)")
    if not re.fullmatch(r"[0-9]+", marketplace_id):
        raise ValueError("The marketplace ID is the app's numeric Apple ID (App Store Connect, App Information)")
    if not re.fullmatch(r"pal-v[0-9.]+", release):
        raise ValueError("The release is called pal-vX.Y.Z: a v alone is the whole app's, the repository's Latest")
    address = {key: f"{RELEASES}/{release}/{path.name}" for key, path in files.items()}
    version = {
        "version": info["CFBundleShortVersionString"],
        "buildVersion": info["CFBundleVersion"],
        "date": date,
        "localizedDescription": notes.strip(),
        "downloadURL": address["manifest"],
        "assetURLs": address,
        "size": max(path.stat().st_size for path in files.values() if path.suffix == ".ipa"),
        "minOSVersion": info["MinimumOSVersion"],
    }
    # AltStore takes the first version that fits: the newest goes first, and the same build is only listed once.
    earlier = [v for app in (old or {}).get("apps", []) for v in app["versions"]
               if (v["version"], v["buildVersion"]) != (version["version"], version["buildVersion"])]
    icon = f"{RAW}/Seaglass/Assets.xcassets/AppIcon.appiconset/AppIcon.png"
    return {
        "name": "Seaglass",
        "subtitle": "Your music, your rhythm",
        "iconURL": icon,
        "headerURL": f"{RAW}/docs/images/seaglass-banner.jpg",
        "website": "https://github.com/Foglio24/onda",
        "tintColor": "#EC3F8E",
        "apps": [{
            "name": "Seaglass",
            "bundleIdentifier": BUNDLE,
            "marketplaceID": marketplace_id,
            "developerName": "Foglio24",
            "subtitle": "Music, AutoMix (beta) and synced lyrics",
            "localizedDescription": ABOUT,
            "iconURL": icon,
            "tintColor": "#EC3F8E",
            "category": "entertainment",
            "screenshots": [f"{RAW}/docs/screenshots/{name}.jpg" for name in ("player", "home", "mix", "search")],
            "versions": [version] + earlier,
            # AltStore refuses an app that asks for something not listed here.
            "appPermissions": {
                "entitlements": sorted(entitlements),
                "privacy": {key: text for key, text in sorted(info.items())
                            if key.startswith("NS") and key.endswith("UsageDescription")},
            },
        }],
        "news": [],
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("package")
    parser.add_argument("--info", required=True)
    parser.add_argument("--entitlements", required=True)
    parser.add_argument("--marketplace-id", required=True)
    parser.add_argument("--release", required=True)
    parser.add_argument("--notes", required=True)
    parser.add_argument("--date", default=datetime.date.today().isoformat())
    parser.add_argument("--output", default="altstore-pal-source.json")
    options = parser.parse_args()
    output = Path(options.output)
    try:
        files = package_files(options.package)
        source = build(files, plistlib.loads(Path(options.info).read_bytes()),
                       plistlib.loads(Path(options.entitlements).read_bytes()), options.marketplace_id, options.release,
                       options.date, Path(options.notes).read_text(encoding="utf-8"),
                       json.loads(output.read_text()) if output.exists() else None)
    except (ValueError, KeyError) as error:
        sys.exit(f"::error::{error}")
    output.write_text(json.dumps(source, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Attach these to the release {options.release}, which must not be Latest:")
    for path in files.values():
        print(f"  {path}")


if __name__ == "__main__":
    main()
