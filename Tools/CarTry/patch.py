# For the try only: the app says in the system's log which scenes it has.
import re
def edit(path, old, new):
    text = open(path).read()
    assert text.count(old) == 1, (path, old)
    open(path, "w").write(text.replace(old, new))
edit("Seaglass/Car/CarSceneDelegate.swift", "        screen = CarScreen(interfaceController)\n",
     "        screen = CarScreen(interfaceController)\n        NSLog(\"CARTRY car connected, limits %d items %d sections %d tabs, picture %@\", CPListTemplate.maximumItemCount, CPListTemplate.maximumSectionCount, CPTabBarTemplate.maximumTabCount, NSCoder.string(for: CPListItem.maximumImageSize))\n")
edit("Seaglass/App/SeaglassApp.swift", "                .task { await updater.check(userInitiated: false) }\n",
     "                .task { NSLog(\"CARTRY window shown, several scenes %d, roles %@\", UIApplication.shared.supportsMultipleScenes ? 1 : 0, UIApplication.shared.connectedScenes.map { $0.session.role.rawValue }.joined(separator: \" \")) }\n                .task { await updater.check(userInitiated: false) }\n")
