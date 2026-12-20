import SwiftUI

/// "Importa dal tuo account YouTube": the playlists of the YouTube account linked on the account page,
/// with its liked videos first, to tick and copy into the library (see `YouTubeImport`). Signed out, it
/// signs in; not linked yet (or no longer), it opens the account page where YouTube is linked, and
/// reads the list again on the way back.
struct YouTubeImportSheet: View {
    /// The playlists made or updated.
    let onFinished: ([Playlist]) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.webAuthenticationSession) private var webAuthenticationSession
    @ObservedObject private var account = AccountService.shared
    @State private var listing: YouTubeAccountData.Listing?
    @State private var imported: Set<String> = []
    @State private var problem: YouTubeImport.Problem?
    @State private var loading = false
    @State private var selected = Set<String>()
    /// The playlist being imported.
    @State private var current: String?
    @State private var work: Task<Void, Never>?

    private var liked: YouTubeImport.Item {
        YouTubeImport.Item(id: YouTubeAccountData.liked, title: String(localized: "Video che ti piacciono"), count: nil, thumbnail: nil)
    }

    var body: some View {
        NavigationStack {
            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .navigationTitle("Account YouTube")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Annulla") { work?.cancel(); dismiss() }
                    }
                }
        }
        .task(id: account.isSignedIn) { if account.isSignedIn { load() } }
        .onChange(of: scenePhase) { _, phase in
            // Back from the account page, where YouTube was linked.
            if phase == .active, problem == .notLinked || problem == .reconnect { load() }
        }
        .onDisappear { work?.cancel() }
        #if targetEnvironment(macCatalyst)
        .frame(minWidth: 480, minHeight: 560)
        #endif
    }

    @ViewBuilder private var content: some View {
        if !account.isSignedIn {
            message("Accedi al tuo account Seaglass per collegare YouTube.") {
                Button("Accedi o crea un account") {
                    Task { await account.signIn(using: webAuthenticationSession) }
                }
                .buttonStyle(.borderedProminent)
            }
        } else if let current {
            VStack(spacing: 14) {
                ProgressView()
                Text("Importazione di «\(current)»…").multilineTextAlignment(.center).foregroundStyle(.secondary)
            }
            .padding(24)
        } else if loading {
            ProgressView()
        } else if let problem {
            switch problem {
            case .notLinked, .notSignedIn:
                message("Collega il tuo account YouTube nella pagina del tuo account Seaglass, poi torna qui per scegliere le playlist.") {
                    Button("Collega YouTube") { linkYouTube() }.buttonStyle(.borderedProminent)
                    Button("Riprova") { load() }
                }
            case .reconnect:
                message("Google non dà più accesso a Seaglass: collega di nuovo il tuo account YouTube.") {
                    Button("Collega di nuovo") { linkYouTube() }.buttonStyle(.borderedProminent)
                    Button("Riprova") { load() }
                }
            case .quota:
                message("YouTube ha raggiunto il limite di richieste per oggi: riprova domani.") {
                    Button("Riprova") { load() }.buttonStyle(.borderedProminent)
                }
            case .unavailable:
                message("YouTube non risponde. Riprova più tardi.") {
                    Button("Riprova") { load() }.buttonStyle(.borderedProminent)
                }
            }
        } else if let listing {
            List {
                Section {
                    row(liked)
                    ForEach(listing.playlists) { row($0) }
                } footer: {
                    VStack(alignment: .leading, spacing: 8) {
                        if listing.playlists.isEmpty {
                            Text("Nessuna playlist nel tuo account YouTube.")
                        }
                        Text("Scegli le playlist da copiare in Seaglass. Seaglass le legge soltanto: non cambia nulla sul tuo account YouTube.")
                        if !imported.isEmpty {
                            Text("Importate di nuovo, le playlist ricevono i brani nuovi; quello che hai cambiato in Seaglass resta.")
                        }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                Button { startImport(listing) } label: {
                    Text("Importa (\(selected.count))").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(selected.isEmpty)
                .padding()
                .background(.bar)
            }
        } else {
            ProgressView()
        }
    }

    private func message<Actions: View>(_ text: LocalizedStringKey, @ViewBuilder actions: () -> Actions) -> some View {
        VStack(spacing: 16) {
            Image(systemName: "play.rectangle.on.rectangle")
                .font(.system(size: 40))
                .foregroundStyle(.secondary)
            Text(text).multilineTextAlignment(.center).foregroundStyle(.secondary)
            actions()
        }
        .padding(24)
    }

    /// A playlist to tick: its songs, or that it was imported before and gets the new ones.
    private func row(_ item: YouTubeImport.Item) -> some View {
        Button {
            if selected.contains(item.id) { selected.remove(item.id) } else { selected.insert(item.id) }
        } label: {
            HStack(spacing: 12) {
                Image(systemName: selected.contains(item.id) ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(selected.contains(item.id) ? Color.accentColor : .secondary)
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title).foregroundStyle(.primary).lineLimit(1)
                    if imported.contains(item.id) {
                        Text("Già importata: riceverà i brani nuovi").font(.caption).foregroundStyle(Color.accentColor).lineLimit(2)
                    } else if let count = item.count {
                        Text("\(count) brani").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                if item.id == YouTubeAccountData.liked {
                    Image(systemName: "hand.thumbsup").foregroundStyle(.secondary)
                }
            }
        }
    }

    private func linkYouTube() {
        Task {
            if let url = await account.signedInPage(view: "youtube") { openURL(url) }
        }
    }

    private func load() {
        guard account.isSignedIn, !loading else { return }
        loading = true
        problem = nil
        work?.cancel()
        work = Task {
            defer { loading = false }
            do {
                listing = try await YouTubeImport.playlists()
                imported = YouTubeImport.imported()
            } catch let failure as YouTubeImport.Problem {
                problem = failure
            } catch {
                // Cancelled: the sheet closed.
            }
        }
    }

    private func startImport(_ listing: YouTubeAccountData.Listing) {
        let items = ([liked] + listing.playlists).filter { selected.contains($0.id) }
        work?.cancel()
        work = Task {
            var playlists: [Playlist] = []
            defer { current = nil }
            do {
                for item in items {
                    current = item.title
                    do {
                        playlists.append(try await YouTubeImport.importPlaylist(item, title: item.title))
                    } catch YouTubeImport.Problem.unavailable {
                        // A playlist made private or deleted since is skipped; the account's problems stop the rest.
                        continue
                    }
                }
            } catch let failure as YouTubeImport.Problem {
                guard !playlists.isEmpty else {
                    problem = failure
                    return
                }
            } catch {
                // Cancelled: what was imported stays.
                return
            }
            onFinished(playlists)
            dismiss()
        }
    }
}
