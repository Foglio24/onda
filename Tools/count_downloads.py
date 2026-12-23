#!/usr/bin/env python3
"""Build a Shields endpoint badge from paginated GitHub release API responses.

It counts every download of the app itself, whatever the platform: the iPhone and iPad IPA
(Onda.ipa, Seaglass.ipa), the Mac app (Seaglass-mac.zip), the Windows installer (Seaglass-Setup.exe) and the Android APKs
(Seaglass-x.y.z.apk, Seaglass-x.y.z-32bit.apk). Debug symbols and other files are left out.

With a second file it also keeps the history there: the total of each day, by platform, and the
downloads of the latest releases. The developer's dashboard draws it (server/account).
"""

import json
import sys
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

APP_EXTENSIONS = (".ipa", ".apk", "-mac.zip", "seaglass-setup.exe")
# App downloads of the iPhone/Mac releases v1.0.0 to v1.29.1, deleted on 2026-11-10 (they unlocked
# Seaglass Premium's features for free), counted from the deleting workflow's log.
ARCHIVED_DOWNLOADS = 170
PLATFORMS = {".ipa": "iphone", "-mac.zip": "mac", ".apk": "android", "seaglass-setup.exe": "windows"}
HISTORY_DAYS = 800
HISTORY_RELEASES = 30


def is_app(name):
    return name.lower().endswith(APP_EXTENSIONS)


def platform_of(name):
    return next(platform for ending, platform in PLATFORMS.items() if name.lower().endswith(ending))


def app_assets(pages):
    """Each published app file: its release, its platform and its downloads."""
    if not isinstance(pages, list):
        raise ValueError("Expected a list of GitHub API pages")
    found = []
    for page in pages:
        if not isinstance(page, list):
            raise ValueError("Each GitHub API page must contain a list of releases")
        for release in page:
            if not isinstance(release, dict) or not isinstance(release.get("draft"), bool):
                raise ValueError("Invalid release: missing draft status")
            if release["draft"]:
                continue
            assets = release.get("assets")
            if not isinstance(assets, list):
                raise ValueError("Invalid release: missing assets")
            for asset in assets:
                if not isinstance(asset, dict) or not isinstance(asset.get("name"), str):
                    raise ValueError("Invalid release asset")
                if is_app(asset["name"]):
                    downloads = asset.get("download_count")
                    if isinstance(downloads, bool) or not isinstance(downloads, int) or downloads < 0:
                        raise ValueError("Invalid download count")
                    found.append((release, platform_of(asset["name"]), downloads))
    return found


def count_downloads(pages):
    return ARCHIVED_DOWNLOADS + sum(downloads for _, _, downloads in app_assets(pages))


def start():
    """The totals of the days before the history was kept, from the badge's own past values."""
    return json.loads(Path(__file__).with_name("download_history_start.json").read_text(encoding="utf-8"))


def history(pages, previous, day):
    """The history with `day`'s totals so far, in place of an earlier count of the same day."""
    platforms = dict.fromkeys(PLATFORMS.values(), 0)
    releases = {}
    for release, platform, downloads in app_assets(pages):
        platforms[platform] += downloads
        published = (release.get("published_at") or "")[:10]
        version = str(release.get("tag_name", "")).rpartition("v")[2]
        if published:
            row = releases.setdefault((version, platform), {"platform": platform, "version": version, "day": published, "downloads": 0})
            row["downloads"] += downloads
    days = [row for row in (previous or {}).get("days", []) if row["day"] < day]
    days.append({"day": day, "total": count_downloads(pages), "platforms": platforms})
    newest = sorted(releases.values(), key=lambda row: row["day"], reverse=True)
    return {"days": days[-HISTORY_DAYS:], "releases": newest[:HISTORY_RELEASES]}


def badge(pages):
    return {
        "schemaVersion": 1,
        "label": "download totali",
        "message": str(count_downloads(pages)),
        "color": "df3b8a",
    }


def main():
    if len(sys.argv) not in (2, 3):
        raise SystemExit("Usage: count_downloads.py RELEASE_PAGES_JSON [HISTORY_JSON]")
    with open(sys.argv[1], encoding="utf-8") as file:
        pages = json.load(file)
    if len(sys.argv) == 3:
        path = Path(sys.argv[2])
        previous = json.loads(path.read_text(encoding="utf-8")) if path.exists() else start()
        # Italy's day, as the dashboard's.
        today = datetime.now(ZoneInfo("Europe/Rome")).date().isoformat()
        path.write_text(json.dumps(history(pages, previous, today), indent=1) + "\n", encoding="utf-8")
    print(json.dumps(badge(pages), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
