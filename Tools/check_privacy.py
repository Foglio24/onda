#!/usr/bin/env python3
"""Checks Seaglass's privacy manifests (PrivacyInfo.xcprivacy) against what the code uses.

App Store Connect, TestFlight included, refuses an upload whose binaries use a "required reason API"
(user defaults, file dates, free space, time since boot, active keyboards) without a reason for it in
the bundle's privacy manifest:
https://developer.apple.com/documentation/bundleresources/describing-use-of-required-reason-api

  python3 Tools/check_privacy.py                the sources, against the manifests beside them
  python3 Tools/check_privacy.py Seaglass.app   a built app: every bundle's binary, against the
                                                manifest inside it (what Apple looks at, packages included)
"""
import pathlib
import plistlib
import re
import sys

PREFIX = "NSPrivacyAccessedAPICategory"

# Apple's lists: category -> (names in the code, names in a binary, reasons an app may give).
CATEGORIES = {
    "UserDefaults": (
        r"\b(?:NS)?UserDefaults\b|@(?:AppStorage|SceneStorage)\b",
        ["_OBJC_CLASS_$_NSUserDefaults"],
        {"CA92.1", "1C8F.1", "AC6B.1"}),
    "FileTimestamp": (
        r"\.creationDate\b|\.modificationDate\b|\bfileModificationDate\b|\bcontentModificationDate(?:Key)?\b"
        r"|\bcreationDateKey\b|\b(?:f?getattrlist(?:bulk|at)?|f?stat|fstatat|lstat)\s*\(",
        ["_NSFileCreationDate", "_NSFileModificationDate", "_NSURLContentModificationDateKey", "_NSURLCreationDateKey",
         "fileModificationDate", "_getattrlist", "_getattrlistbulk", "_fgetattrlist", "_getattrlistat",
         "_stat", "_fstat", "_fstatat", "_lstat"],
        {"DDA9.1", "C617.1", "3B52.1"}),
    "SystemBootTime": (
        r"\bsystemUptime\b|\bmach_absolute_time\b",
        ["systemUptime", "_mach_absolute_time"],
        {"35F9.1", "8FFB.1", "3D61.1"}),
    "DiskSpace": (
        r"\bvolumeAvailableCapacity\w*|\bvolumeTotalCapacity\w*|\bsystemFreeSize\b|\bsystemSize\b|\bf?stat(?:v)?fs\s*\(",
        ["_NSURLVolumeAvailableCapacityKey", "_NSURLVolumeAvailableCapacityForImportantUsageKey",
         "_NSURLVolumeAvailableCapacityForOpportunisticUsageKey", "_NSURLVolumeTotalCapacityKey",
         "_NSFileSystemFreeSize", "_NSFileSystemSize", "_statfs", "_statvfs", "_fstatfs", "_fstatvfs"],
        {"85F4.1", "E174.1", "7D9E.1", "B728.1"}),
    "ActiveKeyboards": (
        r"\bactiveInputModes\b", ["activeInputModes"], {"3EC4.1", "54BD.1"}),
}

# What each bundle is made of (project.yml), and where its manifest is.
BUNDLES = {
    "Seaglass": (["Seaglass", "Shared"], "Seaglass/PrivacyInfo.xcprivacy"),
    "SeaglassWidgets": (["Widgets", "Shared"], "Widgets/PrivacyInfo.xcprivacy"),
}


def used_in_sources(folders):
    """The categories the Swift code uses, each with the files it's in. Comments don't count."""
    used = {}
    for folder in folders:
        for file in sorted(pathlib.Path(folder).rglob("*.swift")):
            code = re.sub(r"/\*.*?\*/", "", file.read_text(encoding="utf-8"), flags=re.S)
            code = re.sub(r"(?<!:)//.*", "", code)
            for category, (pattern, _, _) in CATEGORIES.items():
                if re.search(pattern, code):
                    used.setdefault(category, []).append(str(file))
    return used


def used_in_binary(binary):
    """The categories a binary uses, each with the symbols and selectors found in it."""
    names = set(re.findall(rb"(?<=\x00)[\x21-\x7e]{4,80}(?=\x00)", binary.read_bytes()))
    used = {}
    for category, (_, symbols, _) in CATEGORIES.items():
        found = [symbol for symbol in symbols if symbol.encode() in names]
        if found:
            used[category] = found
    return used


def problems(bundle, used, manifest):
    """What's wrong with a bundle's manifest (a path, there or not) given what its code uses."""
    if not manifest.exists():
        return [f"{bundle}: no {manifest}, but it uses {category} ({', '.join(where[:3])})"
                for category, where in used.items()]
    try:
        content = plistlib.loads(manifest.read_bytes())
    except Exception as error:  # A manifest Apple can't read is refused too.
        return [f"{manifest}: not a property list ({error})"]
    found = []
    declared = {}
    for entry in content.get("NSPrivacyAccessedAPITypes", []):
        category = entry.get("NSPrivacyAccessedAPIType", "").removeprefix(PREFIX)
        reasons = entry.get("NSPrivacyAccessedAPITypeReasons", [])
        if category in declared:
            found.append(f"{manifest}: {category} is declared twice")
        declared[category] = reasons
        if category not in CATEGORIES:
            found.append(f"{manifest}: {category} isn't one of Apple's categories")
        elif not reasons or set(reasons) - CATEGORIES[category][2]:
            found.append(f"{manifest}: {category} needs reasons from {sorted(CATEGORIES[category][2])}, not {reasons}")
    for category, where in used.items():
        if category not in declared:
            found.append(f"{manifest}: {category} isn't declared, and {bundle} uses it ({', '.join(where[:3])})")
    for category in declared:
        if category in CATEGORIES and category not in used:
            found.append(f"{manifest}: {category} is declared, but {bundle} doesn't use it")
    if content.get("NSPrivacyTracking") is not False or content.get("NSPrivacyTrackingDomains"):
        found.append(f"{manifest}: Seaglass tracks nobody, and the manifest must say so")
    for kind in content.get("NSPrivacyCollectedDataTypes", []):
        if kind.get("NSPrivacyCollectedDataTypeTracking") is not False or not kind.get("NSPrivacyCollectedDataTypePurposes"):
            found.append(f"{manifest}: {kind.get('NSPrivacyCollectedDataType')} needs its purposes and no tracking")
    return found


def main():
    found = []
    if len(sys.argv) > 1:
        app = pathlib.Path(sys.argv[1])
        for bundle in [app, *sorted(app.glob("PlugIns/*.appex")), *sorted(app.glob("Frameworks/*.framework"))]:
            binary = bundle / plistlib.loads((bundle / "Info.plist").read_bytes())["CFBundleExecutable"]
            used = used_in_binary(binary)
            print(f"{bundle.name}: {', '.join(f'{k} ({len(v)})' for k, v in used.items()) or 'none'}")
            found += problems(bundle.name, used, bundle / "PrivacyInfo.xcprivacy")
    else:
        for bundle, (folders, manifest) in BUNDLES.items():
            used = used_in_sources(folders)
            print(f"{bundle}: {', '.join(f'{k} ({len(v)} files)' for k, v in used.items()) or 'none'}")
            found += problems(bundle, used, pathlib.Path(manifest))
    for problem in found:
        print(f"::error::{problem}")
    if found:
        sys.exit(1)
    print("The privacy manifests say what the code uses.")


if __name__ == "__main__":
    main()
