import Charts
import SwiftUI

/// "Statistiche di ascolto", opened from the recap: when the music plays (see `ListeningStats`), for a month or for everything
/// the log holds. A day of the month's calendar shows the songs listened to on it.
struct ListeningStatsView: View {
    let events: [ListenEvent]
    let months: [Date]
    let tint: Color
    /// Titles the library knows, for plays recorded without one.
    let titles: [String: String]

    @Environment(\.interfaceStyle) private var style
    @State private var everything = false
    @State private var month: Date
    @State private var day: Int?
    @State private var stats: ListeningStats?
    @State private var songs: [ListeningStats.Song] = []

    private let calendar = Calendar.current

    init(events: [ListenEvent], months: [Date], month: Date, titles: [String: String], tint: Color) {
        self.events = events
        self.months = months
        self.titles = titles
        self.tint = tint
        _month = State(initialValue: month)
    }

    private struct Chosen: Equatable {
        let month: Date?
        let plays: Int
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                VStack(spacing: 14) {
                    Picker("Statistiche di ascolto", selection: $everything) {
                        Text("Mese").tag(false)
                        Text("Sempre").tag(true)
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                    if !everything, months.count > 1 {
                        Picker("Mese", selection: $month) {
                            ForEach(months, id: \.self) { Text($0.formatted(.dateTime.month(.wide).year())).tag($0) }
                        }
                        .pickerStyle(.menu)
                    }
                }
                .frame(maxWidth: .infinity)
                if let stats {
                    if stats.minutes == 0 {
                        Text("Le statistiche si riempiono con la musica che ascolti in Seaglass.")
                            .foregroundStyle(.secondary)
                    } else {
                        content(stats)
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 200)
                }
            }
            .padding(20)
            .frame(maxWidth: 560)
            .frame(maxWidth: .infinity)
        }
        .background {
            if style.isFlat { FlatBackground() } else { BrowseBackground() }
        }
        .navigationTitle("Statistiche di ascolto")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: month) { day = nil }
        .task(id: Chosen(month: everything ? nil : month, plays: events.count)) {
            let events = self.events, month = everything ? nil : self.month
            // Away from the main thread: with Spotify's whole history they are tens of thousands of plays.
            let made = await Task.detached(priority: .userInitiated) { ListeningStats.make(events: events, month: month) }.value
            if !Task.isCancelled { stats = made }
        }
        .task(id: day) {
            guard let day, let date = date(of: day) else { songs = []; return }
            let events = self.events, titles = self.titles
            let found = await Task.detached(priority: .userInitiated) { ListeningStats.songs(events: events, on: date) { titles[$0] } }.value
            if !Task.isCancelled { songs = found }
        }
    }

    @ViewBuilder private func content(_ stats: ListeningStats) -> some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: 2), spacing: 12) {
            tile(stats.minutes, "minuti di ascolto")
            tile(stats.minutesADay, "minuti nei giorni con musica")
            tile(stats.streak, "giorni di fila, fino a oggi")
            tile(stats.bestStreak, "giorni di fila, il record")
        }
        section("A che ora ascolti") {
            Chart(stats.minutesByHour.indices, id: \.self) { hour in
                BarMark(x: .value("Ora", hour), y: .value("Minuti", stats.minutesByHour[hour]), width: .ratio(0.7))
                    .cornerRadius(3)
                    .foregroundStyle(tint)
                    .accessibilityLabel(Text(hourName(hour)))
                    .accessibilityValue(Text("\(stats.minutesByHour[hour]) minuti"))
            }
            .chartXScale(domain: -0.5...23.5)
            .chartXAxis {
                AxisMarks(values: [0, 6, 12, 18]) { value in
                    AxisValueLabel { if let hour = value.as(Int.self) { Text(hourName(hour)) } }
                }
            }
            .frame(height: 150)
        }
        section("In che giorni ascolti") {
            Chart(weekdays, id: \.self) { index in
                BarMark(x: .value("Giorno", calendar.shortStandaloneWeekdaySymbols[index]), y: .value("Minuti", stats.minutesByWeekday[index]), width: .ratio(0.55))
                    .cornerRadius(4)
                    .foregroundStyle(tint)
                    .accessibilityLabel(Text(calendar.standaloneWeekdaySymbols[index]))
                    .accessibilityValue(Text("\(stats.minutesByWeekday[index]) minuti"))
            }
            .frame(height: 150)
        }
        if !everything, !stats.minutesByDay.isEmpty { days(stats) }
    }

    private func tile(_ value: Int, _ label: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value.formatted())
                .font(.title.weight(.bold))
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            Text(label)
                .font(.footnote)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(.primary.opacity(0.06), in: .rect(cornerRadius: 16, style: .continuous))
        .accessibilityElement(children: .combine)
    }

    private func section<Content: View>(_ title: LocalizedStringKey, @ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title).font(.headline).accessibilityAddTraits(.isHeader)
            content()
        }
    }

    /// The month as a calendar: the more music, the fuller the day's colour.
    private func days(_ stats: ListeningStats) -> some View {
        let most = max(1, stats.minutesByDay.max() ?? 1)
        return section("Giorno per giorno") {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 5), count: 7), spacing: 5) {
                ForEach(weekdays, id: \.self) { index in
                    Text(calendar.veryShortStandaloneWeekdaySymbols[index])
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                        .accessibilityHidden(true)
                        // (The days have the same numbers: two cells with one identity, and the grid leaves the second out.)
                        .id("weekday\(index)")
                }
                ForEach(0..<blanks, id: \.self) { index in Color.clear.id("blank\(index)") }
                ForEach(stats.minutesByDay.indices, id: \.self) { index in
                    let minutes = stats.minutesByDay[index]
                    Button { day = day == index + 1 ? nil : index + 1 } label: {
                        Text((index + 1).formatted())
                            .font(.footnote.weight(.medium))
                            .foregroundStyle(.primary)
                            .frame(maxWidth: .infinity, minHeight: 40)
                            .background(minutes == 0 ? AnyShapeStyle(.primary.opacity(0.05))
                                            : AnyShapeStyle(tint.opacity(0.15 + 0.5 * Double(minutes) / Double(most))),
                                        in: .rect(cornerRadius: 9, style: .continuous))
                            .overlay {
                                if day == index + 1 { RoundedRectangle(cornerRadius: 9, style: .continuous).strokeBorder(.primary, lineWidth: 2) }
                            }
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text(date(of: index + 1)?.formatted(date: .long, time: .omitted) ?? ""))
                    .accessibilityValue(Text("\(minutes) minuti"))
                    .accessibilityAddTraits(day == index + 1 ? .isSelected : [])
                    .id("day\(index)")
                }
            }
            if let day, stats.minutesByDay.indices.contains(day - 1), let date = date(of: day) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text(date.formatted(date: .long, time: .omitted)).font(.subheadline.weight(.semibold))
                        Spacer()
                        Text("\(stats.minutesByDay[day - 1]) minuti").font(.subheadline).foregroundStyle(.secondary)
                    }
                    ForEach(songs) { song in
                        HStack {
                            VStack(alignment: .leading, spacing: 1) {
                                Text(song.title).lineLimit(1)
                                Text(song.artist).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer(minLength: 8)
                            Text("\(song.listens) ascolti").font(.footnote).foregroundStyle(.secondary)
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                .padding(.top, 6)
            } else {
                Text("Scegli un giorno per vedere i brani ascoltati.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
    }

    /// The days of the week in this calendar's order, from 0 for Sunday.
    private var weekdays: [Int] { (0..<7).map { (calendar.firstWeekday - 1 + $0) % 7 } }

    /// The empty places before the month's 1st.
    private var blanks: Int {
        guard let first = date(of: 1) else { return 0 }
        return (calendar.component(.weekday, from: first) - calendar.firstWeekday + 7) % 7
    }

    private func date(of day: Int) -> Date? {
        guard let start = calendar.dateInterval(of: .month, for: month)?.start else { return nil }
        return calendar.date(byAdding: .day, value: day - 1, to: start)
    }

    private func hourName(_ hour: Int) -> String {
        let date = calendar.date(from: DateComponents(year: 2026, month: 1, day: 15, hour: hour)) ?? .now
        return date.formatted(.dateTime.hour())
    }
}
