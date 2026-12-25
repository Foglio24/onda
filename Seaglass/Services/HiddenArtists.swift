import Combine
import Foundation

/// "Non consigliarmi più questo artista": the artists left out of what Seaglass picks (radios, the automatic
/// radio, the mixes, "Scelti per te", the moods, the new releases). An album, a playlist or a search the user
/// opens still plays them. By name, since not every song says its artist's page; on this device.
@MainActor
final class HiddenArtists: ObservableObject {
    static let shared = HiddenArtists()
    private static let key = "recommendations.hiddenArtists"

    /// As they were written when hidden, the last one first.
    @Published private(set) var names: [String]
    private var keys: Set<String>
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let saved = defaults.stringArray(forKey: Self.key) ?? []
        names = saved
        keys = Set(saved.map(Self.key(of:)))
    }

    func hide(_ name: String) {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty, !isHidden(clean) else { return }
        set([clean] + names)
    }

    func show(_ name: String) {
        set(names.filter { Self.key(of: $0) != Self.key(of: name) })
    }

    func isHidden(_ name: String) -> Bool { keys.contains(Self.key(of: name)) }

    /// Whether one of the song's artists is hidden, a guest too. A song keeps its artists' names in one text
    /// ("Uno, Due"), and a name may have a comma of its own: it is looked for between commas.
    func hides(_ track: Track) -> Bool {
        guard !keys.isEmpty else { return false }
        let all = ", \(track.artist.lowercased()), "
        return isHidden(track.primaryArtist) || keys.contains { all.contains(", \($0), ") }
    }

    /// `tracks` without the hidden artists' songs.
    func keep(_ tracks: [Track]) -> [Track] { keys.isEmpty ? tracks : tracks.filter { !hides($0) } }

    private func set(_ names: [String]) {
        self.names = names
        keys = Set(names.map(Self.key(of:)))
        defaults.set(names, forKey: Self.key)
    }

    private static func key(of name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }
}
