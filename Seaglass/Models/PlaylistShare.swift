import Foundation

/// Where Seaglass can be found: said by what is shared from the app.
enum SeaglassSite {
    static let host = "seaglass.mystudioappweb.com"
    static let link = "https://\(host)"

    /// "Consiglia Seaglass": what a friend receives.
    static var invitation: String {
        String(localized: "Prova Seaglass: fa scorrere una playlist come un DJ, con testi e karaoke. \(link)")
    }
}

/// A playlist as a message: its songs, as many as a message can take, and where Seaglass is.
enum PlaylistShare {
    static let limit = 30

    static func text(name: String, tracks: [Track]) -> String {
        var lines = [name]
        for (index, track) in tracks.prefix(limit).enumerated() {
            lines.append("\(index + 1). \(track.title)" + (track.primaryArtist.isEmpty ? "" : " – \(track.artist)"))
        }
        if tracks.count > limit { lines.append(String(localized: "e altri \(tracks.count - limit)")) }
        lines += ["", String(localized: "Ascoltata con Seaglass: \(SeaglassSite.link)")]
        return lines.joined(separator: "\n")
    }
}
