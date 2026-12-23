import Foundation

/// What the app says of itself with its requests to the account service, for the activity the account
/// shows (server/account/src/activity.mjs, which reads exactly this form): "iphone/1.53.0; look=onda".
enum AppHeader {
    static let name = "X-Seaglass-App"

    enum Platform: String { case iphone, ipad, mac }

    /// `look` is the saved interface style: nil until it is changed the first time.
    static func value(platform: Platform, version: String, look: String?) -> String {
        let look = look ?? "seaglass"
        return "\(platform.rawValue)/\(version)" + (["seaglass", "classic", "onda"].contains(look) ? "; look=\(look)" : "")
    }
}
