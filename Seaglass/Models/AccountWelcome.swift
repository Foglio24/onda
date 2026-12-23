import Foundation

/// When the account's welcome screen (`AccountWelcomeView`) is due: on opening Seaglass signed out, once,
/// and again a week later. It invites, it doesn't insist; nothing in the app waits for it.
enum AccountWelcome {
    static let pause: TimeInterval = 7 * 86_400

    /// `serviceAnswers`: the account service was just heard from, so that its buttons work (never offline).
    /// `shownAt`: when it was last shown, or the user last signed out.
    static func isDue(signedIn: Bool, serviceAnswers: Bool, shownAt: Date?, now: Date = .now) -> Bool {
        guard !signedIn, serviceAnswers else { return false }
        guard let shownAt else { return true }
        // A date still to come was written by a clock that was ahead.
        return shownAt > now || now.timeIntervalSince(shownAt) >= pause
    }
}
