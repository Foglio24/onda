"""Writes a release's description file (Seaglass-release.json), uploaded with the release.

Usage: release_manifest.py <tag> <release-notes.md> <file>...

The app's updater reads it from the latest release's downloads instead of GitHub's API, whose limit
(60 requests an hour for each network's address) networks shared by many people reach. It holds the
tag, the notes the update sheet shows, and each file's name, size and SHA-256 ("sha256:…", as the API
gives it), which the Mac checks its download against.
"""

import hashlib
import json
import os
import re
import sys


def describe(path):
    digest = hashlib.sha256()
    with open(path, "rb") as file:
        for chunk in iter(lambda: file.read(1 << 20), b""):
            digest.update(chunk)
    return {"name": os.path.basename(path), "size": os.path.getsize(path), "digest": "sha256:" + digest.hexdigest()}


def main():
    if len(sys.argv) < 4:
        raise SystemExit(__doc__)
    tag, notes_path, files = sys.argv[1], sys.argv[2], sys.argv[3:]
    if not re.fullmatch(r"v\d+(\.\d+){0,3}", tag):
        raise SystemExit(f"not a version tag: {tag}")
    with open(notes_path, encoding="utf-8") as file:
        notes = file.read()
    manifest = {"tag": tag, "notes": notes, "assets": [describe(path) for path in files]}
    json.dump(manifest, sys.stdout, ensure_ascii=False, indent=2)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
