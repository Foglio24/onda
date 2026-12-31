import Foundation

/// Where this build of Seaglass comes from, written in its Info.plist when it's built
/// (`SEAGLASS_DISTRIBUTION`: project.yml, and testflight.yml for TestFlight).
enum Distribution: Equatable {
    /// GitHub's releases: the IPA for AltStore and the other sideloading tools, and the Mac app.
    case github
    /// TestFlight, for the testers: Apple signs it for them and TestFlight installs its updates.
    case testFlight

    static let current = Distribution(info: Bundle.main.infoDictionary)

    /// Anything but TestFlight's own mark is a GitHub build: an app that looks for an update it can't
    /// use is a lesser problem than one that never says there is one.
    init(info: [String: Any]?) {
        self = info?["SeaglassDistribution"] as? String == "testflight" ? .testFlight : .github
    }

    /// Whether the app looks for new versions on GitHub (Settings → Aggiornamenti). Not on TestFlight:
    /// GitHub's IPA can't be installed over TestFlight's app, and the versions there differ.
    var updatesItself: Bool { self == .github }

    /// Whether songs can be downloaded: always, but in TestFlight's version, whose tree is another.
    var allowsDownloads: Bool { true }
}
