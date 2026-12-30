import SwiftUI
import WebKit

/// "Importa dal tuo account Spotify": sign in on Spotify's own page (the first time), tick what to bring
/// (the liked songs, playlists, the ones Spotify made for the user, saved albums, followed artists and
/// podcasts), and each becomes Seaglass's own, its songs found on YouTube Music.
///
/// With `linking`, "Collega a Spotify" on a playlist's page (or Preferiti's): one Spotify playlist is chosen
/// and that Seaglass playlist follows it, instead of a new one being made.
struct SpotifyImportSheet: View {
    /// The playlist to link (`SpotifySync.likedID`: Preferiti, to the liked songs); nil to import.
    var linking: UUID?
    /// What was made, and why the import stopped early, if it did.
    let onFinished: (SpotifyAccountImport.Result) -> Void

    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var session = SpotifySession.shared
    @ObservedObject private var spotify = SpotifyAccountImport.shared
    @ObservedObject private var matcher = PlaylistImporter.shared
    @State private var library: SpotifyLibraryContents?
    /// The playlists Spotify made for the user, from its Home (asked once the library shows).
    @State private var home: [SpotifyPlaylist] = []
    @State private var homeTask: Task<Void, Never>?
    /// Spotify URIs; the liked songs are `SpotifyLink.likedURI`.
    @State private var selected = Set<String>()
    @State private var importing = false
    @State private var error: String?
    @State private var work: Task<Void, Never>?
    /// Each imported playlist, and Preferiti, stays linked to Spotify and is updated from it (see `SpotifySync`).
    @AppStorage("spotify.keepInSync") private var keepInSync = true

    var body: some View {
        NavigationStack {
            ZStack {
                // The web page stays under the sheet's content the whole time: Spotify's own
                // sign-in at first, and the player that answers the queries afterwards.
                SpotifyWebHost()
                if !session.showsLogin || error != nil {
                    content
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(Color(.systemBackground))
                } else {
                    VStack {
                        Spacer()
                        Text("Seaglass non vede la tua password: l'accesso avviene nella pagina di Spotify. L'accesso con Google potrebbe non funzionare qui: usa email e password.")
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                            .padding(10)
                            .frame(maxWidth: .infinity)
                            .background(.regularMaterial)
                    }
                }
            }
            .navigationTitle("Account Spotify")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Annulla") { work?.cancel(); homeTask?.cancel(); dismiss() }
                }
                if library != nil, !importing {
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            Button("Esci da Spotify", role: .destructive) { signOut() }
                        } label: { Image(systemName: "ellipsis.circle") }
                    }
                }
            }
        }
        .task { if library == nil && error == nil { load() } }
        .onAppear {
            // The web view is the sheet's while it is open (a sync running stops first: see `load`).
            SpotifySync.shared.sheetIsOpen = true
        }
        .onDisappear {
            work?.cancel()
            homeTask?.cancel()
            spotify.end()
            SpotifySync.shared.sheetIsOpen = false
        }
        #if targetEnvironment(macCatalyst)
        .frame(minWidth: 480, minHeight: 620)
        #endif
    }

    @ViewBuilder private var content: some View {
        if let error {
            VStack(spacing: 16) {
                Text(error).multilineTextAlignment(.center).foregroundStyle(.secondary)
                Button("Riprova") { load() }.buttonStyle(.borderedProminent)
            }
            .padding(24)
        } else if let library, !importing {
            List {
                // Offered also when the library didn't say how many there are (read with playlists only).
                if linking == nil ? (library.likedCount ?? 1) > 0 : linking == SpotifySync.likedID {
                    Section {
                        row(SpotifyLink.likedURI, title: String(localized: "Brani che ti piacciono"),
                            subtitle: library.likedCount.map { String(localized: "\($0) brani") },
                            note: SpotifySync.shared.link(of: SpotifySync.likedID) != nil
                                ? String(localized: "Già collegati ai Preferiti: verranno aggiornati") : nil)
                    } footer: {
                        Text("Vanno nei Preferiti di Seaglass, insieme a quelli che hai già.")
                    }
                }
                if linking != SpotifySync.likedID, !library.playlists.isEmpty {
                    Section {
                        ForEach(library.playlists) { playlist($0) }
                    } header: {
                        header("Playlist", ids: library.playlists.map(\.uri))
                    } footer: {
                        if let linkedName {
                            Text("Scegli la playlist di Spotify con cui tenere sincronizzata «\(linkedName)». I brani che hai già restano.")
                        } else {
                            Text("Scegli le playlist da copiare in Seaglass. Ogni brano viene cercato su YouTube Music.")
                        }
                    }
                }
                if linking != SpotifySync.likedID, !home.isEmpty {
                    Section {
                        ForEach(home) { playlist($0) }
                    } header: {
                        header("Fatte per te da Spotify", ids: home.map(\.uri))
                    } footer: {
                        Text("Discover Weekly, Release Radar e i Daily Mix cambiano ogni settimana: tenendole sincronizzate, in Seaglass cambiano con loro.")
                    }
                }
                if linking == nil, !library.albums.isEmpty {
                    Section {
                        ForEach(library.albums) { album in
                            row(album.uri, title: album.name, subtitle: album.artists.joined(separator: ", "))
                        }
                    } header: {
                        header("Album salvati", ids: library.albums.map(\.uri))
                    } footer: {
                        Text("Vanno negli album della Libreria, se YouTube Music ha lo stesso album dello stesso artista.")
                    }
                }
                if linking == nil, !library.artists.isEmpty {
                    Section {
                        ForEach(library.artists) { artist in
                            row(artist.uri, title: artist.name, subtitle: nil)
                        }
                    } header: {
                        header("Artisti che segui", ids: library.artists.map(\.uri))
                    } footer: {
                        Text("Li seguirai anche in Seaglass, e la Home partirà da loro per i consigli.")
                    }
                }
                if linking == nil, !library.shows.isEmpty {
                    Section {
                        ForEach(library.shows) { show in
                            row(show.uri, title: show.name, subtitle: show.publisher)
                        }
                    } header: {
                        header("Podcast", ids: library.shows.map(\.uri))
                    } footer: {
                        Text("Li seguirai in Seaglass, se YouTube Music ha un podcast con lo stesso nome.")
                    }
                }
                Section {
                    if linking == nil { Toggle("Tieni sincronizzate con Spotify", isOn: $keepInSync) }
                } footer: {
                    Text("Quando apri Seaglass (al massimo ogni 6 ore, o con «Sincronizza ora» sulla playlist), i brani aggiunti su Spotify vengono aggiunti anche qui e quelli tolti su Spotify vengono tolti. Le modifiche fatte in Seaglass restano; su Spotify non viene cambiato niente.")
                }
            }
            .safeAreaInset(edge: .bottom) {
                Button { startImport(selection(from: library)) } label: {
                    Group {
                        if linking == nil { Text("Importa la selezione (\(selected.count))") } else { Text("Collega") }
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(selected.isEmpty)
                .padding()
                .background(.bar)
            }
        } else {
            VStack(spacing: 14) {
                ProgressView()
                Text(progressText).multilineTextAlignment(.center).foregroundStyle(.secondary)
            }
            .padding(24)
        }
    }

    /// The name of the playlist being linked (nil when importing, or for Preferiti).
    private var linkedName: String? { linking.flatMap { Library.shared.playlist($0)?.name } }

    private func playlist(_ playlist: SpotifyPlaylist) -> some View {
        var note: String?
        if linking == nil, keepInSync {
            if SpotifySync.shared.unlinkedImport(named: playlist.name) != nil {
                note = String(localized: "Già in Seaglass: verrà collegata e aggiornata, senza copiarla di nuovo")
            } else if SpotifySync.shared.mayHaveCopy(named: playlist.name) {
                note = String(localized: "In Seaglass c'è una playlist con questo nome: se ha gli stessi brani verrà collegata, senza copiarla di nuovo")
            }
        }
        return row(playlist.uri, title: playlist.name, subtitle: playlist.owner, note: note)
    }

    /// A row to tick; `note`, in the accent colour, replaces the subtitle.
    private func row(_ id: String, title: String, subtitle: String?, note: String? = nil) -> some View {
        Button {
            if selected.contains(id) { selected.remove(id) }
            // A playlist follows one Spotify playlist: choosing another takes its place.
            else if linking != nil { selected = [id] }
            else { selected.insert(id) }
        } label: {
            HStack(spacing: 12) {
                Image(systemName: selected.contains(id) ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(selected.contains(id) ? Color.accentColor : .secondary)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(.primary).lineLimit(1)
                    if let note {
                        Text(note).font(.caption).foregroundStyle(Color.accentColor).lineLimit(2)
                    } else if let subtitle, !subtitle.isEmpty {
                        Text(subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
            }
        }
    }

    /// A section's title, with a button that ticks (or unticks) all of it.
    private func header(_ title: LocalizedStringKey, ids: [String]) -> some View {
        let all = !ids.isEmpty && ids.allSatisfy { selected.contains($0) }
        return HStack {
            Text(title)
            Spacer()
            if linking == nil {
                Group {
                    if all {
                        Button("Nessuno") { selected.subtract(ids) }
                    } else {
                        Button("Tutti") { selected.formUnion(ids) }
                    }
                }
                .font(.caption.weight(.semibold))
                .textCase(nil)
            }
        }
    }

    private func selection(from library: SpotifyLibraryContents) -> SpotifySelection {
        var selection = SpotifySelection()
        selection.liked = selected.contains(SpotifyLink.likedURI)
        selection.playlists = (library.playlists + home).filter { selected.contains($0.uri) }
        selection.albums = library.albums.filter { selected.contains($0.uri) }
        selection.artists = library.artists.filter { selected.contains($0.uri) }
        selection.shows = library.shows.filter { selected.contains($0.uri) }
        return selection
    }

    private var progressText: String {
        [spotify.status, importing ? matcher.status : nil].compactMap { $0 }.joined(separator: "\n")
    }

    private func load() {
        error = nil
        work?.cancel()
        homeTask?.cancel()
        work = Task {
            await SpotifySync.shared.stop()
            do {
                let found = try await spotify.library()
                library = found
                chooseLinked(among: found.playlists)
                // The Home's playlists come after: reading them opens another page of the player.
                let known = Set(found.playlists.map(\.uri))
                homeTask = Task {
                    let made = await spotify.homePlaylists()
                    guard !Task.isCancelled else { return }
                    home = made.filter { !known.contains($0.uri) }
                }
            } catch is CancellationError {
                return
            } catch {
                self.error = error.localizedDescription
            }
        }
    }

    /// Linking, the choice is made already when it is plain: the liked songs for Preferiti, or the Spotify
    /// playlist with the same name.
    private func chooseLinked(among playlists: [SpotifyPlaylist]) {
        guard linking != nil, selected.isEmpty else { return }
        if linking == SpotifySync.likedID {
            selected = [SpotifyLink.likedURI]
        } else if let linkedName, let same = playlists.first(where: {
            $0.name.compare(linkedName, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
        }) {
            selected = [same.uri]
        }
    }

    private func startImport(_ chosen: SpotifySelection) {
        importing = true
        work?.cancel()
        work = Task {
            // The Home may still be loading in the same web page.
            await homeTask?.value
            do {
                let result: SpotifyAccountImport.Result
                if let linking, linking != SpotifySync.likedID {
                    guard let playlist = chosen.playlists.first else { importing = false; return }
                    result = try await spotify.link(linking, to: playlist)
                } else {
                    result = try await spotify.importSelection(chosen, keepInSync: linking != nil || keepInSync)
                }
                onFinished(result)
                dismiss()
            } catch is CancellationError {
                importing = false
            } catch {
                importing = false
                self.error = error.localizedDescription
            }
        }
    }

    private func signOut() {
        work?.cancel()
        homeTask?.cancel()
        work = Task {
            await spotify.signOut()
            library = nil
            home = []
            selected = []
            load()
        }
    }
}

/// Hosts the session's web view (one for the whole app: it holds the Spotify sign-in): in the import
/// sheet, and unseen behind the app while the sync reads Spotify (see `SpotifySync`).
/// The web view goes into a container of each host's own, and a host taken down lets it go only if it
/// still holds it: with two hosts for a moment (the sheet opening while a sync ends), the one going
/// away doesn't take the web view out of the other.
struct SpotifyWebHost: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let container = UIView()
        let web = SpotifySession.shared.webView
        web.removeFromSuperview()
        web.frame = container.bounds
        web.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        container.addSubview(web)
        return container
    }

    func updateUIView(_ container: UIView, context: Context) {}

    static func dismantleUIView(_ container: UIView, coordinator: ()) {
        let web = SpotifySession.shared.webView
        if web.superview === container { web.removeFromSuperview() }
    }
}
