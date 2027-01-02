"""Writes a release's notes from CHANGELOG.md, for the GitHub release the app's updater shows.

Usage: release_notes.py <CHANGELOG.md> <version> [previous released version]
       release_notes.py <CHANGELOG.md> <version> --testflight --build <build number> [--internal-only]

The notes are the version's section; when versions between it and the previous release were never
released, their sections follow it, each under its own heading, so the update sheet lists
everything new since the version people have. Then the install line.
"""

import argparse
import re
import sys

HEADER = re.compile(r"^## (\d+(?:\.\d+)*)\b.*$", re.MULTILINE)
TESTFLIGHT_NOTICE = (
    "**TestFlight only.** Install this build exclusively through Apple's TestFlight app. "
    "Do not sideload it from GitHub or install it through AltStore."
)


def sections(changelog):
    """(version, heading line, body) for each "## x.y.z" section, newest first."""
    matches = list(HEADER.finditer(changelog))
    result = []
    for index, match in enumerate(matches):
        end = matches[index + 1].start() if index + 1 < len(matches) else len(changelog)
        result.append((match.group(1), match.group(0), changelog[match.end():end].strip()))
    return result


def notes(changelog, version, previous):
    found = sections(changelog)
    versions = [v for v, _, _ in found]
    if version not in versions:
        raise SystemExit(f"no section for {version} in the changelog")
    start = versions.index(version)
    if found[start][2].startswith(TESTFLIGHT_NOTICE):
        raise SystemExit(f"{version} is reserved for TestFlight")
    end = versions.index(previous) if previous in versions and versions.index(previous) > start else start + 1
    chosen = found[start:end]
    if len(chosen) == 1:
        text = chosen[0][2]
    else:
        text = "\n\n".join(f"{heading}\n\n{body}" for _, heading, body in chosen)
    return text + (
        "\n\n**Install:** on iPhone and iPad, download `Seaglass.ipa` below and sideload it as usual. "
        "On a Mac with Apple silicon (macOS 26 or later), download `Seaglass-mac.zip`, open it and drag "
        "Seaglass to Applications; the first time, allow it in System Settings › Privacy & Security "
        "(“Open Anyway”).\n"
    )


def testflight_notes(changelog, version, build, internal_only=False):
    if internal_only:
        heading = "TestFlight internal build"
        notice = "**Internal testing only.** This build is distributed to internal testers through TestFlight."
    else:
        heading = "TestFlight build"
        notice = TESTFLIGHT_NOTICE
    for candidate, _, body in sections(changelog):
        if candidate == version:
            details = body.removeprefix(TESTFLIGHT_NOTICE).lstrip()
            return f"## Seaglass {version} · {heading} {build}\n\n{notice}\n\n{details}\n"
    raise SystemExit(f"no section for {version} in the changelog")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("changelog")
    parser.add_argument("version")
    parser.add_argument("previous", nargs="?", default="")
    parser.add_argument("--testflight", action="store_true")
    parser.add_argument("--build")
    parser.add_argument("--internal-only", action="store_true")
    args = parser.parse_args()
    if args.testflight and not args.build:
        parser.error("--testflight needs --build")
    with open(args.changelog, encoding="utf-8") as file:
        changelog = file.read()
    if args.testflight:
        sys.stdout.write(testflight_notes(changelog, args.version, args.build, args.internal_only))
    else:
        sys.stdout.write(notes(changelog, args.version, args.previous))
