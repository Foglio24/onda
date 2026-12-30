#!/usr/bin/env python3
"""Declares Seaglass's CarPlay scene (Seaglass/Car) and SiriKit's request to play something
(Seaglass/Services/SiriMedia.swift), which the car's "Ask Siri" row needs, in the app's Info.plist, after
`xcodegen generate`:

    python3 Tools/TestFlight/carplay.py Support/Info.plist

Only for the version Apple signs with the CarPlay and Siri entitlements (Entitlements/SeaglassTestFlight.entitlements):
in the others they would never be used, and project.yml stays as it is for them.

CarPlay asks for an app that supports several scenes, the iPhone's window and the car's screen. On an iPad that
would also open Seaglass in more than one window, which it isn't made for: an iPad, which has no CarPlay, keeps
the manifest as it was (`~ipad`, the key a device of that kind reads instead).
"""

import copy
import plistlib
import sys

MANIFEST = "UIApplicationSceneManifest"
ROLE = "CPTemplateApplicationSceneSessionRoleApplication"
SCENE = {
    "UISceneClassName": "CPTemplateApplicationScene",
    "UISceneConfigurationName": "Car",
    "UISceneDelegateClassName": "$(PRODUCT_MODULE_NAME).CarSceneDelegate",
}


SIRI = {
    "INIntentsSupported": ["INPlayMediaIntent"],
    "INSupportedMediaCategories": ["INMediaCategoryMusic", "INMediaCategoryGeneral"],
    "NSSiriUsageDescription": "Seaglass riceve da Siri solo quello che chiedi di ascoltare, per trovarlo e riprodurlo.",
}


def declare(info):
    """The Info.plist with the car's scene and Siri, once however many times it's asked for."""
    info = copy.deepcopy(info)
    info.update(copy.deepcopy(SIRI))
    manifest = info.setdefault(MANIFEST, {})
    if ROLE in manifest.get("UISceneConfigurations", {}):
        return info
    info[MANIFEST + "~ipad"] = copy.deepcopy(manifest)
    manifest["UIApplicationSupportsMultipleScenes"] = True
    manifest.setdefault("UISceneConfigurations", {})[ROLE] = [dict(SCENE)]
    return info


def problems(info):
    """What is wrong with a built app's Info.plist for the car's scene."""
    found = []
    manifest = info.get(MANIFEST, {})
    scenes = manifest.get("UISceneConfigurations", {}).get(ROLE, [])
    if len(scenes) != 1 or scenes[0].get("UISceneDelegateClassName") != "Seaglass.CarSceneDelegate":
        found.append("The app doesn't declare its CarPlay scene")
    if manifest.get("UIApplicationSupportsMultipleScenes") is not True:
        found.append("CarPlay asks for an app that supports several scenes")
    if info.get(MANIFEST + "~ipad", {}).get("UIApplicationSupportsMultipleScenes") is not False:
        found.append("An iPad would open Seaglass in several windows")
    if info.get("INIntentsSupported") != SIRI["INIntentsSupported"] or not info.get("NSSiriUsageDescription"):
        found.append("The app doesn't declare what Siri can ask it: the car's Siri row would stop it")
    if "audio" not in info.get("UIBackgroundModes", []):
        found.append("The app doesn't play in the background")
    return found


def main():
    check = sys.argv[1] == "--check"
    path = sys.argv[2 if check else 1]
    with open(path, "rb") as handle:
        info = plistlib.load(handle)
    if check:
        found = problems(info)
        for problem in found:
            print(f"::error::{problem}")
        sys.exit(1 if found else 0)
    with open(path, "wb") as handle:
        plistlib.dump(declare(info), handle)


if __name__ == "__main__":
    main()
