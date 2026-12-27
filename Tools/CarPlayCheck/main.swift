// What Seaglass lists on a car's screen (`CarMenu`). Run from the repository root: bash Tools/CarPlayCheck/run.sh
#if canImport(CoreGraphics)
import CoreGraphics
#endif
import Foundation

var checks = 0
func expect(_ condition: @autoclosure () -> Bool, _ message: String) {
    checks += 1
    guard condition() else {
        fputs("FAIL: \(message)\n", stderr)
        exit(1)
    }
}

func song(_ number: Int) -> Track {
    Track(videoId: "video\(number)", title: "Song \(number)", artists: ["Artist \(number % 7)"],
          artworkURL: URL(string: "https://example.com/\(number).jpg"))
}
let songs = (0..<300).map(song)

// A car may show 12 rows while moving: the song chosen is the one played, and the rest of the list follows it.
let list = CarMenu.SongList(title: "Playlist", tracks: songs, playlist: UUID())
expect(CarMenu.rows(of: list, most: 12).count == 11, "one row is for the shuffle, the others for songs")
expect(CarMenu.rows(of: list, most: 12) == Array(0..<11), "the first songs, in their order")
expect(CarMenu.rows(of: list, most: 1000).count == 300, "all of them where the car allows it")
expect(CarMenu.rows(of: list, most: 1).isEmpty && CarMenu.rows(of: list, most: 0).isEmpty, "no room for songs")
expect(CarMenu.rows(of: CarMenu.SongList(title: "", tracks: []), most: 12).isEmpty, "an empty list has no rows")

// The rows a page has are shared out in the order of its sections.
expect(CarMenu.share([3, 1, 20, 20], most: 12) == [3, 1, 8, 0], "the first sections come first")
expect(CarMenu.share([3, 1, 20, 20], most: 500) == [3, 1, 20, 20], "there is room for all")
expect(CarMenu.share([3, 1], most: 0) == [0, 0], "no room at all")
expect(CarMenu.share([], most: 12) == [], "no sections")

// The queue: the songs after the one playing, each with its place.
expect(CarMenu.upcoming(songs, after: 0, most: 5) == [1, 2, 3, 4, 5], "the next five")
expect(CarMenu.upcoming(songs, after: 297, most: 5) == [298, 299], "the last two")
expect(CarMenu.upcoming(songs, after: 299, most: 5).isEmpty, "nothing after the last")
expect(CarMenu.upcoming([], after: 0, most: 5).isEmpty, "no queue")

// The queue changed since it was listed: the song touched, not whatever has taken its place.
expect(CarMenu.place(of: song(4).id, listedAt: 4, in: songs, after: 0) == 4, "where it was")
var moved = songs
moved.remove(at: 2)
expect(CarMenu.place(of: song(4).id, listedAt: 4, in: moved, after: 0) == 3, "found again one place earlier")
expect(CarMenu.place(of: song(4).id, listedAt: 4, in: songs, after: 10) == nil, "already played: it isn't coming any more")
expect(CarMenu.place(of: "gone", listedAt: 4, in: songs, after: 0) == nil, "taken out of the queue")
expect(CarMenu.place(of: song(4).id, listedAt: 4, in: [], after: 0) == nil, "the queue is empty")

// Recent songs: once each, without the podcasts' episodes, which have no radio to go on with.
var episode = song(1000)
episode.podcastID = "MPSPexample"
expect(CarMenu.recent([song(1), episode, song(2), song(1), song(3)], most: 2).map(\.id) == [song(1).id, song(2).id], "recent songs")

// A cover made of four songs' takes four different ones; with fewer, the first alone.
expect(CarMenu.covers([song(1), song(2), song(3), song(4), song(5)]).count == 4, "a mosaic of four")
expect(CarMenu.covers([song(1), song(2)]).map(\.id) == [song(1).id], "one cover")
expect(CarMenu.covers([]).isEmpty, "no covers")

// A video's wide cover fills its square: its sides are cut, never squashed or left with empty bands.
let whole = CGRect(x: 0, y: 0, width: 100, height: 100), corner = CGRect(x: 50, y: 0, width: 50, height: 50)
expect(CarMenu.filling(whole, with: CGSize(width: 160, height: 90)) == CGRect(x: (100 - 1600.0 / 9) / 2, y: 0, width: 1600.0 / 9, height: 100),
       "as high as the square, and wider")
expect(CarMenu.filling(corner, with: CGSize(width: 50, height: 100)) == CGRect(x: 50, y: -25, width: 50, height: 100), "a tall one, in its corner")
expect(CarMenu.filling(corner, with: CGSize(width: 544, height: 544)) == corner, "a square one is all there")
expect(CarMenu.filling(whole, with: .zero) == whole, "an empty picture")

print("CarPlayCheck: \(checks) checks passed")
