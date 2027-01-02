import Foundation

/// Which of the two versions of Seaglass this build is, decided when it's compiled: project.yml's
/// `SEAGLASS_DISTRIBUTION` selects the compilation condition (and `SeaglassDistribution` in the
/// Info.plist, which only the checks of testflight.yml read).
enum Distribution: Equatable {
    /// GitHub's releases: the IPA for AltStore and the other sideloading tools, and the Mac app.
    case github
    /// TestFlight, whose public link goes through Apple's review: Apple signs it and TestFlight installs
    /// its updates.
    case testFlight
    /// The complete app signed for TestFlight internal testing only.
    case testFlightInternal

    #if TESTFLIGHT
    static let current = Distribution.testFlight
    #elseif TESTFLIGHT_INTERNAL
    static let current = Distribution.testFlightInternal
    #else
    static let current = Distribution.github
    #endif

    /// Whether the app looks for new versions on GitHub (Settings → Aggiornamenti). Not on TestFlight:
    /// GitHub's IPA can't be installed over TestFlight's app, and the versions there differ.
    var updatesItself: Bool { self == .github }

    /// Whether songs can be saved on the device. Apple doesn't accept apps that save YouTube's audio
    /// (App Review Guideline 5.2.3), so the code that does it isn't in TestFlight's version at all
    /// (`DownloadManager`), and this hides what would start it. Songs saved by an earlier version stay
    /// on the device, play, and are removed only by the user.
    var allowsDownloads: Bool { self != .testFlight }

    /// Whether Premium's features ask for a membership. TestFlight's version has them all open, with
    /// nothing to buy and no mention of a membership bought elsewhere.
    var sellsPremium: Bool { self != .testFlight }
}
