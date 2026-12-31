import AVFoundation
import AVKit
import os
import SwiftUI
import UIKit

/// Opens a given screen at launch, for the screenshots CI takes on a simulator
/// (Tools/Screenshots/run.sh): `-SeaglassScene home | library | settings | search:<query> |
/// artist:<browseId> | album:<browseId> | player:<videoId> | downloads | storage |
/// equalizer | info:<album browseId> | mix | mix:options | mix:edit | home:<videoId>`.
/// `home:<videoId>` records the song's radio as listened to, so the Home has recent songs and mixes.
/// `update:<zip>` (a Mac) installs the app in the zip over the running one, as an update would.
/// `volume:<0…1>` (a Mac) checks the app's volume without changing the output device's volume.
/// `mix` makes two short songs and a playlist of them, and opens their transition in the Mix editor
/// (`mix:options` with the options sheet too, `mix:edit` drawing the volume lines by hand).
/// `downloads` downloads generated sample audio and shows them downloading;
/// `account-welcome` shows the account's welcome screen;
/// `storage` shows the space they take; `info` plays an album and opens its first song's details;
/// `player` shows a song's radio paused on it; `tempo-stream` plays a generated stream and says when the
/// tempo panel has its BPM.
/// `cut` plays songs whose links stop halfway (Tools/CutScene).
/// Launch arguments are never passed in normal use, so this does nothing then.
@MainActor
enum LaunchScene {
    /// Read from the command line only (`-SeaglassScene …`, as CI passes it), never from the saved
    /// defaults: `defaults write` would otherwise keep every Premium feature open for good.
    private static var scene: String? {
        UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)["SeaglassScene"] as? String
    }

    /// A screenshot scene is open: every screen is shown as it is, Premium's included.
    static var isActive: Bool { scene != nil }

    /// Reads a public playlist of Spotify's as an import by link does: its page, then the web player for the songs past the
    /// first 100. YouTube Music is asked nothing, and nothing is added to the library.
    private static func spotifyPublicCheck(_ id: String) async {
        defer { print("spotify-public: done") }
        // The window has to be there for the web view.
        try? await Task.sleep(for: .seconds(2))
        do {
            let page = try await SpotifyPublicPage.counted(id)
            print("spotify-public: its page has \(page.songs.count) songs")
        } catch {
            return print("spotify-public: skipped, Spotify's page can't be read here: \(error.localizedDescription)")
        }
        let whole = await SpotifySync.shared.readPublic("spotify:playlist:" + id)
        let read = whole?.songs.count ?? 0
        print("spotify-public: the web player gave \(read) of \(whole?.total ?? -1)")
        print("spotify-public: \(whole?.isComplete == true && read > SpotifyPublicPage.most && !SpotifySync.shared.usesPage ? "PASS" : "FAIL")")
    }

    /// `-SeaglassEngineRecording <folder>`: what Motore Seaglass plays is written there (Tools/EngineScene).
    static var engineRecording: URL? {
        scene == nil ? nil : UserDefaults.standard.string(forKey: "SeaglassEngineRecording").map { URL(fileURLWithPath: $0, isDirectory: true) }
    }

    /// Screenshot scenes have a local server for sample audio. The cut and crossfade checks use
    /// the same server to simulate stalls and truncated responses.
    nonisolated static func renditions(of videoId: String) -> [AudioRendition]? {
        let arguments = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)
        guard let scene = arguments["SeaglassScene"] as? String else { return nil }
        let port = arguments["SeaglassFixturePort"] as? String
            ?? (["cut", "crossfade"].contains(scene) ? arguments["SeaglassStreams"] as? String : nil)
        guard let port, let portNumber = UInt16(port), portNumber > 0 else { return nil }
        let lookup = lookups.withLock { counts in
            counts[videoId, default: 0] += 1
            return counts[videoId] ?? 1
        }
        guard let folder = URL(string: "http://127.0.0.1:\(portNumber)/\(videoId)/\(lookup)") else { return nil }
        return [AudioRendition(url: folder.appending(path: "opus"), format: .opus, bitrate: 160_000, isNative: false),
                AudioRendition(url: folder.appending(path: "aac.m4a"), format: .aac, bitrate: 128_000, isNative: true)]
    }
    nonisolated private static let lookups = OSAllocatedUnfairLock(initialState: [String: Int]())

    /// `room` and `together`: "Ascolta insieme" with a room made up in the app (see `DemoRoom`), and what a link shows of it.
    static var roomLine: RoomLine? { ["room", "together"].contains(scene?.prefix { $0 != ":" }.description) ? DemoRoom.shared : nil }
    /// `together:near` and `together:card`: Marco's room is next door, with no Bluetooth asked for.
    static let radio: NearbyRadio? = ["together:near", "together:card"].contains(scene) ? DemoRadio() : nil
    static var roomGlimpse: RoomGlimpse? { roomLine == nil ? nil : RoomGlimpse(people: 3, host: "Marco", isFull: false) }
    /// `together:in:invite` (or `people`, `add`, `device`, `leave`): what is open over the room.
    static var roomOver: RoomOver? { roomLine == nil ? nil : scene?.split(separator: ":").dropFirst(2).first.flatMap { RoomOver(rawValue: String($0)) } }
    static var roomSuggestions: [Track]? { roomLine == nil ? nil : previewTracks }

    /// The songs go around the listener on any output, as if it rendered spatial audio (Tools/EngineScene).
    static var forcesSpatial: Bool { scene == "engine:around" }

    /// Library → Download is opened at launch.
    static var opensDownloads: Bool {
        scene?.hasPrefix("downloads") == true || opensStorage
    }

    /// Library → Cronologia is opened at launch, on the demo songs played here.
    static var opensHistory: Bool { scene == "history" }

    /// Library → Download → Spazio occupato is opened at launch.
    static var opensStorage: Bool { scene == "storage" }

    /// Settings → Equalizzatore is opened at launch.
    static var opensEqualizer: Bool { scene == "equalizer" }

    /// Library → the first playlist is opened at launch, pushed inside the library (CI's Mac check
    /// that the player bar stays over pages pushed there).
    static var opensPlaylistInLibrary: Bool { scene == "library-playlist" || scene == "library-playlist-end" }

    /// `library-playlist-end`: a long playlist opened in the library and scrolled to its end, under the
    /// mini player (CI's check that the last songs aren't covered by it).
    static var scrollsPlaylistToEnd: Bool { scene == "library-playlist-end" }
    /// The playlist that scene opens.
    static var longPlaylistID: UUID?

    /// `smart:<recent | downloaded | forgottenFavourites>`: that smart collection opened in the library.
    static var opensSmartCollection: SmartCollectionKind? {
        guard let scene, scene.hasPrefix("smart:") else { return nil }
        return SmartCollectionKind(rawValue: String(scene.dropFirst("smart:".count)))
    }

    /// `recap`, `recap:few`: the library opens the monthly recap, on plays made up here (a full month,
    /// or a few plays in a log that starts this month), never written to the listening log. `recap:year`: on
    /// the year.
    static var opensRecap: Bool { scene == "recap" || scene == "recap:few" || opensYearRecap }
    static var opensYearRecap: Bool { scene == "recap:year" }

    static var recapPreviewEvents: [ListenEvent]? {
        guard opensRecap else { return nil }
        return previewListens(few: scene == "recap:few")
    }

    private static func previewListens(few: Bool) -> [ListenEvent] {
        let calendar = Calendar.current
        let now = Date.now
        let monthStart = calendar.dateInterval(of: .month, for: now)?.start ?? now
        let span = max(3600, now.timeIntervalSince(monthStart) - 600)
        func play(_ artist: String, _ title: String?, at share: Double, listened: TimeInterval = 190, monthsAgo: Int = 0) -> ListenEvent {
            let base = monthsAgo == 0 ? monthStart.addingTimeInterval(span * share)
                : (calendar.date(byAdding: .day, value: -10 * monthsAgo, to: monthStart) ?? monthStart).addingTimeInterval(share * 3600)
            return ListenEvent(videoId: "Preview-\(artist)", artist: artist, date: base,
                               listened: listened, length: 200, skipped: listened < 30, title: title)
        }
        if few {
            return [play("Harbour Lights", "Low Tide", at: 0.2), play("Harbour Lights", "Low Tide", at: 0.4),
                    play("Signal Fire", "Embers", at: 0.6), play("Slow Tide", "Drift", at: 0.8, listened: 12)]
        }
        let artists: [(String, String, Int)] = [("Neon Coast Collective", "Night Swim", 9), ("Moonlit Avenue", "Streetlight", 7),
                                                ("Tide Pools", "Salt Air", 6), ("Afterglow", "Last Light", 5),
                                                ("Harbour Lights", "Low Tide", 4), ("Signal Fire", "Embers", 3), ("Slow Tide", "Drift", 2)]
        var events: [ListenEvent] = []
        // Last month, the first five: the last two are this month's discoveries.
        for (offset, entry) in artists.prefix(5).enumerated() { events.append(play(entry.0, entry.1, at: Double(offset), monthsAgo: 1)) }
        var share = 0.0
        let total = Double(artists.reduce(0) { $0 + $1.2 } + 2)
        for entry in artists {
            for _ in 0..<entry.2 {
                share += 1
                events.append(play(entry.0, entry.1, at: share / (total + 1)))
            }
        }
        if opensYearRecap {
            // The months before, some with more music than others.
            let month = calendar.component(.month, from: now)
            for back in stride(from: 1, to: month, by: 1) {
                guard let start = calendar.date(byAdding: .month, value: -back, to: monthStart) else { continue }
                for index in 0..<(4 + back * 7 % 11) {
                    let entry = artists[index % artists.count]
                    events.append(ListenEvent(videoId: "Preview-\(entry.0)", artist: entry.0, date: start.addingTimeInterval(Double(index + 1) * 86_400),
                                              listened: 190, length: 200, skipped: false, title: entry.1))
                }
            }
        }
        // A song left at once, and one taken up again after the app was closed as versions before 1.37.0
        // recorded it (two plays without a title): neither adds a listen.
        events.append(play("Afterglow", "Last Light", at: (total - 1) / (total + 1), listened: 6))
        events.append(play("Tide Pools", nil, at: total / (total + 1), listened: 90))
        events.append(play("Tide Pools", nil, at: total / (total + 1) + 0.001, listened: 80))
        return events.sorted { $0.date < $1.date }
    }

    /// The playlist opened at launch shows "Ordina per il mix" (`mix-order`: songs made here, some
    /// downloaded and some not).
    static var opensMixOrder: Bool { scene == "mix-order" }
    /// The scene "mix-order"'s playlist, made once its songs are written: the library opens it then.
    static var mixOrderPlaylist: Task<Playlist, Never>?

    /// Settings → Account is opened at launch, signed in with `-SeaglassAccountToken` (a session CI
    /// makes on the account service for Tools/MacAccountCheck).
    static var opensAccount: Bool { scene == "account" }

    /// `-SeaglassCardProgress 0.55`: the player card stops part of the way, to see it over the app.
    static var playerCardProgress: CGFloat? {
        guard scene != nil, let value = UserDefaults.standard.object(forKey: "SeaglassCardProgress") as? Double
                ?? UserDefaults.standard.string(forKey: "SeaglassCardProgress").flatMap({ Double($0) }) else { return nil }
        return CGFloat(max(0, min(1, value)))
    }

    /// `-SeaglassPanel queue | lyrics | tempo`: the player opens with that panel (the iPad's two columns) or the tempo fader.
    static var playerPanel: String? {
        scene == nil ? nil : UserDefaults.standard.string(forKey: "SeaglassPanel")
    }

    /// `-SeaglassOrientation landscape`: the player is laid out as on an iPad in landscape and scaled
    /// into the screen (an iPad app can't turn itself, nor CI the simulator).
    static var previewsLandscape: Bool {
        scene != nil && UserDefaults.standard.string(forKey: "SeaglassOrientation") == "landscape"
    }

    /// No recording or recognition request runs for these screenshot-only scenes.
    static var opensRecognition: Bool {
        scene == "recognition" || scene?.hasPrefix("recognition:") == true
    }

    static var recognitionPreview: MusicRecognizer.Phase? {
        guard opensRecognition else { return nil }
        if scene == "recognition:listening" { return .listening }
        guard scene == "recognition:result", let track = previewTracks.first else { return .idle }
        return .found(RecognizedSong(track: track, releaseDate: "2026-01-01", label: "Seaglass Records",
                                     genre: "Electronic", composer: "Seaglass Demo", isrc: "ITAAA2600001",
                                     songURL: nil, appleMusicURL: nil, spotifyURL: nil))
    }

    /// Original demo lyrics go through the real lyrics layout, independent of LRCLIB availability.
    static var playerPreviewLyrics: [LyricLine]? {
        guard scene == "player-demo" else { return nil }
        return ["Under a neon sky", "We follow where the water glows", "Every wave becomes a rhythm",
                "Every street will lead us home", "Let the city fade behind us", "Keep the night inside this song",
                "With the tide we move together", "Let the morning come along"].enumerated().map {
            // Timed word by word, a word every two seconds, as LRCLIB's best lyrics.
            let start = Double($0.offset) * 22
            let words = $0.element.split(separator: " ").enumerated().map { LyricWord(time: start + Double($0.offset) * 2, text: ($0.offset == 0 ? "" : " ") + $0.element) }
            return LyricLine(id: $0.offset, time: start, text: $0.element, words: words)
        }
    }

    /// `player-demo` with `-SeaglassVerse YES`: a verse of those lyrics as a picture to share.
    static var previewVerse: ClosedRange<Int>? {
        playerPreviewLyrics != nil && UserDefaults.standard.bool(forKey: "SeaglassVerse") ? 0...2 : nil
    }

    /// `search` with `-SeaglassTyping YES`: the field of the flat styles has the keyboard up.
    static var typesInSearch: Bool { (scene ?? "").hasPrefix("search") && UserDefaults.standard.bool(forKey: "SeaglassTyping") }

    /// CI captures the Mac layout at two real window sizes, without Accessibility permissions.
    static var macWindowSize: CGSize? {
        guard scene != nil, let value = UserDefaults.standard.string(forKey: "SeaglassWindowSize") else { return nil }
        let parts = value.split(separator: "x")
        guard parts.count == 2, let width = Double(parts[0]), let height = Double(parts[1]),
              width.isFinite, height.isFinite, (960...2560).contains(width), (640...1600).contains(height) else { return nil }
        return CGSize(width: width, height: height)
    }

    static func apply(select: (AppTab) -> Void) {
        guard let scene = Self.scene else { return }
        let parts = scene.split(separator: ":", maxSplits: 1).map(String.init)
        let value = parts.count > 1 ? parts[1] : ""
        let router = AppRouter.shared
        switch parts.first ?? "" {
        case "recognition":
            select(.search)
        case "metrolist-home":
            let names = ["Blue Harbor", "Night Walk", "Morning Mix", "After Hours", "Open Water", "Quiet Days"]
            for (index, name) in names.enumerated().reversed() {
                let playlist = Library.shared.playlists.first(where: { $0.name == name })
                    ?? Library.shared.createPlaylist(named: name, tracks: previewTracks)
                if let cover = previewCover(index: index) { Library.shared.setCover(cover, for: playlist.id) }
                PlaylistUsage.noteOpened(playlist.id)
            }
            for track in previewTracks.reversed() { Library.shared.recordPlay(track) }
            PlayerController.shared.cue(previewTracks, source: "Seaglass Demo")
            select(.home)
        case "library", "storage":
            select(.library)
        case "profile":
            // The classic style's profile menu, open over the Home.
            select(.home)
            router.showProfileMenu = true
        case "downloads":
            select(.library)
            guard renditions(of: "DemoMusic01") != nil else { return }
            DownloadManager.shared.downloadAll(previewTracks)
        case "settings", "equalizer":
            select(.settings)
        case "account":
            select(.settings)
            if let token = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)["SeaglassAccountToken"] as? String {
                Task { await AccountService.shared.checkSignIn(token: token) }
            }
        case "info":
            Task {
                guard let album = try? await InnerTube.shared.album(value), let first = album.tracks.first else { return }
                PlayerController.shared.play(album.tracks, source: album.title)
                router.openPlayer()
                try? await Task.sleep(for: .seconds(1.5))
                router.page = .song(first)
            }
        case "search":
            select(.search)
            router.pendingSearch = value
            if typesInSearch { PlayerController.shared.cue(previewTracks, source: "Seaglass Demo") }
        case "artist":
            router.page = .artist(id: value, name: "")
        case "album":
            router.page = .album(id: value)
        case "mix":
            select(.library)
            Task {
                let first = Track(videoId: "SeaglassMixDemoA", title: "Neon Drive", artists: ["Seaglass Demo"], duration: 72)
                let second = Track(videoId: "SeaglassMixDemoB", title: "Night Run", artists: ["Seaglass Demo"], duration: 72)
                await Task.detached(priority: .userInitiated) {
                    _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassMixDemoA"), bpm: 124, root: 57, introBars: 0)
                    _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassMixDemoB"), bpm: 128, root: 60, introBars: 8)
                }.value
                let playlist = Library.shared.createPlaylist(named: "Mix demo", tracks: [first, second])
                router.mixTarget = MixTarget(playlistID: playlist.id, opensFirst: true,
                                             options: value == "options" ? .eq : nil,
                                             editing: value == "edit" ? .volume : nil)
            }
        case "player":
            Task {
                guard let tracks = try? await InnerTube.shared.radio(for: value), !tracks.isEmpty else { return }
                PlayerController.shared.cue(tracks, source: "Radio")
                router.openPlayer()
            }
        case "widgets":
            router.showWidgetPreview = true
        case "automix-demo":
            // The Home's AutoMix demo, open over the Home (it makes and mixes its songs as it opens).
            select(.home)
            router.showAutoMixDemo = true
        case "account-welcome":
            // The account's welcome screen, whoever is signed in and whenever it was last shown.
            select(.home)
            router.showAccountWelcome = true
        case "smart", "recap":
            select(.library)
        case "recap-check":
            // CI (Tools/FeatureScenes/run.sh): plays recorded once through a pause, a seek and "Riprendi",
            // a repeat recorded as another, and the recap's image at a story's size.
            select(.library)
            Task { await recapCheck() }
        case "smart-check":
            // CI (Tools/FeatureScenes/run.sh): the smart collections' rules on songs played, liked and
            // downloaded here, whatever else the library holds.
            select(.library)
            Task { await smartCheck() }
        case "mix-order":
            // A playlist of songs made here, some downloaded and some not, with "Ordina per il mix" open.
            mixOrderPlaylist = Task { await makeMixOrderPlaylist() }
            select(.library)
        case "mix-order-check":
            // CI (Tools/FeatureScenes/run.sh): the order suggested for a playlist analysed in part.
            select(.library)
            Task { await mixOrderCheck() }
        case "spotify-public":
            // CI (Tools/SpotifyScene/run.sh): a public playlist of more than 100 songs, read with no account.
            select(.library)
            Task { await spotifyPublicCheck(value) }
        case "automix-demo-check":
            // CI (Tools/FeatureScenes/run.sh): the demo played over a queue that plays, then closed. The
            // queue, its song and its position must be as they were, playing on; a queue that was
            // paused stays paused; the demo's songs never reach the history.
            select(.home)
            Task { await automixDemoCheck(router) }
        case "player-demo":
            PlayerController.shared.cue(previewTracks, source: "Seaglass Demo")
            PlayerController.shared.progress.currentTime = 66
            router.openPlayer()
            if previewVerse != nil, let track = previewTracks.first {
                let lines = (playerPreviewLyrics ?? []).map(\.text)
                Task {
                    // Once the player is up: its sheet can't open before it.
                    try? await Task.sleep(for: .seconds(2))
                    LyricsChooser.shared.sharing = VerseSource(track: track, lines: lines)
                }
            }
        case "history":
            // The demo songs in the history, the first one last heard, and the page opened.
            for track in previewTracks.reversed() { Library.shared.recordPlay(track) }
            PlayerController.shared.cue(previewTracks, source: "Seaglass Demo")
            select(.library)
        case "library-playlist-end":
            PlayerController.shared.cue(previewTracks, source: "Seaglass Demo")
            let songs = (1...40).map { number in
                Track(videoId: "DemoLong\(number)", title: "Song \(number)", artists: ["Seaglass Demo"],
                      album: "Coastal Nights", duration: 180)
            }
            longPlaylistID = Library.shared.createPlaylist(named: "Long playlist · Demo", tracks: songs).id
            select(.library)
        case "library-playlist":
            let playlist = Library.shared.createPlaylist(named: "Coastal Nights · Demo", tracks: previewTracks)
            // `-SeaglassShuffled YES`: the playlist is the one playing, in shuffle.
            PlayerController.shared.cue(previewTracks, source: "Seaglass Demo",
                                        shuffledPlaylist: UserDefaults.standard.bool(forKey: "SeaglassShuffled") ? playlist.id : nil)
            if let cover = previewCover(index: 4) { Library.shared.setCover(cover, for: playlist.id) }
            select(.library)
        case "tempo-demo":
            // A song made here at 124 BPM, played from its file: the tempo panel must show its BPM.
            Task {
                let track = Track(videoId: "SeaglassTempoDemo", title: "Tempo demo", artists: ["Seaglass Demo"], duration: 72)
                await Task.detached(priority: .userInitiated) {
                    _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassTempoDemo"), bpm: 124, root: 57, introBars: 0)
                }.value
                PlayerController.shared.play([track], source: "Tempo demo")
                router.openPlayer()
                for _ in 0..<60 {
                    try? await Task.sleep(for: .milliseconds(500))
                    if let measured = PlayerController.shared.songBPM, measured.trackID == track.id {
                        print("tempo-bpm: PASS \(measured.bpm)")
                        return
                    }
                }
                print("tempo-bpm: FAIL")
            }
        case "zoom-change" where ProcessInfo.processInfo.isMacCatalystApp:
            // Settings, then the zoom changed to 150 % while the window is open (as ⌘+ does).
            select(.settings)
            Task {
                try? await Task.sleep(for: .seconds(3))
                func size() -> CGSize {
                    UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first?.bounds.size }.first ?? .zero
                }
                let before = size()
                let report = MacBridge.shared.setZoom(percent: 150) ?? "no plug-in"
                try? await Task.sleep(for: .seconds(1))
                print("zoom: \(report); window \(before) → \(size())")
            }
        case "segue":
            // CI: AutoMix's live transition (see `SegueSession`) between songs made here, 124, 126 and
            // 128 BPM, two minutes each, played from their files from 40 s in; the player's log says
            // what was planned and how the second player kept in step. Live, three songs: the second
            // mix must come too, once the first song brought in is back at its own speed. "off": the
            // live mix turned off; "alac": the songs in ALAC instead of AAC (two songs each).
            Task {
                let first = Track(videoId: "SeaglassSegueDemoA", title: "Segue A", artists: ["Seaglass Demo"], duration: 120)
                let second = Track(videoId: "SeaglassSegueDemoB", title: "Segue B", artists: ["Seaglass Demo"], duration: 120)
                let third = Track(videoId: "SeaglassSegueDemoC", title: "Segue C", artists: ["Seaglass Demo"], duration: 120)
                let live = value.isEmpty
                await Task.detached(priority: .userInitiated) {
                    let alac = value == "alac"
                    _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassSegueDemoA"), bpm: 124, root: 57, introBars: 0,
                                            seconds: 120, alac: alac)
                    _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassSegueDemoB"), bpm: 126, root: 60, introBars: 4,
                                            seconds: 120, alac: alac)
                    if live {
                        _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassSegueDemoC"), bpm: 128, root: 62, introBars: 4,
                                                seconds: 120, alac: alac)
                    }
                }.value
                UserDefaults.standard.set(SongTransition.autoMix.rawValue, forKey: Preferences.songTransition)
                UserDefaults.standard.set(value != "off", forKey: Preferences.liveMix)
                // "Volume uniforme" at work, each song at another gain (0.50, 0.71, 0.40), as real songs
                // are: a mix must hold each at its own.
                UserDefaults.standard.set(true, forKey: Preferences.normalizeVolume)
                await Loudness.shared.remember(6, for: "SeaglassSegueDemoA")
                await Loudness.shared.remember(3, for: "SeaglassSegueDemoB")
                await Loudness.shared.remember(8, for: "SeaglassSegueDemoC")
                let player = PlayerController.shared
                player.play(live ? [first, second, third] : [first, second], source: "Segue demo")
                router.openPlayer()
                try? await Task.sleep(for: .seconds(2))
                player.seek(to: 40)
                let songs = live ? [second, third] : [second]
                var arrived = 0
                for _ in 0..<600 {
                    try? await Task.sleep(for: .milliseconds(500))
                    if arrived < songs.count, player.current?.id == songs[arrived].id {
                        print(String(format: "segue-scene: next song %@ at %.1f s, %@", songs[arrived].title,
                                     player.progress.currentTime, player.autoMixNote ?? "-"))
                        arrived += 1
                    } else if arrived == songs.count, player.progress.currentTime > 65 {
                        // Past where the last mix's file hands on to the song's own (about a minute in).
                        break
                    }
                }
                print(arrived == songs.count ? "segue-scene: done" : "segue-scene: the next song never came")
            }
        case "engine":
            // CI (Tools/EngineScene): Motore Seaglass with AutoMix, a pause, a seek, the tempo and the karaoke on
            // songs made here; with a video id, on that song's radio, streamed.
            router.openPlayer()
            Task {
                switch value {
                case "": await engineCheck()
                case "more": await engineMoreCheck()
                case "around": await engineAroundCheck()
                default: await engineLiveCheck(value)
                }
            }
        case "together":
            select(.home)
            showRoom(value, router)
        case "room":
            // CI (Tools/RoomScene): "Ascolta insieme" with a room made up here, on both engines.
            router.openPlayer()
            Task { await roomCheck() }
        case "cut":
            // CI (Tools/CutScene): songs whose links stop halfway, as some of YouTube's do.
            router.openPlayer()
            Task { await cutCheck() }
        case "crossfade":
            // CI (Tools/CrossfadeScene): "Dissolvenza incrociata" chosen with Modalità serata left on.
            router.openPlayer()
            Task { await crossfadeCheck() }
        case "local":
            // CI (Tools/LocalScene/run.sh): the songs the script put in Documents/Musica, as a person copies
            // them there with Files. What the app finds in them, then each played for a few seconds: the log
            // says, song by song, whether it played and, if not, the player's error.
            select(.library)
            Task {
                let local = LocalMusic.shared
                // A folder chosen as with the Files picker (kept as a bookmark), beside the app's own Musica.
                let picked = Storage.documents.appending(path: "Picked", directoryHint: .isDirectory)
                if FileManager.default.fileExists(atPath: picked.path) {
                    print("local-scene: picked folder added \(local.add(folder: picked))")
                }
                local.rescan()
                for _ in 0..<120 {
                    try? await Task.sleep(for: .milliseconds(500))
                    if !local.scanning, !local.tracks.isEmpty { break }
                }
                print("local-scene: folders \(local.folders.map(\.name)), unreachable \(local.unreachable.count), scanning \(local.scanning)")
                print("local-scene: found \(local.tracks.count) songs")
                for track in local.tracks {
                    let file = Storage.localAudio(for: track)
                    print("local-scene: song \(track.title) | \(track.artist) | \(track.videoId ?? "-") | "
                          + "file \(file?.lastPathComponent ?? "MISSING") | cover \(Storage.localArtwork(for: track) != nil) | "
                          + "\(Int(track.duration ?? 0)) s")
                }
                let player = PlayerController.shared
                for (position, track) in local.tracks.enumerated() {
                    player.play(local.tracks, startAt: position, source: "File locali")
                    if position == 0 { router.openPlayer() }
                    var heard = 0.0
                    for _ in 0..<30 {
                        try? await Task.sleep(for: .milliseconds(500))
                        heard = player.progress.currentTime
                        if heard > 2 || player.errorMessage != nil { break }
                    }
                    print("local-scene: \(heard > 2 ? "PLAYS" : "FAILS") \(track.title): \(String(format: "%.1f", heard)) s, "
                          + "playing \(player.isPlaying), \(player.streamInfo ?? "-"), error \(player.errorMessage ?? "none")")
                }
                // A song whose file has gone: it says so, and nothing is asked of YouTube.
                if let gone = local.tracks.first, let file = Storage.localAudio(for: gone) {
                    try? FileManager.default.removeItem(at: file)
                    player.play([gone], source: "File locali")
                    for _ in 0..<30 {
                        try? await Task.sleep(for: .milliseconds(500))
                        if player.errorMessage != nil { break }
                    }
                    print("local-scene: gone \(gone.title): error \(player.errorMessage ?? "none")")
                }
                player.pause()
                print("local-scene: done")
            }
        case "tempo-stream":
            let track = Track(videoId: "SeaglassTempoStream", title: "Tempo stream",
                              artists: ["Seaglass Demo"], duration: 30)
            guard renditions(of: track.id) != nil else { return }
            Task {
                let player = PlayerController.shared
                player.play([track], source: "Seaglass Demo")
                router.openPlayer()
                for _ in 0..<120 {
                    try? await Task.sleep(for: .milliseconds(500))
                    if let measured = player.songBPM, measured.trackID == player.current?.id {
                        print("tempo-stream: PASS \(measured.bpm) (\(player.streamInfo ?? "?"))")
                        return
                    }
                }
                print("tempo-stream: FAIL (\(player.streamInfo ?? "no stream"))")
            }
        case "airplay" where ProcessInfo.processInfo.isMacCatalystApp:
            // The AirPlay button of the player bar, clicked: its menu must open by it.
            select(.home)
            PlayerController.shared.cue(previewTracks, source: "Seaglass Demo")
            Task {
                try? await Task.sleep(for: .seconds(3))
                func picker(in view: UIView) -> AVRoutePickerView? {
                    if let picker = view as? AVRoutePickerView { return picker }
                    return view.subviews.lazy.compactMap { picker(in: $0) }.first
                }
                func button(in view: UIView) -> UIButton? {
                    if let button = view as? UIButton { return button }
                    return view.subviews.lazy.compactMap { button(in: $0) }.first
                }
                let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
                guard let found = windows.lazy.compactMap({ picker(in: $0) }).first, let window = found.window else {
                    print("airplay: no picker")
                    return
                }
                print("airplay: picker at \(found.convert(found.bounds, to: window)) in a window of \(window.bounds.size)")
                if let control = button(in: found) {
                    control.sendActions(for: .touchUpInside)
                    print("airplay: opened")
                    try? await Task.sleep(for: .seconds(2))
                    print("airplay: windows \(MacBridge.shared.describeWindows())")
                } else {
                    print("airplay: no button")
                }
            }
        case "sidebar-demo":
            select(.home)
            let playlist = Library.shared.createPlaylist(named: "Coastal Nights · Demo", tracks: previewTracks)
            if let cover = previewCover(index: 4) { Library.shared.setCover(cover, for: playlist.id) }
        case "player-close" where ProcessInfo.processInfo.isMacCatalystApp:
            // Exercise the same native button used by a pointer click, without Accessibility
            // automation permissions or a network fixture on the Mac CI runner.
            PlayerController.shared.cue([Track(videoId: nil, title: "Player close check", artists: ["Seaglass"], duration: 180)],
                                        source: "Seaglass")
            router.openPlayer()
            Task {
                func closeButton(in view: UIView) -> UIButton? {
                    if let button = view as? UIButton, button.accessibilityIdentifier == "player.close" { return button }
                    return view.subviews.lazy.compactMap { closeButton(in: $0) }.first
                }
                for _ in 0..<30 {
                    try? await Task.sleep(for: .milliseconds(100))
                    let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
                    if let button = windows.lazy.compactMap({ closeButton(in: $0) }).first,
                       let window = button.window {
                        // Wait for the opening animation to finish before issuing the click.
                        try? await Task.sleep(for: .milliseconds(600))
                        let frame = button.convert(button.bounds, to: window)
                        guard frame.minY >= 40, button.isEnabled else {
                            print("player-close: FAIL button overlaps the titlebar")
                            return
                        }
                        let point = CGPoint(x: frame.midX, y: frame.midY)
                        let hit = window.hitTest(point, with: nil)
                        guard hit === button || hit?.isDescendant(of: button) == true else {
                            print("player-close: FAIL button is not hit-testable")
                            return
                        }
                        button.sendActions(for: .touchUpInside)
                        // The card takes half a second to shrink, longer on a busy machine: what counts is that it closes.
                        let clicked = Date()
                        while router.showPlayer, Date().timeIntervalSince(clicked) < 4 { try? await Task.sleep(for: .milliseconds(50)) }
                        let took = String(format: "%.2f", Date().timeIntervalSince(clicked))
                        print(router.showPlayer ? "player-close: FAIL cover stayed open after \(took) s" : "player-close: PASS, closed in \(took) s")
                        return
                    }
                }
                print("player-close: FAIL button not found")
            }
        case "update":
            // CI (Tools/Screenshots/mac.sh): installs the Mac app in this zip over the running one, as an
            // update would, and opens it again; what happened goes to the output.
            Task {
                do {
                    let app = try await MacBridge.shared.stage(zip: URL(fileURLWithPath: value), version: AppUpdater.currentVersion)
                    print("update: staged \(app.path)")
                    if let error = MacBridge.shared.install(app: app, relaunch: true) { print("update: \(error)") }
                } catch {
                    print("update: \(error)")
                }
            }
        case "volume":
            // Register two players as in a crossfade; app gain must reach both, and never the device.
            let volume = PlaybackVolume.shared
            let before = volume.value
            let systemBefore = MacBridge.shared.systemVolume
            let first = AVPlayer(), second = AVPlayer()
            volume.register(first)
            volume.setLevel(0.5, for: second)
            let requested = Double(value) ?? 0.5
            volume.set(requested)
            let systemAfter = MacBridge.shared.systemVolume
            let passed = abs(Double(first.volume) - volume.value) < 0.001
                && abs(Double(second.volume) - volume.value * 0.5) < 0.001
                && systemBefore == systemAfter
            print("volume: \(passed ? "PASS" : "FAIL") app \(volume.value), players \(first.volume), \(second.volume)")
            volume.set(before)
        case "home" where !value.isEmpty:
            // The song's radio as if listened to: the Home's recent covers and daily mixes.
            select(.home)
            Task {
                guard let tracks = try? await InnerTube.shared.radio(for: value) else { return }
                for track in tracks.prefix(16).reversed() { Library.shared.recordPlay(track) }
            }
        default:
            select(.home)
        }
    }

    private static func recapCheck() async {
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("recap: \(condition ? "ok" : "FAIL") \(text)")
            if !condition { failed = true }
        }
        func wait(_ seconds: Double, until done: () -> Bool) async {
            for _ in 0..<Int(seconds * 4) where !done() { try? await Task.sleep(for: .milliseconds(250)) }
        }
        let player = PlayerController.shared, log = ListeningLog.shared
        let id = "SeaglassRecapDemo\(Int(Date.now.timeIntervalSince1970))"
        let song = Track(videoId: id, title: "Recap demo", artists: ["Seaglass Recap"], duration: 72)
        await Task.detached(priority: .userInitiated) {
            _ = try? DemoSongs.write(to: Storage.audioFile(for: id), bpm: 120, root: 60, introBars: 0)
        }.value
        func plays() -> [ListenEvent] { log.events.filter { $0.videoId == id } }

        player.play([song], source: "Recap demo")
        await wait(20) { player.isPlaying && player.progress.currentTime > 2 }
        player.pause()
        try? await Task.sleep(for: .seconds(1))
        player.seek(to: 30)
        player.resume()
        await wait(10) { player.isPlaying && player.progress.currentTime > 32 }
        expect(plays().count == 1, "a pause, a seek and play again make one play (\(plays().count))")
        expect(plays().last?.title == "Recap demo", "the play has its song's title")
        player.pause()
        let listened = plays().last?.listened ?? 0

        player.continueListening(PlayerController.ResumePoint(track: song, time: 40))
        await wait(20) { player.isPlaying && player.progress.currentTime > 42 }
        expect(plays().count == 1, "taken up again with Riprendi where it was left, still one play (\(plays().count))")
        expect((plays().last?.listened ?? 0) > listened + 1, String(format: "and its listening goes on (%.1f s, then %.1f s)",
                                                                       listened, plays().last?.listened ?? 0))
        player.repeatMode = .one
        player.seek(to: 69)
        await wait(15) { plays().count >= 2 }
        expect(plays().count == 2, "played again with repeat one, a second play (\(plays().count))")
        player.repeatMode = .off
        player.pause()

        let recap = MonthlyRecap.make(events: log.events, month: .now)
        expect(recap.coveredFrom != nil, "the recap says when its data start")
        if let image = StoryImage.render(RecapStoryCard(recap: recap, tint: .pink)), let data = image.pngData() {
            let width = Int(image.size.width * image.scale), height = Int(image.size.height * image.scale)
            expect(width == 1080 && height == 1920, "the card is a story's size (\(width)×\(height))")
            if let file = try? StoryImage.file(for: data, name: recap.fileName()), let back = UIImage(contentsOfFile: file.path) {
                expect(Int(back.size.width * back.scale) == 1080, "its PNG for the share sheet reads back (\(file.lastPathComponent))")
            } else {
                expect(false, "its PNG for the share sheet is written")
            }
        } else {
            expect(false, "the card is drawn")
        }
        log.remove([id])
        Library.shared.removeFromHistory([song])
        try? FileManager.default.removeItem(at: Storage.audioFile(for: id))
        print(failed ? "recap: FAIL" : "recap: PASS")
        print("recap: done")
    }

    private static func smartCheck() async {
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("smart: \(condition ? "ok" : "FAIL") \(text)")
            if !condition { failed = true }
        }
        let library = Library.shared, log = ListeningLog.shared
        let stamp = Int(Date.now.timeIntervalSince1970)
        func track(_ name: String, _ index: Int) -> Track {
            Track(videoId: "SeaglassSmart\(name)\(stamp)x\(index)", title: "\(name) \(index)", artists: ["Seaglass Demo"], duration: 200)
        }
        // Played: 55 songs, one after the other.
        let played = (1...55).map { track("Played", $0) }
        for song in played { library.recordPlay(song) }
        let recent = SmartCollectionSource.tracks(.recent)
        expect(recent.count == SmartCollections.recentLimit, "Ascoltati di recente holds the last \(SmartCollections.recentLimit) songs (\(recent.count))")
        expect(recent.map(\.id) == played.reversed().prefix(SmartCollections.recentLimit).map(\.id), "the most recent first, as they started")

        // Favourites: one listened to three times, one once, one only for a few seconds twice, one never.
        let liked = (1...4).map { track("Liked", $0) }
        for song in liked.reversed() where !library.isLiked(song) { library.toggleLike(song) }
        func listen(_ song: Track, _ seconds: TimeInterval) {
            log.start(song)
            log.addListened(seconds)
            log.close()
        }
        for _ in 0..<3 { listen(liked[0], 45) }
        listen(liked[1], 45)
        listen(liked[2], 8)
        listen(liked[2], 8)
        let forgotten = SmartCollectionSource.forgotten()
        let ids = forgotten.tracks.map(\.id)
        expect(!ids.contains(liked[0].id), "a favourite listened to three times is not listened to little")
        expect(ids.contains(liked[1].id) && ids.contains(liked[2].id) && ids.contains(liked[3].id),
               "once, a few seconds twice and never are listened to little")
        if let once = ids.firstIndex(of: liked[1].id), let seconds = ids.firstIndex(of: liked[2].id), let never = ids.firstIndex(of: liked[3].id) {
            expect(seconds < never && never < once, "the least listened first, then in the favourites' order (\(seconds), \(never), \(once))")
        }
        expect(forgotten.since != nil, "the rule says since when the log counts")

        // Downloads: one with its file, one whose file has gone.
        let kept = track("Downloaded", 1), gone = track("Downloaded", 2)
        _ = try? DemoSongs.write(to: Storage.audioFile(for: kept.videoId ?? ""), bpm: 120, root: 60, introBars: 0, seconds: 5)
        library.addDownload(gone)
        library.addDownload(kept)
        let downloaded = SmartCollectionSource.tracks(.downloaded).map(\.id)
        expect(downloaded.first == kept.id, "a song downloaded here is in Scaricati, the most recent first")
        expect(!downloaded.contains(gone.id), "a download whose file has gone is not")
        let offline = SmartCollections.availableOffline(liked + [kept], isOnDevice: SmartCollectionSource.isOnDevice).map(\.id)
        expect(offline == [kept.id], "only the song on the device plays offline")

        // Nothing is stored or synced: the library holds what it held, plus what was done here.
        library.removeFromHistory(played)
        for song in liked where library.isLiked(song) { library.toggleLike(song) }
        library.removeDownload(kept)
        library.removeDownload(gone)
        try? FileManager.default.removeItem(at: Storage.audioFile(for: kept.videoId ?? ""))
        print(failed ? "smart: FAIL" : "smart: PASS")
        print("smart: done")
    }

    /// Nine songs: six made here and downloaded (124 to 128 BPM and 100 and 102, louder and quieter,
    /// the last without a beat), two not downloaded and one whose file can't be read, in an order
    /// that mixes badly.
    private static func makeMixOrderPlaylist() async -> Playlist {
        struct Made: Sendable { let id: String, title: String, bpm: Double, root: Int, level: Double, drums: Bool }
        let made = [Made(id: "SeaglassOrderA", title: "Harbour Lights", bpm: 128, root: 57, level: 0.8, drums: true),
                    Made(id: "SeaglassOrderB", title: "Slow Tide", bpm: 100, root: 60, level: 0.45, drums: true),
                    Made(id: "SeaglassOrderC", title: "Night Ferry", bpm: 126, root: 64, level: 0.9, drums: true),
                    Made(id: "SeaglassOrderD", title: "Low Clouds", bpm: 102, root: 62, level: 0.4, drums: true),
                    Made(id: "SeaglassOrderE", title: "Signal Fire", bpm: 124, root: 55, level: 0.7, drums: true),
                    Made(id: "SeaglassOrderF", title: "Still Water", bpm: 90, root: 65, level: 0.3, drums: false)]
        await Task.detached(priority: .userInitiated) {
            for song in made where !Storage.audioFileExists(videoId: song.id) {
                _ = try? DemoSongs.write(to: Storage.audioFile(for: song.id), bpm: song.bpm, root: song.root, introBars: 0,
                                     seconds: 75, level: song.level, drums: song.drums)
            }
            // Not a song at all: its analysis must fail, and the song still stay in the playlist.
            try? Data(repeating: 0x5A, count: 4096).write(to: Storage.audioFile(for: "SeaglassOrderBroken"))
        }.value
        func track(_ id: String, _ title: String) -> Track {
            Track(videoId: id, title: title, artists: ["Seaglass Demo"], duration: 75)
        }
        let songs = made.map { track($0.id, $0.title) }
        let tracks = [songs[0], songs[1], songs[2], track("SeaglassOrderNotHere1", "Open Sea"), songs[3],
                      track("SeaglassOrderBroken", "Broken File"), songs[4], track("SeaglassOrderNotHere2", "Far Shore"), songs[5]]
        if let old = Library.shared.playlists.first(where: { $0.name == "Mix order demo" }) {
            Library.shared.deletePlaylist(old.id)
        }
        return Library.shared.createPlaylist(named: "Mix order demo", tracks: tracks)
    }

    /// Motore Seaglass in the app, on three songs of two minutes (124, 126 and 128 BPM) at gains of their own:
    /// two of AutoMix's mixes in a row, then everything the player does to a song that plays.
    private static func engineCheck() async {
        let player = PlayerController.shared, defaults = UserDefaults.standard
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("engine-scene: \(condition ? "ok" : "FAIL") \(text) (\(player.current?.title ?? "-") at \(String(format: "%.2f", player.progress.currentTime)) s, "
                  + "\(player.streamInfo ?? "-"), \(player.isOnSeaglassEngine ? "Seaglass" : "Apple"))")
            if !condition { failed = true }
        }
        func wait(_ seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
        func until(_ seconds: Double, _ condition: () -> Bool) async -> Bool {
            for _ in 0..<Int(seconds * 20) {
                if condition() { return true }
                await wait(0.05)
            }
            return condition()
        }
        let ids = ["A", "B", "C"].map { "SeaglassEngineDemo\($0)" }
        let songs = zip(ids, ["A", "B", "C"]).map { Track(videoId: $0, title: "Engine \($1)", artists: ["Seaglass Demo"], duration: 120) }
        await Task.detached(priority: .userInitiated) {
            for (id, (bpm, root, intro)) in zip(ids, [(124.0, 57, 0), (126.0, 60, 4), (128.0, 62, 4)]) {
                _ = try? DemoSongs.write(to: Storage.audioFile(for: id), bpm: bpm, root: root, introBars: intro, seconds: 120)
            }
            // The karaoke's two parts of the third song, as if it had been separated: together they are the song.
            let parts = StemSeparator.stemFiles(for: ids[2])
            _ = try? DemoSongs.write(to: parts.vocals, bpm: 128, root: 62, introBars: 4, seconds: 120, alac: true, level: 0.24)
            _ = try? DemoSongs.write(to: parts.instrumental, bpm: 128, root: 62, introBars: 4, seconds: 120, alac: true, level: 0.56)
        }.value
        defaults.set(SongTransition.autoMix.rawValue, forKey: Preferences.songTransition)
        defaults.set(true, forKey: Preferences.liveMix)
        defaults.set(true, forKey: Preferences.normalizeVolume)
        defaults.set(AudioEngineKind.seaglass.rawValue, forKey: Preferences.audioEngine)
        defaults.removeObject(forKey: Preferences.lastEngineFallback)
        for (id, loudness) in zip(ids, [6.0, 3.0, 8.0]) { await Loudness.shared.remember(loudness, for: id) }
        print("engine-scene: files \(Storage.audioFile(for: ids[0]).deletingLastPathComponent().path) | \(Storage.stems.path) | "
              + AutoMixLibrary.newMixFile().deletingLastPathComponent().path)

        player.play(songs, source: "Engine demo")
        let started = await until(10) { player.isPlaying && player.progress.currentTime > 0.3 }
        expect(started && player.isOnSeaglassEngine, "a song starts on the engine")
        player.seek(to: 40)
        await wait(1)
        expect(abs(player.progress.currentTime - 41) < 0.6, "it goes to 40 s")
        for song in songs.dropFirst() {
            let came = await until(130) { player.current?.id == song.id }
            await wait(1)
            expect(came && player.isPlaying && player.isOnSeaglassEngine && player.streamInfo == "AutoMix", "\(song.title) comes in with AutoMix")
        }
        let own = await until(80) { player.streamInfo != "AutoMix" }
        await wait(1)
        expect(own && player.isPlaying, "the last song goes on from its own file")

        player.pause()
        await wait(1)
        let at = player.progress.currentTime
        expect(!player.isPlaying, "paused")
        player.resume()
        await wait(2)
        expect(player.isPlaying && abs(player.progress.currentTime - at - 2) < 0.6, "it plays on from there (\(String(format: "%.2f", at)) s)")
        player.seek(to: 20)
        await wait(2)
        expect(abs(player.progress.currentTime - 22) < 0.6, "it goes back to 20 s")

        player.setSongTempo(0.06)
        await wait(4)
        let faster = player.progress.currentTime
        expect(player.isPlaying && player.isOnSeaglassEngine && abs(faster - 26.24) < 0.9, "at +6% it goes on, faster")
        player.setSongTempo(0)
        await wait(3)
        expect(player.isPlaying && abs(player.progress.currentTime - faster - 3) < 0.6, "and back at its own tempo")

        let before = player.progress.currentTime
        player.setKaraoke(.noVocals)
        let ready = await until(20) { player.karaokeStatus == .ready }
        await wait(3)
        expect(ready && player.isPlaying && player.isOnSeaglassEngine && player.progress.currentTime > before + 2, "the karaoke plays")
        player.setKaraokeAmount(0.5)
        await wait(1.5)
        player.setKaraoke(.vocalsOnly)
        await wait(1.5)
        let singing = player.progress.currentTime
        player.setKaraoke(.off)
        await wait(3)
        expect(player.isPlaying && player.isOnSeaglassEngine && abs(player.progress.currentTime - singing - 3) < 0.6
               && player.streamInfo != String(localized: "Karaoke AI"), "and the song as it is again")

        // Round again to the first song, then "Avanti" mixing into the next one.
        defaults.set(SkipMix.quick.rawValue, forKey: Preferences.skipMixKey)
        while player.repeatMode != .all { player.cycleRepeat() }
        player.seek(to: 116)
        let again = await until(12) { player.current?.id == songs[0].id && player.isPlaying && player.progress.currentTime > 1 }
        expect(again && player.isOnSeaglassEngine, "after the last song, the first")
        await wait(2)
        player.next()
        let skipped = await until(8) { player.current?.id == songs[1].id }
        await wait(5)
        expect(skipped && player.isPlaying && player.isOnSeaglassEngine, "\"Avanti\" mixes into the next song")
        player.pause()
        await wait(1)
        expect(defaults.string(forKey: Preferences.lastEngineFallback) == nil,
               "nothing was left to Apple's engine: \(defaults.string(forKey: Preferences.lastEngineFallback) ?? "-")")
        print(failed ? "engine-scene: FAIL" : "engine-scene: PASS")
        print("engine-scene: done")
    }

    /// The same three songs, each with its two parts, and the settings for them.
    private static func engineDemoSongs(_ name: String) async -> [Track] {
        let defaults = UserDefaults.standard
        let ids = ["A", "B", "C"].map { "SeaglassEngineDemo\($0)" }
        let songs = zip(ids, ["A", "B", "C"]).map { Track(videoId: $0, title: "Engine \($1)", artists: ["Seaglass Demo"], duration: 120) }
        await Task.detached(priority: .userInitiated) {
            for (id, (bpm, root, intro)) in zip(ids, [(124.0, 57, 0), (126.0, 60, 4), (128.0, 62, 4)]) {
                _ = try? DemoSongs.write(to: Storage.audioFile(for: id), bpm: bpm, root: root, introBars: intro, seconds: 120)
                // As if it had been separated: together the two parts are the song.
                let parts = StemSeparator.stemFiles(for: id)
                _ = try? DemoSongs.write(to: parts.vocals, bpm: bpm, root: root, introBars: intro, seconds: 120, alac: true, level: 0.24)
                _ = try? DemoSongs.write(to: parts.instrumental, bpm: bpm, root: root, introBars: intro, seconds: 120, alac: true, level: 0.56)
            }
        }.value
        defaults.set(SongTransition.autoMix.rawValue, forKey: Preferences.songTransition)
        defaults.set(true, forKey: Preferences.liveMix)
        defaults.set(true, forKey: Preferences.normalizeVolume)
        defaults.set(AudioEngineKind.seaglass.rawValue, forKey: Preferences.audioEngine)
        defaults.removeObject(forKey: Preferences.lastEngineFallback)
        for (id, loudness) in zip(ids, [6.0, 3.0, 8.0]) { await Loudness.shared.remember(loudness, for: id) }
        print("\(name): files \(Storage.audioFile(for: ids[0]).deletingLastPathComponent().path) | \(Storage.stems.path) | "
              + AutoMixLibrary.newMixFile().deletingLastPathComponent().path)
        return songs
    }

    /// What only Motore Seaglass does, on the same three songs, each with its two parts: AutoMix at another tempo,
    /// the key, loops, the effects and the presets, AutoMix with the karaoke on, and from the queue's last song
    /// to its first.
    private static func engineMoreCheck() async {
        let player = PlayerController.shared, defaults = UserDefaults.standard
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("engine-more: \(condition ? "ok" : "FAIL") \(text) (\(player.current?.title ?? "-") at \(String(format: "%.2f", player.progress.currentTime)) s, "
                  + "\(player.streamInfo ?? "-"), \(player.isOnSeaglassEngine ? "Seaglass" : "Apple"), \(player.autoMixNote ?? "-"))")
            if !condition { failed = true }
        }
        func wait(_ seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
        func until(_ seconds: Double, _ condition: () -> Bool) async -> Bool {
            for _ in 0..<Int(seconds * 20) {
                if condition() { return true }
                await wait(0.05)
            }
            return condition()
        }
        /// The next mix is made (every note that ends in "…" says that something is still under way), and the
        /// song goes on from shortly before it to the next.
        func mix(to next: Track, _ text: String) async {
            let made = await until(60) {
                guard let mark = player.progress.transitionMark, mark.beat != nil else { return false }
                return mark.end > player.progress.currentTime + 5 && player.autoMixNote?.hasSuffix("…") == false
            }
            expect(made, "\(text): the mix is planned")
            player.seek(to: (player.progress.transitionMark?.start ?? player.progress.duration - 40) - 8)
            let came = await until(80) { player.current?.id == next.id }
            await wait(1)
            expect(came && player.isPlaying && player.isOnSeaglassEngine && player.streamInfo == "AutoMix", "\(text): \(next.title) comes in with AutoMix")
        }
        func afterMix(_ text: String) async {
            let own = await until(90) { player.streamInfo != "AutoMix" }
            await wait(1.5)
            expect(own && player.isPlaying && player.isOnSeaglassEngine, "\(text): and goes on after it")
        }
        /// `seconds` later the song is that much further, times `speed`.
        func goesOn(_ seconds: Double, speed: Double = 1, _ text: String) async {
            let from = player.progress.currentTime
            await wait(seconds)
            expect(player.isPlaying && player.isOnSeaglassEngine && abs(player.progress.currentTime - from - seconds * speed) < 0.7, text)
        }
        let songs = await engineDemoSongs("engine-more")
        player.resetTempo()
        player.setKeyLock(true)
        while player.repeatMode != .all { player.cycleRepeat() }

        // AutoMix 6 % faster.
        player.setSongTempo(0.06)
        player.play(songs, source: "Engine demo")
        let started = await until(10) { player.isPlaying && player.progress.currentTime > 0.3 }
        expect(started && player.isOnSeaglassEngine, "a song starts at +6%")
        await goesOn(3, speed: 1.06, "and is 6% faster")
        await mix(to: songs[1], "at +6%")
        await afterMix("at +6%")
        player.setSongTempo(0)
        await goesOn(3, "its own tempo again")

        player.setSongKey(3)
        await goesOn(3, "three semitones up, as fast as before")
        player.setSongKey(0)
        await goesOn(2, "and back")

        // Two bars at 126 BPM are 3.8 s.
        player.seek(to: 50)
        await wait(1)
        player.setLoop(2)
        let looping = await until(30) { player.loopState == .playing(2) }
        let loopedFrom = player.progress.currentTime
        await wait(9)
        expect(looping && abs(player.progress.currentTime - loopedFrom) < 4.2 && player.isPlaying, "two bars go round (from \(String(format: "%.2f", loopedFrom)) s)")
        player.setLoop(1)
        await wait(5)
        expect(player.loopState == .playing(1) && abs(player.progress.currentTime - loopedFrom) < 4.2, "then one")
        player.setLoop(1)
        await wait(7)
        expect(player.loopState == .off && player.progress.currentTime > loopedFrom + 3, "and the song goes on")

        player.setEffects(reverb: 0.5)
        await goesOn(3, "with the reverb")
        player.setEffects(reverb: 0, echo: 0.5)
        await goesOn(3, "with the echo")
        player.setEffects(echo: 0)
        await goesOn(3, "without them")
        player.setPreset(.nightcore)
        expect(player.preset == .nightcore, "Nightcore is on")
        await goesOn(3, speed: 1.25, "Nightcore is 25% faster")
        player.setPreset(.slowed)
        await goesOn(4, speed: 0.85, "Slowed + reverb is 15% slower")
        player.setPreset(nil)
        await goesOn(3, "and the song as it was")
        expect(player.keyLock && player.songTempo == 0 && player.reverb == 0 && player.preset == nil, "nothing of them is left")

        // Without the voices: the mix is made of the two backings.
        player.seek(to: 30)
        player.setKaraoke(.noVocals)
        let singing = await until(30) { player.karaokeStatus == .ready }
        expect(singing && player.isPlaying, "the karaoke plays")
        await mix(to: songs[2], "karaoke")
        expect(player.karaokeStatus == .ready, "the next song comes in without its voice")
        await afterMix("karaoke")
        expect(player.streamInfo == String(localized: "Karaoke AI") && player.karaokeStatus == .ready, "still without its voice")
        player.setKaraokeAmount(0.5)
        await wait(1.5)
        player.setKaraoke(.off)
        await goesOn(2, "and the song as it is again")

        // The queue goes round.
        await mix(to: songs[0], "round to the first song")
        await afterMix("round to the first song")
        player.pause()
        await wait(1)
        expect(defaults.string(forKey: Preferences.lastEngineFallback) == nil,
               "nothing was left to Apple's engine: \(defaults.string(forKey: Preferences.lastEngineFallback) ?? "-")")
        print(failed ? "engine-more: FAIL" : "engine-more: PASS")
        print("engine-more: done")
    }

    /// "Audio spaziale Seaglass" made by the engine as the songs play, through what the player does to them, then an
    /// episode, which stays in stereo.
    private static func engineAroundCheck() async {
        let player = PlayerController.shared, defaults = UserDefaults.standard
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("engine-around: \(condition ? "ok" : "FAIL") \(text) (\(player.current?.title ?? "-") at \(String(format: "%.2f", player.progress.currentTime)) s, "
                  + "\(player.streamInfo ?? "-"), \(player.isOnSeaglassEngine ? "Seaglass" : "Apple"), \(player.spatialStatus), \(player.autoMixNote ?? "-"))")
            if !condition { failed = true }
        }
        func wait(_ seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
        func until(_ seconds: Double, _ condition: () -> Bool) async -> Bool {
            for _ in 0..<Int(seconds * 20) {
                if condition() { return true }
                await wait(0.05)
            }
            return condition()
        }
        func goesOn(_ seconds: Double, speed: Double = 1, around: Bool = true, _ text: String) async {
            let from = player.progress.currentTime
            await wait(seconds)
            expect(player.isPlaying && player.isOnSeaglassEngine && abs(player.progress.currentTime - from - seconds * speed) < 0.7
                   && (player.streamInfo == SpatialRenderer.label) == around, text)
        }
        let songs = await engineDemoSongs("engine-around")
        defaults.set(true, forKey: Preferences.spatialAudio)
        defaults.set(true, forKey: Preferences.seaglassSpatial)
        defaults.set(0.7, forKey: Preferences.seaglassSpatialWidth)
        player.resetTempo()
        player.setKeyLock(true)

        player.play(songs, source: "Engine demo")
        let started = await until(10) { player.isPlaying && player.progress.currentTime > 0.3 }
        expect(started && player.isOnSeaglassEngine && player.streamInfo == SpatialRenderer.label, "a song starts around the listener")
        let parted = await until(20) { player.spatialStatus == .active }
        await goesOn(3, "its voice goes to the centre while it plays")
        expect(parted, "its two parts play")
        player.pause()
        await wait(1)
        let at = player.progress.currentTime
        expect(!player.isPlaying, "paused")
        player.resume()
        await goesOn(2, "it plays on from \(String(format: "%.2f", at)) s")
        player.seek(to: 40)
        await wait(1)
        expect(abs(player.progress.currentTime - 41) < 0.6, "it goes to 40 s")
        defaults.set(1, forKey: Preferences.seaglassSpatialWidth)
        player.updateSeaglassSpatial()
        await goesOn(2, "wider")
        player.setSongTempo(0.06)
        await wait(0.5)
        await goesOn(3, speed: 1.06, "6% faster")
        player.setSongTempo(0)
        await wait(0.5)
        await goesOn(2, "its own tempo again")
        player.setSongKey(2)
        await goesOn(3, around: false, "in another key it is in stereo")
        player.setSongKey(0)
        await goesOn(2, "and around again")
        player.setEffects(reverb: 0.5)
        await goesOn(2, "with the reverb")
        player.setEffects(reverb: 0)

        // The mix is of the two songs' parts: the voices stay in the centre through it.
        let made = await until(60) {
            guard let mark = player.progress.transitionMark, mark.beat != nil else { return false }
            return mark.end > player.progress.currentTime + 5 && player.autoMixNote?.hasSuffix("…") == false
        }
        expect(made, "the mix is planned")
        player.seek(to: (player.progress.transitionMark?.start ?? player.progress.duration - 40) - 8)
        let came = await until(80) { player.current?.id == songs[1].id }
        await wait(1)
        expect(came && player.isPlaying && player.isOnSeaglassEngine && player.streamInfo == "AutoMix", "the next song comes in with AutoMix")
        expect(player.spatialStatus == .active, "its voice in the centre already")
        let own = await until(90) { player.streamInfo != "AutoMix" }
        await wait(1)
        expect(own, "the mix is over")
        await goesOn(2, "and it goes on after it")

        player.setKaraoke(.noVocals)
        await wait(2)
        expect(player.karaokeStatus == .ready && player.isPlaying && player.streamInfo == String(localized: "Karaoke AI"), "the karaoke plays too")
        player.setKaraoke(.off)
        await goesOn(2, "and the voice comes back")
        defaults.set(false, forKey: Preferences.seaglassSpatial)
        player.updateSeaglassSpatial()
        await goesOn(2, around: false, "turned off, it goes on in stereo")
        defaults.set(true, forKey: Preferences.seaglassSpatial)
        player.updateSeaglassSpatial()
        await goesOn(3, "and on again")

        // An episode: at its own speed, as it is.
        var episode = songs[2]
        episode.podcastID = "SeaglassEngineDemo"
        player.setEffects(echo: 0.5)
        player.setEpisodeSpeed(1.5)
        player.play([episode], source: "Engine demo")
        let talks = await until(10) { player.isPlaying && player.progress.currentTime > 0.3 && player.current?.isPodcastEpisode == true }
        expect(talks, "an episode starts")
        player.seek(to: 60)
        await wait(0.5)
        await goesOn(4, speed: 1.5, around: false, "it plays half as fast again, in stereo")
        player.setEpisodeSpeed(1)
        player.setEffects(echo: 0)
        player.pause()
        await wait(1)
        PodcastLibrary.shared.setFinished(false, episode.videoId ?? "")
        expect(defaults.string(forKey: Preferences.lastEngineFallback) == nil,
               "nothing was left to Apple's engine: \(defaults.string(forKey: Preferences.lastEngineFallback) ?? "-")")
        print(failed ? "engine-around: FAIL" : "engine-around: PASS")
        print("engine-around: done")
    }

    /// "Dissolvenza incrociata" chosen while Modalità serata was left on: AutoMix stops, and three songs overlap for the
    /// seconds chosen (changed while the second plays), from a server that takes seconds to answer. The player says how
    /// long each overlap was; Tools/CrossfadeScene measures them.
    private static func crossfadeCheck() async {
        let player = PlayerController.shared, defaults = UserDefaults.standard
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("crossfade-scene: \(condition ? "ok" : "FAIL") \(text) (\(player.current?.title ?? "-") at \(String(format: "%.2f", player.progress.currentTime)) s, "
                  + "\(player.streamInfo ?? "-"), \(player.isOnSeaglassEngine ? "Seaglass" : "Apple"), \(player.autoMixNote ?? "-"))")
            if !condition { failed = true }
        }
        func until(_ seconds: Double, _ condition: () -> Bool) async -> Bool {
            for _ in 0..<Int(seconds * 20) {
                if condition() { return true }
                try? await Task.sleep(for: .milliseconds(50))
            }
            return condition()
        }
        player.autoRadio = false
        // Other songs each time: one heard before is on the device.
        for (engine, quality) in [(AudioEngineKind.apple, AudioQuality.max), (.apple, .high), (.seaglass, .max)] {
            let run = "\(engine.rawValue) \(quality.rawValue)"
            print("crossfade-scene: run \(run)")
            defaults.set(engine.rawValue, forKey: Preferences.audioEngine)
            for key in [Preferences.wifiQuality, Preferences.cellularQuality] { defaults.set(quality.rawValue, forKey: key) }
            // As a phone was left: a crossfade chosen, the evening still on.
            defaults.set(SongTransition.crossfade.rawValue, forKey: Preferences.songTransition)
            defaults.set(4.0, forKey: Preferences.crossfade)
            PartySession.shared.setOn(true)
            let songs = ["A", "B", "C"].map {
                Track(videoId: "CutSlow\($0)\(engine == .apple ? "A" : "S")\(quality == .max ? "O" : "A")", title: "Slow \($0)",
                      artists: ["Seaglass Demo"], duration: 30)
            }
            player.play(songs, source: "Crossfade demo")
            expect(await until(20) { player.isPlaying && player.progress.currentTime > 0.3 }, "\(run): a song starts")
            expect(player.partyActive, "\(run): the evening is on, over the crossfade chosen")
            player.chooseTransition(.crossfade)
            print("crossfade-scene: chosen")
            expect(!player.partyActive && Preferences.songTransitionSetting == .crossfade && player.autoMixNote == nil,
                   "\(run): the crossfade chosen: the evening and AutoMix off")
            expect(await until(40) { player.current?.id == songs[1].id }, "\(run): the second song comes in")
            defaults.set(8.0, forKey: Preferences.crossfade)
            expect(await until(40) { player.current?.id == songs[2].id }, "\(run): the third song comes in")
            expect(await until(20) { player.isPlaying && player.progress.currentTime > 9 }, "\(run): and plays on")
            player.pause()
        }
        print(failed ? "crossfade-scene: FAIL" : "crossfade-scene: PASS")
        print("crossfade-scene: done")
    }

    /// Songs whose links stop halfway (Tools/CutScene): each goes on from where it was, by another link or in AAC,
    /// on both engines; one that can't be had at all says so instead of staying silent.
    private static func cutCheck() async {
        let player = PlayerController.shared, defaults = UserDefaults.standard
        var failed = false
        defaults.set(SongTransition.off.rawValue, forKey: Preferences.songTransition)
        player.autoRadio = false

        func choose(_ engine: AudioEngineKind, _ quality: AudioQuality) {
            defaults.set(engine.rawValue, forKey: Preferences.audioEngine)
            for key in [Preferences.wifiQuality, Preferences.cellularQuality] { defaults.set(quality.rawValue, forKey: key) }
            defaults.removeObject(forKey: Preferences.lastOpusFallback)
        }
        func song(_ kind: String, _ engine: AudioEngineKind) -> Track {
            Track(videoId: "Cut\(kind)\(engine == .apple ? "A" : "S")", title: "Cut \(kind)", artists: ["Seaglass Demo"], duration: 30)
        }

        /// Plays one to its end (30 s), or until it is said not to be had: how long it stood still at most once under way,
        /// whether it went back or skipped music, and how long the silence before that was.
        func listen(_ kind: String, _ engine: AudioEngineKind = .apple, quality: AudioQuality = .max,
                    stop limit: Double, endsIn format: String?) async {
            choose(engine, quality)
            player.play([song(kind, engine)], source: "Cut demo")
            let asked = Date()
            var at = 0.0, moved = Date(), furthest = 0.0, heard = Date()
            var steps: [CutStep] = [], looked = Date(), late = 0.0
            while Date().timeIntervalSince(asked) < 60, at < 28.5, player.errorMessage == nil {
                try? await Task.sleep(for: .milliseconds(50))
                late = max(late, Date().timeIntervalSince(looked))
                looked = Date()
                let now = player.progress.currentTime
                guard now != at else { continue }
                let since = Date().timeIntervalSince(moved)
                // (A busy machine may take its time in the first second.)
                if at > 1.5 {
                    steps.append(CutStep(from: at, to: now, took: since, late: late))
                    if since > 0.5 || abs(now - at - since) > 0.6 {
                        print(String(format: "cut: %.2f s after %.2f s, from %.2f to %.2f s, the scene late by %.2f s, ",
                                     Date().timeIntervalSince(asked), since, at, now, late)
                              + "\(player.isOnSeaglassEngine ? "Seaglass" : "Apple"), \(player.streamInfo ?? "-")")
                    }
                }
                // Another file of the song, at the same place, isn't music.
                if now > furthest + 0.2 { (furthest, heard) = (now, Date()) }
                (at, moved, late) = (now, Date(), 0)
            }
            let silence = Date().timeIntervalSince(heard)
            let (still, stillAt, back, skipped) = CutStep.measure(steps)
            let right = format.map { still < limit && back < 0.3 && skipped < 0.6 && at >= 28.5 && player.streamInfo?.hasPrefix($0) == true }
                ?? (player.errorMessage != nil && furthest > 10 && silence < limit && !player.isPlaying)
            if !right { failed = true }
            print("cut: \(right ? "ok" : "FAIL") \(kind) on \(engine.rawValue): "
                  + String(format: "to %.2f s, still for %.2f s at most (at %.2f s), back %.2f s, skipped %.2f s, %.2f s after its last music, ",
                           at, still, stillAt, back, skipped, silence)
                  + "\(player.streamInfo ?? "-"), \(player.isOnSeaglassEngine ? "Seaglass" : "Apple"), "
                  + "\(player.errorMessage ?? "no error"), Opus: \(defaults.string(forKey: Preferences.lastOpusFallback) ?? "-")")
        }

        /// A queue of songs nothing serves the rest of: it stops at the third and says why, rather than play the
        /// beginning of each.
        func everySong(_ engine: AudioEngineKind) async {
            choose(engine, .max)
            player.play((1...5).map { song("Ever\($0)", engine) }, source: "Cut demo")
            let asked = Date()
            var stopped: Date?
            while Date().timeIntervalSince(asked) < 120, stopped.map({ Date().timeIntervalSince($0) < 4 }) ?? true {
                try? await Task.sleep(for: .milliseconds(100))
                if player.errorMessage == PlayerError.everySongCut.localizedDescription { stopped = stopped ?? Date() } else { stopped = nil }
            }
            let right = stopped != nil && player.index == 2 && !player.isPlaying
            if !right { failed = true }
            print("cut: \(right ? "ok" : "FAIL") every song on \(engine.rawValue): stopped at song \(player.index + 1) after "
                  + String(format: "%.0f s, ", Date().timeIntervalSince(asked))
                  + "\(player.errorMessage ?? "no error"), \(defaults.string(forKey: Preferences.lastCutSong) ?? "-")")
        }

        // The rest of the song by another link: nothing is heard of it.
        // (After a song that comes whole, songs cut off are counted from the first again.)
        await listen("Once", stop: 0.8, endsIn: "Opus")
        await everySong(.apple)
        await listen("Once", .seaglass, stop: 0.8, endsIn: "Opus")
        await everySong(.seaglass)
        // Another link is cut too: AAC, from where the song was.
        await listen("Twice", stop: 2, endsIn: "AAC")
        await listen("Twice", .seaglass, stop: 3, endsIn: "AAC")
        await listen("Thrice", stop: 2, endsIn: "")
        // The server says nothing more, neither yes nor no.
        await listen("Stuck", stop: 11, endsIn: "AAC")
        await listen("Stuck", .seaglass, stop: 11, endsIn: "AAC")
        // AAC from the start ("Alta").
        await listen("Plain", quality: .high, stop: 3, endsIn: "AAC")
        // Nothing serves the rest: it says so, soon.
        await listen("Ever", stop: 6, endsIn: nil)
        await listen("Ever", .seaglass, stop: 6, endsIn: nil)
        await listen("Ever", quality: .high, stop: 6, endsIn: nil)
        player.pause()
        print(failed ? "cut: FAIL" : "cut: PASS")
        print("cut: done")
    }

    /// The same engine on real songs, streamed in Opus as they come in. Live: YouTube may refuse CI's machines.
    private static func engineLiveCheck(_ videoId: String) async {
        let player = PlayerController.shared, defaults = UserDefaults.standard
        func say(_ text: String) {
            print("engine-live: \(text) (\(player.current?.title ?? "-") at \(String(format: "%.2f", player.progress.currentTime)) s of "
                  + "\(Int(player.progress.duration)), \(player.streamInfo ?? "-"), \(player.isOnSeaglassEngine ? "Seaglass" : "Apple"), "
                  + "\(player.isPlaying ? "playing" : player.isLoading ? "loading" : "not playing"), \(player.autoMixNote ?? "-"), "
                  + "\(player.errorMessage ?? "no error"))")
        }
        func wait(_ seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
        defaults.set(SongTransition.autoMix.rawValue, forKey: Preferences.songTransition)
        defaults.set(true, forKey: Preferences.liveMix)
        // `-audio.engine apple` in the arguments wins: the same songs on Apple's, to compare.
        defaults.set(AudioEngineKind.seaglass.rawValue, forKey: Preferences.audioEngine)
        defaults.removeObject(forKey: Preferences.lastEngineFallback)
        guard let tracks = try? await InnerTube.shared.radio(for: videoId), tracks.count > 1 else {
            print("engine-live: no songs from YouTube")
            print("engine-live: done")
            return
        }
        let asked = Date()
        player.play(tracks, source: "Radio")
        for _ in 0..<400 where !(player.isPlaying && player.progress.currentTime > 0.05) { await wait(0.05) }
        say(String(format: "started after %.2f s", Date().timeIntervalSince(asked)))
        await wait(5)
        player.seek(to: 60)
        await wait(3)
        say("sought to 60 s, three seconds later")
        for _ in 0..<180 where player.progress.transitionMark == nil && player.autoMixNote?.contains("BPM") != true { await wait(0.5) }
        say("planned")
        let first = player.current?.id
        player.seek(to: (player.progress.transitionMark?.start ?? player.progress.duration - 30) - 20)
        for _ in 0..<160 where player.current?.id == first { await wait(0.5) }
        await wait(2)
        say("the next song")
        for _ in 0..<160 where player.streamInfo == "AutoMix" { await wait(0.5) }
        await wait(2)
        say("in its own file")
        player.next()
        await wait(8)
        say("the one after")
        say("last fallback: \(defaults.string(forKey: Preferences.lastEngineFallback) ?? "none")")
        print("engine-live: done")
    }

    private static func mixOrderCheck() async {
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("mix-order: \(condition ? "ok" : "FAIL") \(text)")
            if !condition { failed = true }
        }
        let playlist = await makeMixOrderPlaylist()
        let before = playlist.tracks.map(\.id)
        let model = MixOrderModel(playlist: playlist)
        model.start()
        for _ in 0..<240 where model.isAnalysing { try? await Task.sleep(for: .milliseconds(500)) }
        let status = model.songs.map(\.status)
        expect(!model.isAnalysing, "the analysis finishes")
        expect(status.filter { $0 == .analysed }.count == 6, "the six songs on the device are analysed (\(status))")
        expect(status.filter { $0 == .notOnDevice }.count == 2, "the two songs not downloaded are not analysed")
        expect(model.songs[5].status == .failed, "the unreadable file is a failed analysis, not a guess")
        expect(model.songs[8].features?.tempo == nil, "the song without a beat has no tempo (not an invented one)")
        for song in model.songs where song.features != nil {
            print("mix-order: \(song.track.title): tempo \(song.features?.tempo.map { String(format: "%.1f", $0) } ?? "-"), "
                  + "key \(song.features?.camelotCode ?? "-"), energy \(song.features?.energy.map { String(format: "%.1f dB", $0) } ?? "-")")
        }
        let features = Dictionary(uniqueKeysWithValues: model.songs.compactMap { song in song.features.map { (song.position, $0) } })

        model.mode = .smooth
        let smooth = model.suggestion
        expect(smooth.placed.count == 6 && smooth.unplaced == [3, 5, 7],
               "Fluido orders the six and keeps the other three at the end in the playlist's order (\(smooth.order))")
        expect(smooth.placed.first == 0, "Fluido starts from the playlist's first song")
        let original = model.originalOrder.filter { features[$0] != nil }
        let costBefore = MixOrder.totalCost(original, features: features), costAfter = MixOrder.totalCost(smooth.placed, features: features)
        expect(costAfter <= costBefore + 1e-9, String(format: "Fluido is smoother than the playlist's order (%.2f, before %.2f)", costAfter, costBefore))
        let summaryBefore = model.summary(of: model.originalOrder), summaryAfter = model.summary(of: smooth.order)
        print("mix-order: Fluido \(smooth.order), tempo \(summaryAfter.tempoClose)/\(summaryAfter.tempoPairs) "
              + "(before \(summaryBefore.tempoClose)/\(summaryBefore.tempoPairs)), keys \(summaryAfter.keysMatch)/\(summaryAfter.keyPairs)")
        expect(summaryAfter.tempoClose >= summaryBefore.tempoClose, "Fluido has at least as many passages at tempo")

        model.mode = .rising
        let rising = model.suggestion
        let energies = rising.placed.compactMap { features[$0]?.energy }
        expect(rising.placed.count == 6 && rising.unplaced == [3, 5, 7], "Energia crescente orders the six (\(rising.order))")
        expect(zip(energies, energies.dropFirst()).allSatisfy { $0 <= $1 },
               "Energia crescente never steps down (\(energies.map { String(format: "%.1f", $0) }))")

        // A passage between the first two songs of the order, heard and stopped.
        if rising.placed.count >= 2 {
            model.togglePassage(from: rising.placed[0], to: rising.placed[1])
            for _ in 0..<120 where model.player.playing == nil && !model.failedPassages.contains(MixOrderModel.key(rising.placed[0], rising.placed[1])) {
                try? await Task.sleep(for: .milliseconds(500))
            }
            expect(model.player.playing == MixOrderModel.key(rising.placed[0], rising.placed[1]), "a passage plays")
            model.player.stop()
        }

        let saved = model.save(named: "Mix order demo · Energia crescente")
        expect(saved?.tracks.count == playlist.tracks.count && Set(saved?.tracks.map(\.id) ?? []) == Set(before),
               "the new playlist has every song (\(saved?.tracks.count ?? 0) of \(playlist.tracks.count))")
        expect(saved?.tracks.map(\.id) == rising.order.map { before[$0] }, "the new playlist is in the suggested order")
        expect(Library.shared.playlist(playlist.id)?.tracks.map(\.id) == before, "the playlist itself is unchanged")
        model.close()
        print(failed ? "mix-order: FAIL" : "mix-order: PASS")
        print("mix-order: done")
    }

    private static func automixDemoCheck(_ router: AppRouter) async {
        let player = PlayerController.shared
        let songs = [Track(videoId: "SeaglassQueueDemoA", title: "Queue A", artists: ["Seaglass Demo"], duration: 72),
                     Track(videoId: "SeaglassQueueDemoB", title: "Queue B", artists: ["Seaglass Demo"], duration: 72)]
        await Task.detached(priority: .userInitiated) {
            _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassQueueDemoA"), bpm: 118, root: 62, introBars: 0)
            _ = try? DemoSongs.write(to: Storage.audioFile(for: "SeaglassQueueDemoB"), bpm: 120, root: 64, introBars: 0)
        }.value
        func wait(_ seconds: Double, until done: () -> Bool) async -> Bool {
            for _ in 0..<Int(seconds * 4) {
                if done() { return true }
                try? await Task.sleep(for: .milliseconds(250))
            }
            return done()
        }
        func state() -> String {
            String(format: "%@ #%d at %.1f s, %@", player.current?.title ?? "-", player.index, player.progress.currentTime,
                   player.isPlaying ? "playing" : "paused")
        }
        var failed = false
        func expect(_ condition: Bool, _ text: String) {
            print("automix-demo: \(condition ? "ok" : "FAIL") \(text)")
            if !condition { failed = true }
        }
        player.play(songs, source: "Queue demo")
        _ = await wait(20) { player.isPlaying && player.progress.currentTime > 1 }
        player.seek(to: 20)
        _ = await wait(10) { player.isPlaying && player.progress.currentTime > 21 }
        let queue = player.queue.map(\.id), index = player.index
        expect(player.isPlaying, "the queue plays before the demo (\(state()))")

        router.showAutoMixDemo = true
        let ready = await wait(180) { AutoMixDemoModel.shown?.phase == .ready }
        expect(ready, "the demo is ready (\(String(describing: AutoMixDemoModel.shown?.phase)))")
        guard ready, let model = AutoMixDemoModel.shown else {
            print("automix-demo: done")
            return
        }
        // The queue plays on while the demo is made; it pauses when a listen starts.
        model.toggle(.plain)
        try? await Task.sleep(for: .milliseconds(300))
        let time = player.progress.currentTime
        try? await Task.sleep(for: .seconds(3))
        expect(model.player.playing == "plain" && model.player.position > 1, "the plain listen plays (\(model.player.position) s)")
        expect(!player.isPlaying, "the queue is paused under the demo (\(state()))")
        model.toggle(.autoMix)
        try? await Task.sleep(for: .seconds(3))
        expect(model.player.playing == "autoMix" && model.player.position > 1, "the AutoMix listen plays (\(model.player.position) s)")
        expect(player.queue.map(\.id) == queue && player.index == index, "the queue is unchanged under the demo")
        router.showAutoMixDemo = false
        _ = await wait(8) { player.isPlaying }
        try? await Task.sleep(for: .seconds(1))
        expect(player.queue.map(\.id) == queue && player.index == index, "the queue is the same after the demo (\(state()))")
        expect(player.isPlaying, "the queue plays on after the demo (\(state()))")
        let resumedAt = player.progress.currentTime
        expect(resumedAt >= time - 0.5 && resumedAt < time + 5, String(format: "from where it was paused: %.1f s, then %.1f s", time, resumedAt))

        // Paused before the demo: still paused after it.
        player.pause()
        let pausedAt = player.progress.currentTime
        router.showAutoMixDemo = true
        _ = await wait(60) { AutoMixDemoModel.shown?.phase == .ready }
        AutoMixDemoModel.shown?.toggle(.autoMix)
        try? await Task.sleep(for: .seconds(2))
        router.showAutoMixDemo = false
        try? await Task.sleep(for: .seconds(2))
        expect(!player.isPlaying && abs(player.progress.currentTime - pausedAt) < 0.6, "a paused queue stays paused (\(state()))")
        let heard = Library.shared.history.contains { AutoMixDemo.songs.map(\.id).contains($0.videoId ?? "") }
        expect(!heard, "the demo's songs are not in the history")
        print(failed ? "automix-demo: FAIL" : "automix-demo: PASS")
        print("automix-demo: done")
    }

    /// Generated locally and used only by explicitly requested demo scenes; no external media.
    static let previewTracks: [Track] = {
        ["Neon Coast", "Moonlit Avenue", "Tide Pools", "Afterglow"].enumerated().map { index, title in
            let id = "DemoMusic0\(index + 1)"
            if let cover = previewCover(index: index) {
                try? cover.write(to: Storage.artworkFile(for: id), options: .atomic)
            }
            return Track(videoId: id, title: title, artists: ["Seaglass Demo"], album: "Coastal Nights", duration: 204)
        }
    }()

    private static func previewCover(index: Int) -> Data? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: CGSize(width: 512, height: 512), format: format).image { renderer in
            let context = renderer.cgContext
            let first = UIColor(hue: (0.52 + CGFloat(index) * 0.09).truncatingRemainder(dividingBy: 1),
                                saturation: 0.75, brightness: 0.8, alpha: 1)
            let second = UIColor(hue: (0.85 + CGFloat(index) * 0.06).truncatingRemainder(dividingBy: 1),
                                 saturation: 0.8, brightness: 0.55, alpha: 1)
            if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                                         colors: [first.cgColor, second.cgColor] as CFArray, locations: [0, 1]) {
                context.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: 512, y: 512), options: [])
            }
            context.setFillColor(UIColor.white.withAlphaComponent(0.14).cgColor)
            context.fillEllipse(in: CGRect(x: 220, y: -80, width: 420, height: 420))
            context.fillEllipse(in: CGRect(x: -160, y: 280, width: 480, height: 480))
            UIImage(systemName: index == 4 ? "sparkles" : "waveform")?
                .withTintColor(.white, renderingMode: .alwaysOriginal)
                .draw(in: CGRect(x: 116, y: 116, width: 280, height: 280))
        }
        return image.jpegData(compressionQuality: 0.9)
    }
}
