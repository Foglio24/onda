#!/usr/bin/env python3
"""Checks source.py on a made-up package: python3 Tools/AltStorePAL/test_source.py"""

import tempfile
from pathlib import Path

from source import build, package_files

INFO = {"CFBundleIdentifier": "com.onda.player", "CFBundleShortVersionString": "1.55.4", "CFBundleVersion": "145.1.1",
        "MinimumOSVersion": "26.0", "SeaglassDistribution": "testflight", "NSMicrophoneUsageDescription": "To recognize songs"}


def refused(call):
    try:
        call()
    except ValueError:
        return True
    return False


def make(files, info=INFO, marketplace="123", release="pal-v1.55.4", old=None):
    return build(files, info, {"b": True, "a": True}, marketplace, release, "2026-12-28", "New\n", old)


with tempfile.TemporaryDirectory() as folder:
    root = Path(folder)
    assert refused(lambda: package_files(root)), "an empty folder is refused"
    (root / "variant").mkdir()
    manifest = b'{ "spaced":   "as Apple did" }'
    (root / "manifest.json").write_bytes(manifest)
    (root / "signature").write_bytes(b"s")
    assert refused(lambda: package_files(root)), "a package without the app is refused"
    (root / "variant" / "aa-1.ipa").write_bytes(b"12345")
    (root / "variant" / "bb-2.ipa").write_bytes(b"123")
    files = package_files(root)
    source = make(files)
    app = source["apps"][0]
    version = app["versions"][0]
    base = "https://github.com/Foglio24/onda/releases/download/pal-v1.55.4/"
    assert version["downloadURL"] == base + "manifest.json"
    assert version["assetURLs"] == {"manifest": base + "manifest.json", "signature": base + "signature",
                                    "aa-1": base + "aa-1.ipa", "bb-2": base + "bb-2.ipa"}
    assert version["size"] == 5 and version["buildVersion"] == "145.1.1"
    assert app["appPermissions"] == {"entitlements": ["a", "b"],
                                     "privacy": {"NSMicrophoneUsageDescription": "To recognize songs"}}
    assert (root / "manifest.json").read_bytes() == manifest, "Apple's manifest is left as it was"
    newer = make(files, {**INFO, "CFBundleShortVersionString": "1.55.5"}, release="pal-v1.55.5", old=source)
    assert [v["version"] for v in newer["apps"][0]["versions"]] == ["1.55.5", "1.55.4"], "the newest is first"
    assert len(make(files, old=source)["apps"][0]["versions"]) == 1, "the same build isn't listed twice"
    assert refused(lambda: make(files, {**INFO, "SeaglassDistribution": "github"})), "the whole app is refused"
    assert refused(lambda: make(files, release="v1.55.4")), "the whole app's release name is refused"
    assert refused(lambda: make(files, marketplace="com.onda.player")), "a marketplace ID that isn't a number is refused"
    (root / "variant" / "signature.ipa").write_bytes(b"1")
    assert refused(lambda: package_files(root)), "two files with one name are refused"
print("The AltStore PAL source is written as AltStore reads it.")
