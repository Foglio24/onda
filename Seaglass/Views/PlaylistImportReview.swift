import SwiftUI

/// The report is stored with the playlist, so closing the sheet never loses the missing songs.
struct PlaylistImportReviewView: View {
    let playlistID: UUID
    @EnvironmentObject private var library: Library
    @ObservedObject private var importer = PlaylistImporter.shared
    @ObservedObject private var sync = SpotifySync.shared
    @ObservedObject private var resume = ImportResume.shared
    @State private var error: String?

    var body: some View {
        Group {
            if let playlist = library.playlist(playlistID), let report = playlist.importReport {
                List {
                    Section {
                        LabeledContent { Text(verbatim: String(playlist.tracks.count)) } label: { Text("Brani nella playlist") }
                        LabeledContent { Text(verbatim: String(report.entries.count)) } label: { Text("Elementi letti") }
                        LabeledContent { Text(verbatim: String(report.pending.count)) } label: { Text("Da controllare") }
                        if report.mayBeTruncated, sync.link(of: playlistID) != nil {
                            Label("Per ora ci sono i primi 100 brani: gli altri arrivano con la prossima sincronizzazione con Spotify.", systemImage: "arrow.triangle.2.circlepath")
                        } else if report.mayBeTruncated {
                            Label("Spotify potrebbe aver mostrato solo i primi 100 brani. Controlla la playlist originale; per importare una lista più lunga usa un file Spotify JSON o CSV.", systemImage: "exclamationmark.triangle.fill")
                                .foregroundStyle(.orange)
                        }
                    }
                    let searchable = sync.searchable(in: playlist)
                    if !searchable.isEmpty { searchAgain(refused: searchable.contains { $0.issue == .searchFailed }) }
                    if report.pending.isEmpty {
                        Section { Label("Nessun brano da controllare", systemImage: "checkmark.circle") }
                    } else {
                        Section("Da controllare") {
                            ForEach(report.pending) { entry in
                                if entry.issue == .unavailable || entry.issue == .unsupported {
                                    entryLabel(entry)
                                } else {
                                    NavigationLink { PlaylistImportAlternativesView(playlistID: playlistID, entry: entry) } label: {
                                        entryLabel(entry)
                                    }
                                }
                            }
                            .onDelete { offsets in
                                for index in offsets { library.ignoreImportedTrack(report.pending[index].id, in: playlistID) }
                            }
                        }
                    }
                    if !report.ignored.isEmpty {
                        Section("Ignorati") {
                            ForEach(report.ignored) { entry in
                                HStack {
                                    entryLabel(entry)
                                    Spacer()
                                    Button("Recupera") { library.restoreImportedTrack(entry.id, in: playlistID) }
                                        .buttonStyle(.borderless)
                                }
                            }
                        }
                    }
                }
                .scrollContentBackground(.hidden)
                .background { BrowseBackground() }
                // The wait is over: the songs are being looked up again.
                .onChange(of: resume.next) { if resume.next == nil { error = nil } }
                .navigationTitle("Importazione")
                .navigationBarTitleDisplayMode(.inline)
            } else {
                ContentUnavailableView("Riepilogo non disponibile", systemImage: "music.note.list")
            }
        }
    }

    /// The songs YouTube Music gave no answer for, looked up again all together instead of one by one; with
    /// them the ones it said it doesn't have, as its last answers before a refusal can be empty.
    private func searchAgain(refused: Bool) -> some View {
        Section {
            Button {
                error = nil
                Task {
                    do { try await importer.searchAgain(playlistID) { _ in true } }
                    catch { self.error = await ImportResume.notice() ?? error.localizedDescription }
                }
            } label: {
                if let status = importer.status {
                    HStack(spacing: 10) {
                        ProgressView()
                        Text(status).monospacedDigit()
                    }
                } else {
                    Label("Cerca di nuovo i brani mancanti", systemImage: "arrow.clockwise")
                }
            }
            .disabled(importer.status != nil)
        } footer: {
            if let error {
                Text(error).foregroundStyle(.orange)
            } else if refused, let next = resume.next {
                Text("YouTube Music per ora non accetta altre ricerche. Seaglass cerca da sola i brani che mancano dalle \(ImportResume.clock(next.timeIntervalSinceNow)), quando è aperta.")
            } else if !refused {
                Text("Cerca i brani non trovati e quelli la cui ricerca non è riuscita, e aggiunge quelli che trova.")
            } else {
                Text("YouTube Music ha smesso di rispondere durante l'importazione. Aspetta qualche minuto, poi cercali di nuovo tutti insieme.")
            }
        }
    }

    private func entryLabel(_ entry: PlaylistImportEntry) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(entry.original.title).font(.body.weight(.medium))
            Text(entry.original.artist).font(.subheadline).foregroundStyle(.secondary)
            Text(issueText(entry.issue)).font(.caption).foregroundStyle(.secondary)
        }
        .padding(.vertical, 3)
    }

    private func issueText(_ issue: PlaylistImportEntry.Issue?) -> String {
        switch issue {
        case .some(.notFound): return String(localized: "Non trovato: scegli un'alternativa")
        case .some(.searchFailed): return String(localized: "Ricerca non riuscita: riprova")
        case .some(.duplicate): return String(localized: "Già presente nella playlist")
        case .some(.unavailable): return String(localized: "Dati del brano non disponibili")
        case .some(.unsupported): return String(localized: "Elemento non musicale non importato")
        case nil: return ""
        }
    }
}

private struct PlaylistImportAlternativesView: View {
    let playlistID: UUID
    let entry: PlaylistImportEntry
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var results: [Track] = []
    @State private var searching = false
    @State private var searched = false
    @State private var error: String?
    /// YouTube Music is refusing: when this search is made again, by itself.
    @State private var restEnds: Date?
    @State private var duplicate = false

    var body: some View {
        List {
            Section("Brano originale") {
                VStack(alignment: .leading, spacing: 4) {
                    Text(entry.original.title).font(.headline)
                    Text(entry.original.artist).foregroundStyle(.secondary)
                }
            }
            Section {
                HStack {
                    TextField("Titolo e artista", text: $query)
                        .submitLabel(.search)
                        .onSubmit { Task { await search() } }
                    Button("Cerca") { Task { await search() } }.disabled(searching)
                }
            } footer: {
                Text("Scegli il brano che corrisponde, oppure modifica la ricerca.")
            }
            Section("Risultati su YouTube Music") {
                if searching {
                    ProgressView()
                } else if let restEnds {
                    Text("YouTube Music per ora non accetta altre ricerche. Seaglass cerca di nuovo da sola alle \(ImportResume.clock(restEnds.timeIntervalSinceNow)), se lasci aperta questa pagina.")
                        .foregroundStyle(.secondary)
                } else if let error {
                    Text(error).foregroundStyle(.secondary)
                    Button("Riprova") { Task { await search() } }
                } else if searched && results.isEmpty {
                    Text("Nessun risultato. Prova a modificare la ricerca.").foregroundStyle(.secondary)
                } else {
                    ForEach(results) { track in
                        Button {
                            switch library.resolveImportedTrack(entry.id, in: playlistID, with: track) {
                            case .added: dismiss()
                            case .alreadyPresent: duplicate = true
                            case .missing: dismiss()
                            }
                        } label: {
                            HStack(spacing: 12) {
                                ArtworkView(track: track, size: 48)
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(track.title).font(.body.weight(.medium)).lineLimit(2)
                                    Text(track.subtitle).font(.subheadline).foregroundStyle(.secondary).lineLimit(2)
                                }
                                Spacer()
                                if let duration = track.duration, duration.isFinite, duration > 0 {
                                    Text(verbatim: String(format: "%d:%02d", Int(duration) / 60, Int(duration) % 60))
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                            }
                            .foregroundStyle(.primary)
                        }
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .navigationTitle("Scegli un'alternativa")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            query = "\(entry.original.primaryArtist) \(entry.original.title)".trimmingCharacters(in: .whitespaces)
            await search()
        }
        .task(id: restEnds) {
            guard let restEnds else { return }
            try? await Task.sleep(for: .seconds(max(0, restEnds.timeIntervalSinceNow) + 1))
            if !Task.isCancelled { await search() }
        }
        .alert("Brano già presente", isPresented: $duplicate) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Questo brano è già nella playlist. Puoi scegliere un'altra versione oppure ignorare la voce nel riepilogo.")
        }
    }

    @MainActor
    private func search() async {
        guard !searching else { return }
        searching = true
        defer { searching = false; searched = true }
        error = nil
        do {
            results = try await InnerTube.shared.importSuggestions(for: entry.original, query: query)
            restEnds = nil
        } catch {
            results = []
            self.error = error.localizedDescription
            restEnds = await ImportPace.shared.restLeft.map { Date(timeIntervalSinceNow: $0) }
        }
    }
}
