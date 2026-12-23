import Foundation

/// The free Premium trial, as the account service describes it (`membership.trial`): seven days,
/// once for each account, started by its owner; nothing is paid and it ends by itself.
struct PremiumTrial: Codable, Equatable {
    var available: Bool?
    var active: Bool?
    var endsAt: TimeInterval?
    var days: Int?

    /// It can be started now.
    var isAvailable: Bool { available == true }
    /// Premium comes from the trial (not from a membership).
    var isActive: Bool { active == true }
    var end: Date? { endsAt.map(Date.init(timeIntervalSince1970:)) }
    var hasEnded: Bool { !isActive && endsAt != nil }

    /// Whether the Premium the service confirmed still holds: a trial's ends at its time, also
    /// when the service can't be asked again.
    static func premiumHolds(_ confirmed: Bool, trial: PremiumTrial?, now: Date = .now) -> Bool {
        guard confirmed else { return false }
        guard let trial, trial.isActive else { return true }
        return trial.end.map { now < $0 } ?? false
    }
}
