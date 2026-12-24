import Foundation

enum InnerTubeError: LocalizedError {
    case badResponse(Int)
    case notFound

    var errorDescription: String? {
        switch self {
        case .badResponse(let status) where isRefusal:
            return String(localized: "YouTube Music non accetta altre richieste per ora (\(status)). Riprova tra qualche minuto.")
        case .badResponse(let status):
            return String(localized: "YouTube Music non ha risposto correttamente (\(status)).")
        case .notFound:
            return String(localized: "Nessun brano trovato.")
        }
    }

    /// YouTube Music answered that it doesn't want this request (often: too many in a row): it is
    /// to be left alone for a while, not asked again.
    var isRefusal: Bool {
        if case .badResponse(let status) = self { return status == 403 || status == 429 }
        return false
    }
}

/// Minimal client for the YouTube Music web API (the "WEB_REMIX" InnerTube client).
/// Used for search and radios; the audio stream itself comes from `StreamResolver`.
struct InnerTube {
    static let shared = InnerTube()

    private static let base = URL(string: "https://music.youtube.com/youtubei/v1/")!
    private static let songsFilter = "EgWKAQIIAWoMEA4QChADEAQQCRAF"
    private static let userAgent =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"

    private static var context: [String: Any] {
        [
            "client": [
                "clientName": "WEB_REMIX",
                "clientVersion": "1.20250310.01.00",
                "hl": Locale.current.language.languageCode?.identifier ?? "en",
                "gl": Locale.current.region?.identifier ?? "US",
            ],
        ]
    }

    func searchSongs(_ query: String) async throws -> [Track] {
        let json = try await post("search", ["query": query, "params": Self.songsFilter])
        return J.findAll("musicResponsiveListItemRenderer", in: json["contents"])
            .compactMap(Self.parseListItem)
            .uniqued()
    }

    /// A song or video of the unfiltered search.
    struct Recording {
        let track: Track
        /// A song of the catalog or an artist's own video, not one uploaded by a user.
        let isOfficial: Bool
    }

    /// The unfiltered search, its top result first. The songs' filter leaves some songs out, even famous
    /// ones that are there only as the artist's video.
    func searchRecordings(_ query: String) async throws -> [Recording] {
        Self.recordings(in: try await post("search", ["query": query]))
    }

    static func recordings(in json: [String: Any]) -> [Recording] {
        var seen = Set<String>()
        func recording(_ track: Track?, _ titleRun: Any?) -> Recording? {
            guard let track, let videoId = track.videoId, seen.insert(videoId).inserted else { return nil }
            let type = J.string(J.value(titleRun, "navigationEndpoint", "watchEndpoint", "watchEndpointMusicSupportedConfigs",
                                        "watchEndpointMusicConfig", "musicVideoType"))
            return Recording(track: track, isOfficial: ["MUSIC_VIDEO_TYPE_ATV", "MUSIC_VIDEO_TYPE_OMV"].contains(type))
        }
        let top = J.findAll("musicCardShelfRenderer", in: json["contents"]).first.flatMap { card in
            recording(parseTopResult(card), J.value(card, "title", "runs", 0))
        }
        let rows = J.findAll("musicResponsiveListItemRenderer", in: json["contents"]).compactMap { row in
            recording(parseListItem(row), J.value(row, "flexColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text", "runs", 0))
        }
        return [top].compactMap { $0 } + rows
    }

    /// The radio YouTube Music builds when you start a song: the song itself followed by similar ones.
    func radio(for videoId: String) async throws -> [Track] {
        let json = try await post("next", [
            "videoId": videoId,
            "playlistId": "RDAMVM\(videoId)",
            "isAudioOnly": true,
            "enablePersistentPlaylistPanel": true,
        ])
        return J.findAll("playlistPanelVideoRenderer", in: json["contents"])
            .compactMap(Self.parsePanelItem)
            .uniqued()
    }

    /// Songs of a public YouTube / YouTube Music playlist, following up to 10 pages of results.
    func playlist(id playlistId: String) async throws -> (title: String?, tracks: [Track]) {
        let id = playlistId.hasPrefix("VL") ? String(playlistId.dropFirst(2)) : playlistId
        let firstPage = try await post("browse", ["browseId": "VL\(id)"])
        let title = Self.playlistTitle(firstPage)

        var items = J.findAll("musicPlaylistShelfRenderer", in: firstPage["contents"]).first
            .map { J.array($0["contents"]) } ?? []
        if items.isEmpty {
            items = J.findAll("musicShelfRenderer", in: firstPage["contents"]).first
                .map { J.array($0["contents"]) } ?? []
        }

        var tracks: [Track] = []
        for _ in 0..<10 {
            tracks += items
                .compactMap { J.dict(J.value($0, "musicResponsiveListItemRenderer")) }
                .compactMap(Self.parseListItem)
            let token = items.compactMap {
                J.string(J.value($0, "continuationItemRenderer", "continuationEndpoint",
                                 "continuationCommand", "token"))
            }.first
            guard let token else { break }
            let page = try await post("browse", ["continuation": token])
            items = J.findAll("appendContinuationItemsAction", in: page).first
                .map { J.array($0["continuationItems"]) } ?? []
        }
        guard !tracks.isEmpty else { throw InnerTubeError.notFound }
        return (title, tracks.uniqued())
    }

    /// The playlist ID from a link such as `https://music.youtube.com/playlist?list=PL…`, or the text itself.
    static func playlistID(from text: String) -> String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let components = URLComponents(string: trimmed),
           let list = components.queryItems?.first(where: { $0.name == "list" })?.value, !list.isEmpty {
            return list
        }
        let isBareID = !trimmed.isEmpty && trimmed.allSatisfy { $0.isLetter || $0.isNumber || $0 == "_" || $0 == "-" }
        return isBareID ? trimmed : nil
    }

    private static func playlistTitle(_ json: [String: Any]) -> String? {
        let headers = ["musicResponsiveHeaderRenderer", "musicDetailHeaderRenderer",
                       "musicEditablePlaylistDetailHeaderRenderer", "musicImmersiveHeaderRenderer"]
        for key in headers {
            if let header = J.findAll(key, in: json).first,
               let title = J.string(J.value(header, "title", "runs", 0, "text")) {
                return title
            }
        }
        return nil
    }

    /// The YouTube Music song that best matches a track from another service, judged on
    /// artist, title and length. Nil when nothing is close enough.
    func bestMatch(for wanted: Track) async throws -> Track? {
        let results = try await searchSongs("\(wanted.primaryArtist) \(Self.baseTitle(wanted.title))")
        let scored = results.prefix(8).map { ($0, Self.matchScore($0, wanted)) }
        guard let best = scored.max(by: { $0.1 < $1.1 }), best.1 >= 4 else { return nil }
        return best.0
    }

    /// The unfiltered search brings covers, lyric videos and users' uploads: only an official recording
    /// with the same title, by the same artist and of a known, compatible length is taken by itself. What
    /// the titles say in brackets or after a dash must agree too, unless it is known not to change the
    /// song: official videos call their live versions in every language ("En Vivo", "Dal vivo").
    static func bestWiderCandidate(in recordings: [Recording], wanted: Track) -> Track? {
        let artist = importKey(wanted.primaryArtist), title = importKey(baseTitle(wanted.title))
        let sure = recordings.filter { recording in
            let guests = [wanted, recording.track].flatMap { track in
                track.artist.dropFirst(track.primaryArtist.count).components(separatedBy: ", ").map(normalized)
            }
            return recording.isOfficial && importKey(recording.track.primaryArtist) == artist
                && importKey(baseTitle(recording.track.title)) == title
                && wanted.duration != nil && recording.track.duration != nil
                && titleNotes(recording.track.title).symmetricDifference(titleNotes(wanted.title))
                    .allSatisfy { isNeutralNote($0, guests: guests) }
        }
        return bestImportCandidate(in: sure.map(\.track), wanted: wanted)
    }

    /// What `baseTitle` leaves out: "Song (feat. X) - Remastered 2011" -> "feat. x", "remastered 2011".
    private static func titleNotes(_ title: String) -> Set<String> {
        var rest = normalized(title).folding(options: .widthInsensitive, locale: nil)
        var notes: [String] = []
        while let range = rest.range(of: #"[\(\[][^\)\]]*[\)\]]"#, options: .regularExpression) {
            notes.append(String(rest[range].dropFirst().dropLast()))
            rest.replaceSubrange(range, with: " ")
        }
        if let range = rest.range(of: #"\s+-\s+.*$"#, options: .regularExpression) {
            notes.append(rest[range].trimmingCharacters(in: CharacterSet(charactersIn: "- ")))
        }
        return Set(notes.map { $0.split(whereSeparator: \.isWhitespace).joined(separator: " ") }.filter { !$0.isEmpty })
    }

    /// Words that name the same recording: who features in it, that it is the official video, a remaster.
    private static func isNeutralNote(_ note: String, guests: [String]) -> Bool {
        // Who else is in it, whatever the language of the word before the name ("avec X", "part. X"). "Feat."
        // is enough by itself; "with" and "con" also say what plays ("Con Banda"), so they need a known guest.
        // The name comes last: before another word it is a remixer's ("X Edit").
        if note.range(of: #"^(feat|ft|featuring)\b"#, options: .regularExpression) != nil
            || guests.contains(where: { !$0.isEmpty && note.hasSuffix($0) }) {
            // "feat. X, En Vivo" is a concert all the same.
            let version = #"[\(\)\[\]]|\s-\s|\b(live|vivo|concert|concierto|concerto|session|sessions|unplugged|version|versione|remix|mix|edit|rework|dub|acoustic|acustic[oa]|acoustique)\b"#
            return note.range(of: version, options: .regularExpression) == nil
        }
        let patterns = [
            #"(the )?(official )?((music|lyrics?|hd|4k) )*(video|videoclip|audio|visuali[sz]er)( (hd|4k))?"#,
            #"(video|videoclip|clip|audio) (ufficiale|oficial|officiel)"#,
            #"(\d{4} )?remaster(ed)?( \d{4})?( version)?"#,
            "explicit|hd|4k",
        ]
        return patterns.contains { note.range(of: "^(\($0))$", options: .regularExpression) != nil }
    }

    /// Suggestions are not automatic matches: the user can choose an alternate recording.
    func importSuggestions(for wanted: Track, query: String? = nil) async throws -> [Track] {
        let typed = query?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let search = typed.isEmpty ? "\(wanted.primaryArtist) \(wanted.title)" : typed
        let songs = try await searchSongs(search)
        // The wider search is a bonus: without it, the songs found are still shown.
        let others = (try? await searchRecordings(search))?.map(\.track) ?? []
        return (songs + others).uniqued().filter { $0.videoId != nil }.sorted { Self.matchScore($0, wanted) > Self.matchScore($1, wanted) }
    }

    static func bestImportCandidate(in results: [Track], wanted: Track) -> Track? {
        let wantedArtist = importKey(wanted.primaryArtist), wantedTitle = importKey(baseTitle(wanted.title))
        guard wantedArtist.count >= 2, !wantedTitle.isEmpty else { return nil }
        let variants = importVariants(wanted.title)
        let compatible = results.prefix(25).filter { candidate in
            guard candidate.videoId != nil, importVariants(candidate.title) == variants else { return false }
            if let a = candidate.duration, let b = wanted.duration, abs(a - b) > max(15, b * 0.15) { return false }
            let title = importKey(baseTitle(candidate.title)), artist = importKey(candidate.artist)
            let primary = importKey(candidate.primaryArtist)
            let shorter = min(title.count, wantedTitle.count), longer = max(title.count, wantedTitle.count)
            let titleMatches = title == wantedTitle || (shorter >= 4 && Double(shorter) / Double(max(1, longer)) >= 0.65
                && (title.contains(wantedTitle) || wantedTitle.contains(title)))
            let artistMatches = wantedArtist.count < 3 ? primary == wantedArtist
                : artist.contains(wantedArtist) || (primary.count >= 3 && wantedArtist.contains(primary))
            return titleMatches && artistMatches
        }
        return compatible.max { matchScore($0, wanted) < matchScore($1, wanted) }
    }

    private static func importKey(_ text: String) -> String {
        let folded = text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
        return String(String.UnicodeScalarView(folded.unicodeScalars.filter(CharacterSet.alphanumerics.contains)))
    }

    private static func importVariants(_ title: String) -> Set<String> {
        let value = normalized(title)
        let patterns = ["live", "remix", "acoustic", "instrumental", "karaoke", "sped up", "slowed", "cover"]
        return Set(patterns.filter { value.range(of: "\\b" + NSRegularExpression.escapedPattern(for: $0) + "\\b", options: .regularExpression) != nil })
    }

    private static func matchScore(_ candidate: Track, _ wanted: Track) -> Int {
        var score = 0
        let wantedArtist = normalized(wanted.primaryArtist)
        let candidateArtists = normalized(candidate.artist)
        let candidateMain = normalized(candidate.primaryArtist)
        if !wantedArtist.isEmpty,
           candidateArtists.contains(wantedArtist) || (!candidateMain.isEmpty && wantedArtist.contains(candidateMain)) {
            score += 3
        }
        let candidateTitle = normalized(baseTitle(candidate.title))
        let wantedTitle = normalized(baseTitle(wanted.title))
        if candidateTitle == wantedTitle {
            score += 3
        } else if !candidateTitle.isEmpty, !wantedTitle.isEmpty,
                  candidateTitle.contains(wantedTitle) || wantedTitle.contains(candidateTitle) {
            score += 2
        }
        if let a = candidate.duration, let b = wanted.duration {
            let difference = abs(a - b)
            if difference <= 3 { score += 2 } else if difference <= 10 { score += 1 } else if difference > 40 { score -= 2 }
        }
        return score
    }

    /// "Song (feat. X) - Remastered 2011" -> "Song". In Chinese and Japanese the brackets are the wide ones.
    static func baseTitle(_ title: String) -> String {
        let cleaned = title
            .replacingOccurrences(of: #"\s*[\(\[（][^\)\]）]*[\)\]）]"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: #"\s+-\s+.*$"#, with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
        return cleaned.isEmpty ? title : cleaned
    }

    private static func normalized(_ text: String) -> String {
        text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
            .replacingOccurrences(of: "&", with: "and")
            .trimmingCharacters(in: .whitespaces)
    }

    /// Finds the YouTube Music version of a track that only has artist and title (e.g. from Last.fm).
    func resolve(_ track: Track) async throws -> Track {
        if track.videoId != nil { return track }
        let results = try await searchSongs("\(track.primaryArtist) \(track.title)")
        let sameArtist = results.first {
            $0.primaryArtist.localizedCaseInsensitiveCompare(track.primaryArtist) == .orderedSame
        }
        guard let match = sameArtist ?? results.first else { throw InnerTubeError.notFound }
        return match
    }

    func post(_ endpoint: String, _ body: [String: Any]) async throws -> [String: Any] {
        var url = Self.base.appending(path: endpoint)
        url.append(queryItems: [URLQueryItem(name: "prettyPrint", value: "false")])
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
        request.setValue("https://music.youtube.com/", forHTTPHeaderField: "Referer")
        request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
        var payload = body
        payload["context"] = Self.context
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let (data, response) = try await URLSession.shared.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard status == 200, let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw InnerTubeError.badResponse(status)
        }
        return json
    }

    // MARK: Parsing

    struct Byline {
        var artists: [String] = []
        var album: String?
        var duration: TimeInterval?
        /// Pages of the first linked artist and of the album.
        var artistID: String?
        var albumID: String?
    }

    /// What a byline of the unfiltered search starts with, in the languages of the app.
    static let kindLabels: Set<String> = [
        "Song", "Brano", "Canzone", "Titre", "Canción", "Titel", "Música", "歌曲", "曲", "Композиция", "Şarkı", "أغنية",
        "Video", "Vidéo", "Vídeo", "视频", "動画", "Видео", "فيديو",
    ]

    /// A row of search results.
    static func parseListItem(_ item: [String: Any]) -> Track? {
        let columns = J.array(item["flexColumns"]).compactMap {
            J.dict(J.value($0, "musicResponsiveListItemFlexColumnRenderer"))
        }
        guard let titleRun = J.value(columns.first, "text", "runs", 0),
              let title = J.string(J.value(titleRun, "text")) else { return nil }
        let videoId = J.string(J.value(item, "playlistItemData", "videoId"))
            ?? J.string(J.value(titleRun, "navigationEndpoint", "watchEndpoint", "videoId"))
        guard let videoId else { return nil }

        var byline = parseByline(columns.dropFirst().flatMap { J.array(J.value($0, "text", "runs")) })
        if byline.duration == nil {
            let fixed = J.string(J.value(item, "fixedColumns", 0, "musicResponsiveListItemFixedColumnRenderer",
                                         "text", "runs", 0, "text"))
            byline.duration = fixed.flatMap { parseDuration($0) }
        }
        let thumbnails = J.value(item, "thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")
        return Track(videoId: videoId, title: title, artists: byline.artists, album: byline.album,
                     duration: byline.duration, artworkURL: lastThumbnail(thumbnails),
                     artistID: byline.artistID, albumID: byline.albumID)
    }

    /// The search's top result, when it is a song or a video.
    private static func parseTopResult(_ card: [String: Any]) -> Track? {
        guard let titleRun = J.value(card, "title", "runs", 0), let title = J.string(J.value(titleRun, "text")),
              let videoId = J.string(J.value(titleRun, "navigationEndpoint", "watchEndpoint", "videoId")) else { return nil }
        let byline = parseByline(J.array(J.value(card, "subtitle", "runs")))
        return Track(videoId: videoId, title: title, artists: byline.artists, album: byline.album, duration: byline.duration,
                     artworkURL: lastThumbnail(J.value(card, "thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")),
                     artistID: byline.artistID, albumID: byline.albumID)
    }

    /// A row of the "up next" panel returned by the `next` endpoint.
    private static func parsePanelItem(_ item: [String: Any]) -> Track? {
        guard let videoId = J.string(item["videoId"]),
              let title = J.string(J.value(item, "title", "runs", 0, "text")) else { return nil }
        var byline = parseByline(J.array(J.value(item, "longBylineText", "runs")))
        if byline.artists.isEmpty, let short = J.string(J.value(item, "shortBylineText", "runs", 0, "text")) {
            byline.artists = [short]
        }
        let length = J.string(J.value(item, "lengthText", "runs", 0, "text")).flatMap { parseDuration($0) }
        return Track(videoId: videoId, title: title, artists: byline.artists, album: byline.album,
                     duration: length ?? byline.duration,
                     artworkURL: lastThumbnail(J.value(item, "thumbnail", "thumbnails")),
                     artistID: byline.artistID, albumID: byline.albumID)
    }

    /// Bylines look like "Artist • Album • 3:45": links tell artists and albums apart.
    static func parseByline(_ runs: [Any]) -> Byline {
        var byline = Byline()
        var plain: [String] = []
        for run in runs {
            guard let text = J.string(J.value(run, "text")) else { continue }
            let pageType = J.string(J.value(run, "navigationEndpoint", "browseEndpoint",
                                            "browseEndpointContextSupportedConfigs",
                                            "browseEndpointContextMusicConfig", "pageType")) ?? ""
            let browseId = J.string(J.value(run, "navigationEndpoint", "browseEndpoint", "browseId"))
            switch pageType {
            case "MUSIC_PAGE_TYPE_ARTIST", "MUSIC_PAGE_TYPE_USER_CHANNEL":
                byline.artists.append(text)
                if byline.artistID == nil, pageType == "MUSIC_PAGE_TYPE_ARTIST" { byline.artistID = browseId }
            case "MUSIC_PAGE_TYPE_ALBUM":
                byline.album = text
                byline.albumID = browseId
            default:
                let trimmed = text.trimmingCharacters(in: .whitespaces)
                if let duration = parseDuration(trimmed) {
                    byline.duration = duration
                } else if !trimmed.isEmpty, trimmed != "•", trimmed != "&", trimmed != "," {
                    plain.append(trimmed)
                }
            }
        }
        // Some artists (e.g. "Various Artists") have no link: the first plain run is the artist.
        if byline.artists.isEmpty, let first = plain.first(where: { !kindLabels.contains($0) }) {
            byline.artists = [first]
        }
        return byline
    }

    static func lastThumbnail(_ thumbnails: Any?) -> URL? {
        J.string(J.value(J.array(thumbnails).last, "url")).flatMap { URL(string: $0) }
    }

    static func parseDuration(_ text: String) -> TimeInterval? {
        let parts = text.split(separator: ":")
        guard (2...3).contains(parts.count) else { return nil }
        var total: TimeInterval = 0
        for part in parts {
            guard let value = Double(part) else { return nil }
            total = total * 60 + value
        }
        return total
    }
}
