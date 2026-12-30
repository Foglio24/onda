import Foundation

/// Lyrics from LRCLIB (https://lrclib.net), a free and open lyrics database, and from the song's own
/// lyrics tab on YouTube Music (see `LyricsText`, which reads them and picks the best).
struct LyricsService {
    static let shared = LyricsService()

    /// The lyrics kept with the downloads.
    let saved = SavedLyrics(folder: Storage.support.appending(path: "Lyrics", directoryHint: .isDirectory))

    /// The lyrics the user wrote or corrected: kept until the user deletes them, whatever happens to the downloads.
    private let written = SavedLyrics(folder: Storage.support.appending(path: "OwnLyrics", directoryHint: .isDirectory))

    func lyrics(for track: Track) async -> LyricsState {
        // The user's own come first, unless another version was picked after them.
        if (Preferences.lyricsChoice(for: track.id) ?? LyricsVersion.own) == LyricsVersion.own, let own = own(track) { return own.state }
        let kept = track.videoId.flatMap(saved.load)
        // Kept plain text can still find timed lyrics added later; the timed ones play from the device.
        if let kept, case .synced = kept { return kept }
        let found = await find(track)
        if found == .unavailable { return kept ?? found }
        // Skipped meanwhile: what came back may be cut short.
        if !Task.isCancelled { keep(found, for: track) }
        return found
    }

    private func find(_ track: Track) async -> LyricsState {
        if let chosen = await chosen(track) { return chosen.state }
        let source = Preferences.lyricsSourceSetting
        if source != .youtube, let best = LyricsText.ranked(await records(track, all: false), duration: track.duration).first {
            return best.state
        }
        guard source != .lrclib, let version = await youTube(track) else { return .unavailable }
        return version.state
    }

    /// Keeps `state` with the song when it's downloaded ("Scarica anche i testi").
    private func keep(_ state: LyricsState, for track: Track) {
        guard Preferences.savesLyrics, !track.isLocal, let videoId = track.videoId, Storage.audioFileExists(videoId: videoId) else { return }
        saved.save(state, for: videoId)
    }

    // MARK: Versions

    /// Every version of the song's lyrics, the best first.
    func versions(of track: Track) async -> [LyricsVersion] {
        let found = LyricsText.ranked(await records(track, all: true), duration: track.duration)
        return [own(track)].compactMap { $0 } + found + [await youTube(track)].compactMap { $0 }
    }

    /// The version the user wrote.
    func own(_ track: Track) -> LyricsVersion? {
        track.videoId.flatMap(written.load).map(LyricsVersion.written)
    }

    /// Keeps `state` as the user's own lyrics of the song, and uses them; nil: deletes them, and Seaglass chooses again.
    func write(_ state: LyricsState?, for track: Track) {
        guard let videoId = track.videoId else { return }
        if let state { written.save(state, for: videoId) } else { written.remove(videoId) }
        choose(state.map(LyricsVersion.written), for: track)
    }

    /// Uses `version` for this song from now on (nil: Seaglass chooses again).
    func choose(_ version: LyricsVersion?, for track: Track) {
        Preferences.setLyricsChoice(version?.id, for: track.id)
        if let videoId = track.videoId { saved.remove(videoId) }
        if let version { keep(version.state, for: track) }
    }

    /// The version picked for this song, when there is one and it still exists.
    private func chosen(_ track: Track) async -> LyricsVersion? {
        guard let id = Preferences.lyricsChoice(for: track.id) else { return nil }
        if id == LyricsSource.youtube.rawValue { return await youTube(track) }
        guard id.hasPrefix("lrclib:"), let record = Int64(id.dropFirst("lrclib:".count)),
              let json = try? await fetch("get/\(record)", query: [:]) as? [String: Any] else { return nil }
        return LyricsText.ranked([json], duration: track.duration).first
    }

    private func youTube(_ track: Track) async -> LyricsVersion? {
        // The user's own songs aren't on YouTube.
        guard !track.isLocal, let videoId = track.videoId, let text = try? await InnerTube.shared.lyrics(for: videoId) else { return nil }
        return LyricsVersion(id: LyricsSource.youtube.rawValue, source: .youtube, timing: .none, state: .plain(text), duration: track.duration)
    }

    // MARK: LRCLIB

    /// LRCLIB's records of the song: the exact match and, unless it's timed word by word, what a search finds.
    private func records(_ track: Track, all: Bool) async -> [[String: Any]] {
        var records: [[String: Any]] = []
        // The exact-match endpoint needs album and duration.
        if let album = track.album, let duration = track.duration, duration.isFinite,
           let exact = try? await fetch("get", query: [
               "artist_name": track.primaryArtist,
               "track_name": track.title,
               "album_name": album,
               "duration": String(Int(duration.rounded())),
           ]) as? [String: Any] {
            records.append(exact)
            if !all, LyricsText.ranked(records, duration: duration).first?.timing == .words { return records }
        }
        let found = try? await fetch("search", query: [
            "artist_name": track.primaryArtist,
            "track_name": Self.cleanTitle(track.title),
        ])
        return records + J.array(found).compactMap(J.dict)
    }

    private func fetch(_ path: String, query: [String: String]) async throws -> Any {
        var components = URLComponents(string: "https://lrclib.net/api/\(path)")
        if !query.isEmpty { components?.queryItems = query.map { URLQueryItem(name: $0.key, value: $0.value) } }
        // URLComponents leaves "+" alone, which servers read as a space.
        let encoded = components?.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        components?.percentEncodedQuery = encoded
        guard let url = components?.url else { throw URLError(.badURL) }
        var request = URLRequest(url: url)
        request.setValue("Seaglass/1.0 (personal iOS build)", forHTTPHeaderField: "User-Agent")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.fileDoesNotExist) }
        return try JSONSerialization.jsonObject(with: data)
    }

    /// "Song (feat. X) [Remastered]" -> "Song", which LRCLIB matches more reliably.
    private static func cleanTitle(_ title: String) -> String {
        let cleaned = title
            .replacingOccurrences(of: #"\s*[\(\[][^\)\]]*[\)\]]"#, with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
        return cleaned.isEmpty ? title : cleaned
    }
}

extension InnerTube {
    /// The words YouTube Music shows in the song's lyrics tab, not timed; nil when it has none.
    func lyrics(for videoId: String) async throws -> String? {
        guard let page = LyricsText.page(in: try await post("next", ["videoId": videoId, "isAudioOnly": true])) else { return nil }
        return LyricsText.text(in: try await post("browse", ["browseId": page]))
    }
}
