import Foundation

/// The cover of the song playing, as the system's player knows it (lock screen, Dynamic Island, the car).
///
/// iOS 27 asks for a song's cover by a name it then keeps the picture under. The name goes out with the
/// song itself and whoever asks for the picture waits for it: a song first shown without a cover, which
/// came a moment later, could stay without one.
struct SystemCover {
    /// The name the picture is asked for by. Nil: the song has no cover.
    private(set) var id: String?
    /// Where the picture comes from.
    private var picture: String?
    private var hasFailed = false
    /// How many times each picture has gone out again after a failure.
    private var again: [String: Int] = [:]

    /// The song that plays has this picture. True when the one shown so far goes: false for two songs of an album,
    /// or for a song asked about again.
    mutating func show(_ picture: String?) -> Bool {
        let isAnother = picture != self.picture
        if !isAnother, hasFailed, let picture { again[picture, default: 0] += 1 }
        self.picture = picture
        hasFailed = false
        id = picture.map(name)
        return isAnother
    }

    /// The picture couldn't be loaded, and who asked for it was told so.
    mutating func failed() { hasFailed = true }

    /// The picture is here. True when it must go out again, under a new name: the system may keep the failure
    /// under the one before.
    mutating func came() -> Bool {
        guard hasFailed, let picture else { return false }
        hasFailed = false
        again[picture, default: 0] += 1
        id = name(picture)
        return true
    }

    /// How long to wait before asking for the picture again after so many failures; nil: no more. In the car the
    /// network goes and comes back.
    static func wait(after failures: Int) -> Double? {
        let waits: [Double] = [2, 5, 15, 40]
        return waits.indices.contains(failures - 1) ? waits[failures - 1] : nil
    }

    private func name(_ picture: String) -> String {
        let times = again[picture] ?? 0
        return times == 0 ? picture : "\(picture)#\(times)"
    }
}
