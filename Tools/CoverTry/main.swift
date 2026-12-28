// A try, to be removed: when does iOS 27 ask for a song's cover? Four songs in each of the ways of handing it over.
import AVFoundation
import NowPlaying
import Observation
import UIKit

let start = Date()
func say(_ text: String) {
    let line = String(format: "COVERTRY %6.2f ", Date().timeIntervalSince(start)) + text + "\n"
    let url = URL.documentsDirectory.appending(path: "log.txt")
    if let file = try? FileHandle(forWritingTo: url) { file.seekToEndOfFile(); file.write(Data(line.utf8)); try? file.close() }
    else { try? Data(line.utf8).write(to: url) }
}

func cover(_ song: Int) -> Data {
    let colours: [UIColor] = [.systemRed, .systemGreen, .systemBlue, .systemYellow]
    let format = UIGraphicsImageRendererFormat(); format.scale = 1
    return UIGraphicsImageRenderer(size: CGSize(width: 800, height: 800), format: format).jpegData(withCompressionQuality: 0.85) { context in
        colours[(song - 1) % 4].setFill(); context.fill(CGRect(x: 0, y: 0, width: 800, height: 800))
        ("\(song)" as NSString).draw(at: CGPoint(x: 220, y: 60), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 560), .foregroundColor: UIColor.white])
    }
}

@Observable @MainActor
final class Model: @MainActor MediaSessionRepresentable {
    let id = "com.onda.covertry"
    var contentID = "none"
    var title = ""
    var isPlaying = false
    var elapsed: TimeInterval = 0
    var timestamp = Date()
    var artworkID: String?
    /// Told as a song of an album.
    var album: String?
    @ObservationIgnored var image: (@Sendable () async throws -> Data)?
    var content: (any MediaContentRepresentable)? {
        guard !title.isEmpty else { return nil }
        var artwork: Artwork?
        if let artworkID, let image {
            artwork = Artwork(id: artworkID) { size in
                say("  asked \(artworkID) at \(Int(size.width))")
                do { let data = try await image(); say("  given \(artworkID)"); return try ArtworkRepresentation(data: data) }
                catch { say("  refused \(artworkID): \(error)"); throw error }
            }
        }
        say("content \(contentID) artwork \(artworkID ?? "nil")")
        if let album {
            return MusicContent(id: contentID, songTitle: title, artistName: "Prova", albumName: album, type: .audio, duration: .finite(200), artwork: artwork)
        }
        return GenericContent(id: contentID, title: title, subtitle: "Prova", type: .audio, duration: .finite(200), artwork: artwork)
    }
    var playbackSnapshot: MediaPlaybackSnapshot? {
        MediaPlaybackSnapshot(state: isPlaying ? .playing(rate: 1) : .paused, elapsedTime: elapsed, timestamp: timestamp)
    }
    var commands: [MediaCommand] { [.play {}, .pause {}, .togglePlayPause {}, .next {}, .previous {}] }
}

/// An app built for iOS 27 has scenes, or isn't opened.
@MainActor
final class Scene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIViewController(); window.backgroundColor = .darkGray; window.makeKeyAndVisible()
        self.window = window
    }
}

@MainActor
final class App: UIResponder, UIApplicationDelegate {
    let model = Model()
    var session: MediaSession<Model>?
    var player: AVAudioPlayer?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let mode = UserDefaults.standard.string(forKey: "mode") ?? "today"
        say("=== \(mode)")
        Task { await play(mode) }
        return true
    }

    func application(_ application: UIApplication, configurationForConnecting session: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let configuration = UISceneConfiguration(name: nil, sessionRole: session.role)
        configuration.delegateClass = Scene.self
        return configuration
    }

    func play(_ mode: String) async {
        let audio = AVAudioSession.sharedInstance()
        try? audio.setCategory(.playback, mode: .default); try? audio.setActive(true)
        player = try? AVAudioPlayer(data: tone()); player?.numberOfLoops = -1; player?.volume = 0.2; player?.play()
        for song in 1...4 {
            let id = "\(mode)-\(song)", data = cover(song)
            say("song \(id), app \(UIApplication.shared.applicationState.rawValue)")
            // The second has no album: from one kind of content to the other and back.
            model.album = mode == "music" && song != 2 ? "Album \(song)" : nil
            model.contentID = id; model.title = "Canzone \(song) \(mode)"; model.isPlaying = true; model.elapsed = 0; model.timestamp = .now
            switch mode {
            case "today", "revision":
                // The song first, its cover a second later: under the same content, with the same or another picture's id.
                model.artworkID = nil; model.image = nil
                if song > 1 { claim() }
                try? await Task.sleep(for: .seconds(1.2))
                model.image = { data }; model.artworkID = mode == "today" ? "\(id):artwork" : "\(id):artwork:2"
                model.timestamp = .now; model.elapsed = 1.2
                claim()
            case "music", "awaited":
                // The cover is there from the start, and who asks for it waits.
                model.image = { try await Task.sleep(for: .seconds(1.2)); return data }; model.artworkID = "\(id):artwork"
                claim()
            default:
                // The first answer fails, as with no network; then another picture's id.
                model.image = { try await Task.sleep(for: .seconds(1.2)); throw URLError(.notConnectedToInternet) }; model.artworkID = "\(id):artwork"
                claim()
                try? await Task.sleep(for: .seconds(4))
                model.image = { data }; model.artworkID = "\(id):artwork:2"
            }
            try? await Task.sleep(for: .seconds(8))
            say("end \(song)")
        }
        say("done")
    }

    func claim() {
        guard session == nil else { return }
        let session = MediaSession(model); self.session = session
        Task {
            do { try await session.requestToBecomeApplicationPrimary(); say("application primary \(session.isApplicationPrimary)") } catch { say("not primary: \(error)") }
            do { try await session.requestToBecomeSystemPrimary(); say("system primary \(session.isSystemPrimary)") } catch { say("not system primary: \(error)") }
        }
    }

    func tone() -> Data {
        let rate = 22050, frames = rate * 2
        var samples = Data()
        for frame in 0..<frames { withUnsafeBytes(of: Int16(3000 * sin(Double(frame) * 2 * .pi * 220 / Double(rate))).littleEndian) { samples.append(contentsOf: $0) } }
        var wav = Data()
        func text(_ value: String) { wav.append(Data(value.utf8)) }
        func number<T: FixedWidthInteger>(_ value: T) { withUnsafeBytes(of: value.littleEndian) { wav.append(contentsOf: $0) } }
        text("RIFF"); number(UInt32(36 + samples.count)); text("WAVEfmt "); number(UInt32(16)); number(UInt16(1)); number(UInt16(1))
        number(UInt32(rate)); number(UInt32(rate * 2)); number(UInt16(2)); number(UInt16(16)); text("data"); number(UInt32(samples.count)); wav.append(samples)
        return wav
    }
}

UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(App.self))
