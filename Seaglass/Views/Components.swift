import AVKit
import SafariServices
import SwiftUI

/// Square cover art: the downloaded file when there is one, otherwise the YouTube Music thumbnail.
struct ArtworkView: View {
    let track: Track?
    var size: CGFloat? = nil
    var cornerRadius: CGFloat = 8
    var highRes = false
    /// The corner as it is, whatever the style (the player's cover, bigger than any other).
    var exactRadius = false
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        Rectangle()
            .fill(style == .onda ? AnyShapeStyle(MaterialYou.surfaceHigh) : AnyShapeStyle(HierarchicalShapeStyle.quaternary))
            .overlay { image }
            .aspectRatio(1, contentMode: .fit)
            .frame(width: size, height: size)
            .clipShape(.rect(cornerRadius: exactRadius ? cornerRadius : style.coverRadius(cornerRadius), style: .continuous))
    }

    private var urls: [URL] {
        guard let track else { return [] }
        return [Storage.localArtwork(for: track), highRes ? track.largeArtworkURL : track.mediumArtworkURL].compactMap { $0 }
    }

    private var image: some View {
        CachedImage(urls: urls, pixels: pixels, placeholder: { placeholder })
    }

    /// Three pixels per point, the iPhone's screen scale; sizeless covers fill most of the width.
    private var pixels: Int {
        if let size { return Int(size * 3) }
        return highRes ? 1080 : 600
    }

    private var placeholder: some View {
        Image(systemName: "music.note")
            .font(.system(size: (size ?? 160) * 0.35))
            .foregroundStyle(.secondary)
    }
}

/// Cover for a playlist: the photo the user picked, else a 2×2 mosaic of its first songs,
/// a single cover, or a gradient.
struct PlaylistArtwork: View {
    let playlist: Playlist
    var size: CGFloat? = nil
    var cornerRadius: CGFloat = 12
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        Rectangle()
            .fill(style == .onda
                  ? AnyShapeStyle(MaterialYou.tertiaryContainer)
                  : AnyShapeStyle(LinearGradient(colors: [.purple, .pink], startPoint: .topLeading, endPoint: .bottomTrailing)))
            .overlay {
                if let custom = playlist.customCoverURL {
                    CachedImage(urls: [custom], pixels: Int((size ?? 300) * 3), unavailable: { failed in
                        if failed { trackCovers } else { Color.clear }
                    })
                } else {
                    trackCovers
                }
            }
            .aspectRatio(1, contentMode: .fit)
            .frame(width: size, height: size)
            .clipShape(.rect(cornerRadius: style.coverRadius(cornerRadius)))
    }

    @ViewBuilder private var trackCovers: some View {
        let covers = Array(playlist.tracks.prefix(4))
        if covers.count == 4 {
            Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                GridRow {
                    ArtworkView(track: covers[0], cornerRadius: 0)
                    ArtworkView(track: covers[1], cornerRadius: 0)
                }
                GridRow {
                    ArtworkView(track: covers[2], cornerRadius: 0)
                    ArtworkView(track: covers[3], cornerRadius: 0)
                }
            }
        } else if let first = covers.first {
            ArtworkView(track: first, cornerRadius: 0)
        } else {
            Image(systemName: "music.note.list")
                .font(.system(size: (size ?? 160) * 0.32, weight: .semibold))
                .foregroundStyle(style == .onda ? MaterialYou.onTertiaryContainer : Color.white.opacity(0.9))
        }
    }
}

/// Soft background tinted with the colours of the song that is playing.
struct AmbientBackground: View {
    @EnvironmentObject private var player: PlayerController
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        if style.isFlat {
            // Use the page surface on mobile and the panel surface on the Mac.
            FlatBackground(mac: ProcessInfo.processInfo.isMacCatalystApp)
        } else {
            seaglass
        }
    }

    private var seaglass: some View {
        ZStack(alignment: .top) {
            Color(uiColor: .systemBackground)
            LinearGradient(colors: [player.artworkColor.opacity(0.6), player.artworkColor.opacity(0.18), .clear],
                           startPoint: .top, endPoint: .bottom)
                .frame(height: 560)
            RadialGradient(colors: [player.artworkColor.opacity(0.35), .clear],
                           center: .topTrailing, startRadius: 0, endRadius: 380)
        }
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 0.8), value: player.artworkColor)
    }
}

/// A song in a list: tap to play, "···" for every action. Swiped as on Spotify: to the right it goes
/// into the queue, to the left into the favourites, with a note at the bottom of the screen (tapped,
/// it offers the playlists instead).
struct TrackRow: View {
    /// How the row is swiped: with the list's own swipe actions, by dragging the row itself (outside
    /// lists, where those don't exist), or not at all (in shelves that scroll sideways).
    enum Swipe {
        case list, drag, none
    }

    let track: Track
    var showsMenu = true
    var swipe: Swipe = .list
    /// Swiping right adds the song to the queue (not in the queue itself).
    var queues = true
    /// Takes the song out of its list: the "Rimuovi" next to the favourites in the list's swipe.
    var remove: (() -> Void)?
    let action: () -> Void

    @EnvironmentObject private var nowPlaying: NowPlayingState
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: DownloadManager
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.playerTextScale) private var playerTextScale
    @Environment(\.interfaceStyle) private var style
    @State private var dragOffset: CGFloat = 0
    // Only for actions. Observing them would redraw every row on screen for each player change
    // (loading, karaoke progress, lyrics…); `NowPlayingState` says just which song plays.
    private var router: AppRouter { .shared }

    private var isCurrent: Bool { nowPlaying.currentID == track.id }
    private var textScale: CGFloat { min(playerTextScale, 1.4) }

    /// How far a dragged row goes before letting go does something.
    private static let dragThreshold: CGFloat = 72

    var body: some View {
        switch swipe {
        case .list:
            row
                .swipeActions(edge: .leading, allowsFullSwipe: true) {
                    if queues {
                        Button(action: addToQueue) {
                            Label("In coda", systemImage: "text.line.last.and.arrowtriangle.forward")
                        }
                        .tint(.green)
                    }
                }
                .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                    Button(action: like) {
                        Label("Mi piace", systemImage: "heart.fill")
                    }
                    .tint(.pink)
                    if let remove {
                        Button(role: .destructive, action: remove) {
                            Label("Rimuovi", systemImage: "trash")
                        }
                    }
                }
        case .drag:
            row
                .offset(x: dragOffset)
                .background { dragHint }
                .gesture(HorizontalPan { screenTranslation in
                    // The row follows the finger, held back further out. The gesture measures left to
                    // right on screen; in Arabic the row's offset runs the other way, and so does
                    // the swipe (towards the leading edge queues, as the list's swipe actions do).
                    let translation = layoutDirection == .rightToLeft ? -screenTranslation : screenTranslation
                    let limited = queues ? translation : min(0, translation)
                    dragOffset = 110 * tanh(limited / 160)
                } ended: { _ in
                    if dragOffset >= Self.dragThreshold * 0.95 { addToQueue() }
                    if dragOffset <= -Self.dragThreshold * 0.95 { like() }
                    withAnimation(.spring(duration: 0.3, bounce: 0.25)) { dragOffset = 0 }
                })
                .sensoryFeedback(.impact(weight: .medium), trigger: abs(dragOffset) >= Self.dragThreshold * 0.95) { _, reached in
                    reached
                }
        case .none:
            row
        }
    }

    /// What letting go of a dragged row will do: the queue on the left, the heart on the right.
    private var dragHint: some View {
        let progress = min(1, abs(dragOffset) / (Self.dragThreshold * 0.95))
        return HStack {
            if dragOffset > 0 {
                Image(systemName: "text.line.last.and.arrowtriangle.forward")
                    .foregroundStyle(.green)
                Spacer()
            } else if dragOffset < 0 {
                Spacer()
                Image(systemName: "heart.fill")
                    .foregroundStyle(.pink)
            }
        }
        .font(.title3.weight(.semibold))
        .scaleEffect(0.6 + 0.4 * progress)
        .opacity(Double(progress))
        .padding(.horizontal, 10)
    }

    private func addToQueue() {
        let player = PlayerController.shared
        // With nothing playing, the song simply starts.
        let playing = player.current != nil
        player.addToQueue(track)
        guard playing else { return }
        router.show(TrackToast(text: String(localized: "Aggiunto alla coda"),
                               systemImage: "text.line.last.and.arrowtriangle.forward", track: track))
    }

    /// Into the favourites (a song already there stays); the note offers the playlists.
    private func like() {
        let already = library.isLiked(track)
        if !already { library.toggleLike(track) }
        router.show(TrackToast(text: already ? String(localized: "Già nei preferiti") : String(localized: "Aggiunto ai preferiti"),
                               systemImage: "heart.fill", track: track, offersPlaylists: true))
    }

    private var row: some View {
        HStack(spacing: 4) {
            Button(action: action) {
                HStack(spacing: 12) {
                    artwork
                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title)
                            .font(textScale == 1 ? .body.weight(.medium) : .system(size: 17 * textScale, weight: .medium))
                            .foregroundStyle(isCurrent ? AnyShapeStyle(.tint) : AnyShapeStyle(.primary))
                            .lineLimit(1)
                        HStack(spacing: 4) {
                            if library.isLiked(track) {
                                Image(systemName: "heart.fill").font(.caption2).foregroundStyle(.pink)
                            }
                            Text(track.subtitle).lineLimit(1)
                        }
                        .font(textScale == 1 ? .subheadline : .system(size: 15 * textScale))
                        .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                    trailing
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)

            if showsMenu {
                // Classic phone: bottom sheet. Classic Mac / Seaglass: a menu (right-click still uses
                // the context menu too), as the common streaming apps' desktop.
                if style.isFlat && !ProcessInfo.processInfo.isMacCatalystApp {
                    Button { router.trackActions = track } label: {
                        Image(systemName: "ellipsis")
                            .font(.body.weight(.semibold))
                            .foregroundStyle(ClassicPalette.secondaryText)
                            .frame(width: 34, height: 44)
                            .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                } else {
                    Menu {
                        TrackMenu(track: track)
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.body.weight(.semibold))
                            .foregroundStyle(style.isFlat ? ClassicPalette.secondaryText : Color.secondary)
                            .frame(width: 34, height: 44)
                            .contentShape(.rect)
                    }
                }
            }
        }
        .contextMenu { TrackMenu(track: track) }
        .playbackWarmup(track)
    }

    private var artwork: some View {
        let radius: CGFloat = style == .seaglass ? 13 : 6
        return ArtworkView(track: track, size: 50 * textScale, cornerRadius: radius)
            .overlay {
                if isCurrent {
                    Image(systemName: "waveform")
                        .font(.headline)
                        .foregroundStyle(.white)
                        .symbolEffect(.variableColor.iterative, isActive: nowPlaying.isPlaying)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(.black.opacity(0.45), in: .rect(cornerRadius: style.coverRadius(radius), style: .continuous))
                }
            }
    }

    /// The download mark (waiting, a filling ring, or the arrow of a saved song), then the length
    /// (hidden in the classic style: those lists keep only the cover, the name and ···).
    private var trailing: some View {
        HStack(spacing: 8) {
            DownloadIndicator(state: downloads.state(of: track))
            if !style.isFlat, let duration = track.duration {
                Text(duration.formattedTime)
                    .font(textScale == 1 ? .caption.monospacedDigit() : .system(size: 12 * textScale).monospacedDigit())
                    .foregroundStyle(.secondary)
            }
        }
    }
}

/// Large artwork card used in horizontal shelves.
struct TrackCard: View {
    let track: Track
    var size: CGFloat = 150

    @Environment(\.interfaceStyle) private var style

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ArtworkView(track: track, size: size, cornerRadius: style.radius(flat: 8, seaglass: 20))
            Text(track.title)
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
            Text(track.artist)
                .font(.caption)
                .foregroundStyle(style.isFlat ? ClassicPalette.secondaryText : Color.secondary)
                .lineLimit(1)
        }
        .frame(width: size, alignment: .leading)
        .contentShape(.rect)
        .contextMenu { TrackMenu(track: track) }
        .playbackWarmup(track)
    }
}

struct PlaylistCard: View {
    let playlist: Playlist

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            PlaylistArtwork(playlist: playlist, size: 150, cornerRadius: 14)
            Text(playlist.name)
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
            Text(playlist.countLabel)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .frame(width: 150, alignment: .leading)
        .contentShape(.rect)
    }
}

/// "Riproduci" and "Casuale" buttons shown above a list of songs.
struct PlayShuffleButtons: View {
    let tracks: [Track]
    let source: String
    /// The playlist they come from, whose Mix then plays.
    var playlist: UUID? = nil
    /// Classic: when false, only the shuffle + play pair (for a row that already has a Spacer).
    var fillsWidth = true
    private var player: PlayerController { .shared }
    @EnvironmentObject private var nowPlaying: NowPlayingState
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @Environment(\.interfaceStyle) private var style

    /// Seaglass's buttons' height (a little lower on a Mac, for a pointer).
    static let height: CGFloat = ProcessInfo.processInfo.isMacCatalystApp ? 44 : 52

    /// This very playlist is the one playing: play then pauses it and carries on, rather than starting over.
    private var isCurrent: Bool {
        playlist != nil && nowPlaying.playlistID == playlist && !nowPlaying.isIdle && style != .onda
    }

    private var showsPause: Bool { isCurrent && nowPlaying.isPlaying }

    /// These songs are the ones playing (in every style), and in shuffle: the button is lit.
    private var isPlayingHere: Bool { nowPlaying.plays(playlist: playlist, source: source) }
    private var isShuffled: Bool { isPlayingHere && nowPlaying.isShuffled }

    /// While they play, shuffle goes on and off without stopping the song; otherwise it starts them shuffled.
    private func shuffle() {
        if isPlayingHere {
            player.toggleShuffle()
        } else {
            player.play(tracks, startAt: Int.random(in: tracks.indices), source: source, shuffled: true,
                        playlist: playlist)
        }
    }

    private func play() {
        if isCurrent {
            player.togglePlayPause()
        } else {
            player.play(tracks, source: source, shuffled: false, playlist: playlist)
        }
    }

    var body: some View {
        if style.isFlat { classic } else { seaglass }
    }

    /// As in the common streaming apps: shuffle as an icon and play as a big green circle.
    private var classic: some View {
        HStack(spacing: style == .onda ? 5 : 18) {
            if fillsWidth { Spacer(minLength: 0) }
            Button(action: shuffle) {
                Image(systemName: "shuffle")
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(isShuffled ? (style == .onda ? MaterialYou.onSecondaryContainer : ClassicPalette.accent) : ClassicPalette.secondaryText)
                    .frame(width: 44, height: 44)
                    .background(style == .onda ? MaterialYou.secondaryContainer : Color.clear,
                                in: .rect(cornerRadius: MaterialYou.small))
                    .overlay(alignment: .bottom) {
                        if isShuffled, style == .classic {
                            Circle().fill(ClassicPalette.accent).frame(width: 5, height: 5)
                        }
                    }
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Casuale"))
            .accessibilityAddTraits(isShuffled ? .isSelected : [])
            Button(action: play) {
                if style == .onda {
                    Image(systemName: showsPause ? "pause.fill" : "play.fill")
                        .font(.title3.weight(.semibold))
                        .contentTransition(.symbolEffect(.replace))
                        .foregroundStyle(MaterialYou.onPrimary)
                        .frame(width: 90, height: 44)
                        .background(MaterialYou.primary, in: .capsule)
                        .contentShape(.capsule)
                } else {
                    Image(systemName: showsPause ? "pause.fill" : "play.fill")
                        .font(.title2)
                        .contentTransition(.symbolEffect(.replace))
                        .foregroundStyle(.black)
                        .frame(width: 56, height: 56)
                        .background(ClassicPalette.accent, in: .circle)
                        .contentShape(.circle)
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(showsPause ? "Pausa" : "Riproduci"))
        }
        .disabled(tracks.isEmpty)
    }

    /// Play as the one solid button of the page (white in the dark, black in the light), the first thing to
    /// see; Shuffle, a round glass one beside it.
    private var seaglass: some View {
        HStack(spacing: 10) {
            Button(action: play) {
                Label(showsPause ? "Pausa" : "Riproduci", systemImage: showsPause ? "pause.fill" : "play.fill")
                    .contentTransition(.symbolEffect(.replace))
                    .solidCapsule()
            }
            .buttonStyle(.browsePress)

            Button(action: shuffle) {
                Image(systemName: "shuffle")
                    .roundGlass(on: isShuffled ? accent.color.opacity(0.7) : nil)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Casuale"))
            .accessibilityAddTraits(isShuffled ? .isSelected : [])
        }
        .disabled(tracks.isEmpty)
    }
}

/// The actions available on every song, used in "···" menus, context menus and the player.
struct TrackMenu: View {
    let track: Track
    var inPlayer = false
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: DownloadManager
    // Only for actions, so the menus of rows on screen don't redraw with every player change.
    private var player: PlayerController { .shared }
    private var router: AppRouter { .shared }

    var body: some View {
        // An episode (in the queue, the downloads) has the episodes' menu.
        if track.isPodcastEpisode, let episode = PodcastLibrary.shared.episode(track.videoId) ?? PodcastEpisode(track) {
            EpisodeMenu(episode: episode)
        } else {
            songMenu
        }
    }

    @ViewBuilder private var songMenu: some View {
        if !inPlayer {
            Button { player.playNext(track) } label: {
                Label("Riproduci dopo", systemImage: "text.line.first.and.arrowtriangle.forward")
            }
            Button { player.addToQueue(track) } label: {
                Label("Aggiungi in coda", systemImage: "text.line.last.and.arrowtriangle.forward")
            }
        }
        if !track.isLocal {
            Button { player.playRadio(from: track) } label: {
                Label("Avvia radio", systemImage: "dot.radiowaves.left.and.right")
            }
        }
        if !track.primaryArtist.isEmpty {
            Button { router.page = .artist(id: track.artistID, name: track.primaryArtist) } label: {
                Label("Vai all'artista", systemImage: "music.mic")
            }
        }
        HideArtistButton(track: track)
        if let albumID = track.albumID {
            Button { router.page = .album(id: albumID) } label: {
                Label("Vai all'album", systemImage: "square.stack")
            }
        }
        if !track.isLocal {
            Button { router.page = .song(track) } label: {
                Label("Informazioni sul brano", systemImage: "info.circle")
            }
        }
        Divider()
        Button { library.toggleLike(track) } label: {
            if library.isLiked(track) {
                Label("Togli dai preferiti", systemImage: "heart.slash")
            } else {
                Label("Aggiungi ai preferiti", systemImage: "heart")
            }
        }
        Button { router.trackToAdd = track } label: {
            Label("Aggiungi a playlist…", systemImage: "text.badge.plus")
        }
        // The user's own songs are on the device already: nothing to download.
        if track.isLocal {
            EmptyView()
        } else if downloads.isDownloaded(track) {
            Button(role: .destructive) { downloads.remove(track) } label: {
                Label("Rimuovi download", systemImage: "trash")
            }
        } else if downloads.isQueued(track) {
            Button(role: .destructive) { downloads.cancel([track]) } label: {
                Label("Annulla download", systemImage: "xmark.circle")
            }
        } else if Distribution.current.allowsDownloads {
            Button { downloads.download(track) } label: {
                Label("Scarica", systemImage: "arrow.down.circle")
            }
        }
        if let url = track.shareURL {
            ShareLink(item: url) {
                Label("Condividi", systemImage: "square.and.arrow.up")
            }
        }
    }
}

/// "Non consigliarmi più": keeps the song's artist out of the radios and the recommendations, or brings them
/// back (see `HiddenArtists`). Nothing for the user's own songs, which have none.
struct HideArtistButton<Row: View>: View {
    let track: Track
    @ViewBuilder let row: (_ title: LocalizedStringKey, _ symbol: String) -> Row
    /// After it: the classic sheet closes.
    var done: () -> Void = {}
    @ObservedObject private var hidden = HiddenArtists.shared

    var body: some View {
        let artist = track.primaryArtist
        if !track.isLocal, !artist.isEmpty {
            let isHidden = hidden.isHidden(artist)
            Button {
                if isHidden { hidden.show(artist) } else { hidden.hide(artist) }
                AppRouter.shared.show(TrackToast(text: isHidden ? String(localized: "\(artist) può tornare in radio e consigli.")
                                                     : String(localized: "\(artist) non comparirà più in radio e consigli."),
                                                 systemImage: isHidden ? "hand.thumbsup" : "hand.thumbsdown", track: track))
                done()
            } label: {
                if isHidden { row("Consigliami di nuovo \(artist)", "hand.thumbsup") } else { row("Non consigliarmi più \(artist)", "hand.thumbsdown") }
            }
        }
    }
}

extension HideArtistButton where Row == Label<Text, Image> {
    init(track: Track) {
        self.init(track: track) { Label($0, systemImage: $1) }
    }
}

/// Lives in the tab bar's bottom accessory, like the Music app.
struct MiniPlayer: View {
    @EnvironmentObject private var player: PlayerController
    let onOpen: () -> Void

    var body: some View {
        HStack(spacing: 6) {
            ArtworkView(track: player.current, size: 34, cornerRadius: 17)
                .padding(.trailing, 4)
            VStack(alignment: .leading, spacing: 0) {
                Text(player.current?.title ?? String(localized: "Niente in riproduzione"))
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                if let subtitle {
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
            }
            Spacer(minLength: 4)
            if player.current != nil {
                Button { player.togglePlayPause() } label: {
                    Group {
                        if player.isLoading {
                            ProgressView()
                        } else {
                            Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                                .contentTransition(.symbolEffect(.replace))
                        }
                    }
                    .font(.title3)
                    .frame(width: 40, height: 40)
                    // Beside the symbol too: a near miss opened the player instead of pausing.
                    .contentShape(.rect)
                }
                Button { player.next() } label: {
                    Image(systemName: "forward.fill")
                        .font(.title3)
                        .frame(width: 40, height: 40)
                        .contentShape(.rect)
                }
            }
        }
        .padding(.horizontal, 12)
        .buttonStyle(.plain)
        .contentShape(.rect)
        .onTapGesture {
            if player.current != nil { onOpen() }
        }
    }

    private var subtitle: String? {
        if let error = player.errorMessage { return error }
        return player.current?.artist
    }
}

struct AirPlayButton: UIViewRepresentable {
    var activeTint: Color
    /// White on the player; the text's colour on the Mac's player bar.
    var tint: UIColor = .white

    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.tintColor = tint
        view.prioritizesVideoDevices = false
        view.delegate = context.coordinator
        return view
    }

    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {
        uiView.activeTintColor = UIColor(activeTint)
        // The light or dark mode can change while it's on screen.
        uiView.tintColor = tint
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    final class Coordinator: NSObject, AVRoutePickerViewDelegate {
        /// On a Mac, the plug-in is told where the button is, so the list of devices opens by it
        /// (see `MacBridge.anchorRoutePicker`).
        func routePickerViewWillBeginPresentingRoutes(_ routePickerView: AVRoutePickerView) {
            MainActor.assumeIsolated { MacBridge.shared.anchorRoutePicker(routePickerView) }
        }
    }
}

struct SafariView: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> SFSafariViewController {
        SFSafariViewController(url: url)
    }

    func updateUIViewController(_ controller: SFSafariViewController, context: Context) {}
}

// MARK: Swipes

/// A sideways drag that starts only when the finger moves more across than up or down, so the list
/// under it still scrolls.
struct HorizontalPan: UIGestureRecognizerRepresentable {
    let changed: (CGFloat) -> Void
    let ended: (CGFloat) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator {
        Coordinator()
    }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.delegate = context.coordinator
        return pan
    }

    func handleUIGestureRecognizerAction(_ recognizer: UIPanGestureRecognizer, context: Context) {
        let translation = recognizer.translation(in: recognizer.view).x
        switch recognizer.state {
        case .began, .changed: changed(translation)
        case .ended: ended(translation)
        case .cancelled, .failed: ended(0)
        default: break
        }
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
            guard let pan = recognizer as? UIPanGestureRecognizer else { return false }
            let velocity = pan.velocity(in: pan.view)
            return abs(velocity.x) > abs(velocity.y) * 1.5
        }
    }
}

/// A pull down that takes over from a scroll view at its top, as a sheet's: it begins only for a drag
/// mostly downwards while `atTop()` says the page is at its top, and the scroll view waits for it to
/// fail, so the page doesn't bounce under the finger while it runs (a drag up, or one further down
/// the page, scrolls as ever). It says how far the finger went down, then that distance and where a
/// flick would have taken it. A UIKit recognizer, not a SwiftUI drag: in a scroll view that one is
/// cancelled once the scrolling starts.
struct PullDownPan: UIGestureRecognizerRepresentable {
    let atTop: () -> Bool
    let changed: (CGFloat) -> Void
    let ended: (_ distance: CGFloat, _ predicted: CGFloat) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator {
        Coordinator()
    }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.delegate = context.coordinator
        context.coordinator.atTop = atTop
        return pan
    }

    func updateUIGestureRecognizer(_ recognizer: UIPanGestureRecognizer, context: Context) {
        context.coordinator.atTop = atTop
    }

    func handleUIGestureRecognizerAction(_ recognizer: UIPanGestureRecognizer, context: Context) {
        let distance = max(0, recognizer.translation(in: recognizer.view).y)
        switch recognizer.state {
        case .began, .changed:
            changed(distance)
        case .ended:
            // Where a flick would carry on to, as SwiftUI's predicted end (a quarter of a second on).
            let velocity = recognizer.velocity(in: recognizer.view).y
            ended(distance, distance + max(0, velocity) * 0.25)
        case .cancelled, .failed:
            ended(0, 0)
        default:
            break
        }
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var atTop: () -> Bool = { false }

        func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
            guard let pan = recognizer as? UIPanGestureRecognizer, atTop() else { return false }
            // Mostly downwards, by where the finger went or (a slow start) where it's going.
            let moved = pan.translation(in: pan.view)
            let velocity = pan.velocity(in: pan.view)
            return (moved.y > 0 && moved.y > abs(moved.x)) || (velocity.y > 0 && velocity.y > abs(velocity.x))
        }

        /// The gestures under the finger (the cover's tilt) go on with it; only the scroll view waits.
        func gestureRecognizer(_ recognizer: UIGestureRecognizer,
                               shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            !(other.view is UIScrollView)
        }

        /// The scroll view's own pan waits for this one to fail.
        func gestureRecognizer(_ recognizer: UIGestureRecognizer,
                               shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool {
            other.view is UIScrollView
        }
    }
}

/// The note at the bottom of the screen after a swipe ("Aggiunto ai preferiti"), as Spotify's.
struct TrackToast: Identifiable, Equatable {
    let id = UUID()
    let text: String
    let systemImage: String
    let track: Track
    /// Tapping it opens the playlists to put the song in.
    var offersPlaylists = false

    static func == (lhs: TrackToast, rhs: TrackToast) -> Bool { lhs.id == rhs.id }
}

private struct TrackToastView: View {
    let toast: TrackToast
    let tap: () -> Void

    var body: some View {
        Button(action: tap) {
            HStack(spacing: 12) {
                ArtworkView(track: toast.track, size: 38, cornerRadius: 6)
                Label(toast.text, systemImage: toast.systemImage)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(2)
                Spacer(minLength: 8)
                if toast.offersPlaylists {
                    Text("Cambia")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(.tint)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .contentShape(.rect(cornerRadius: 20))
        }
        .buttonStyle(.plain)
        .styledSurface(in: .rect(cornerRadius: 20), interactive: true)
    }
}

/// Shows the swipes' notes on the screen on top: above the mini player over the tabs, at the
/// bottom over the player or a page.
private struct TrackToasts: ViewModifier {
    let presenter: AppRouter.Presenter
    @EnvironmentObject private var router: AppRouter
    @ObservedObject private var together = ListenTogether.shared

    func body(content: Content) -> some View {
        content.overlay {
            GeometryReader { proxy in
                let frame = proxy.frame(in: .global)
                let mini = router.miniPlayerFrame
                let inset = presenter == .root && mini.height > 0 && mini.minY < frame.maxY ? frame.maxY - mini.minY + 10 : 16
                VStack {
                    Spacer()
                    if let toast = router.toast, router.isOnTop(presenter) {
                        TrackToastView(toast: toast) {
                            router.toast = nil
                            if toast.offersPlaylists { router.trackToAdd = toast.track }
                        }
                        .padding(.horizontal, 16)
                        .padding(.bottom, inset)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                    } else if let notice = together.notice, router.isOnTop(presenter) {
                        Button { together.closeNotice() } label: {
                            Label(notice, systemImage: "person.2.fill")
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(3)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 14)
                                .contentShape(.rect(cornerRadius: 20))
                        }
                        .buttonStyle(.plain)
                        .styledSurface(in: .rect(cornerRadius: 20), interactive: true)
                        .frame(maxWidth: 520)
                        .padding(.horizontal, 16)
                        .padding(.bottom, inset)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                }
                .frame(width: proxy.size.width, height: proxy.size.height)
                .animation(.spring(duration: 0.35), value: router.toast)
                .animation(.spring(duration: 0.35), value: together.notice)
            }
        }
        // A room next door comes up by itself, once, as the question whether to join; not over what one is doing.
        .onChange(of: presenter == .root && router.showsOnlyPages && together.invitation == nil ? together.around.offered : nil, initial: true) { _, room in
            guard let room else { return }
            together.enter(room)
            router.openRoom()
        }
    }
}

extension View {
    func trackToasts(_ presenter: AppRouter.Presenter) -> some View {
        modifier(TrackToasts(presenter: presenter))
    }
}

/// Shortcuts for an iPad's keyboard: ⌘→ and ⌘← skip, and in the player the space bar plays or
/// pauses (not elsewhere, where it types in the search field). Invisible buttons: holding ⌘ lists them.
struct PlayerKeyboardShortcuts: View {
    var includesSpace = false
    private var player: PlayerController { .shared }

    var body: some View {
        ZStack {
            if includesSpace {
                Button("Riproduci o metti in pausa") { player.togglePlayPause() }
                    .keyboardShortcut(.space, modifiers: [])
            }
            Button("Brano successivo") { player.next() }
                .keyboardShortcut(.rightArrow, modifiers: .command)
            Button("Brano precedente") { player.previous() }
                .keyboardShortcut(.leftArrow, modifiers: .command)
        }
        .opacity(0)
        .frame(width: 0, height: 0)
        .accessibilityHidden(true)
    }
}

extension View {
    /// A page's column at a readable width, centred: on an iPad, rather than across the whole
    /// screen (an iPhone is narrower anyway).
    func readableWidth(_ width: CGFloat = 820) -> some View {
        frame(maxWidth: width).frame(maxWidth: .infinity)
    }
}

/// "Beta" beside the name of a feature that still is being tuned (AutoMix, the playlists' Mix).
struct BetaBadge: View {
    var body: some View {
        Text("Beta")
            .font(.system(size: 10, weight: .bold))
            .textCase(.uppercase)
            .foregroundStyle(.white)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Capsule().fill(Color.orange))
            .fixedSize()
    }
}
