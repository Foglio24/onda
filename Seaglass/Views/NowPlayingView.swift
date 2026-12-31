import AVFoundation
import SwiftUI
import UIKit

extension EnvironmentValues {
    /// The Mac player's text follows its panel's space; other lists keep their normal typography.
    @Entry var playerTextScale: CGFloat = 1
    /// One of the player's sheets (the tempo, the equalizer, the queue…) is open over it.
    @Entry var playerCovered = false
    /// The translation's button is in the player's header, not on the lyrics.
    @Entry var translatesFromHeader = false
}

/// The full-screen player. It doesn't observe the playback position itself: only the scrubber
/// (and the lyrics) redraw as the song plays, not the cover, buttons and glass around them.
struct NowPlayingView: View {
    @EnvironmentObject private var player: PlayerController
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var router: AppRouter
    @Environment(\.dismiss) private var dismiss
    /// The card the player sits on (see `PlayerCard`): it follows drags and animates closing.
    @Environment(\.playerCard) private var card
    @AppStorage(Preferences.spatialAudio) private var spatialAudio = true
    @AppStorage(Preferences.playerVolumeBar) private var playerVolumeBar = false
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @Environment(\.interfaceStyle) private var style
    /// The app's light or dark mode (the player sets its own for what's inside it).
    @Environment(\.colorScheme) private var appScheme

    private var lightPlayer: Bool { style.isFlat && appScheme == .light }
    private var playerText: Color {
        if style == .onda { return MaterialYou.onSurface }
        return lightPlayer ? .black : .white
    }

    private enum Panel { case artwork, lyrics, queue }

    @State private var panel: Panel = .artwork
    /// How far the classic player is scrolled down from its top at rest (0 at rest, negative when
    /// pulled down past it).
    @State private var classicPull: CGFloat = 0
    /// The classic style's queue, a sheet over the player as the common streaming apps'.
    @State private var showClassicQueue = false
    @AppStorage(Preferences.lyricsTranslate) private var translateLyrics = false
    @AppStorage(Preferences.lyricsInPlayer) private var lyricsInPlayer = false
    /// The lyrics' preview's height under the cover: two lines of a sung line in the middle size of
    /// `PlayerLyricLines` and the next one, growing with the text size.
    @ScaledMetric(relativeTo: .title3) private var lyricLinesHeight: CGFloat = 68
    @AppStorage(Preferences.songTransition) private var transition: SongTransition = Preferences.songTransitionSetting
    /// Modalità serata on: AutoMix makes the transitions whatever the setting (see `PartyMode`).
    @AppStorage(PartyMode.onKey) private var partyOn = false
    /// Premium explained from the classic queue's sheet (a sheet can't show the player's own).
    @State private var queuePaywall: PremiumFeature?
    /// A drag down is under way (the card follows it).
    @State private var draggingDown = false
    @State private var showEqualizer = false
    @State private var showTempo = false
    /// "Fonte del testo": the picked versions of the lyrics, and its sheet.
    @ObservedObject private var chooser = LyricsChooser.shared
    @ObservedObject private var account = AccountService.shared
    /// A Premium feature tapped without Premium (where Premium can be bought).
    @State private var paywall: PremiumFeature?

    private static let isMac = ProcessInfo.processInfo.isMacCatalystApp
    /// The player's margin on the left and right.
    private static let sideMargin: CGFloat = 24

    var body: some View {
        GeometryReader { geometry in
            let size = LaunchScene.previewsLandscape
                ? CGSize(width: max(geometry.size.width, geometry.size.height), height: min(geometry.size.width, geometry.size.height))
                : geometry.size
            layout(for: size)
                .frame(width: size.width, height: size.height)
                .scaleEffect(min(1, geometry.size.width / max(size.width, 1)), anchor: .topLeading)
        }
        .padding(.horizontal, Self.sideMargin)
        .padding(.bottom, 8)
        // The karaoke being prepared, on top of whatever page of the player shows.
        .overlay(alignment: .top) {
            KaraokePreparingCard()
                .padding(.top, 52)
        }
        .foregroundStyle(playerText)
        .background { background }
        .environment(\.colorScheme, lightPlayer ? .light : .dark)
        .environment(\.playerCovered, isCovered)
        .animation(.smooth(duration: 0.35), value: panel)
        .sheet(item: router.addToPlaylistBinding(fromPlayer: true)) { track in
            AddToPlaylistSheet(track: track).appEnvironment()
        }
        .sheet(item: router.pageBinding(fromPlayer: true)) { page in
            MusicPageSheet(page: page).appEnvironment()
        }
        .sheet(isPresented: router.roomBinding(fromPlayer: true)) { RoomSheet().appEnvironment() }
        .sheet(isPresented: $showClassicQueue) {
            // Glass as dark or light as the player.
            classicQueueSheet.appEnvironment().preferredColorScheme(lightPlayer ? .light : .dark)
        }
        .sheet(isPresented: $showEqualizer) {
            NavigationStack {
                EqualizerView()
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Fine") { showEqualizer = false }
                        }
                    }
            }
            .appEnvironment()
        }
        .sheet(isPresented: $chooser.isOpen) {
            NavigationStack {
                LyricsSourceView()
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Fine") { chooser.isOpen = false }
                        }
                    }
            }
            .appEnvironment()
            .modifier(OndaSheetBackground(onda: style == .onda))
            .presentationDetents([.medium, .large])
        }
        .sheet(item: $chooser.sharing) { source in
            VerseSheet(source: source)
                .appEnvironment()
                .modifier(OndaSheetBackground(onda: style == .onda))
        }
        .sheet(isPresented: $showTempo) {
            NavigationStack {
                TempoView()
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Fine") { showTempo = false }
                        }
                    }
            }
            .appEnvironment()
            .modifier(OndaSheetBackground(onda: style == .onda))
            .presentationDetents([.medium, .large])
        }
        .premiumPaywall($paywall)
        .downloadErrorAlert(isActive: router.showPlayer)
        .appUpdatePresentation(isActive: true)
        .trackToasts(.player)
        .background { PlayerKeyboardShortcuts(includesSpace: true) }
        .onAppear {
            // The CI screenshots can open a panel (see `LaunchScene`).
            if let open = LaunchScene.playerPanel {
                switch open {
                case "tempo", "tempo-end": showTempo = true
                case "below": break // the classic player, scrolled to what's under it
                case "queue": if style.isFlat && !Self.isMac { showClassicQueue = true } else { panel = .queue }
                default: panel = .lyrics
                }
            }
            // The Mac's player bar opens the player on the lyrics or the queue.
            if let open = router.playerPanel {
                panel = open == .queue ? .queue : .lyrics
                router.playerPanel = nil
            }
        }
    }

    private var isCovered: Bool {
        showTempo || showEqualizer || showClassicQueue || paywall != nil || router.trackToAdd != nil || router.page != nil || router.showRoom
    }

    /// An iPad in landscape (or a wide window): the lyrics or the queue open beside the player
    /// instead of in the cover's place.
    @ViewBuilder private func layout(for size: CGSize) -> some View {
        if Self.isMac {
            macLayout(for: size)
        } else if size.width >= 900, size.width > size.height, panel != .artwork {
            wideLayout(width: size.width)
        } else {
            stackedLayout
                // On an iPad the player keeps an iPhone's proportions, centred.
                .frame(maxWidth: 620)
                .frame(maxWidth: .infinity)
        }
    }

    /// The player as on an iPhone: the cover (or, with them open, the lyrics or the queue) above
    /// the controls.
    @ViewBuilder private var stackedLayout: some View {
        if style.isFlat {
            classicStackedLayout
        } else {
            seaglassStackedLayout
        }
    }

    private var seaglassStackedLayout: some View {
        VStack(spacing: 16) {
            // Dragging down here closes the player, like the Music app, and dragging up opens the
            // song's details. With the lyrics or the queue open only the header does, so their
            // lists keep scrolling normally.
            VStack(spacing: 16) {
                topBar
                if panel == .artwork {
                    Spacer(minLength: 0)
                    artwork
                    playerLyricLines
                    Spacer(minLength: 0)
                    titleRow
                } else {
                    compactHeader
                }
            }
            .contentShape(.rect)
            .simultaneousGesture(dismissDrag)
            if panel != .artwork {
                panelContent
                    .environment(\.translatesFromHeader, true)
                    .frame(maxHeight: .infinity)
                    .overlay(alignment: .bottomTrailing) { singControl }
            }
            errorLabel
            PlayerScrubber { scrubberNote }
            controls
            if playerVolumeBar { PlayerVolumeBar() }
            bottomBar
        }
    }

    /// Classic full player, laid out as the common streaming apps': the header stays at the top and
    /// the player under it fills the screen, scrolling down to the lyrics' preview, the next songs,
    /// the artist, their concerts and the credits (`ClassicSongCards`);
    /// the lyrics open full screen on the cover's colour, the queue in a sheet. Dragged down anywhere
    /// while at its top, the player follows the finger and shrinks into the mini player.
    @ViewBuilder private var classicStackedLayout: some View {
        switch panel {
        case .lyrics:
            if style == .onda { materialLyricsScreen } else { classicLyricsScreen }
        case .artwork, .queue:
            VStack(spacing: 0) {
                // Outside the scroll view, so the drag that closes the player never fights the scrolling.
                Group {
                    if style == .onda { materialTopBar } else { classicTopBar }
                }
                    .contentShape(.rect)
                    .simultaneousGesture(dismissDrag)
                let peek = peeksLyrics ? Self.lyricsPeek : 0
                let below = peeksLyrics ? 8 + Self.bottomInset : 0
                GeometryReader { geometry in
                    ScrollView(.vertical) {
                        VStack(spacing: 18) {
                            classicPlayerPage
                                .frame(height: geometry.size.height - (peek > 0 ? peek + 18 : 0))
                            if !isEpisode { classicLyricsCard }
                            classicUpNextCard
                            // The artist, their concerts and the song's credits, as the streaming apps.
                            if !isEpisode, let track = player.current { ClassicSongCards(track: track) }
                        }
                        .padding(.bottom, 24 + below)
                        // Never wider than the screen, whatever a card holds (a wide photo once made the
                        // whole page wider, cutting off its right side).
                        .frame(width: geometry.size.width)
                        .padding(.horizontal, Self.sideMargin)
                    }
                    .scrollIndicators(.hidden)
                    .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, offset in
                        classicPull = offset
                    }
                    // Pulled down anywhere (the cover, the controls…) while at its top, the player follows
                    // the finger and shrinks into the mini player, as Seaglass's; scrolled into the cards,
                    // a drag down scrolls back first.
                    .gesture(PullDownPan(atTop: { classicPull <= 1 }) { distance in
                        draggingDown = true
                        card?.drag(distance)
                    } ended: { distance, predicted in
                        guard draggingDown else { return }
                        draggingDown = false
                        if let card {
                            card.release(distance, predicted)
                        } else if distance > 120 || predicted > 260 {
                            dismiss()
                        }
                    })
                    // Scrolled, the page fades out under the header (the fade grows with the scroll, so
                    // nothing is faded at rest).
                    .mask {
                        VStack(spacing: 0) {
                            LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom)
                                .frame(height: min(24, max(0, classicPull)))
                            Color.black
                        }
                    }
                    // The CI screenshots can open it scrolled to the cards under the player.
                    .defaultScrollAnchor(LaunchScene.playerPanel == "below" ? .bottom : .top)
                    // As wide as the screen, with the margins inside the page: a scroll view clips what it
                    // holds, and so does the fade's mask, and inside the player's margins they cut the
                    // cover's shadow along two straight lines, a dark band on each side of the cover.
                    .padding(.horizontal, -Self.sideMargin)
                }
                // Down to the screen's edge, where the lyrics' card shows its top.
                .padding(.bottom, -below)
            }
        }
    }

    /// In Classico the lyrics' card rises a little from the bottom of the screen, as the common streaming
    /// apps', so one sees there is more under the player. Not with the lines already under the cover.
    private var peeksLyrics: Bool { style == .classic && !isEpisode && !lyricsInPlayer }
    /// How much of the card shows.
    private static let lyricsPeek: CGFloat = 74
    /// The space of the Home indicator.
    private static var bottomInset: CGFloat {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.flatMap(\.windows).first(where: \.isKeyWindow)?.safeAreaInsets.bottom ?? 0
    }

    /// The line being sung and the next, under the cover, when Settings › Testi › Anteprima nel player
    /// is on (a tap opens the lyrics). Its space has one height whatever the lines, and stays (empty)
    /// for an episode, a song without synced lyrics or lyrics still loading: the cover above keeps its
    /// size, and a long line gets a smaller font instead. The lines used to take the room they needed,
    /// so the cover shrank and grew at every line and from one song to the next, which glitched.
    @ViewBuilder private var playerLyricLines: some View {
        if lyricsInPlayer, !Self.isMac {
            let lyrics = LaunchScene.playerPreviewLyrics.map { LyricsState.synced($0) } ?? lyrics
            Group {
                if !isEpisode, case .synced(let lines) = lyrics {
                    PlayerLyricLines(lines: lines)
                        .contentShape(.rect)
                        .onTapGesture { withAnimation { panel = .lyrics } }
                } else {
                    Color.clear
                }
            }
            .frame(height: lyricLinesHeight)
        }
    }

    /// What the classic player shows under its header without scrolling: cover, song, scrubber, controls.
    private var classicPlayerPage: some View {
        VStack(spacing: 0) {
            Spacer(minLength: 12)
            artwork
            playerLyricLines
                .padding(.top, 16)
            Spacer(minLength: 16)
            if style == .onda { materialTrackRow() } else { classicTitleRow }
            errorLabel
                .padding(.top, 6)
            PlayerScrubber(classic: true, onda: style == .onda, waving: player.isPlaying) { EmptyView() }
                .padding(.top, 14)
            controls
                .padding(.top, 6)
            Group {
                if style == .onda { materialPlayerActions } else { classicBottomBar }
            }
            .padding(.top, 6)
        }
    }

    private var materialLyricsScreen: some View {
        VStack(spacing: 10) {
            materialTopBar
            Group {
                if isEpisode { EpisodeNotesView() } else { LyricsView() }
            }
            .frame(maxHeight: .infinity)
            .overlay(alignment: .bottomTrailing) { singControl }
            materialTrackRow(compactArtwork: true)
            errorLabel
            PlayerScrubber(classic: true, onda: true, waving: player.isPlaying) { EmptyView() }
            if isEpisode { episodeControls } else { materialTransport(expanded: true) }
            materialPlayerActions
        }
    }

    /// The lyrics full screen, as the common streaming apps show them: the cover's colour behind,
    /// the song at the top, the lines large on the left, the scrubber and play at the bottom.
    private var classicLyricsScreen: some View {
        VStack(spacing: 12) {
            classicPanelHeader(title: player.current?.title ?? "", subtitle: player.current?.artist ?? "")
            Group {
                if isEpisode { EpisodeNotesView() } else { LyricsView() }
            }
            .frame(maxHeight: .infinity)
            .overlay(alignment: .bottomTrailing) { singControl }
            PlayerScrubber(classic: true, onda: style == .onda, waving: player.isPlaying) { EmptyView() }
            HStack {
                Spacer()
                playButton
                Spacer()
            }
        }
    }

    /// A panel's header in the classic player: back to the player on the left, two centred lines.
    private func classicPanelHeader(title: String, subtitle: String) -> some View {
        HStack {
            Button { withAnimation { panel = .artwork } } label: {
                Image(systemName: "chevron.down")
                    .font(.title3.weight(.semibold))
                    .frame(width: 44, height: 44).contentShape(.rect)
            }
            .accessibilityLabel(Text("Chiudi"))
            Spacer(minLength: 8)
            VStack(spacing: 2) {
                Text(title)
                    .font(style == .onda ? .subheadline.weight(.heavy) : .subheadline.weight(.bold))
                    .lineLimit(1)
                Text(subtitle)
                    .font(.caption)
                    .foregroundStyle(Color.primary.opacity(0.75))
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            // As wide as the chevron, so the two lines stay centred.
            Color.clear.frame(width: 44, height: 44)
        }
        .buttonStyle(.plain)
    }

    /// Under the classic player: the next three songs, and the whole queue a tap away.
    @ViewBuilder private var classicUpNextCard: some View {
        let next = Array(player.upcoming.prefix(3))
        if !next.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Prossimi brani")
                            .font(style == .onda ? .headline.weight(.heavy) : .headline.weight(.bold))
                    }
                    Spacer(minLength: 8)
                    Button { openClassicQueue() } label: {
                        Text("Apri la coda")
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(Color.primary.opacity(0.85))
                    }
                    .buttonStyle(.plain)
                }
                ForEach(next) { entry in
                    let track = entry.track
                    HStack(spacing: 12) {
                        ArtworkView(track: track, size: 44, cornerRadius: style.flatRadius(4))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(track.title)
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                            Text(track.artist)
                                .font(.caption)
                                .foregroundStyle(Color.primary.opacity(0.7))
                                .lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(.rect)
                    .onTapGesture { openClassicQueue() }
                }
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.primary.opacity(0.1), in: .rect(cornerRadius: style.cardRadius, style: .continuous))
        }
    }

    /// The cover and the controls in a column, the lyrics or the queue beside them.
    private func wideLayout(width: CGFloat) -> some View {
        HStack(spacing: 48) {
            VStack(spacing: 16) {
                VStack(spacing: 16) {
                    topBar
                    Spacer(minLength: 0)
                    artwork
                    Spacer(minLength: 0)
                    titleRow
                }
                .contentShape(.rect)
                .simultaneousGesture(dismissDrag)
                errorLabel
                PlayerScrubber { scrubberNote }
                controls
                if playerVolumeBar { PlayerVolumeBar() }
                bottomBar
            }
            .frame(width: min(520, width * 0.42))
            panelContent
                .padding(.top, 60)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .overlay(alignment: .bottomTrailing) { singControl }
        }
    }

    /// The karaoke beside the lyrics, as Apple Music's Sing (iPhone and iPad; a Mac keeps its menu).
    @ViewBuilder private var singControl: some View {
        if panel == .lyrics, !isEpisode {
            SingControl(paywall: $paywall)
                .padding(.trailing, 2)
                .padding(.bottom, 12)
        }
    }

    /// The lyrics (an episode's chapters and notes) or the queue.
    @ViewBuilder private var panelContent: some View {
        if panel == .lyrics {
            if isEpisode { EpisodeNotesView() } else { LyricsView() }
        } else {
            QueueView()
        }
    }

    @ViewBuilder private var errorLabel: some View {
        if let message = player.errorMessage {
            Label(message, systemImage: "exclamationmark.triangle.fill")
                .font(.footnote)
                .foregroundStyle(Color.primary.opacity(0.85))
                .lineLimit(2)
        }
    }

    /// A drag mostly downwards shrinks the player card towards the mini player as the finger
    /// moves; letting go far enough down, or with a flick, closes it. A drag mostly upwards opens
    /// the song's details, like scrolling down in Spotify's player. Sideways drags are left to the
    /// cover, which tilts with them.
    private var dismissDrag: some Gesture {
        // Global coordinates: the card moves and shrinks with the finger, so local ones would shift.
        DragGesture(minimumDistance: 12, coordinateSpace: .global)
            .onChanged { value in
                let down = value.translation.height
                guard draggingDown || (down > 0 && down > abs(value.translation.width)) else { return }
                draggingDown = true
                card?.drag(down)
            }
            .onEnded { value in
                guard draggingDown else {
                    // In the classic player a drag up scrolls to the lyrics and the next songs.
                    guard !style.isFlat || Self.isMac else { return }
                    let up = -value.translation.height
                    if up > abs(value.translation.width), up > 60 || value.predictedEndTranslation.height < -200,
                       let track = player.current {
                        // An episode's details are its podcast's page.
                        if !track.isPodcastEpisode {
                            router.page = .song(track)
                        } else if let show = track.podcastID, !show.isEmpty {
                            router.page = .podcast(id: show)
                        }
                    }
                    return
                }
                draggingDown = false
                let down = value.translation.height, predicted = value.predictedEndTranslation.height
                if let card {
                    card.release(down, predicted)
                } else if down > 120 || predicted > 260 {
                    dismiss()
                }
            }
    }

    /// The chevron button: the card shrinks back into the mini player.
    private func close() {
        if let card {
            card.close()
        } else if Self.isMac {
            router.closePlayerNow()
        } else {
            dismiss()
        }
    }

    // MARK: Pieces

    @ViewBuilder private var background: some View {
        if style == .onda {
            MaterialYou.playbackGradient(artwork: player.artworkColor, light: lightPlayer)
                .ignoresSafeArea()
                .animation(.easeInOut(duration: 0.8), value: player.artworkColor)
        } else if style.isFlat {
            ZStack {
                ClassicPalette.background
                if panel == .lyrics {
                    player.artworkColor.mix(with: .black, by: 0.2)
                } else if lightPlayer {
                    LinearGradient(colors: [player.artworkColor.mix(with: .white, by: 0.5),
                                            player.artworkColor.mix(with: .white, by: 0.72),
                                            player.artworkColor.mix(with: .white, by: 0.88)],
                                   startPoint: .top, endPoint: .bottom)
                } else {
                    LinearGradient(colors: [player.artworkColor.mix(with: .black, by: 0.12),
                                            player.artworkColor.mix(with: .black, by: 0.5),
                                            player.artworkColor.mix(with: .black, by: 0.8)],
                                   startPoint: .top, endPoint: .bottom)
                }
            }
            .ignoresSafeArea()
            .animation(.easeInOut(duration: 0.8), value: player.artworkColor)
        } else {
            seaglassBackground
        }
    }

    private var seaglassBackground: some View {
        ZStack {
            Color.black
            // Blurred once per song by ArtworkLoader: a live blur this size slowed down opening and closing.
            if let backdrop = player.backdrop {
                Image(uiImage: backdrop)
                    .resizable()
                    .scaledToFill()
                    .opacity(0.65)
            }
            LinearGradient(colors: [player.artworkColor.opacity(0.75), player.artworkColor.mix(with: .black, by: 0.35).opacity(0.5),
                                    .black.opacity(0.72)],
                           startPoint: .top, endPoint: .bottom)
        }
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 0.8), value: player.artworkColor)
    }

    /// Seaglass's header: closing and the song's actions in round glass, what plays between them.
    private var topBar: some View {
        HStack(spacing: 12) {
            Button { close() } label: { roundButton("chevron.down") }
                .accessibilityLabel(Text("Chiudi player"))
            PlayerSourceLabel()
                .foregroundStyle(Color.primary.opacity(0.8))
                .frame(maxWidth: .infinity)
            Menu {
                moreMenu
            } label: {
                roundButton("ellipsis")
            }
            .accessibilityLabel(Text("Opzioni"))
        }
        .buttonStyle(.plain)
    }

    private func roundButton(_ symbol: String) -> some View {
        Image(systemName: symbol)
            .font(.body.weight(.semibold))
            .frame(width: 44, height: 44)
            .contentShape(.circle)
            .modifier(PlayerGlass(shape: .circle))
    }

    /// Classic header: just the source between chevron and ···, as the common streaming apps.
    private var classicTopBar: some View {
        HStack {
            Button { close() } label: {
                Image(systemName: "chevron.down")
                    .font(.title3.weight(.semibold))
                    .frame(width: 44, height: 44).contentShape(.rect)
            }
            Spacer(minLength: 8)
            PlayerSourceLabel(weight: .bold)
            Spacer(minLength: 8)
            Menu {
                moreMenu
            } label: {
                Image(systemName: "ellipsis")
                    .font(.title3.weight(.semibold))
                    .frame(width: 44, height: 44).contentShape(.rect)
            }
        }
        .buttonStyle(.plain)
    }

    private var classicTitleRow: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text(player.current?.title ?? "—")
                    .font(.title.bold())
                    .lineLimit(1)
                playerArtist()
            }
            Spacer(minLength: 8)
            if !isEpisode { likeButton }
        }
    }

    private func playerArtist(font: Font = .body) -> some View {
        Button {
            if let track = player.current, track.isPodcastEpisode {
                if let show = track.podcastID, !show.isEmpty { router.page = .podcast(id: show) }
            } else if let track = player.current, !track.primaryArtist.isEmpty {
                router.page = .artist(id: track.artistID, name: track.primaryArtist)
            }
        } label: {
            Text(player.current?.artist ?? "")
                .font(font)
                .foregroundStyle(Color.primary.opacity(0.7))
                .lineLimit(1)
        }
        .buttonStyle(.plain)
    }

    private var materialTopBar: some View {
        HStack(spacing: 8) {
            Button {
                if panel == .lyrics { panel = .artwork } else { close() }
            } label: {
                Image(systemName: "chevron.down")
                    .font(.body.weight(.medium))
                    .frame(width: 44, height: 44)
                    .contentShape(.circle)
            }
            .accessibilityLabel(Text("Chiudi"))
            Text("Stai ascoltando")
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity)
            AirPlayButton(activeTint: MaterialYou.primary, tint: MaterialYou.uiOnSurface)
                .frame(width: 44, height: 44)
        }
        .buttonStyle(.plain)
    }

    private func materialTrackRow(compactArtwork: Bool = false) -> some View {
        HStack(spacing: 8) {
            if compactArtwork {
                ArtworkView(track: player.current, size: 46, cornerRadius: 9, exactRadius: true)
                    .accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 5) {
                Text(player.current?.title ?? "—")
                    .font(.title2.bold())
                    .lineLimit(1)
                playerArtist(font: .subheadline.weight(.semibold))
            }
            Spacer(minLength: 0)
            if let url = player.current?.shareURL {
                ShareLink(item: url) {
                    materialRoundAction("square.and.arrow.up")
                }
                .accessibilityLabel(Text("Condividi"))
            }
            Menu {
                moreMenu
            } label: {
                materialRoundAction("ellipsis")
            }
            .accessibilityLabel(Text("Opzioni"))
        }
        .buttonStyle(.plain)
    }

    private func materialRoundAction(_ symbol: String) -> some View {
        Image(systemName: symbol)
            .font(.body.weight(.semibold))
            .foregroundStyle(MaterialYou.onPlayerControl)
            .frame(width: 42, height: 42)
            .background(MaterialYou.playerControl, in: .circle)
            .contentShape(.circle)
    }

    private var materialPlayerActions: some View {
        HStack(spacing: 8) {
            Button { openClassicQueue() } label: {
                Label("Coda", systemImage: "music.note.list")
            }
            Spacer(minLength: 4)
            Menu {
                sleepTimerOptions
            } label: {
                Label("Timer di spegnimento", systemImage: "moon.fill")
            }
            .foregroundStyle(player.sleepTimer == .off ? playerText : MaterialYou.primary)
            Spacer(minLength: 4)
            Button {
                withAnimation { panel = panel == .lyrics ? .artwork : .lyrics }
            } label: {
                if isEpisode {
                    Label("Capitoli", systemImage: "list.bullet.rectangle")
                } else {
                    Label("Testi", systemImage: "quote.bubble")
                }
            }
            .accessibilityAddTraits(panel == .lyrics ? .isSelected : [])
        }
        .font(.subheadline.weight(.semibold))
        .lineLimit(1)
        .minimumScaleFactor(0.65)
        .frame(minHeight: 44)
        .buttonStyle(.plain)
    }

    /// Under the controls: where the sound goes (its name in green when it isn't the iPhone), share,
    /// and the queue.
    private var classicBottomBar: some View {
        HStack(spacing: 4) {
            ClassicOutputLabel()
            Spacer()
            // Tempo (a song's speed with its key kept), or an episode's speed.
            if isEpisode { speedMenu } else { tempoButton }
            if let url = player.current?.shareURL {
                ShareLink(item: url) {
                    Image(systemName: "square.and.arrow.up")
                        .font(.title3)
                        .frame(width: 44, height: 44).contentShape(.rect)
                }
                .buttonStyle(.plain)
            }
            Button { openClassicQueue() } label: {
                Image(systemName: "list.bullet")
                    .font(.title3)
                    .frame(width: 44, height: 44).contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Coda"))
        }
    }

    /// The lyrics' preview under the classic player, as the common streaming apps': on the cover's
    /// colour, the lines around the one being sung (sung ones white, the next ones dark), the
    /// translation's switch, and "Mostra testo", which opens them full screen (as a tap on the card).
    private var classicLyricsCard: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Anteprima del testo")
                        .font(style == .onda ? .headline.weight(.heavy) : .headline.weight(.bold))
                }
                Spacer(minLength: 8)
                Button {
                    guard account.unlocks(.lyricsTranslation) else {
                        paywall = .lyricsTranslation
                        return
                    }
                    translateLyrics.toggle()
                    UserDefaults.standard.set(true, forKey: Preferences.lyricsTranslateUsed)
                } label: {
                    Image(systemName: "translate")
                        .font(.body.weight(.semibold))
                        .frame(width: 40, height: 40).contentShape(.rect)
                        .background(style == .onda
                                    ? (translateLyrics ? MaterialYou.primaryContainer : MaterialYou.surfaceHigh)
                                    : Color.black.opacity(translateLyrics ? 0.45 : 0.22), in: .circle)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(translateLyrics ? "Nascondi traduzione" : "Mostra traduzione")
            }
            // The CI's demo song has its lyrics from `LaunchScene`, as the lyrics page does.
            ClassicLyricsPeek(lyrics: LaunchScene.playerPreviewLyrics.map { .synced($0) } ?? lyrics,
                              translates: translateLyrics && account.unlocks(.lyricsTranslation))
            Button { withAnimation { panel = .lyrics } } label: {
                Text("Mostra testo")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(style == .onda ? MaterialYou.onPrimary : Color.black)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 9)
                    .background(style == .onda ? MaterialYou.primary : Color.white, in: .capsule)
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(style == .onda ? MaterialYou.onTertiaryContainer : Color.white)
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(style == .onda ? MaterialYou.harmonized(MaterialYou.tertiaryContainer, with: player.artworkColor)
                                   : player.artworkColor.mix(with: .white, by: 0.08),
                    in: .rect(cornerRadius: style.cardRadius))
        .contentShape(.rect(cornerRadius: style.cardRadius))
        .onTapGesture { withAnimation { panel = .lyrics } }
    }

    /// The classic queue's sheet: the title and what plays, the song playing, the next ones with their
    /// handles, and shuffle and the sleep timer at the bottom.
    private var classicQueueSheet: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 6) {
                Text("Coda")
                    .font(style == .onda ? .title.weight(.heavy) : .title.bold())
                Text("In riproduzione: **\(player.source)**")
                    .font(.subheadline)
                    .foregroundStyle(Color.primary.opacity(0.75))
                    .lineLimit(1)
            }
            .padding(.horizontal, 20)
            .padding(.top, 28)
            .padding(.bottom, 4)
            QueueView()
                .frame(maxHeight: .infinity)
            HStack(spacing: 10) {
                Button { player.toggleShuffle() } label: {
                    classicQueueAction("Riproduzione casuale", symbol: "shuffle", on: player.shuffleEnabled)
                }
                .buttonStyle(.plain)
                // AutoMix on or off, beside shuffle and the timer: green while on. Onda has its own
                // AutoMix card at the top of the queue instead (see `QueueView`).
                if style != .onda {
                    Button { setAutoMix(!autoMixOn) } label: {
                        classicQueueAction("AutoMix", symbol: "waveform.path", on: autoMixOn)
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(autoMixOn ? .isSelected : [])
                }
                Menu {
                    sleepTimerOptions
                } label: {
                    classicQueueAction("Timer", symbol: "timer", on: player.sleepTimer != .off)
                }
                .buttonStyle(.plain)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 12)
        }
        .foregroundStyle(playerText)
        .environment(\.colorScheme, lightPlayer ? .light : .dark)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .modifier(OndaSheetBackground(onda: style == .onda))
        .premiumPaywall($queuePaywall)
    }

    /// AutoMix is on (and unlocked, where it needs Premium): Modalità serata counts as AutoMix on.
    private var autoMixOn: Bool {
        (transition == .autoMix || partyOn) && account.unlocks(.autoMix)
    }

    /// Turns AutoMix on or off (off means no transitions, as the queue of Seaglass's style); without
    /// Premium where it's needed, turning it on explains Premium.
    private func setAutoMix(_ isOn: Bool) {
        if isOn, !account.unlocks(.autoMix) {
            queuePaywall = .autoMix
            return
        }
        // AutoMix off turns Modalità serata off too (it is AutoMix pushed further).
        if !isOn, partyOn { PartySession.shared.setOn(false) }
        transition = TransitionRules.chosen(afterAutoMix: isOn, from: transition)
        player.applyTransitionPreference()
    }

    private func classicQueueAction(_ title: LocalizedStringKey, symbol: String, on: Bool) -> some View {
        let onda = style == .onda
        let radius: CGFloat = onda ? MaterialYou.large : 10
        let color = onda ? (on ? MaterialYou.onSecondaryContainer : MaterialYou.onSurfaceVariant)
                         : (on ? ClassicPalette.accent : Color.primary)
        let background = onda ? (on ? MaterialYou.secondaryContainer : MaterialYou.surfaceHigh)
                              : Color.primary.opacity(0.08)
        return VStack(spacing: 6) {
            Image(systemName: symbol)
                .font(.title2)
            Text(title)
                .font(.footnote.weight(.semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .foregroundStyle(color)
        .frame(width: 112, height: 72)
        .background(background, in: .rect(cornerRadius: radius, style: .continuous))
        .contentShape(.rect(cornerRadius: radius))
    }

    /// The song's actions, the sleep timer and the equalizer.
    @ViewBuilder private var moreMenu: some View {
        if let track = player.current { TrackMenu(track: track, inPlayer: true) }
        Divider()
        if let track = player.current, !isEpisode {
            Button { chooser.open(for: track) } label: {
                Label("Fonte del testo", systemImage: "quote.bubble")
            }
        }
        if account.isAvailable {
            Button { router.openRoom() } label: { Label("Ascolta insieme", systemImage: "person.2") }
        }
        sleepTimerMenu
        if style == .onda {
            if isEpisode {
                speedMenu
            } else {
                Button { player.toggleShuffle() } label: {
                    Label("Casuale", systemImage: player.shuffleEnabled ? "checkmark" : "shuffle")
                }
                Button {
                    if account.unlocks(.tempo) { showTempo = true } else { paywall = .tempo }
                } label: {
                    Label("Tempo", systemImage: "metronome")
                }
                karaokeMenu
            }
        }
        Button { showEqualizer = true } label: {
            Label("Equalizzatore", systemImage: "slider.vertical.3")
        }
    }

    private var sleepTimerMenu: some View {
        Menu {
            sleepTimerOptions
        } label: {
            Label("Timer di spegnimento", systemImage: "moon.zzz")
        }
    }

    @ViewBuilder private var sleepTimerOptions: some View {
        ForEach([15, 30, 45, 60], id: \.self) { minutes in
            Button("\(minutes) minuti") { player.setSleepTimer(minutes: minutes) }
        }
        Button("Fine del brano") { player.stopAtEndOfTrack() }
        if player.sleepTimer != .off {
            Button("Disattiva timer", role: .destructive) { player.cancelSleepTimer() }
        }
    }

    private var artwork: some View {
        InteractiveArtwork(track: player.current, isPlaying: player.isPlaying, tiltsWithFinger: !style.isFlat || Self.isMac,
                           cornerRadius: style == .seaglass ? (Self.isMac ? 28 : 38) : 12) {
            // Double tap likes the song (never un-likes it, like a double tap on a photo).
            if let track = player.current, !track.isPodcastEpisode, !library.isLiked(track) { library.toggleLike(track) }
        }
        .modifier(CoverPulse())
    }

    /// A podcast episode plays: skips of 15 and 30 seconds, a speed, chapters instead of lyrics, and
    /// no favourites or playlists.
    private var isEpisode: Bool { player.current?.isPodcastEpisode == true }

    private var titleRow: some View {
        HStack(alignment: .center, spacing: 8) {
            VStack(alignment: .leading, spacing: 4) {
                Text(player.current?.title ?? "—")
                    .font(.title.bold())
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                Button {
                    if let track = player.current, track.isPodcastEpisode {
                        if let show = track.podcastID, !show.isEmpty { router.page = .podcast(id: show) }
                    } else if let track = player.current, !track.primaryArtist.isEmpty {
                        router.page = .artist(id: track.artistID, name: track.primaryArtist)
                    }
                } label: {
                    Text(player.current?.artist ?? "")
                        .font(.title3)
                        .foregroundStyle(Color.primary.opacity(0.7))
                        .lineLimit(1)
                }
                .buttonStyle(.plain)
            }
            Spacer()
            if !isEpisode { likeButton }
        }
    }

    private var compactHeader: some View {
        HStack(spacing: 12) {
            ArtworkView(track: player.current, size: 56, cornerRadius: 14)
            VStack(alignment: .leading, spacing: 2) {
                Text(player.current?.title ?? "")
                    .font(.headline)
                    .lineLimit(1)
                Text(player.current?.artist ?? "")
                    .font(.subheadline)
                    .foregroundStyle(Color.primary.opacity(0.7))
                    .lineLimit(1)
            }
            Spacer()
            if !isEpisode {
                // Over the lyrics, their translation where the heart is elsewhere (the heart stays in ···).
                if panel == .lyrics {
                    if hasSyncedLyrics { LyricsTranslateButton(inHeader: true) }
                } else {
                    likeButton
                }
            }
        }
    }

    private var hasSyncedLyrics: Bool {
        if LaunchScene.playerPreviewLyrics != nil { return true }
        if case .synced = lyrics { return true }
        return false
    }

    /// The song's lyrics: the version picked in "Fonte del testo", or the player's.
    private var lyrics: LyricsState { chooser.lyrics(for: player.current, player.lyrics) }

    private var likeButton: some View {
        Button {
            if let track = player.current { library.toggleLike(track) }
        } label: {
            Image(systemName: style == .classic ? (isLiked ? "checkmark.circle.fill" : "plus.circle") : (isLiked ? "heart.fill" : "heart"))
                .font(.title2)
                .foregroundStyle(isLiked ? (style.isFlat ? ClassicPalette.accent : Color.pink) : Color.primary)
                .contentTransition(.symbolEffect(.replace))
                .modifier(LikeButtonLook(glass: style == .seaglass && !Self.isMac))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Mi piace"))
        .accessibilityAddTraits(isLiked ? .isSelected : [])
    }

    private var isLiked: Bool {
        guard let track = player.current else { return false }
        return library.isLiked(track)
    }

    /// Between the times, in Seaglass's style: what is being prepared, the timer, or the format and the
    /// spatial audio, on one line of plain text.
    @ViewBuilder private var scrubberNote: some View {
        HStack(spacing: 6) {
            switch player.sleepTimer {
            case .off: EmptyView()
            case .at(let end): Label { Text(end, style: .timer) } icon: { Image(systemName: "moon.fill") }
            case .endOfTrack: Label("Fine brano", systemImage: "moon.fill")
            }
            if player.karaokeMode != .off, !isEpisode {
                switch player.karaokeStatus {
                case .preparing(let value, let remaining): Text(Self.karaokeProgressText(value, remaining: remaining))
                case .failed: Text("Karaoke non riuscito")
                case .ready, .idle: Text(player.karaokeMode.title)
                }
            } else if case .preparing(let value) = player.spatialStatus {
                Text("Spazio Seaglass \(value.formatted(.percent.precision(.fractionLength(0))))")
            } else if player.sleepTimer == .off {
                Text(verbatim: [player.streamInfo, spatialAudio ? String(localized: "Audio spaziale") : nil]
                    .compactMap(\.self).joined(separator: " · "))
            }
        }
        .labelStyle(.titleAndIcon)
        .monospacedDigit()
        .lineLimit(1)
        .minimumScaleFactor(0.8)
    }

    /// Format, spatial audio and sleep timer, like the badges in the Music app (the Mac's player).
    private var badges: some View {
        HStack(spacing: 8) {
            if let info = player.streamInfo {
                badge { Label(info, systemImage: "waveform") }
            }
            if player.karaokeMode != .off, !isEpisode {
                karaokeBadge
            } else if case .preparing(let value) = player.spatialStatus {
                // "Audio spaziale Seaglass" remixing the song: it plays as it is meanwhile.
                badge {
                    HStack(spacing: 6) {
                        ProgressView().controlSize(.mini).tint(.white)
                        Text("Spazio Seaglass \(value.formatted(.percent.precision(.fractionLength(0))))")
                            .monospacedDigit()
                    }
                }
            } else if spatialAudio {
                badge { Label("Audio spaziale", systemImage: "headphones") }
            }
            switch player.sleepTimer {
            case .off:
                EmptyView()
            case .at(let end):
                badge {
                    Label { Text(end, style: .timer) } icon: { Image(systemName: "moon.fill") }
                }
            case .endOfTrack:
                badge { Label("Fine brano", systemImage: "moon.fill") }
            }
        }
        .frame(height: 24)
    }

    @ViewBuilder private var karaokeBadge: some View {
        switch player.karaokeStatus {
        case .preparing(let value, let remaining):
            badge {
                HStack(spacing: 6) {
                    ProgressView().controlSize(.mini).tint(.white)
                    Text(Self.karaokeProgressText(value, remaining: remaining))
                        .monospacedDigit()
                }
            }
        case .failed:
            badge { Label("Karaoke non riuscito", systemImage: "exclamationmark.triangle") }
        case .ready, .idle:
            badge { Label(player.karaokeMode.title, systemImage: player.karaokeMode.symbol) }
        }
    }

    /// "Karaoke: preparazione 35% · 12 s".
    private static func karaokeProgressText(_ value: Double, remaining: TimeInterval?) -> String {
        guard value > 0 else { return String(localized: "Karaoke: preparazione…") }
        let percent = value.formatted(.percent.precision(.fractionLength(0)))
        var text = String(localized: "Karaoke: preparazione \(percent)")
        if let remaining {
            text += remaining < 60 ? " · \(max(1, Int(remaining))) s" : " · \(Int((remaining / 60).rounded())) min"
        }
        return text
    }

    private func badge<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        content()
            .font(.caption2.weight(.semibold))
            .lineLimit(1)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .styledSurface(in: .capsule)
    }

    /// Left to right in every language, like the Music app's: back is on the left, forward on the right.
    private var controls: some View {
        Group {
            if isEpisode { episodeControls } else { songControls }
        }
        .environment(\.layoutDirection, .leftToRight)
    }

    /// Previous, back 15 seconds, play, forward 30 seconds, next.
    private var episodeControls: some View {
        HStack {
            Button { player.previous() } label: {
                Image(systemName: "backward.fill").font(.title3).frame(width: 44, height: 44).contentShape(.rect)
            }
            .foregroundStyle(Color.primary.opacity(0.7))
            Spacer()
            Button { player.skip(by: -15) } label: {
                Image(systemName: "gobackward.15").font(.system(size: 30)).frame(width: 56, height: 56).contentShape(.rect)
            }
            Spacer()
            playButton
            Spacer()
            Button { player.skip(by: 30) } label: {
                Image(systemName: "goforward.30").font(.system(size: 30)).frame(width: 56, height: 56).contentShape(.rect)
            }
            Spacer()
            Button { player.next() } label: {
                Image(systemName: "forward.fill").font(.title3).frame(width: 44, height: 44).contentShape(.rect)
            }
            .foregroundStyle(Color.primary.opacity(0.7))
        }
        .buttonStyle(.plain)
    }

    private var playButton: some View {
        Button { player.togglePlayPause() } label: {
            ZStack {
                if player.isLoading {
                    ProgressView().controlSize(.large)
                        .tint(style == .onda ? MaterialYou.onPlayerControl : (style.isFlat ? Color(uiColor: .systemBackground) : .white))
                } else {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 44))
                        .contentTransition(.symbolEffect(.replace))
                }
            }
            .frame(width: gathersControls ? 86 : 76, height: gathersControls ? 86 : 76)
            // The whole disc is the button: without it only the symbol in the middle took the tap, while
            // the glass around it lit up as if pressed and the music played on.
            .contentShape(.circle)
            .modifier(PlayButtonLook(classic: style.isFlat, onda: style == .onda))
        }
    }

    /// Seaglass on the iPhone and the iPad: back, play and forward alone, shuffle and repeat with the
    /// player's other buttons in the capsule at the bottom.
    private var gathersControls: Bool { style == .seaglass && !Self.isMac }

    @ViewBuilder private var songControls: some View {
        if style == .onda {
            materialTransport(expanded: Self.isMac)
        } else if gathersControls {
            HStack(spacing: 34) {
                Button { player.previous() } label: {
                    Image(systemName: "backward.fill").font(.system(size: 32)).frame(width: 64, height: 64).contentShape(.rect)
                }
                .accessibilityLabel(Text("Brano precedente"))
                playButton
                Button { player.next() } label: {
                    Image(systemName: "forward.fill").font(.system(size: 32)).frame(width: 64, height: 64).contentShape(.rect)
                }
                .accessibilityLabel(Text("Brano successivo"))
            }
            .buttonStyle(.plain)
        } else {
            rowControls
        }
    }

    private func materialTransport(expanded: Bool) -> some View {
        HStack(spacing: 10) {
            if !expanded {
                Button { player.cycleRepeat() } label: {
                    toggleLook(player.repeatMode.symbol, on: player.repeatMode != .off)
                }
                .accessibilityLabel(Text("Ripeti"))
                Spacer(minLength: 0)
            }
            materialSkip("backward.end.fill", label: "Brano precedente", filled: expanded) { player.previous() }
            if expanded {
                Button { player.togglePlayPause() } label: {
                    HStack(spacing: 10) {
                        if player.isLoading {
                            ProgressView().tint(MaterialYou.onPlayerControl)
                        } else {
                            Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        }
                        Text(player.isPlaying ? "Pausa" : "Riproduci")
                            .lineLimit(1)
                    }
                    .font(.headline.weight(.semibold))
                    .foregroundStyle(MaterialYou.onPlayerControl)
                    .frame(maxWidth: Self.isMac ? 150 : .infinity)
                    .frame(height: 52)
                    .background(MaterialYou.playerControl, in: .capsule)
                    .contentShape(.capsule)
                }
            } else {
                playButton
            }
            materialSkip("forward.end.fill", label: "Brano successivo", filled: expanded) { player.next() }
            if !expanded {
                Spacer(minLength: 0)
                likeButton
            }
        }
        .buttonStyle(.plain)
        .environment(\.layoutDirection, .leftToRight)
    }

    private func materialSkip(_ symbol: String, label: LocalizedStringKey, filled: Bool,
                              action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.title2.weight(.medium))
                .foregroundStyle(playerText)
                .frame(width: 46, height: filled ? 52 : 44)
                .background(filled ? playerText.opacity(0.14) : Color.clear, in: .capsule)
                .contentShape(.capsule)
        }
        .accessibilityLabel(Text(label))
    }

    private var rowControls: some View {
        HStack {
            Button { player.toggleShuffle() } label: {
                toggleLook("shuffle", on: player.shuffleEnabled)
            }
            Spacer()
            Button { player.previous() } label: {
                Image(systemName: style == .classic ? "backward.end.fill" : "backward.fill")
                    .font(.system(size: 30)).frame(width: 56, height: 56).contentShape(.rect)
            }
            Spacer()
            playButton
            Spacer()
            Button { player.next() } label: {
                Image(systemName: style == .classic ? "forward.end.fill" : "forward.fill")
                    .font(.system(size: 30)).frame(width: 56, height: 56).contentShape(.rect)
            }
            Spacer()
            Button { player.cycleRepeat() } label: {
                toggleLook(player.repeatMode.symbol, on: player.repeatMode != .off)
            }
        }
        .buttonStyle(.plain)
    }

    /// Shuffle or repeat: on, a light disc behind it (Seaglass) or green with a dot under it (classic).
    @ViewBuilder private func toggleLook(_ symbol: String, on: Bool) -> some View {
        if style.isFlat {
            VStack(spacing: 2) {
                Image(systemName: symbol)
                    .font(.title3)
                Circle()
                    .frame(width: 4, height: 4)
                    .opacity(on ? 1 : 0)
            }
            .frame(width: 44, height: 44).contentShape(.rect)
            .foregroundStyle(on ? ClassicPalette.accent : Color.primary.opacity(0.7))
        } else {
            Image(systemName: symbol)
                .font(.title3)
                .frame(width: 44, height: 44).contentShape(.rect)
                .background(Color.primary.opacity(on ? 0.22 : 0), in: .circle)
                .foregroundStyle(Color.primary.opacity(on || gathersControls ? 1 : 0.55))
        }
    }

    /// Everything that isn't back, play and forward, in one capsule of glass.
    private var bottomBar: some View {
        HStack(spacing: 0) {
            panelButton(.lyrics, symbol: isEpisode ? "list.bullet.rectangle" : "quote.bubble")
                .accessibilityLabel(Text(isEpisode ? "Capitoli" : "Mostra testo"))
            Spacer(minLength: 0)
            // A song's karaoke is beside its lyrics (see `singControl`), as Apple Music's Sing.
            if isEpisode {
                speedMenu
            } else {
                Button { player.toggleShuffle() } label: { toggleLook("shuffle", on: player.shuffleEnabled) }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text("Casuale"))
                Spacer(minLength: 0)
                tempoButton
            }
            Spacer(minLength: 0)
            AirPlayButton(activeTint: accent.color).frame(width: 44, height: 44)
            Spacer(minLength: 0)
            if !isEpisode {
                Button { player.cycleRepeat() } label: {
                    toggleLook(player.repeatMode.symbol, on: player.repeatMode != .off)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Ripeti"))
                Spacer(minLength: 0)
            }
            panelButton(.queue, symbol: "list.bullet")
                .accessibilityLabel(Text("Coda"))
        }
        .padding(.horizontal, 12)
        .frame(height: 60)
        .glassEffect(.regular, in: .capsule)
    }

    private static let speeds: [Float] = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2]

    /// "1,5×".
    private static func speedLabel(_ speed: Float) -> String {
        Double(speed).formatted(.number.precision(.fractionLength(0...2))) + "×"
    }

    /// An episode's speed, from half to twice as fast.
    private var speedMenu: some View {
        Menu {
            Picker("Velocità", selection: Binding(get: { player.episodeSpeed },
                                                  set: { player.setEpisodeSpeed($0) })) {
                ForEach(Self.speeds, id: \.self) { speed in
                    Text(Self.speedLabel(speed)).tag(speed)
                }
            }
        } label: {
            Text(Self.speedLabel(player.episodeSpeed))
                .font(.subheadline.weight(.semibold).monospacedDigit())
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .frame(width: 44, height: 44).contentShape(.rect)
                .background(Color.primary.opacity(player.episodeSpeed == 1 ? 0 : 0.2), in: .circle)
        }
        .buttonStyle(.plain)
    }

    /// The songs' tempo, as a DJ app's fader: the change on the button while there is one.
    private var tempoButton: some View {
        Button {
            if account.unlocks(.tempo) { showTempo = true } else { paywall = .tempo }
        } label: {
            Group {
                if player.songTempo == 0 {
                    Image(systemName: "metronome").font(.title3)
                } else {
                    Text(verbatim: TempoView.percent(player.songTempo, digits: 1))
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                }
            }
            .frame(width: 44, height: 44).contentShape(.rect)
            .modifier(PlayerButtonOn(on: player.songTempo != 0 || player.changesSound, onda: style == .onda))
            .overlay(alignment: .topTrailing) {
                if !account.unlocks(.tempo) { PremiumLock().offset(x: -2, y: 4) }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Tempo"))
    }

    /// Karaoke: remove the voice or keep only the voice, at three strengths. Without Premium
    /// (where it can be bought) the button explains Premium instead.
    @ViewBuilder private var karaokeMenu: some View {
        if account.unlocks(.karaoke) {
            karaokeChoices
        } else {
            Button { paywall = .karaoke } label: {
                Image(systemName: "music.mic")
                    .font(.title3)
                    .frame(width: 44, height: 44).contentShape(.rect)
                    .overlay(alignment: .topTrailing) { PremiumLock().offset(x: -2, y: 4) }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Karaoke"))
        }
    }

    private var karaokeChoices: some View {
        Menu {
            if case .failed(let message) = player.karaokeStatus {
                Section { Text(message) }
            }
            Picker("Karaoke", selection: Binding(get: { player.karaokeMode },
                                                 set: { player.setKaraoke($0) })) {
                ForEach(KaraokeMode.allCases) { mode in
                    Label(mode.title, systemImage: mode.symbol).tag(mode)
                }
            }
            if player.karaokeMode != .off {
                Picker("Intensità", selection: Binding(get: { player.karaokeAmount },
                                                       set: { player.setKaraokeAmount($0) })) {
                    Text("Leggera").tag(Float(0.5))
                    Text("Media").tag(Float(0.75))
                    Text("Piena").tag(Float(1))
                }
            }
        } label: {
            Image(systemName: player.karaokeMode == .off ? "music.mic" : player.karaokeMode.symbol)
                .font(.title3)
                .frame(width: 44, height: 44).contentShape(.rect)
                .modifier(PlayerButtonOn(on: player.karaokeMode != .off, onda: style == .onda))
        }
        .buttonStyle(.plain)
    }

    // MARK: Mac

    /// On a Mac, as Apple Music's: the cover, the song and its controls in a column in the middle
    /// (on the left, with the lyrics or the queue open beside it), and the rest in glass at the
    /// corners: closing at the top left, AirPlay and the volume at the top right, karaoke, tempo,
    /// lyrics and queue at the bottom right.
    private func macLayout(for size: CGSize) -> some View {
        let spacing = min(64, max(28, size.width * 0.045))
        let columnWidth = panel == .artwork
            ? min(620, size.width * 0.68)
            : min(540, (size.width - spacing) * 0.48)
        let panelWidth = max(1, size.width - columnWidth - spacing)
        let panelHeight = max(1, size.height - 120)
        let textScale = min(1.6, max(0.85, min(panelWidth / 420, panelHeight / 440)))
        return HStack(spacing: spacing) {
            macColumn(width: columnWidth, height: size.height)
            if panel != .artwork {
                panelContent
                    .environment(\.playerTextScale, textScale)
                    .padding(.top, 60)
                    .padding(.bottom, 60)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: .topLeading) {
            macCapsule {
                MacPlayerCloseButton(action: close)
                    .frame(width: 44, height: 44)
            }
        }
        .overlay(alignment: .top) { PlayerSourceLabel(onlyRoom: true).frame(maxWidth: 420).padding(.top, 4) }
        .overlay(alignment: .topTrailing) {
            macCapsule {
                AirPlayButton(activeTint: accent.color).frame(width: 36, height: 36)
                MacVolumeControl()
                    .frame(width: 130)
                    .padding(.trailing, 8)
            }
        }
        .overlay(alignment: .bottomTrailing) {
            macCapsule {
                if isEpisode { speedMenu } else { karaokeMenu }
                if !isEpisode { tempoButton }
                panelButton(.lyrics, symbol: isEpisode ? "list.bullet.rectangle" : "quote.bubble")
                panelButton(.queue, symbol: "list.bullet")
            }
        }
    }

    private func macColumn(width: CGFloat, height: CGFloat) -> some View {
        // Leave room for the controls and corner capsules even at the minimum window height.
        // In a larger window the cover grows with it, instead of stopping at 320 points.
        let verticalReserve: CGFloat = player.errorMessage == nil ? 420 : 468
        let coverSize = min(560, width, max(100, height - verticalReserve))
        return VStack(spacing: 14) {
            artwork
                .frame(width: coverSize, height: coverSize)
            VStack(spacing: 10) {
                HStack(alignment: .center, spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(player.current?.title ?? "—")
                            .font(.system(size: min(28, max(20, width * 0.055)), weight: .bold))
                            .lineLimit(1)
                        Button {
                            if let track = player.current, track.isPodcastEpisode {
                                if let show = track.podcastID, !show.isEmpty { router.page = .podcast(id: show) }
                            } else if let track = player.current, !track.primaryArtist.isEmpty {
                                router.page = .artist(id: track.artistID, name: track.primaryArtist)
                            }
                        } label: {
                            Text(macSubtitle)
                                .font(.system(size: min(22, max(17, width * 0.043))))
                                .foregroundStyle(Color.primary.opacity(0.7))
                                .lineLimit(1)
                        }
                        .buttonStyle(.plain)
                    }
                    Spacer(minLength: 8)
                    if !isEpisode { likeButton }
                    Menu {
                        moreMenu
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.body.weight(.semibold))
                            .frame(width: 32, height: 32).contentShape(.rect)
                            .modifier(MacPlayerChrome(classic: style.isFlat, shape: .circle))
                    }
                    .buttonStyle(.plain)
                }
                PlayerScrubber(classic: style.isFlat, onda: style == .onda, waving: player.isPlaying) { EmptyView() }
                badges
                controls
                errorLabel
            }
        }
        .frame(maxHeight: .infinity)
        .padding(.top, 56)
        .padding(.bottom, 60)
        .frame(width: width, height: height)
    }

    /// "Artist — Album", as Apple Music's player.
    private var macSubtitle: String {
        guard let track = player.current else { return "" }
        if let album = track.album, !album.isEmpty, !track.isPodcastEpisode { return "\(track.artist) — \(album)" }
        return track.artist
    }

    /// The Mac player's corner controls: in glass in Seaglass's style, on a flat translucent
    /// capsule in the classic one.
    private func macCapsule<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        HStack(spacing: 2) { content() }
            .padding(.horizontal, 6)
            .frame(height: 46)
            .modifier(MacPlayerChrome(classic: style.isFlat, shape: .capsule))
            .buttonStyle(.plain)
    }

    /// In a room the queue is the room's page.
    private func openClassicQueue() {
        if ListenTogether.shared.inRoom { router.openRoom() } else { showClassicQueue = true }
    }

    private func panelButton(_ target: Panel, symbol: String) -> some View {
        Button {
            // (An iPad and a Mac have the space for the room beside the cover or in its place.)
            if target == .queue, panel != .queue, UIDevice.current.userInterfaceIdiom == .phone, ListenTogether.shared.inRoom { return router.openRoom() }
            panel = panel == target ? .artwork : target
        } label: {
            Image(systemName: symbol)
                .font(.title3)
                .frame(width: 44, height: 44).contentShape(.rect)
                .background(Color.primary.opacity(panel == target ? 0.2 : 0), in: .circle)
        }
        .buttonStyle(.plain)
    }
}

/// A native control keeps the Mac's close action separate from titlebar dragging and SwiftUI's
/// card gestures. The identifier also lets the Mac smoke check exercise the same action as a click.
private struct MacPlayerCloseButton: UIViewRepresentable {
    let action: () -> Void

    func makeUIView(context: Context) -> UIButton {
        let button = UIButton(type: .system)
        var configuration = UIButton.Configuration.plain()
        configuration.image = UIImage(systemName: "xmark")
        configuration.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 17, weight: .semibold)
        configuration.baseForegroundColor = .label
        button.configuration = configuration
        button.accessibilityLabel = String(localized: "Chiudi player")
        button.accessibilityIdentifier = "player.close"
        button.addAction(UIAction { _ in context.coordinator.action() }, for: .touchUpInside)
        return button
    }

    func updateUIView(_ button: UIButton, context: Context) {
        context.coordinator.action = action
    }

    func makeCoordinator() -> Coordinator { Coordinator(action: action) }

    final class Coordinator {
        var action: () -> Void
        init(action: @escaping () -> Void) { self.action = action }
    }
}

/// Custom scrubber instead of `Slider`: in the full-screen player the system's dismiss gesture
/// competes with the slider and often swallows the end of the drag, so the seek never happened.
/// A high-priority drag gesture always wins and seeks to wherever the finger lifts.
/// It is the only part of the player that follows the position, four times a second.
struct PlayerScrubber<Note: View>: View {
    var classic = false
    /// Onda's line: the part played in the wave's colours, waving while the song plays.
    var onda = false
    var waving = false
    /// What stands between the two times.
    @ViewBuilder let note: Note
    @EnvironmentObject private var progress: PlaybackProgress
    @State private var isScrubbing = false
    @State private var scrubTime: TimeInterval = 0
    @State private var scrubToken = 0

    var body: some View {
        let duration = max(progress.duration, 1)
        let shown = isScrubbing ? scrubTime : min(progress.currentTime, duration)
        VStack(spacing: 4) {
            GeometryReader { geometry in
                let width = max(geometry.size.width, 1)
                let fraction = min(max(shown / duration, 0), 1)
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.primary.opacity(onda || classic ? 0.3 : 0.25))
                        .frame(height: onda ? 7 : nil)
                    transitionMarkView(width: width, duration: duration, shown: shown)
                    if onda {
                        let played = width * CGFloat(fraction)
                        Capsule()
                            .fill(MaterialYou.playerControl)
                            .frame(width: max(0, played - 3), height: 7)
                        Capsule()
                            .fill(MaterialYou.playerControl)
                            .frame(width: 4, height: isScrubbing || !waving ? 25 : 21)
                            .offset(x: min(max(0, played - 2), max(0, width - 4)))
                    } else {
                        Capsule().fill(Color.primary).frame(width: max(classic ? 8 : 0, width * CGFloat(fraction)))
                    }
                    if classic && !onda {
                        Circle()
                            .fill(Color.primary)
                            .frame(width: isScrubbing ? 16 : 12, height: isScrubbing ? 16 : 12)
                            .offset(x: max(0, width * CGFloat(fraction) - (isScrubbing ? 8 : 6)))
                    }
                }
                .frame(height: onda ? 25 : (classic ? (isScrubbing ? 12 : 4) : (isScrubbing ? 14 : 9)))
                // The position comes four times a second: the bar glides between those at the
                // screen's own rate (120 Hz on ProMotion) instead of stepping.
                .animation(isScrubbing ? nil : .linear(duration: 0.25), value: shown)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(.rect)
                .highPriorityGesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { value in
                            scrubToken += 1
                            isScrubbing = true
                            scrubTime = Double(min(max(value.location.x / width, 0), 1)) * duration
                        }
                        .onEnded { value in
                            let target = Double(min(max(value.location.x / width, 0), 1)) * duration
                            scrubTime = target
                            PlayerController.shared.seek(to: target)
                            // Keep showing the target until the player has caught up.
                            let token = scrubToken
                            Task {
                                try? await Task.sleep(for: .milliseconds(700))
                                if token == scrubToken { isScrubbing = false }
                            }
                        }
                )
            }
            .frame(height: 30)
            .animation(.spring(duration: 0.25), value: isScrubbing)
            .animation(.easeInOut(duration: 0.6), value: progress.transitionMark)
            HStack(spacing: 10) {
                Text(shown.formattedTime)
                    .frame(minWidth: 44, alignment: .leading)
                // The spacers keep the times at the ends when there is no note.
                Spacer(minLength: 0)
                note
                    .font(.caption.weight(.medium))
                Spacer(minLength: 0)
                Text(onda ? progress.duration.formattedTime : "-" + max(0, progress.duration - shown).formattedTime)
                    .frame(minWidth: 44, alignment: .trailing)
            }
            .font(.caption.monospacedDigit())
            .foregroundStyle(Color.primary.opacity(0.6))
        }
        // Time runs left to right in every language (Arabic included), like the Music app's.
        .environment(\.layoutDirection, .leftToRight)
    }

    /// Where the transition into the next song will happen, shown once it is less than a minute
    /// away (Settings › Riproduzione), under the part already played.
    @ViewBuilder private func transitionMarkView(width: CGFloat, duration: TimeInterval, shown: TimeInterval) -> some View {
        if let mark = progress.transitionMark, shown >= mark.start - markLead, mark.end > mark.start {
            let start = CGFloat(min(max(mark.start / duration, 0), 1)) * width
            let end = CGFloat(min(max(mark.end / duration, 0), 1)) * width
            Capsule()
                .fill(LinearGradient(colors: [Color.cyan, Color.purple], startPoint: .leading, endPoint: .trailing))
                .frame(width: max(4, end - start), height: onda ? 6 : nil)
                .offset(x: start)
                .transition(.opacity)
                .accessibilityHidden(true)
        }
    }

    /// How long before the transition its mark appears.
    private var markLead: TimeInterval { 60 }
}

/// During a mix on the beat the cover pulses with it, a little larger on each beat and settling
/// back. Only while the playing song is in its mix's window (its marked stretch on the progress bar)
/// does it redraw at the screen's rate; the rest of the time the timeline is paused.
private struct CoverPulse: ViewModifier {
    @EnvironmentObject private var progress: PlaybackProgress
    @EnvironmentObject private var player: PlayerController
    /// The song's time at the last tick, and when it came: between ticks the time is carried on.
    @State private var tick: (time: Double, at: Date) = (0, .now)

    private var window: TransitionMark? {
        guard let mark = progress.transitionMark, let beat = mark.beat, beat > 0.2,
              progress.currentTime >= mark.start - 0.2, progress.currentTime <= mark.end else { return nil }
        return mark
    }

    func body(content: Content) -> some View {
        let mark = window
        TimelineView(.animation(minimumInterval: nil, paused: mark == nil || !player.isPlaying)) { context in
            content.scaleEffect(scale(mark, at: context.date))
        }
        .onChange(of: progress.currentTime) { _, time in tick = (time, .now) }
    }

    private func scale(_ mark: TransitionMark?, at date: Date) -> CGFloat {
        guard let mark, let beat = mark.beat, player.isPlaying else { return 1 }
        // Seaglass's engine mixes at a changed tempo too: the beat goes with it.
        let speed = player.isOnSeaglassEngine ? 1 + player.songTempo : 1
        let time = tick.time + date.timeIntervalSince(tick.at) * speed
        guard time >= mark.start, time <= mark.end else { return 1 }
        let phase = ((time - mark.start) / beat).truncatingRemainder(dividingBy: 1)
        return 1 + 0.025 * CGFloat(exp(-phase * 5))
    }
}

/// The line being sung under the player's cover, and the next one dimmer (its own view: it ticks with
/// the song, the player around it doesn't). It fills the space it is given, which doesn't change: the
/// largest of its sizes that fits is shown, so a line long enough to need two lines gets a smaller
/// font (and, longer still, the next line makes way) rather than more room.
private struct PlayerLyricLines: View {
    let lines: [LyricLine]
    @EnvironmentObject private var progress: PlaybackProgress

    var body: some View {
        let current = lines.lastIndex(where: { $0.time <= progress.currentTime + 0.25 })
        let shown = current ?? 0
        let sung = lines.indices.contains(shown) && !lines[shown].text.isEmpty ? lines[shown].text : "♪"
        let next = lines.indices.contains(shown + 1) ? (lines[shown + 1].text.isEmpty ? "♪" : lines[shown + 1].text) : nil
        let opacity = current == nil ? 0.5 : 1.0
        ViewThatFits(in: .vertical) {
            pair(sung, next: next, opacity: opacity, font: .title3.weight(.bold), nextFont: .subheadline.weight(.semibold))
            pair(sung, next: next, opacity: opacity, font: .headline.weight(.bold), nextFont: .footnote.weight(.semibold))
            pair(sung, next: nil, opacity: opacity, font: .subheadline.weight(.bold), nextFont: .footnote)
            Text(sung)
                .font(.subheadline.weight(.bold))
                .lineLimit(1)
                .minimumScaleFactor(0.5)
                .foregroundStyle(Color.primary.opacity(opacity))
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .animation(.easeInOut(duration: 0.25), value: current)
    }

    /// The sung line (at most two lines) and the next one (one line), in these fonts.
    private func pair(_ sung: String, next: String?, opacity: Double, font: Font, nextFont: Font) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(sung)
                .font(font)
                .lineLimit(2)
                .foregroundStyle(Color.primary.opacity(opacity))
            if let next {
                Text(next)
                    .font(nextFont)
                    .lineLimit(1)
                    .foregroundStyle(Color.primary.opacity(0.5))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Four lines inside the classic lyrics' preview, from the one before the line being sung: sung
/// lines white, the next ones dark, as the common streaming apps; with their translation under them
/// when it's on and ready. It ticks with the song (its own view, so the player around it doesn't).
private struct ClassicLyricsPeek: View {
    let lyrics: LyricsState
    let translates: Bool
    @EnvironmentObject private var progress: PlaybackProgress
    @EnvironmentObject private var translator: LyricsTranslator
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        switch lyrics {
        case .synced(let lines):
            let current = lines.lastIndex(where: { $0.time <= progress.currentTime + 0.25 })
            let start = max(0, (current ?? 0) - 1)
            let end = min(lines.count, start + 4)
            let translations = translates && translator.isShowing(lines) ? translator.translations : [:]
            VStack(alignment: .leading, spacing: 10) {
                ForEach(lines[start..<end]) { line in
                    let sung = current.map { line.id <= lines[$0].id } ?? false
                    VStack(alignment: .leading, spacing: 2) {
                        Text(line.text.isEmpty ? "♪" : line.text)
                            .font(.title2.weight(.bold))
                        if let translated = translations[line.id] {
                            Text(translated)
                                .font(.body.weight(.semibold))
                                .opacity(0.8)
                        }
                    }
                    .foregroundStyle(style == .onda ? MaterialYou.onTertiaryContainer.opacity(sung ? 1 : 0.78)
                                                    : (sung ? Color.white : Color.black.opacity(0.8)))
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .animation(.easeInOut(duration: 0.3), value: current)
        case .plain(let text):
            Text(text)
                .font(.title2.weight(.bold))
                .lineLimit(5)
                .frame(maxWidth: .infinity, alignment: .leading)
        case .loading, .idle:
            ProgressView()
                .tint(style == .onda ? MaterialYou.onTertiaryContainer : Color.white)
                .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
        case .unavailable:
            Text("Testo non disponibile")
                .font(.body.weight(.semibold))
                .foregroundStyle(style == .onda ? MaterialYou.onTertiaryContainer : Color.white.opacity(0.7))
                .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
        }
    }
}

/// Where the sound goes, under the classic player's controls: the output button and, beside it in
/// green, the name of the headphones or speaker it plays on (nothing when it's the iPhone's own).
private struct ClassicOutputLabel: View {
    @Environment(\.interfaceStyle) private var style
    @State private var name: String? = ClassicOutputLabel.currentName()
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        HStack(spacing: 0) {
            AirPlayButton(activeTint: ClassicPalette.accent, tint: colorScheme == .light ? .black : .white)
                .frame(width: 44, height: 44)
            if let name {
                Text(name)
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(ClassicPalette.accent)
                    .lineLimit(1)
            }
        }
        // iOS posts route changes on its own thread.
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification)
            .receive(on: RunLoop.main)) { _ in
            name = Self.currentName()
        }
    }

    /// The output the sound goes to, unless it's the iPhone's speaker or earpiece.
    private static func currentName() -> String? {
        guard let port = AVAudioSession.sharedInstance().currentRoute.outputs.first,
              port.portType != .builtInSpeaker, port.portType != .builtInReceiver else { return nil }
        return port.portName
    }
}

private extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}

/// The play button: a glass disc in Seaglass's style; white with a black symbol in the classic one.
private struct PlayButtonLook: ViewModifier {
    let classic: Bool
    var onda = false

    func body(content: Content) -> some View {
        if onda {
            content
                .foregroundStyle(MaterialYou.onPlayerControl)
                .tint(MaterialYou.onPlayerControl)
                .scaleEffect(0.62)
                .background(Circle().fill(MaterialYou.playerControl).padding(2))
        } else if classic {
            // White with a black symbol in the dark, black with a white one in the light.
            content
                .foregroundStyle(Color(uiColor: .systemBackground))
                .tint(Color(uiColor: .systemBackground))
                .scaleEffect(0.8)
                .background(Circle().fill(Color.primary).padding(4))
        } else {
            content.modifier(PlayerGlass(shape: .circle))
        }
    }
}

/// The player's glass that answers the finger. Not while one of the player's own sheets is open: the
/// glass followed the touches on the sheet too, and lit up behind the tempo's fader.
private struct PlayerGlass<S: Shape>: ViewModifier {
    let shape: S
    var tint: Color? = nil
    @Environment(\.playerCovered) private var covered

    func body(content: Content) -> some View {
        content.glassEffect(.regular.tint(tint).interactive(!covered), in: shape)
    }
}

/// The heart (and, on the lyrics, the translation in its place): on a disc of glass in Seaglass's player,
/// bare in the others.
struct LikeButtonLook: ViewModifier {
    let glass: Bool
    var tint: Color? = nil

    func body(content: Content) -> some View {
        if glass {
            content
                .frame(width: 48, height: 48)
                .contentShape(.circle)
                .modifier(PlayerGlass(shape: .circle, tint: tint))
        } else {
            content.frame(width: 40, height: 44).contentShape(.rect)
        }
    }
}

/// Active player controls share the same selection treatment as the queue actions.
private struct PlayerButtonOn: ViewModifier {
    let on: Bool
    let onda: Bool

    func body(content: Content) -> some View {
        if onda, on {
            content
                .foregroundStyle(MaterialYou.onPrimaryContainer)
                .background(MaterialYou.primaryContainer, in: .capsule)
        } else {
            content.background(Color.primary.opacity(on ? 0.2 : 0), in: .circle)
        }
    }
}

/// The player sheets use a raised tonal surface in Material You.
private struct OndaSheetBackground: ViewModifier {
    let onda: Bool

    func body(content: Content) -> some View {
        if onda {
            content.presentationBackground(MaterialYou.surfaceContainer)
        } else {
            content
        }
    }
}

/// Glass in Seaglass's style; a flat, translucent fill in the classic one (no glass there).
private struct MacPlayerChrome<S: Shape>: ViewModifier {
    let classic: Bool
    let shape: S
    @Environment(\.interfaceStyle) private var style

    func body(content: Content) -> some View {
        if style == .onda {
            content.background(MaterialYou.surfaceHigh, in: shape)
        } else if classic {
            content.background(Color.primary.opacity(0.12), in: shape)
        } else {
            content.modifier(PlayerGlass(shape: shape))
        }
    }
}
