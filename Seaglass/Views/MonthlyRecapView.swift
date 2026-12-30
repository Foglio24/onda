import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// The recap of a month or a year as a story (9:16): what `MonthlyRecap` found, drawn for an image (see
/// `StoryImage`). Nothing in it reads the environment, so the image is the same wherever it is made.
struct RecapStoryCard: View {
    let recap: MonthlyRecap
    let tint: Color

    private var periodName: String {
        recap.isYear ? recap.start.formatted(.dateTime.year())
            : recap.start.formatted(.dateTime.month(.wide).year()).capitalized(with: .current)
    }

    var body: some View {
        ZStack {
            LinearGradient(colors: [tint.mix(with: .black, by: 0.1), tint.mix(with: .black, by: 0.62), Color.black],
                           startPoint: .top, endPoint: .bottom)
            Circle().fill(.white.opacity(0.09)).frame(width: 340).offset(x: 150, y: -260)
            Circle().fill(.white.opacity(0.05)).frame(width: 280).offset(x: -160, y: 250)
            VStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 8) {
                    Image(systemName: "waveform")
                        .font(.system(size: 15, weight: .bold))
                    Text(verbatim: "Seaglass")
                        .font(.system(size: 15, weight: .bold))
                    Spacer(minLength: 8)
                    // Whoever sees the shared image can find the app.
                    Text(verbatim: SeaglassSite.host)
                        .font(.system(size: 11, weight: .medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .opacity(0.75)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(recap.isYear ? "Il tuo anno" : "Il tuo mese")
                        .font(.system(size: 13, weight: .bold))
                        .textCase(.uppercase)
                        .opacity(0.75)
                    Text(periodName)
                        .font(.system(size: 34, weight: .heavy))
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                }
                if recap.listens == 0 {
                    empty
                } else if recap.hasFewListens {
                    few
                } else {
                    full
                }
                Spacer(minLength: 0)
                if let from = recap.coveredFrom {
                    Text("Ascolti registrati su questo dispositivo dal \(from.formatted(date: .long, time: .omitted)).")
                        .font(.system(size: 11, weight: .medium))
                        .opacity(0.7)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(28)
            .foregroundStyle(.white)
        }
        .frame(width: StoryImage.size.width, height: StoryImage.size.height)
        .clipped()
        .environment(\.colorScheme, .dark)
    }

    private var full: some View {
        VStack(alignment: .leading, spacing: 18) {
            VStack(alignment: .leading, spacing: 0) {
                Text(recap.minutes.formatted())
                    .font(.system(size: 64, weight: .black))
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                Text("minuti di ascolto")
                    .font(.system(size: 16, weight: .semibold))
                Text("\(recap.listens) ascolti · \(recap.artistCount) artisti")
                    .font(.system(size: 13, weight: .medium))
                    .opacity(0.75)
                    .padding(.top, 4)
            }
            if recap.isYear { year } else { month }
        }
    }

    /// The year's months, then its artists and songs side by side.
    @ViewBuilder private var year: some View {
        months
        HStack(alignment: .top, spacing: 16) {
            ranking("Artisti", recap.topArtists.map(\.name))
            ranking("Brani", recap.topSongs.map(\.title))
        }
        if let found = recap.discoveries, !found.isEmpty {
            Text("\(found.count) artisti ascoltati per la prima volta")
                .font(.system(size: 13, weight: .semibold))
                .opacity(0.85)
        }
    }

    /// The minutes month by month: the busiest in white, with its name.
    @ViewBuilder private var months: some View {
        if let busiest = recap.busiestMonth, let most = recap.minutesByMonth.max() {
            let names = Calendar.current.standaloneMonthSymbols, initials = Calendar.current.veryShortStandaloneMonthSymbols
            VStack(alignment: .leading, spacing: 6) {
                Text("Il mese con più musica: \(names.indices.contains(busiest - 1) ? names[busiest - 1] : "")")
                    .font(.system(size: 13, weight: .semibold))
                    .opacity(0.85)
                    .lineLimit(1)
                HStack(alignment: .bottom, spacing: 6) {
                    ForEach(recap.minutesByMonth.indices, id: \.self) { index in
                        VStack(spacing: 3) {
                            UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4)
                                .fill(.white.opacity(index + 1 == busiest ? 1 : 0.4))
                                .frame(height: max(2, 40 * CGFloat(recap.minutesByMonth[index]) / CGFloat(most)))
                            Text(verbatim: initials.indices.contains(index) ? initials[index] : "")
                                .font(.system(size: 10, weight: .semibold))
                                .opacity(0.7)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
            }
        }
    }

    private func ranking(_ title: LocalizedStringKey, _ names: [String]) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title)
                .font(.system(size: 13, weight: .bold))
                .textCase(.uppercase)
                .opacity(0.75)
            ForEach(names.indices, id: \.self) { place in
                Text(verbatim: "\(place + 1)  \(names[place])")
                    .font(.system(size: 14, weight: .bold))
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private var month: some View {
        Group {
            VStack(alignment: .leading, spacing: 8) {
                Text("Artisti più ascoltati")
                    .font(.system(size: 13, weight: .bold))
                    .textCase(.uppercase)
                    .opacity(0.75)
                ForEach(Array(recap.topArtists.enumerated()), id: \.offset) { place, artist in
                    HStack(spacing: 10) {
                        Text(verbatim: "\(place + 1)")
                            .font(.system(size: 15, weight: .heavy))
                            .frame(width: 18, alignment: .leading)
                            .opacity(0.7)
                        Text(artist.name)
                            .font(.system(size: 17, weight: .bold))
                            .lineLimit(1)
                        Spacer(minLength: 6)
                        Text("\(artist.listens) ascolti")
                            .font(.system(size: 12, weight: .medium))
                            .opacity(0.75)
                            .lineLimit(1)
                    }
                }
            }
            if let song = recap.topSongs.first {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Brano del mese")
                        .font(.system(size: 13, weight: .bold))
                        .textCase(.uppercase)
                        .opacity(0.75)
                    Text(song.title)
                        .font(.system(size: 17, weight: .bold))
                        .lineLimit(1)
                    Text(song.artist)
                        .font(.system(size: 13, weight: .medium))
                        .opacity(0.75)
                        .lineLimit(1)
                }
            }
            discoveries
        }
    }

    @ViewBuilder private var discoveries: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text("Nuove scoperte")
                .font(.system(size: 13, weight: .bold))
                .textCase(.uppercase)
                .opacity(0.75)
            if let found = recap.discoveries {
                if found.isEmpty {
                    Text("Nessun artista nuovo questo mese")
                        .font(.system(size: 15, weight: .semibold))
                } else {
                    Text("\(found.count) artisti ascoltati per la prima volta")
                        .font(.system(size: 15, weight: .semibold))
                    Text(found.prefix(3).joined(separator: " · "))
                        .font(.system(size: 13, weight: .medium))
                        .opacity(0.8)
                        .lineLimit(1)
                }
            } else {
                Text("Si contano dal mese dopo l'inizio dei dati.")
                    .font(.system(size: 13, weight: .medium))
                    .opacity(0.8)
            }
        }
    }

    private var few: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Pochi ascolti, per ora")
                .font(.system(size: 30, weight: .heavy))
                .fixedSize(horizontal: false, vertical: true)
            Text(recap.isYear
                 ? "\(recap.listens) ascolti e \(recap.minutes) minuti quest'anno: la classifica compare da \(MonthlyRecap.fewListens) ascolti."
                 : "\(recap.listens) ascolti e \(recap.minutes) minuti questo mese: la classifica compare da \(MonthlyRecap.fewListens) ascolti.")
                .font(.system(size: 15, weight: .medium))
                .opacity(0.85)
                .fixedSize(horizontal: false, vertical: true)
            if let artist = recap.topArtists.first {
                Text("Finora più di tutti: \(artist.name)")
                    .font(.system(size: 15, weight: .bold))
                    .lineLimit(1)
            }
        }
    }

    private var empty: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(recap.isYear ? "Ancora nessun ascolto quest'anno" : "Ancora nessun ascolto questo mese")
                .font(.system(size: 30, weight: .heavy))
                .fixedSize(horizontal: false, vertical: true)
            Text("Il riepilogo si riempie con la musica che ascolti in Seaglass.")
                .font(.system(size: 15, weight: .medium))
                .opacity(0.85)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// The recap: the card for the month or the year chosen, shared through the system's menu or saved, as
/// the listener chooses.
struct MonthlyRecapView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.interfaceStyle) private var style
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @State private var isYear = LaunchScene.opensYearRecap
    @State private var month: Date
    @State private var year: Date
    @State private var image: UIImage?
    @State private var fileName = "Seaglass"
    @State private var message: String?
    /// Seaglass's plays and the ones brought from Spotify's history (see `SpotifyHistory`): at first only the
    /// log's, at once, then the archive's too.
    @State private var events: [ListenEvent]
    @State private var months: [Date]
    @State private var years: [Date]
    @State private var choosingHistory = false
    @State private var readingHistory = false

    init() {
        let events = LaunchScene.recapPreviewEvents ?? (SpotifyHistory.shared.events + ListeningLog.shared.events)
        let months = MonthlyRecap.months(events: events), years = MonthlyRecap.years(events: events)
        _events = State(initialValue: events)
        _months = State(initialValue: months)
        _years = State(initialValue: years)
        _month = State(initialValue: months.first ?? .now)
        _year = State(initialValue: years.first ?? .now)
    }

    private var tint: Color { style.isFlat ? ClassicPalette.accent : accent.color }
    private var period: RecapPeriod { isYear ? .year(year) : .month(month) }
    private var title: LocalizedStringKey { isYear ? "Il tuo anno" : "Riepilogo del mese" }

    /// Titles the library knows, for plays recorded without one (before 1.37.0).
    private static func titles() -> [String: String] {
        let library = Library.shared
        var titles: [String: String] = [:]
        for track in library.history + library.liked + library.downloads + library.playlists.flatMap(\.tracks) {
            if let id = track.videoId, titles[id] == nil { titles[id] = track.title }
        }
        return titles
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    Picker("Riepilogo del mese", selection: $isYear) {
                        Text("Mese").tag(false)
                        Text("Anno").tag(true)
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                    .frame(maxWidth: 340)
                    if isYear, years.count > 1 {
                        Picker("Anno", selection: $year) {
                            ForEach(years, id: \.self) { Text($0.formatted(.dateTime.year())).tag($0) }
                        }
                        .pickerStyle(.menu)
                    } else if !isYear, months.count > 1 {
                        Picker("Mese", selection: $month) {
                            ForEach(months, id: \.self) { start in
                                Text(start.formatted(.dateTime.month(.wide).year())).tag(start)
                            }
                        }
                        .pickerStyle(.menu)
                    }
                    Group {
                        if let image {
                            Image(uiImage: image)
                                .resizable()
                                .scaledToFit()
                                .accessibilityLabel(Text(title))
                        } else {
                            ProgressView()
                                .frame(maxWidth: .infinity)
                                .aspectRatio(9 / 16, contentMode: .fit)
                        }
                    }
                    .frame(maxWidth: 340)
                    .clipShape(.rect(cornerRadius: 26, style: .continuous))
                    .shadow(color: .black.opacity(0.25), radius: 18, y: 8)

                    StoryImageActions(image: image, name: fileName, title: title)
                        .frame(maxWidth: 340)

                    NavigationLink {
                        ListeningStatsView(events: events, months: months, month: isYear ? months.first ?? .now : month,
                                           titles: Self.titles(), tint: tint)
                    } label: {
                        Label("Statistiche di ascolto", systemImage: "chart.bar.xaxis")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.large)
                    .frame(maxWidth: 340)

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Solo dati registrati su questo dispositivo: un ascolto conta da 30 secondi in su (metà di un brano più breve di un minuto), un brano ripreso dove era rimasto conta una volta, pause e salti nel brano non aggiungono ascolti. Le demo non contano.")
                        Text("L'immagine resta sul dispositivo finché non scegli tu di condividerla o salvarla.")
                    }
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: 340, alignment: .leading)

                    spotifyHistorySection
                        .frame(maxWidth: 340, alignment: .leading)
                }
                .padding(20)
                .frame(maxWidth: .infinity)
            }
            .background {
                if style.isFlat { FlatBackground() } else { BrowseBackground() }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fine") { dismiss() }
                }
            }
            .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("OK", role: .cancel) {}
            }
        }
        .tint(tint)
        .task { await reload() }
        .task(id: Drawing(period: period, plays: events.count)) { await render() }
    }

    /// Spotify's own history, from the files of its data download, added to the recap.
    private var spotifyHistorySection: some View {
        let history = SpotifyHistory.shared
        return VStack(alignment: .leading, spacing: 10) {
            if !isYear, history.hasPlays(in: period.interval()) {
                Text("Questo mese comprende ascolti importati dalla tua cronologia di Spotify.")
                    .font(.footnote.weight(.semibold))
            }
            Button { choosingHistory = true } label: {
                if readingHistory {
                    HStack(spacing: 8) {
                        ProgressView()
                        Text("Lettura della cronologia…")
                    }
                } else {
                    Label("Aggiungi la cronologia di Spotify…", systemImage: "clock.arrow.circlepath")
                }
            }
            .disabled(readingHistory)
            Text("Chiedi i tuoi dati a Spotify (Account › Privacy: «Cronologia streaming estesa», o i dati dell'account), apri lo zip che ricevi in File e scegli i file JSON della cronologia. Restano su questo dispositivo.")
                .font(.footnote)
                .foregroundStyle(.secondary)
            if !history.isEmpty {
                Button("Elimina gli ascolti importati da Spotify", role: .destructive) {
                    history.removeAll()
                    Task { await reload() }
                }
                .font(.footnote)
            }
        }
        .fileImporter(isPresented: $choosingHistory, allowedContentTypes: [.json], allowsMultipleSelection: true) { result in
            if case .success(let urls) = result { importHistory(urls) }
        }
    }

    /// Reads the files away from the main thread (a full history is a few files of several megabytes),
    /// then adds their plays.
    private func importHistory(_ urls: [URL]) {
        readingHistory = true
        Task {
            let plays = await Task.detached(priority: .userInitiated) { () -> [SpotifyPlay] in
                var plays: [SpotifyPlay] = []
                for url in urls {
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    // A file of the data download is a few megabytes: a far larger one isn't one.
                    guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size < 200_000_000,
                          let data = try? Data(contentsOf: url) else { continue }
                    plays += SpotifyHistory.plays(in: data)
                }
                return plays
            }.value
            let added = SpotifyHistory.shared.add(plays)
            readingHistory = false
            await reload()
            message = plays.isEmpty
                ? String(localized: "Questi file non contengono ascolti di Spotify: scegli i file StreamingHistory o Streaming_History_Audio.")
                : String(localized: "\(added) ascolti aggiunti dalla cronologia di Spotify.")
        }
    }

    /// What the picture is of: drawn again when it changes.
    private struct Drawing: Equatable {
        let period: RecapPeriod
        let plays: Int
    }

    private func reload() async {
        guard LaunchScene.recapPreviewEvents == nil else { return }
        let all = SpotifyHistory.shared.events + (await ListeningLog.shared.allPlays())
        events = all
        months = MonthlyRecap.months(events: all)
        years = MonthlyRecap.years(events: all)
        if !months.contains(month) { month = months.first ?? .now }
        if !years.contains(year) { year = years.first ?? .now }
    }

    private func render() async {
        let events = self.events, period = self.period, titles = Self.titles()
        // Away from the main thread: with Spotify's whole history they are tens of thousands of plays.
        let recap = await Task.detached(priority: .userInitiated) { MonthlyRecap.make(events: events, period: period) { titles[$0] } }.value
        guard !Task.isCancelled else { return }
        fileName = recap.fileName()
        image = StoryImage.render(RecapStoryCard(recap: recap, tint: tint))
        if LaunchScene.isActive, let image {
            print("recap: card \(Int(image.size.width * image.scale))×\(Int(image.size.height * image.scale)), "
                  + "\(recap.listens) listens, \(recap.minutes) min, file \(recap.fileName())")
        }
    }
}
