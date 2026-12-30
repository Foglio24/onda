import Foundation

/// "Statistiche di ascolto": when the music plays, from the listening log. A month or everything: the minutes by the hour of
/// the day and by the day of the week, a month's days, and the days in a row with music. It counts as the recap does
/// (`MonthlyRecap`): a play belongs to the hour and the day it started in.
struct ListeningStats: Equatable, Sendable {
    struct Song: Equatable, Sendable, Identifiable {
        let id: String
        let title: String
        let artist: String
        let listens: Int
    }

    let minutes: Int
    let listens: Int
    /// The days with at least one listen.
    let activeDays: Int
    /// 24, from midnight.
    let minutesByHour: [Int]
    /// 7, from Sunday (as `Calendar.weekdaySymbols`).
    let minutesByWeekday: [Int]
    /// Each day of the month, from the 1st; empty for everything.
    let minutesByDay: [Int]
    /// The days in a row with music up to today (or yesterday: today isn't over), and the most ever.
    let streak: Int
    let bestStreak: Int

    /// The minutes of a day with music.
    var minutesADay: Int { activeDays == 0 ? 0 : Int((Double(minutes) / Double(activeDays)).rounded()) }

    /// `month` holds a moment of the month; nil: everything.
    static func make(events: [ListenEvent], month: Date?, now: Date = .now, calendar: Calendar = .current) -> ListeningStats {
        let plays = ListenHistory.merged(events.sorted { $0.date < $1.date })
        let interval = month.flatMap { calendar.dateInterval(of: .month, for: $0) }
        let chosen = plays.filter { play in interval.map { play.date >= $0.start && play.date < $0.end } ?? true }
        var hours = [Double](repeating: 0, count: 24), weekdays = [Double](repeating: 0, count: 7)
        var days = [Double](repeating: 0, count: month.flatMap { calendar.range(of: .day, in: .month, for: $0)?.count } ?? 0)
        for play in chosen {
            let parts = calendar.dateComponents([.hour, .weekday, .day], from: play.date)
            let seconds = max(0, play.listened)
            if let hour = parts.hour, hours.indices.contains(hour) { hours[hour] += seconds }
            if let weekday = parts.weekday, weekdays.indices.contains(weekday - 1) { weekdays[weekday - 1] += seconds }
            if let day = parts.day, days.indices.contains(day - 1) { days[day - 1] += seconds }
        }
        let counted = chosen.filter(ListenHistory.counts)
        let everyDay = Set(plays.filter(ListenHistory.counts).map { calendar.startOfDay(for: $0.date) })
        let (streak, best) = streaks(everyDay, now: now, calendar: calendar)
        func rounded(_ seconds: Double) -> Int { Int((seconds / 60).rounded()) }
        return ListeningStats(minutes: rounded(chosen.reduce(0) { $0 + max(0, $1.listened) }), listens: counted.count,
                              activeDays: Set(counted.map { calendar.startOfDay(for: $0.date) }).count,
                              minutesByHour: hours.map(rounded), minutesByWeekday: weekdays.map(rounded),
                              minutesByDay: days.map(rounded), streak: streak, bestStreak: best)
    }

    /// The songs listened to on the day holding `date`, the most listened first. `title` finds the title of a play recorded
    /// without one; a song without a title is left out.
    static func songs(events: [ListenEvent], on date: Date, calendar: Calendar = .current, title: (String) -> String? = { _ in nil }) -> [Song] {
        guard let day = calendar.dateInterval(of: .day, for: date) else { return [] }
        let plays = ListenHistory.merged(events.sorted { $0.date < $1.date }).filter { $0.date >= day.start && $0.date < day.end && ListenHistory.counts($0) }
        var order: [String] = [], byID: [String: (title: String?, artist: String, listens: Int)] = [:]
        for play in plays {
            if byID[play.videoId] == nil { order.append(play.videoId) }
            var entry = byID[play.videoId] ?? (play.title, play.artist, 0)
            entry.listens += 1
            entry.title = entry.title ?? play.title
            byID[play.videoId] = entry
        }
        let songs = order.compactMap { id -> Song? in
            guard let entry = byID[id], let name = entry.title ?? title(id), !name.isEmpty else { return nil }
            return Song(id: id, title: name, artist: entry.artist, listens: entry.listens)
        }
        return songs.enumerated().sorted { $0.element.listens != $1.element.listens ? $0.element.listens > $1.element.listens : $0.offset < $1.offset }.map(\.element)
    }

    private static func streaks(_ days: Set<Date>, now: Date, calendar: Calendar) -> (Int, Int) {
        // (The day after, by the calendar: a day the clocks change isn't 24 hours.)
        func next(_ day: Date, _ step: Int) -> Date { calendar.startOfDay(for: calendar.date(byAdding: .day, value: step, to: day) ?? day) }
        var best = 0
        for day in days where !days.contains(next(day, -1)) {
            var length = 1, last = day
            while case let following = next(last, 1), following != last, days.contains(following) { length += 1; last = following }
            best = max(best, length)
        }
        var streak = 0, day = calendar.startOfDay(for: now)
        if !days.contains(day) { day = next(day, -1) }
        while days.contains(day) { streak += 1; day = next(day, -1) }
        return (streak, best)
    }
}
