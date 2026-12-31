import PhotosUI
import SwiftUI

struct PlaylistRow: View {
    let playlist: Playlist

    var body: some View {
        HStack(spacing: 14) {
            PlaylistArtwork(playlist: playlist, size: 56, cornerRadius: 13)
            VStack(alignment: .leading, spacing: 2) {
                Text(playlist.name)
                    .font(.body.weight(.medium))
                    .lineLimit(1)
                Text(playlist.countLabel)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
        }
    }
}

struct PlaylistDetailView: View {
    let playlistID: UUID

    @EnvironmentObject private var library: Library
    private var player: PlayerController { .shared }
    @EnvironmentObject private var downloads: DownloadManager
    @Environment(\.dismiss) private var dismiss
    @State private var showRename = false
    @State private var newName = ""
    @State private var confirmDelete = false
    @State private var confirmRemoveDownloads = false
    @State private var showPhotoPicker = false
    @State private var photoItem: PhotosPickerItem?
    @State private var showMix = false
    /// "Ordina per il mix" (see `MixOrderView`).
    @State private var showMixOrder = false
    /// "Collega a Spotify" (see `SpotifyImportSheet.linking`).
    @State private var showSpotifyLink = false
    @ObservedObject private var account = AccountService.shared
    @ObservedObject private var spotifySync = SpotifySync.shared
    /// The Mix is a Premium feature of its own: where Premium is needed and there is none, it explains it.
    @State private var paywall: PremiumFeature?

    /// Whether the Mix's transitions can be edited, which is done on the two songs' files. Where songs
    /// can't be downloaded, only between songs that already are.
    private func canEditMix(_ playlist: Playlist) -> Bool {
        Distribution.current.allowsDownloads || zip(playlist.tracks, playlist.tracks.dropFirst()).contains {
            downloads.isDownloaded($0) && downloads.isDownloaded($1)
        }
    }

    /// "Ordina per il mix" listens to the songs' files too: where they can't be downloaded, only for a
    /// playlist that is all on the device.
    private func canOrderForMix(_ playlist: Playlist) -> Bool {
        playlist.tracks.count >= 3
            && (Distribution.current.allowsDownloads || playlist.tracks.allSatisfy(SmartCollectionSource.isOnDevice))
    }

    private func openMix() {
        if account.unlocks(.playlistMix) { showMix = true } else { paywall = .playlistMix }
    }

    /// Reordering: the songs show handles to drag them by (and the delete button), and are not
    /// played, swiped or long-pressed meanwhile.
    @State private var editMode: EditMode = .inactive
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @Environment(\.interfaceStyle) private var style
    @Environment(\.colorScheme) private var scheme
    @Environment(\.horizontalSizeClass) private var sizeClass
    /// The cover's colour, and how far the page is scrolled, for the background (see `CoverPageBackdrop`).
    @State private var tone: CoverTone?
    @State private var scroll = PageScroll()
    /// "Scarica i nuovi brani", in the menu.
    @ObservedObject private var newSongs = NewSongDownloads.shared
    /// "Esporta": the file, once written.
    @State private var exported: ExportedFile?

    private var isEditing: Bool { editMode.isEditing }

    var body: some View {
        Group {
            if let playlist = library.playlist(playlistID) {
              ScrollViewReader { proxy in
                List {
                    header(playlist)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)

                    if let link = spotifySync.link(of: playlistID) {
                        SpotifyLinkRow(playlistID: playlistID, link: link)
                            .listRowBackground(Color.clear)
                    }

                    if let report = playlist.importReport,
                       !report.pending.isEmpty || report.mayBeTruncated || !report.ignored.isEmpty {
                        NavigationLink { PlaylistImportReviewView(playlistID: playlistID) } label: {
                            Label {
                                if report.pending.isEmpty { Text("Riepilogo importazione") }
                                else { Text("\(report.pending.count) brani da controllare") }
                            } icon: {
                                Image(systemName: "exclamationmark.circle.fill").foregroundStyle(.orange)
                            }
                        }
                        .listRowBackground(Color.clear)
                    }

                    if playlist.tracks.isEmpty {
                        Group {
                            if playlist.importReport?.pending.isEmpty == false {
                                Text("Nessun brano trovato automaticamente. Apri il riepilogo per scegliere le alternative.")
                            } else {
                                Text("La playlist è vuota. Aggiungi brani con il tasto ··· accanto a ogni canzone, oppure scorrendo un brano verso sinistra e toccando «Cambia».")
                            }
                        }
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .frame(maxWidth: .infinity)
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                    }

                    ForEach(Array(playlist.tracks.enumerated()), id: \.element.id) { position, track in
                        TrackRow(track: track, remove: {
                            library.removeTracks(atOffsets: IndexSet(integer: position), from: playlistID)
                        }) {
                            player.play(playlist.tracks, startAt: position, source: playlist.name, playlist: playlist.id)
                        }
                        .allowsHitTesting(!isEditing)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                    }
                    .onDelete { library.removeTracks(atOffsets: $0, from: playlistID) }
                    .onMove { library.moveTracks(fromOffsets: $0, toOffset: $1, in: playlistID) }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
                .tracksPageScroll(scroll)
                .environment(\.editMode, $editMode)
                .toolbar {
                    if isEditing {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Fine") { withAnimation { editMode = .inactive } }
                        }
                    } else if style == .seaglass, Distribution.current.allowsDownloads {
                        ToolbarItem(placement: .topBarTrailing) {
                            CollectionDownloadIcon(tracks: playlist.tracks, title: "Scarica tutta la playlist",
                                                   doneTitle: "Playlist scaricata")
                        }
                    } else if style == .onda, playlist.tracks.count >= 2 {
                        ToolbarItem(placement: .topBarTrailing) {
                            if canEditMix(playlist) {
                                Button { openMix() } label: {
                                    Label("Mix", systemImage: "slider.horizontal.3")
                                }
                            } else {
                                mixMenu(playlist)
                            }
                        }
                    }
                    // Classico's menu is in the row of buttons under the name.
                    if !isEditing, style != .classic || playlist.tracks.isEmpty {
                        ToolbarItem(placement: .topBarTrailing) {
                            Menu { menuItems(playlist) } label: { Image(systemName: "ellipsis") }
                                .accessibilityLabel(Text("Opzioni"))
                        }
                    }
                }
                .task {
                    // CI (`LaunchScene.scrollsPlaylistToEnd`): as far down as the list goes.
                    guard LaunchScene.scrollsPlaylistToEnd, let last = playlist.tracks.last else { return }
                    try? await Task.sleep(for: .seconds(1.5))
                    proxy.scrollTo(last.id, anchor: .top)
                }
              }
            } else {
                ContentUnavailableView("Playlist eliminata", systemImage: "music.note.list")
            }
        }
        .tint(style == .onda ? MaterialYou.primary : (style == .seaglass ? tone?.accent(scheme) ?? accent.color : accent.color))
        .background { CoverPageBackdrop(urls: library.playlist(playlistID)?.pageCoverURLs ?? [], scroll: scroll, tone: $tone) }
        // Onda's page never showed its name in the bar.
        .modifier(CoverPageTitle(title: style == .onda ? "" : library.playlist(playlistID)?.name ?? "", scroll: scroll))
        .onAppear {
            PlaylistUsage.noteOpened(playlistID)
            if LaunchScene.opensMixOrder { showMixOrder = true }
        }
        .photosPicker(isPresented: $showPhotoPicker, selection: $photoItem, matching: .images)
        .sheet(isPresented: $showMix) { PlaylistMixView(playlistID: playlistID).appEnvironment() }
        .sheet(isPresented: $showMixOrder) {
            if let playlist = library.playlist(playlistID) {
                MixOrderView(playlist: playlist)
                    .appEnvironment()
                    .classicPageSheet(ProcessInfo.processInfo.isMacCatalystApp)
            }
        }
        .sheet(isPresented: $showSpotifyLink) {
            SpotifyImportSheet(linking: playlistID) { _ in }
                .appEnvironment()
        }
        .premiumPaywall($paywall)
        .onChange(of: photoItem) { _, item in
            guard let item else { return }
            Task {
                if let data = try? await item.loadTransferable(type: Data.self) {
                    library.setCover(data, for: playlistID)
                }
                photoItem = nil
            }
        }
        .exports($exported)
        .alert("Rinomina playlist", isPresented: $showRename) {
            TextField("Nome", text: $newName)
            Button("Salva") { library.renamePlaylist(playlistID, to: newName) }
            Button("Annulla", role: .cancel) {}
        }
        .confirmationDialog("Eliminare questa playlist?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Elimina", role: .destructive) {
                library.deletePlaylist(playlistID)
                dismiss()
            }
        }
        .confirmationDialog("Rimuovere i brani scaricati di questa playlist?", isPresented: $confirmRemoveDownloads,
                            titleVisibility: .visible) {
            Button("Rimuovi download", role: .destructive) {
                if let playlist = library.playlist(playlistID) { downloads.removeAll(playlist.tracks) }
            }
        }
    }

    @ViewBuilder private func menuItems(_ playlist: Playlist) -> some View {
        Group {
            Button { showPhotoPicker = true } label: {
                Label("Cambia copertina", systemImage: "photo")
            }
            if playlist.coverFile != nil {
                Button { library.removeCover(for: playlistID) } label: {
                    Label("Usa le copertine dei brani", systemImage: "square.grid.2x2")
                }
            }
            Button {
                newName = playlist.name
                showRename = true
            } label: {
                Label("Rinomina", systemImage: "pencil")
            }
            if playlist.tracks.count >= 2 {
                Button { withAnimation { editMode = .active } } label: {
                    Label("Riordina i brani", systemImage: "arrow.up.arrow.down")
                }
            }
            if canOrderForMix(playlist) {
                Button { showMixOrder = true } label: {
                    Label("Ordina per il mix", systemImage: "wand.and.stars")
                }
            }
            if spotifySync.link(of: playlistID) != nil {
                Button { spotifySync.syncNow(playlistID) } label: {
                    Label("Sincronizza ora con Spotify", systemImage: "arrow.triangle.2.circlepath")
                }
                Button { spotifySync.unlink(playlistID) } label: {
                    Label("Scollega da Spotify", systemImage: "xmark.circle")
                }
            } else {
                Button {
                    guard account.unlocks(.playlistLinks) else { paywall = .playlistLinks; return }
                    showSpotifyLink = true
                } label: {
                    Label("Collega a Spotify", systemImage: "arrow.triangle.2.circlepath")
                }
            }
            if !playlist.tracks.isEmpty {
                Button { exported = .playlist(playlist) } label: {
                    Label("Esporta in un file", systemImage: "doc.badge.arrow.up")
                }
            }
            if Distribution.current.allowsDownloads,
               newSongs.kept.keeps(playlistID.uuidString) || playlist.tracks.contains(where: { downloads.isDownloaded($0) }) {
                Toggle(isOn: Binding { newSongs.kept.keeps(playlistID.uuidString) } set: { newSongs.setKept(playlistID.uuidString, $0) }) {
                    Label("Scarica i nuovi brani", systemImage: "arrow.down.to.line")
                }
            }
            if playlist.tracks.contains(where: { downloads.isDownloaded($0) }) {
                Button(role: .destructive) { confirmRemoveDownloads = true } label: {
                    Label("Rimuovi download", systemImage: "arrow.down.circle.dotted")
                }
            }
            Button(role: .destructive) { confirmDelete = true } label: {
                Label("Elimina playlist", systemImage: "trash")
            }
        }
    }

    @ViewBuilder private func header(_ playlist: Playlist) -> some View {
        if style == .onda {
            ondaHeader(playlist)
        } else {
            CoverPageHeader(title: playlist.name, details: summary(playlist), hasCover: !playlist.pageCoverURLs.isEmpty) { size in
                if style.isFlat {
                    Button { showPhotoPicker = true } label: { PlaylistArtwork(playlist: playlist, size: size, cornerRadius: 8) }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("Cambia copertina"))
                } else {
                    artworkButton(playlist, size: size)
                }
            } subtitle: {
                // Not "Playlist": that text names the library's list of playlists, plural in other languages.
                if style.isFlat { ownerRow } else { Text("La tua playlist") }
            } actions: {
                if !playlist.tracks.isEmpty {
                    if style.isFlat {
                        classicActionRow(playlist)
                    } else {
                        HStack(spacing: 10) {
                            PlayShuffleButtons(tracks: playlist.tracks, source: playlist.name, playlist: playlist.id)
                            if playlist.tracks.count >= 2 { mixMenu(playlist) }
                        }
                    }
                }
            }
        }
    }

    private func artworkButton(_ playlist: Playlist, size: CGFloat) -> some View {
        Button { showPhotoPicker = true } label: {
            PlaylistArtwork(playlist: playlist, size: size, cornerRadius: 28)
                .overlay(alignment: .bottomTrailing) {
                    Image(systemName: "camera.fill")
                        .font(.footnote.weight(.semibold))
                        // A badge on the cover: it grows with the text only so far, or it covers it.
                        .dynamicTypeSize(...DynamicTypeSize.xLarge)
                        .padding(9)
                        .glassEffect(.regular.interactive(), in: .circle)
                        .padding(7)
                }
                .shadow(color: .black.opacity(0.3), radius: 22, y: 12)
        }
        .buttonStyle(.browsePress)
        .accessibilityLabel(Text("Cambia copertina"))
    }

    private func ondaHeader(_ playlist: Playlist) -> some View {
        VStack(spacing: 16) {
            Button { showPhotoPicker = true } label: {
                PlaylistArtwork(playlist: playlist, size: 224, cornerRadius: MaterialYou.medium)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Cambia copertina"))

            VStack(alignment: .leading, spacing: 8) {
                Text(playlist.name)
                    .font(.largeTitle.weight(.medium))
                    .multilineTextAlignment(.leading)
                    .accessibilityAddTraits(.isHeader)
                ownerRow
                Text(summary(playlist))
                    .font(.footnote)
                    .foregroundStyle(ClassicPalette.secondaryText)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if !playlist.tracks.isEmpty { ondaActionRow(playlist) }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
    }

    /// Whose playlist it is, as the common streaming apps: the profile's letter in its colour, the name.
    private var ownerRow: some View {
        let letter = ProfileButton.letter(for: account)
        let name = account.details?.name.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return HStack(spacing: 8) {
            Text(letter)
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(.black)
                .frame(width: 24, height: 24)
                .background(ProfileButton.avatarTint(for: letter), in: .circle)
            Text(name.isEmpty ? String(localized: "Seaglass") : name)
                .font(.footnote.weight(.bold))
        }
    }

    /// Classico's row of buttons: download, the Mix and the playlist's menu on the left, shuffle and the
    /// green play on the right.
    private func classicActionRow(_ playlist: Playlist) -> some View {
        HStack(spacing: 6) {
            if Distribution.current.allowsDownloads {
                CollectionDownloadIcon(tracks: playlist.tracks, title: "Scarica tutta la playlist", doneTitle: "Playlist scaricata")
                    .buttonStyle(.plain)
                    .classicRowIcon()
            }
            if playlist.tracks.count >= 2 { mixMenu(playlist) }
            Menu {
                menuItems(playlist)
                ShareLink(item: playlistShareText(playlist)) { Label("Condividi", systemImage: "square.and.arrow.up") }
            } label: {
                Image(systemName: "ellipsis").classicRowIcon()
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Opzioni"))
            Spacer(minLength: 0)
            PlayShuffleButtons(tracks: playlist.tracks, source: playlist.name, playlist: playlist.id, fillsWidth: false)
        }
    }

    /// Material You puts playlist actions on the left and playback controls on the right.
    private func ondaActionRow(_ playlist: Playlist) -> some View {
        let status = downloads.status(of: playlist.tracks)
        let isComplete = status.total > 0 && status.saved == status.total
        return HStack(spacing: 6) {
            if Distribution.current.allowsDownloads {
                Button {
                    if status.inProgress > 0 { downloads.cancel(playlist.tracks) }
                    else if !isComplete { downloads.downloadAll(playlist.tracks) }
                } label: {
                    Group {
                        if status.inProgress > 0 {
                            ProgressRing(value: status.fraction, size: 22)
                        } else {
                            Image(systemName: isComplete ? "arrow.down.circle.fill" : "arrow.down.circle")
                                .font(.title2)
                                .foregroundStyle(isComplete ? ClassicPalette.accent : ClassicPalette.secondaryText)
                        }
                    }
                    .frame(width: 36, height: 42)
                    .background(MaterialYou.surfaceHigh, in: .rect(cornerRadius: MaterialYou.small))
                }
                .buttonStyle(.plain)
                .disabled(playlist.tracks.isEmpty || (isComplete && status.inProgress == 0))
                .accessibilityLabel(Text(isComplete ? "Playlist scaricata" : "Scarica tutta la playlist"))
            }

            ShareLink(item: playlistShareText(playlist)) {
                Image(systemName: "square.and.arrow.up")
                    .font(.title2)
                    .foregroundStyle(ClassicPalette.secondaryText)
                    .frame(width: 36, height: 42)
                    .background(MaterialYou.surfaceHigh, in: .rect(cornerRadius: MaterialYou.small))
            }

            if playlist.tracks.count >= 2 {
                Button {
                    withAnimation { editMode = isEditing ? .inactive : .active }
                } label: {
                    Image(systemName: "line.3.horizontal")
                        .font(.title2.weight(.semibold))
                        .foregroundStyle(isEditing ? ClassicPalette.accent : ClassicPalette.secondaryText)
                        .frame(width: 36, height: 42)
                        .background(MaterialYou.surfaceHigh, in: .rect(cornerRadius: MaterialYou.small))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Riordina i brani"))
            }

            Spacer(minLength: 0)

            PlayShuffleButtons(tracks: playlist.tracks, source: playlist.name, playlist: playlist.id,
                               fillsWidth: false)
        }
    }

    private func playlistShareText(_ playlist: Playlist) -> String {
        PlaylistShare.text(name: playlist.name, tracks: playlist.tracks)
    }

    /// The playlist's Mix on or off, and its transitions (the Mix sheet), in a menu that says what it does.
    /// On, every transition of the playlist is mixed when it plays: the ones designed in the sheet,
    /// AutoMix's choice for the others, whatever "Transizioni tra brani" says.
    private func mixMenu(_ playlist: Playlist) -> some View {
        let isOn = (playlist.mix?.enabled ?? false) && account.unlocks(.playlistMix)
        return Menu {
            Section {
                Button {
                    guard account.unlocks(.playlistMix) else {
                        paywall = .playlistMix
                        return
                    }
                    library.setMixEnabled(!isOn, for: playlistID)
                    player.applyTransitionPreference()
                } label: {
                    Label(isOn ? "Mix attivo" : "Attiva il Mix", systemImage: isOn ? "checkmark" : "slider.horizontal.3")
                }
                if canEditMix(playlist) {
                    Button { openMix() } label: { Label("Transizioni", systemImage: "arrow.left.arrow.right") }
                }
            } header: {
                Text(isOn
                     ? "Quando ascolti questa playlist i brani sono mixati: con le transizioni che hai creato, e con AutoMix dove non ne hai create."
                     : "Mixa tutti i brani di questa playlist quando la ascolti, anche con AutoMix spento.")
            }
        } label: {
            if style.isFlat {
                Image(systemName: "slider.horizontal.3").classicRowIcon(on: isOn)
            } else {
                Image(systemName: "slider.horizontal.3").roundGlass(on: isOn ? accent.color.opacity(0.7) : nil)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Mix"))
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }

    private func summary(_ playlist: Playlist) -> String {
        let total = playlist.tracks.compactMap(\.duration).reduce(0, +)
        guard total > 0 else { return playlist.countLabel }
        let minutes = Int(total / 60)
        let length = minutes >= 60 ? "\(minutes / 60) h \(minutes % 60) min" : "\(minutes) min"
        return "\(playlist.countLabel) · \(length)"
    }
}

/// Sheet opened by "Aggiungi a playlist…": tick the playlists the song belongs to, or create a new one.
struct AddToPlaylistSheet: View {
    let track: Track

    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var showNew = false
    @State private var newName = ""

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack(spacing: 12) {
                        ArtworkView(track: track, size: 48, cornerRadius: 8)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(track.title).font(.headline).lineLimit(1)
                            Text(track.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }
                }

                Section {
                    Button { library.toggleLike(track) } label: {
                        HStack {
                            Label("Preferiti", systemImage: "heart.fill")
                                .foregroundStyle(.pink)
                            Spacer()
                            if library.isLiked(track) { checkmark }
                        }
                    }
                    Button {
                        newName = ""
                        showNew = true
                    } label: {
                        Label("Nuova playlist", systemImage: "plus")
                    }
                }

                if !library.playlists.isEmpty {
                    Section("Le tue playlist") {
                        ForEach(library.playlists) { playlist in
                            Button { library.toggle(track, in: playlist.id) } label: {
                                HStack {
                                    PlaylistRow(playlist: playlist)
                                    Spacer()
                                    if library.contains(track, in: playlist.id) { checkmark }
                                }
                            }
                            .foregroundStyle(.primary)
                        }
                    }
                }
            }
            .navigationTitle("Aggiungi a playlist")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fine") { dismiss() }
                }
            }
            .alert("Nuova playlist", isPresented: $showNew) {
                TextField("Nome", text: $newName)
                Button("Crea") { library.createPlaylist(named: newName, tracks: [track]) }
                Button("Annulla", role: .cancel) {}
            } message: {
                Text("\"\(track.title)\" verrà aggiunto alla nuova playlist.")
            }
        }
        .presentationDetents([.medium, .large])
    }

    private var checkmark: some View {
        Image(systemName: "checkmark.circle.fill")
            .font(.title3)
            .foregroundStyle(.tint)
    }
}

/// A playlist linked to Spotify (see `SpotifySync`): when it was last updated, or why it wasn't, and a
/// way to update it now.
struct SpotifyLinkRow: View {
    let playlistID: UUID
    let link: SpotifyLink
    @ObservedObject private var sync = SpotifySync.shared

    private var detail: String {
        if sync.current == playlistID { return String(localized: "Sincronizzazione in corso…") }
        if let error = link.lastError { return error }
        guard let last = link.lastSync else { return String(localized: "Non ancora sincronizzata") }
        return String(localized: "Aggiornata \(last.formatted(.relative(presentation: .named)))")
    }

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "arrow.triangle.2.circlepath")
                .font(.title3)
                .foregroundStyle(.green)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text("Sincronizzata con Spotify")
                    .font(.subheadline.weight(.semibold))
                Text(detail)
                    .font(.caption)
                    .foregroundStyle(link.lastError == nil ? Color.secondary : Color.orange)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if sync.current == playlistID {
                ProgressView()
            } else {
                Button("Sincronizza ora") { sync.syncNow(playlistID) }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    .disabled(sync.isRunning)
            }
        }
    }
}
