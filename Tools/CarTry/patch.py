# For the try only: the app fills itself with songs, and goes through the car's pages when asked.
def edit(path, old, new):
    text = open(path).read()
    assert text.count(old) == 1, (path, old)
    open(path, "w").write(text.replace(old, new))
edit("Seaglass/Car/CarSceneDelegate.swift", "        screen = CarScreen(interfaceController)\n",
     '''        screen = CarScreen(interfaceController)
        NSLog("CARTRY car connected, scenes %@, limits %d items %d sections %d tabs, picture %@", UIApplication.shared.connectedScenes.map { $0.session.role.rawValue }.joined(separator: " "), CPListTemplate.maximumItemCount, CPListTemplate.maximumSectionCount, CPTabBarTemplate.maximumTabCount, NSCoder.string(for: CPListItem.maximumImageSize))
        screen?.tour()
''')
edit("Seaglass/App/SeaglassApp.swift", "                .task { await updater.check(userInitiated: false) }\n",
     "                .task { await CarTry.seed() }\n                .task { await updater.check(userInitiated: false) }\n")
with open("Seaglass/Car/CarScreen.swift") as f: text = f.read()
end = text.rindex("#endif")
open("Seaglass/Car/CarScreen.swift", "w").write(text[:end] + '''
@MainActor
enum CarTry {
    static func seed() async {
        guard let id = UserDefaults.standard.string(forKey: "CarSeed") else { return }
        UserDefaults.standard.set(["it"], forKey: "AppleLanguages")
        var all: [[Track]] = []
        for song in id.split(separator: ",") { if let songs = try? await InnerTube.shared.radio(for: String(song)), !songs.isEmpty { all.append(songs) } }
        NSLog("CARTRY seeds %@", all.map { "\\($0.count)" }.joined(separator: " "))
        guard let first = all.first else { return }
        let library = Library.shared
        for songs in all { for track in songs.prefix(10).reversed() { library.recordPlay(track); ListeningLog.shared.start(track); ListeningLog.shared.addListened(200) } }
        library.setLiked(Array(first.prefix(18)))
        let names = ["In viaggio", "Estate", "Relax", "Palestra", "Domenica mattina"]
        for (place, name) in names.enumerated().reversed() {
            let songs = all[place % all.count]
            library.createPlaylist(named: name, tracks: Array(songs.dropFirst(place * 2).prefix(14 + place * 3)))
        }
        for track in first.prefix(8) where track.videoId != nil {
            let url = Storage.audioFile(for: track.videoId!)
            await Task.detached { do { _ = try DemoSongs.write(to: url, bpm: 120, root: 60, introBars: 0) } catch { NSLog("CARTRY no song: \\(error)") } }.value
        }
        NSLog("CARTRY seeded")
    }
}

extension CarScreen {
    func watchMusic() {
        Task {
            for second in 0..<90 {
                let marked = songRows.values.flatMap { $0 }.filter { $0.item.isPlaying }.map { $0.item.text ?? "" }
                NSLog("CARTRY s%02d %@ marked %@", second, player.carTry, marked.joined(separator: ","))
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }
    func tour() {
        Task {
            var done = 0
            let ask = URL.documentsDirectory.appending(path: "step")
            while true {
                try? await Task.sleep(for: .milliseconds(300))
                guard let text = try? String(contentsOf: ask, encoding: .utf8), let step = Int(text.trimmingCharacters(in: .whitespacesAndNewlines)), step != done else { continue }
                done = step
                let tabs = controller.rootTemplate as? CPTabBarTemplate
                func touch(_ page: CPListTemplate, _ section: Int, _ place: Int) {
                    guard page.sections.indices.contains(section), page.sections[section].items.indices.contains(place),
                          let item = page.sections[section].items[place] as? CPListItem else { return NSLog("CARTRY nothing to touch") }
                    item.handler?(item) { NSLog("CARTRY touched %@", item.text ?? "") }
                }
                if step == 8 { watchMusic() }
                switch step {
                case 1: break
                case 2: home.updateSections(Array(home.sections.dropFirst()))
                case 3: home.updateSections(Array(home.sections.dropFirst()))
                case 4: home.updateSections(Array(home.sections.dropFirst()))
                case 5: tabs?.selectTemplate(at: 1)
                case 6: touch(playlists, 0, 0)
                case 7: _ = try? await controller.popToRootTemplate(animated: true); tabs?.selectTemplate(at: 2)
                case 8: touch(favourites, 0, 1)
                case 9: nowPlayingTemplateUpNextButtonTapped(CPNowPlayingTemplate.shared)
                case 10: touch(queue, 0, 1)
                case 11: _ = try? await controller.popToRootTemplate(animated: true)
                case 12: touch(favourites, 0, 3)
                default: break
                }
                NSLog("CARTRY step %d: %d pages, %@, playing %@ %d %@", step, controller.templates.count, String(describing: type(of: controller.topTemplate)), player.current?.title ?? "nothing", player.isPlaying ? 1 : 0, player.errorMessage ?? "")
                NSLog("CARTRY home %@", home.sections.map { "\\($0.header ?? "-") \\($0.items.count)" }.joined(separator: ", "))
            }
        }
    }
}
''' + text[end:])

path = "Seaglass/Player/PlayerController.swift"
with open(path, "a") as f:
    f.write('''
extension PlayerController {
    var carTry: String {
        let rate = MPNowPlayingInfoCenter.default().nowPlayingInfo?[MPNowPlayingInfoPropertyPlaybackRate] as? Double ?? -1
        return "at \\(progress.currentTime) playing \\(isPlaying) sounding \\(isSounding) loading \\(isLoading) status \\(player.timeControlStatus.rawValue) \\(player.reasonForWaitingToPlay?.rawValue ?? "-") onEngine \\(onEngine) engine \\(String(describing: engine?.state)) waiting \\(String(describing: engine?.isWaiting)) told \\(rate) app \\(UIApplication.shared.applicationState.rawValue) now \\(nowPlaying.currentID ?? "-") \\(nowPlaying.isPlaying) out \\(AVAudioSession.sharedInstance().currentRoute.outputs.map(\\.portType.rawValue))"
    }
}
''')
