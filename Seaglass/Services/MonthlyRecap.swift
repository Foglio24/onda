import Foundation

/// The listening log's plays as listens: what counts, and what is one listen.
enum ListenHistory {
    /// A listen that counts: at least 30 seconds, or half of a song shorter than a minute. A song
    /// started and left at once isn't listened to.
    static func counts(_ event: ListenEvent) -> Bool {
        event.listened >= min(30, max(1, (event.length ?? 60) / 2))
    }

    /// The log's plays with a song taken up again where it was left joined into one listen. Since
    /// 1.37.0 the player does it as it records (`ListeningLog.start(_:resuming:)`), and its plays
    /// (the ones with a title) are taken as they are: two are two listens. The plays recorded before
    /// (no title) were two when a session restored after the app was closed carried on: two of them,
    /// of the same song in a row, the second within 12 hours of the first, that together are no
    /// longer than the song (and 15 seconds) are one listen. A song played whole twice stays two.
    static func merged(_ events: [ListenEvent]) -> [ListenEvent] {
        var result: [ListenEvent] = []
        result.reserveCapacity(events.count)
        for event in events {
            if var last = result.last, last.title == nil, event.title == nil, last.videoId == event.videoId,
               event.date >= last.date, event.date.timeIntervalSince(last.date) < 12 * 3600,
               last.listened + event.listened <= (last.length ?? event.length ?? .infinity) + 15 {
                last.listened += event.listened
                last.skipped = last.skipped && event.skipped
                result[result.count - 1] = last
            } else {
                result.append(event)
            }
        }
        return result
    }
}

/// What a recap is of: the month, or the whole year, holding a moment.
enum RecapPeriod: Hashable, Sendable {
    case month(Date)
    case year(Date)

    func interval(_ calendar: Calendar = .current) -> DateInterval {
        switch self {
        case .month(let date): return calendar.dateInterval(of: .month, for: date) ?? DateInterval(start: date, duration: 0)
        case .year(let date): return calendar.dateInterval(of: .year, for: date) ?? DateInterval(start: date, duration: 0)
        }
    }
}

/// A month or a year of listening as the listening log recorded it on this device: only what the log and its
/// archive hold (plays with their artist, length listened and, since 1.37.0, title), nothing estimated.
struct MonthlyRecap: Equatable, Sendable {
    struct Artist: Equatable, Sendable {
        let name: String
        let listens: Int
        let minutes: Int
    }

    struct Song: Equatable, Sendable {
        let videoId: String
        let title: String
        let artist: String
        let listens: Int
    }

    let period: RecapPeriod
    /// The period's first moment, and the part of it the log covers: from its start, or from the
    /// log's first play when that falls inside it.
    let start: Date
    let coveredFrom: Date?
    /// The log's first play on this device (nil: it holds none).
    let logStart: Date?
    let listens: Int
    let minutes: Int
    let artistCount: Int
    let topArtists: [Artist]
    /// The most listened songs whose title is known (plays recorded before this version have none,
    /// unless the library knows the song).
    let topSongs: [Song]
    /// Artists listened to in the period and never before in the log; nil when the log doesn't reach
    /// back before it, so a first time can't be told.
    let discoveries: [String]?
    /// A year's minutes in each of its months; empty for a month.
    let minutesByMonth: [Int]

    var isYear: Bool { !minutesByMonth.isEmpty }
    /// The year's month with the most minutes, from 1; nil for a month, and for a year without listening.
    var busiestMonth: Int? {
        guard let most = minutesByMonth.max(), most > 0 else { return nil }
        return minutesByMonth.firstIndex(of: most).map { $0 + 1 }
    }

    /// "Seaglass 2026-07", or "Seaglass 2026": the name of its picture's file, by this device's calendar.
    func fileName(_ calendar: Calendar = .current) -> String {
        let parts = calendar.dateComponents([.year, .month], from: start)
        let month = isYear ? "" : String(format: "-%02d", parts.month ?? 1)
        return "Seaglass \(parts.year ?? 0)\(month)"
    }

    /// Fewer listens than this are few: no ranking is shown for them.
    static let fewListens = 10
    var hasFewListens: Bool { listens < Self.fewListens }

    /// The recap of the month holding `date`. `title` finds a song's title for a play recorded
    /// without one (from the library).
    static func make(events: [ListenEvent], month date: Date, calendar: Calendar = .current,
                     title: (String) -> String? = { _ in nil }) -> MonthlyRecap {
        make(events: events, period: .month(date), calendar: calendar, title: title)
    }

    static func make(events: [ListenEvent], period: RecapPeriod, calendar: Calendar = .current,
                     title: (String) -> String? = { _ in nil }) -> MonthlyRecap {
        let interval = period.interval(calendar)
        let plays = ListenHistory.merged(events.sorted { $0.date < $1.date })
        let logStart = plays.first?.date
        // An interval holds its end too: a play at the next one's first moment isn't of this one.
        let inPeriod = plays.filter { $0.date >= interval.start && $0.date < interval.end }
        let counted = inPeriod.filter(ListenHistory.counts)
        let seconds = inPeriod.reduce(0) { $0 + max(0, $1.listened) }

        var byArtist: [String: (name: String, listens: Int, seconds: Double)] = [:]
        for play in counted {
            let key = Self.key(play.artist)
            guard !key.isEmpty else { continue }
            var entry = byArtist[key] ?? (play.artist.trimmingCharacters(in: .whitespacesAndNewlines), 0, 0)
            entry.listens += 1
            entry.seconds += play.listened
            byArtist[key] = entry
        }
        let artists = byArtist.values
            .sorted { $0.listens != $1.listens ? $0.listens > $1.listens
                : $0.seconds != $1.seconds ? $0.seconds > $1.seconds : $0.name < $1.name }
            .map { Artist(name: $0.name, listens: $0.listens, minutes: Int(($0.seconds / 60).rounded())) }

        var bySong: [String: (title: String?, artist: String, listens: Int, first: Date)] = [:]
        for play in counted {
            var entry = bySong[play.videoId] ?? (play.title, play.artist, 0, play.date)
            entry.listens += 1
            if entry.title == nil { entry.title = play.title }
            bySong[play.videoId] = entry
        }
        let songs = bySong.compactMap { id, entry -> (Song, Date)? in
            guard let name = entry.title ?? title(id), !name.isEmpty else { return nil }
            return (Song(videoId: id, title: name, artist: entry.artist, listens: entry.listens), entry.first)
        }
        .sorted { $0.0.listens != $1.0.listens ? $0.0.listens > $1.0.listens : $0.1 < $1.1 }
        .map(\.0)

        var discoveries: [String]?
        if let logStart, logStart < interval.start {
            let before = Set(plays.filter { $0.date < interval.start }.map { Self.key($0.artist) })
            discoveries = artists.filter { !before.contains(Self.key($0.name)) }.map(\.name)
        }
        let coveredFrom = logStart.map { max($0, interval.start) }.flatMap { $0 < interval.end ? $0 : nil }
        var byMonth: [Int] = []
        if case .year = period {
            // Not every calendar has twelve.
            var totals = [Double](repeating: 0, count: max(12, calendar.range(of: .month, in: .year, for: interval.start)?.count ?? 12))
            for play in inPeriod {
                let month = calendar.component(.month, from: play.date) - 1
                if totals.indices.contains(month) { totals[month] += max(0, play.listened) }
            }
            byMonth = totals.map { Int(($0 / 60).rounded()) }
        }
        return MonthlyRecap(period: period, start: interval.start, coveredFrom: coveredFrom, logStart: logStart,
                            listens: counted.count, minutes: Int((seconds / 60).rounded()), artistCount: byArtist.count,
                            topArtists: Array(artists.prefix(5)), topSongs: Array(songs.prefix(byMonth.isEmpty ? 3 : 5)),
                            discoveries: discoveries, minutesByMonth: byMonth)
    }

    /// The months with plays in the log, the most recent first (the current one always first).
    static func months(events: [ListenEvent], now: Date = .now, calendar: Calendar = .current) -> [Date] {
        var months = Set<Date>()
        if let current = calendar.dateInterval(of: .month, for: now)?.start { months.insert(current) }
        for event in events {
            if let start = calendar.dateInterval(of: .month, for: event.date)?.start { months.insert(start) }
        }
        return months.sorted(by: >)
    }

    /// The years with plays, the most recent first (the current one always first).
    static func years(events: [ListenEvent], now: Date = .now, calendar: Calendar = .current) -> [Date] {
        var years: [Date] = []
        for month in months(events: events, now: now, calendar: calendar) {
            if let start = calendar.dateInterval(of: .year, for: month)?.start, years.last != start { years.append(start) }
        }
        return years
    }

    /// Artists as one whatever their case and spacing.
    private static func key(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }
}
