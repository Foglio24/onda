import Foundation

/// "Cerca nelle impostazioni": whether a setting is one of those looked for, as on Android and Windows (`SettingsSearch.kt`).
enum SettingsSearch {
    /// Every word typed is somewhere in the titles, whatever its case and accents. Nothing typed finds nothing.
    static func matches(_ query: String, _ titles: [String]) -> Bool {
        let words = folded(query).split(whereSeparator: \.isWhitespace)
        let text = folded(titles.joined(separator: "\n"))
        return !words.isEmpty && words.allSatisfy { text.contains($0) }
    }

    private static func folded(_ text: String) -> String {
        text.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil)
            .replacingOccurrences(of: "’", with: "'")
    }
}
