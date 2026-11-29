import SwiftUI
import WebKit

/// "Importa dal tuo account Spotify": sign in on Spotify's own page (the first time), tick the
/// playlists, and each one becomes a Seaglass playlist of the songs found on YouTube Music.
struct SpotifyImportSheet: View {
    /// The playlists made, and why the import stopped early, if it did.
    let onFinished: (SpotifyAccountImport.Result) -> Void

    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var session = SpotifySession.shared
    @ObservedObject private var spotify = SpotifyAccountImport.shared
    @ObservedObject private var matcher = PlaylistImporter.shared
    @State private var playlists: [SpotifyPlaylist]?
    @State private var selected = Set<String>()
    @State private var importing = false
    @State private var error: String?
    @State private var work: Task<Void, Never>?
    /// Each imported playlist stays linked to Spotify and is updated from it (see `SpotifySync`).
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
                    Button("Annulla") { work?.cancel(); dismiss() }
                }
                if playlists != nil, !importing {
                    ToolbarItem(placement: .primaryAction) {
                        Menu {
                            Button("Esci da Spotify", role: .destructive) { signOut() }
                        } label: { Image(systemName: "ellipsis.circle") }
                    }
                }
            }
        }
        .task { if playlists == nil && error == nil { load() } }
        .onAppear {
            // The web view is the sheet's while it is open (a sync running stops first: see `load`).
            SpotifySync.shared.sheetIsOpen = true
        }
        .onDisappear {
            work?.cancel()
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
        } else if let playlists, !importing {
            List {
                Section {
                    ForEach(playlists) { playlist in
                        Button {
                            if selected.contains(playlist.id) { selected.remove(playlist.id) } else { selected.insert(playlist.id) }
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: selected.contains(playlist.id) ? "checkmark.circle.fill" : "circle")
                                    .foregroundStyle(selected.contains(playlist.id) ? Color.accentColor : .secondary)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(playlist.name).foregroundStyle(.primary).lineLimit(1)
                                    if keepInSync, SpotifySync.shared.unlinkedImport(named: playlist.name) != nil {
                                        Text("Già in Seaglass: verrà collegata e aggiornata, senza copiarla di nuovo")
                                            .font(.caption).foregroundStyle(Color.accentColor).lineLimit(2)
                                    } else if let owner = playlist.owner {
                                        Text(owner).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                    }
                                }
                            }
                        }
                    }
                } footer: {
                    Text("Scegli le playlist da copiare in Seaglass. Ogni brano viene cercato su YouTube Music.")
                }
                Section {
                    Toggle("Tieni sincronizzate con Spotify", isOn: $keepInSync)
                } footer: {
                    Text("Quando apri Seaglass (al massimo ogni 6 ore, o con «Sincronizza ora» sulla playlist), i brani aggiunti su Spotify vengono aggiunti anche qui e quelli tolti su Spotify vengono tolti. Le modifiche fatte in Seaglass restano; su Spotify non viene cambiato niente.")
                }
            }
            .safeAreaInset(edge: .bottom) {
                Button { startImport(playlists.filter { selected.contains($0.id) }) } label: {
                    Text("Importa \(selected.count) playlist").frame(maxWidth: .infinity)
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

    private var progressText: String {
        [spotify.status, importing ? matcher.status : nil].compactMap { $0 }.joined(separator: "\n")
    }

    private func load() {
        error = nil
        work?.cancel()
        work = Task {
            await SpotifySync.shared.stop()
            do {
                playlists = try await spotify.playlists()
            } catch is CancellationError {
                return
            } catch {
                self.error = error.localizedDescription
            }
        }
    }

    private func startImport(_ chosen: [SpotifyPlaylist]) {
        importing = true
        work?.cancel()
        work = Task {
            do {
                let result = try await spotify.importPlaylists(chosen, keepInSync: keepInSync)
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
        work = Task {
            await spotify.signOut()
            playlists = nil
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
