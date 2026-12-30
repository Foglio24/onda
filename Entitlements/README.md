# Entitlements

Seaglass's IPA is built unsigned (CI) and signed by whoever installs it. These files only declare what the
app and its widgets need, so the signing tools can grant it:

- `Seaglass.entitlements`, `SeaglassWidgets.entitlements`: the App Group the app and its widgets
  share (`group.com.onda.player`). build.yml writes them into the IPA's binaries with `ldid`, as
  unsigned sideloaded apps do: AltStore and SideStore read them there, create the group for the
  signer's team (under a name of their own, listed in the app's Info.plist as `ALTAppGroups`, which
  Shared/WidgetShared.swift reads) and sign the app with it.

TestFlight's build (`testflight.yml`) is signed by Apple instead, with the same two files
(`Tools/TestFlight/prepare.sh`): there the group is `group.com.onda.player` itself, registered on the
owner's developer account. It also gets `SeaglassTestFlight.entitlements`, what only Apple's signature can grant: CarPlay, and
Siri for the car's "Ask Siri" row (SiriKit). Both must be on for `com.onda.player` in the developer account's Identifiers.
Siri's shortcuts (`SiriShortcuts.swift`) need no entitlement and work in every version.

The Mac app is signed by `Tools/MacSigning` with `SeaglassMac.entitlements`: what it uses (the microphone
for recognizing songs, the approximate position for the concerts, the Photos for the monthly recap), which
macOS's hardened runtime refuses unless it is declared. A new use of something protected goes there too.
It has no widgets: macOS loads a widget extension only from inside the sandbox, and the app isn't sandboxed
(Seaglass/Models/Storage.swift).

Nothing here is a secret, and no certificate or profile is ever kept in the repository.
