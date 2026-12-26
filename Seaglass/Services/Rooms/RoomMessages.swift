import Foundation

/// What plays in a room: the song at `index` of its queue was at `position` seconds at `at`, the service's time in milliseconds.
struct RoomNow: Equatable {
    var index: Int
    var position: Double
    var playing: Bool
    var at: Double
}

struct RoomPerson: Equatable, Identifiable {
    let id: Int
    let name: String
    let here: Bool
    /// False: they hear the music from the holder's device, and theirs is silent.
    var listens = true
}

/// What a guest asks the holder's player to do. A song of the queue is told by its place and its ID: the queue may have moved.
enum RoomAsk: Equatable {
    case play, pause, next, previous
    case seek(Double)
    case jump(index: Int, videoID: String)
    case remove(index: Int, videoID: String)
    case move(from: Int, to: Int, videoID: String)
    case add([Track])
    case playNext([Track])
    case start([Track], index: Int)
    /// Where in the holder's queue songs asked for go: said by the room to the player only (`RoomBrain`), never sent.
    case insert([Track], at: Int)
}

enum RoomMessage: Equatable {
    struct People: Equatable {
        var host: Int
        var open: Bool
        var people: [RoomPerson]
    }

    struct Welcome: Equatable {
        var me: Int
        var key: String
        var time: Double
        var code: String
        var people: People
        var now: RoomNow?
        var queue: [Track]
        var by: [Int?]
    }

    case welcome(Welcome)
    case time(id: Int, time: Double)
    case people(People)
    /// `by`: who added each song of the queue, as a person's ID; nil when nobody in particular did.
    case now(RoomNow, queue: [Track]?, by: [Int?])
    case ask(by: Int, RoomAsk)
    case closed(reason: String)
    case error(String)
}

/// The messages of a room (server/account/src/rooms.mjs has the other side). What comes from one was written by a
/// stranger's app: only songs of YouTube's, pictures from its hosts and short, one-line texts get through, and a
/// message that isn't right in every part is no message at all.
enum RoomMessages {
    static let version = 1
    /// A code's letters, and the longest name a room takes.
    static let codeLength = 6
    static let nameLimit = 40
    private static let songLimit = 100
    private static let day = 86_400.0
    private static let letters = Set("23456789ABCDEFGHJKLMNPQRSTUVWXYZ")
    private static let places = ["account.mystudioappweb.com/r/", "seaglass://r/"]
    private static let pictureHosts = ["googleusercontent.com", "ggpht.com", "ytimg.com"]

    /// The room's code in what was typed or pasted: the code itself, or a link to the room.
    static func code(in text: String) -> String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let code = code(exactly: trimmed) { return code }
        for place in places {
            guard let found = trimmed.range(of: place) else { continue }
            let rest = trimmed[found.upperBound...]
            if let next = rest.dropFirst(codeLength).first, next.isASCII, next.isLetter || next.isNumber { continue }
            if let code = code(exactly: String(rest.prefix(codeLength))) { return code }
        }
        return nil
    }

    private static func code(exactly text: String) -> String? {
        let code = text.uppercased()
        return text.count == codeLength && code.count == codeLength && code.allSatisfy(letters.contains) ? code : nil
    }

    static func isSong(_ track: Track) -> Bool { track.videoId.map(isVideoID) ?? false }

    private static func isVideoID(_ text: String) -> Bool { text.utf8.count == 11 && isID(text) }

    private static func isID(_ text: String) -> Bool {
        text.utf8.allSatisfy { byte in
            switch byte {
            case UInt8(ascii: "a")...UInt8(ascii: "z"), UInt8(ascii: "A")...UInt8(ascii: "Z"),
                 UInt8(ascii: "0")...UInt8(ascii: "9"), UInt8(ascii: "-"), UInt8(ascii: "_"): return true
            default: return false
            }
        }
    }

    // MARK: Reading

    private struct Unreadable: Error {}

    static func read(_ text: String) -> RoomMessage? {
        guard text.first == "{", let json = try? JSONDecoder().decode(RoomJSON.self, from: Data(text.utf8)) else { return nil }
        return try? message(json)
    }

    private static func message(_ json: RoomJSON) throws -> RoomMessage? {
        switch json["type"]?.string {
        case "welcome":
            let room = try need(json["room"]), given = room["queue"]?.array ?? []
            let queue = given.isEmpty ? [] : try songs(given)
            return .welcome(RoomMessage.Welcome(me: try whole(json["you"]), key: try need(json["key"]?.string),
                                                time: try number(json["time"]), code: try need(room["code"]?.string.flatMap(code(exactly:))),
                                                people: try people(room),
                                                now: try room["now"].flatMap { $0.isNull ? nil : try now($0, songs: queue.count) },
                                                queue: queue, by: whose(given)))
        case "time": return .time(id: try whole(json["id"]), time: try number(json["time"]))
        case "people": return .people(try people(json))
        case "now":
            let queue = try json["queue"].flatMap { $0.isNull ? nil : try songs(need($0.array)) }
            return .now(try now(json, songs: queue?.count ?? songLimit), queue: queue, by: whose(json["queue"]?.array ?? []))
        case "ask": return .ask(by: try whole(json["by"]), try ask(json))
        case "closed": return .closed(reason: json["reason"]?.string ?? "")
        case "error": return .error(json["code"]?.string ?? "")
        default: return nil
        }
    }

    private static func need<Value>(_ value: Value?) throws -> Value {
        guard let value else { throw Unreadable() }
        return value
    }

    private static func number(_ json: RoomJSON?) throws -> Double {
        guard let value = json?.number, value.isFinite else { throw Unreadable() }
        return value
    }

    private static func whole(_ json: RoomJSON?, below limit: Int = Int(Int32.max)) throws -> Int {
        let value = try number(json)
        guard value >= 0, value < Double(limit), value.rounded() == value else { throw Unreadable() }
        return Int(value)
    }

    private static func place(_ json: RoomJSON?) throws -> Double {
        let value = try number(json)
        guard (0...day).contains(value) else { throw Unreadable() }
        return value
    }

    private static func videoID(_ json: RoomJSON?) throws -> String {
        guard let value = json?.string, isVideoID(value) else { throw Unreadable() }
        return value
    }

    /// One line of text, tidied and cut.
    static func line(_ text: String?, limit: Int) -> String {
        guard let text else { return "" }
        var result = String.UnicodeScalarView(), count = 0, gap = false
        for scalar in text.unicodeScalars {
            if isUnseen(scalar) {
                gap = !result.isEmpty
                continue
            }
            guard count + (gap ? 1 : 0) < limit else { break }
            if gap { result.append(" "); count += 1 }
            gap = false
            result.append(scalar)
            count += 1
        }
        return String(result)
    }

    /// Spaces, line breaks, and what isn't seen at all (what turns the text around, for one).
    private static func isUnseen(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .control, .format, .lineSeparator, .paragraphSeparator, .spaceSeparator: return true
        default: return false
        }
    }

    private static func picture(_ text: String?) -> URL? {
        guard let text, text.utf8.count <= 500, let parts = URLComponents(string: text), parts.scheme == "https",
              parts.user == nil, parts.password == nil, parts.port == nil, let host = parts.host?.lowercased(),
              pictureHosts.contains(where: { host == $0 || host.hasSuffix(".\($0)") }) else { return nil }
        return URL(string: text)
    }

    private static func page(_ text: String?) -> String? {
        text.flatMap { (2...64).contains($0.utf8.count) && isID($0) ? $0 : nil }
    }

    private static func song(_ json: RoomJSON) throws -> Track {
        let album = line(json["album"]?.string, limit: 200), length = json["duration"]?.number
        return Track(videoId: try videoID(json["videoId"]), title: line(json["title"]?.string, limit: 200),
                     artists: (json["artists"]?.array ?? []).prefix(10).map { line($0.string, limit: 200) },
                     album: album.isEmpty ? nil : album, duration: length.flatMap { $0 > 0 && $0 < day ? $0 : nil },
                     artworkURL: picture(json["artwork"]?.string), artistID: page(json["artistId"]?.string),
                     albumID: page(json["albumId"]?.string))
    }

    private static func songs(_ list: [RoomJSON]) throws -> [Track] {
        guard (1...songLimit).contains(list.count) else { throw Unreadable() }
        return try list.map(song)
    }

    /// (Apart from the songs: it's the room's business, and not part of what a song is.)
    private static func whose(_ list: [RoomJSON]) -> [Int?] {
        list.map { song in (try? whole(song["by"])).flatMap { $0 > 0 ? $0 : nil } }
    }

    private static func now(_ json: RoomJSON, songs: Int) throws -> RoomNow {
        RoomNow(index: try whole(json["index"], below: songs), position: try place(json["position"]),
                playing: try need(json["playing"]?.bool), at: try number(json["at"]))
    }

    private static func people(_ json: RoomJSON) throws -> RoomMessage.People {
        let people = try need(json["people"]?.array).prefix(100).map { person in
            RoomPerson(id: try whole(person["id"]), name: line(person["name"]?.string, limit: nameLimit), here: person["here"]?.bool ?? false,
                       listens: person["listens"]?.bool ?? true)
        }
        return RoomMessage.People(host: try whole(json["host"]), open: try need(json["open"]?.bool), people: people)
    }

    private static func ask(_ json: RoomJSON) throws -> RoomAsk {
        func index(_ name: String) throws -> Int { try whole(json[name], below: songLimit) }
        func tracks() throws -> [Track] { try songs(need(json["tracks"]?.array)) }
        switch json["do"]?.string {
        case "play": return .play
        case "pause": return .pause
        case "next": return .next
        case "previous": return .previous
        case "seek": return .seek(try place(json["position"]))
        case "jump": return .jump(index: try index("index"), videoID: try videoID(json["videoId"]))
        case "remove": return .remove(index: try index("index"), videoID: try videoID(json["videoId"]))
        case "move": return .move(from: try index("from"), to: try index("to"), videoID: try videoID(json["videoId"]))
        case "add": return .add(try tracks())
        case "playNext": return .playNext(try tracks())
        case "start":
            let songs = try tracks()
            return .start(songs, index: try whole(json["index"], below: songs.count))
        default: throw Unreadable()
        }
    }

    // MARK: Writing

    private static func text(_ type: String, _ fields: [String: RoomJSON] = [:]) -> String {
        var fields = fields
        fields["type"] = .string(type)
        let encoder = JSONEncoder()
        encoder.outputFormatting = .withoutEscapingSlashes
        return (try? encoder.encode(RoomJSON.object(fields))).map { String(decoding: $0, as: UTF8.self) } ?? "{}"
    }

    static func hello(name: String, key: String?, listens: Bool = true) -> String {
        var fields: [String: RoomJSON] = ["v": .number(Double(version)), "name": .string(line(name, limit: nameLimit))]
        fields["key"] = key.map(RoomJSON.string)
        if !listens { fields["listens"] = .bool(false) }
        return text("hello", fields)
    }

    static func time(id: Int) -> String { text("time", ["id": .number(Double(id))]) }
    static func settings(open: Bool) -> String { text("settings", ["open": .bool(open)]) }
    static func listens(_ listens: Bool) -> String { text("listens", ["listens": .bool(listens)]) }
    static func leave() -> String { text("leave") }
    static func close() -> String { text("close") }

    static func now(_ now: RoomNow, queue: [Track]?, by: [Int?] = []) -> String {
        var fields: [String: RoomJSON] = [
            "index": .number(Double(now.index)), "position": .number((min(day, max(0, now.position)) * 1000).rounded() / 1000),
            "playing": .bool(now.playing), "at": .number(now.at.rounded()),
        ]
        fields["queue"] = queue.map { songs in
            .array(songs.enumerated().map { place, track in
                guard by.indices.contains(place), let person = by[place], case .object(var song) = written(track) else { return written(track) }
                song["by"] = .number(Double(person))
                return .object(song)
            })
        }
        return text("now", fields)
    }

    /// Nil when there's nothing in it for the others (only the device's own files).
    static func ask(_ ask: RoomAsk) -> String? {
        func songs(_ name: String, _ tracks: [Track]) -> String? {
            let shared = tracks.filter(isSong)
            guard !shared.isEmpty else { return nil }
            return text("ask", ["do": .string(name), "tracks": .array(shared[RoomQueue.around(shared, index: 0)].map(written))])
        }
        func number(_ value: Int) -> RoomJSON { .number(Double(value)) }
        switch ask {
        case .play: return text("ask", ["do": .string("play")])
        case .pause: return text("ask", ["do": .string("pause")])
        case .next: return text("ask", ["do": .string("next")])
        case .previous: return text("ask", ["do": .string("previous")])
        case .seek(let position): return text("ask", ["do": .string("seek"), "position": .number(min(day, max(0, position)))])
        case .jump(let index, let videoID):
            return text("ask", ["do": .string("jump"), "index": number(index), "videoId": .string(videoID)])
        case .remove(let index, let videoID):
            return text("ask", ["do": .string("remove"), "index": number(index), "videoId": .string(videoID)])
        case .move(let from, let to, let videoID):
            return text("ask", ["do": .string("move"), "from": number(from), "to": number(to), "videoId": .string(videoID)])
        case .add(let tracks): return songs("add", tracks)
        case .playNext(let tracks): return songs("playNext", tracks)
        case .insert: return nil
        case .start(let all, let first):
            // The song to start from, or the first one after it that the others can have.
            let shared = all.indices.filter { isSong(all[$0]) }
            guard !shared.isEmpty else { return nil }
            let tracks = shared.map { all[$0] }, index = shared.firstIndex { $0 >= first } ?? 0
            let window = RoomQueue.around(tracks, index: index)
            return text("ask", ["do": .string("start"), "tracks": .array(tracks[window].map(written)), "index": number(index - window.lowerBound)])
        }
    }

    /// Texts cut a little more than the service does, so that a hundred songs fit in a message.
    static func written(_ track: Track) -> RoomJSON {
        var fields: [String: RoomJSON] = [
            "videoId": .string(track.videoId ?? ""), "title": .string(line(track.title, limit: 120)),
            "artists": .array(artists(of: track).prefix(6).map { .string(line($0, limit: 80)) }),
        ]
        fields["album"] = track.album.map { .string(line($0, limit: 120)) }
        fields["duration"] = track.duration.map(RoomJSON.number)
        fields["artwork"] = track.artworkURL.map(\.absoluteString).flatMap { $0.utf8.count <= 300 ? .string($0) : nil }
        fields["artistId"] = track.artistID.map(RoomJSON.string)
        fields["albumId"] = track.albumID.map(RoomJSON.string)
        return .object(fields)
    }

    /// A track holds its artists in one text, and the first of them apart.
    private static func artists(of track: Track) -> [String] {
        // (Without one, the text says so in this device's language.)
        guard !track.primaryArtist.isEmpty else { return [] }
        let first = track.primaryArtist + ", "
        guard track.artist.hasPrefix(first) else { return [track.artist] }
        return [track.primaryArtist] + track.artist.dropFirst(first.count).components(separatedBy: ", ")
    }
}

/// The part of a long queue that a room gets: mostly what comes next, as many songs as a message takes.
enum RoomQueue {
    private static let songs = 100
    private static let bytes = 58_000

    static func around(_ tracks: [Track], index: Int) -> Range<Int> {
        guard !tracks.isEmpty else { return 0..<0 }
        let at = min(max(0, index), tracks.count - 1), end = tracks.count - 1
        var first = at, last = at, total = size(tracks[at])
        while last - first + 1 < songs {
            // Four after for each one before, and all of one side once the other has run out.
            let before = first > 0 && (last == end || last - at >= 4 * (at - first + 1))
            guard before || last < end else { break }
            let next = before ? first - 1 : last + 1
            total += size(tracks[next])
            if total > bytes { break }
            if before { first = next } else { last = next }
        }
        return first..<(last + 1)
    }

    /// Who added each song of a queue that was `before` with `by` and is `now`: a song that was there keeps its person (alike
    /// ones in their order), one of `asked` is who asked's, and is taken from there. Any other is nobody's in particular: the
    /// holder's player adds songs by itself too, when the queue is about to end.
    static func whose(_ before: [Track], by: [Int?], now: [Track], asked: inout [(videoID: String?, by: Int)]) -> [Int?] {
        func person(_ place: Int) -> Int? { by.indices.contains(place) ? by[place] : nil }
        var whose = [Int?](repeating: nil, count: now.count)
        // What didn't move, at the beginning and at the end; between them, song by song.
        let shorter = min(before.count, now.count)
        var first = 0, last = 0
        while first < shorter, before[first].videoId == now[first].videoId {
            whose[first] = person(first)
            first += 1
        }
        while last < shorter - first, before[before.count - 1 - last].videoId == now[now.count - 1 - last].videoId {
            whose[now.count - 1 - last] = person(before.count - 1 - last)
            last += 1
        }
        var left: [String?: [Int?]] = [:]
        for place in first..<(before.count - last) { left[before[place].videoId, default: []].append(person(place)) }
        for place in first..<(now.count - last) {
            let videoID = now[place].videoId
            if left[videoID]?.isEmpty == false {
                whose[place] = left[videoID]!.removeFirst()
            } else if let found = asked.firstIndex(where: { $0.videoID == videoID }) {
                whose[place] = asked.remove(at: found).by
            }
        }
        return whose
    }

    /// (With room for who added it.)
    private static func size(_ track: Track) -> Int {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .withoutEscapingSlashes
        return ((try? encoder.encode(RoomMessages.written(track)))?.count ?? 0) + 16
    }
}

/// JSON as it is: a number is never taken for a boolean, nor a text for a number (`JSONSerialization` would).
enum RoomJSON: Codable, Equatable {
    case null, bool(Bool), number(Double), string(String), array([RoomJSON]), object([String: RoomJSON])

    init(from decoder: Decoder) throws {
        let value = try decoder.singleValueContainer()
        if value.decodeNil() { self = .null }
        else if let bool = try? value.decode(Bool.self) { self = .bool(bool) }
        else if let number = try? value.decode(Double.self) { self = .number(number) }
        else if let string = try? value.decode(String.self) { self = .string(string) }
        else if let array = try? value.decode([RoomJSON].self) { self = .array(array) }
        else { self = .object(try value.decode([String: RoomJSON].self)) }
    }

    func encode(to encoder: Encoder) throws {
        var value = encoder.singleValueContainer()
        switch self {
        case .null: try value.encodeNil()
        case .bool(let bool): try value.encode(bool)
        // Whole numbers without a decimal point: the service wants an integer where one goes.
        case .number(let number): if let whole = Int(exactly: number) { try value.encode(whole) } else { try value.encode(number) }
        case .string(let string): try value.encode(string)
        case .array(let array): try value.encode(array)
        case .object(let object): try value.encode(object)
        }
    }

    subscript(name: String) -> RoomJSON? {
        if case .object(let object) = self { return object[name] }
        return nil
    }

    var isNull: Bool { self == .null }
    var bool: Bool? { if case .bool(let value) = self { return value } else { return nil } }
    var number: Double? { if case .number(let value) = self { return value } else { return nil } }
    var string: String? { if case .string(let value) = self { return value } else { return nil } }
    var array: [RoomJSON]? { if case .array(let value) = self { return value } else { return nil } }
}
