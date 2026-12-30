#!/usr/bin/env python3
"""Checks carplay.py: python3 Tools/TestFlight/test_carplay.py"""

import copy

from carplay import declare, problems

project = {"UIBackgroundModes": ["audio", "fetch"], "UIApplicationSceneManifest": {"UIApplicationSupportsMultipleScenes": False}}
before = copy.deepcopy(project)
declared = declare(project)
assert project == before, "the Info.plist given isn't changed"
assert declare(declared) == declared, "declared once"
assert declared["UIApplicationSceneManifest~ipad"] == before["UIApplicationSceneManifest"], "an iPad's stays as it was"

built = copy.deepcopy(declared)
scene = built["UIApplicationSceneManifest"]["UISceneConfigurations"]["CPTemplateApplicationSceneSessionRoleApplication"][0]
# As Xcode writes it, with the module's name.
scene["UISceneDelegateClassName"] = scene["UISceneDelegateClassName"].replace("$(PRODUCT_MODULE_NAME)", "Seaglass")
assert problems(built) == [], problems(built)
assert problems(project), "the other versions' has no scene for the car"
assert problems(declared), "the module's name wasn't written"
wide = copy.deepcopy(built)
del wide["UIApplicationSceneManifest~ipad"]
assert problems(wide) == ["An iPad would open Seaglass in several windows"]
mute = copy.deepcopy(built)
del mute["INIntentsSupported"]
assert problems(mute) == ["The app doesn't declare what Siri can ask it: the car's Siri row would stop it"]
silent = copy.deepcopy(built)
silent["UIBackgroundModes"] = ["fetch"]
assert problems(silent) == ["The app doesn't play in the background"]
print("carplay.py: all checks passed")
