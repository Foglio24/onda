import Foundation

/// "Brani riconosciuti": the songs the microphone recognised (see `RecognizedList`), kept only on this device until the user
/// takes them out.
@MainActor
final class RecognizedSongs: ObservableObject {
    static let shared = RecognizedSongs()

    @Published private(set) var list = RecognizedList()
    private static var file: URL { Storage.support.appending(path: "recognized-songs.json") }

    private init() {
        guard let data = try? Data(contentsOf: Self.file), let saved = try? JSONDecoder().decode(RecognizedList.self, from: data) else { return }
        list = saved
    }

    func add(_ song: RecognizedSong) { change { $0.add(song) } }
    func remove(_ id: String) { change { $0.remove(id) } }
    func removeAll() { change { $0.removeAll() } }

    private func change(_ how: (inout RecognizedList) -> Void) {
        how(&list)
        guard let data = try? JSONEncoder().encode(list) else { return }
        try? data.write(to: Self.file, options: .atomic)
    }
}
