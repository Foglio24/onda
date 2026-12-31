// What Seaglass lists on a car's screen (`CarMenu`). Run from the repository root: bash Tools/CarPlayCheck/run.sh
#if canImport(CoreGraphics)
import CoreGraphics
#endif
import Foundation
#if canImport(ImageIO)
import ImageIO
#endif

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

#if canImport(ImageIO)
func generatedCover(at url: URL, width: Int) throws {
    guard let context = CGContext(data: nil, width: width, height: 12, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
    else { throw CocoaError(.fileWriteUnknown) }
    context.setFillColor(red: 0.1, green: 0.5, blue: 0.8, alpha: 1)
    context.fill(CGRect(x: 0, y: 0, width: width, height: 12))
    guard let image = context.makeImage(),
          let file = CGImageDestinationCreateWithURL(url as CFURL, "public.png" as CFString, 1, nil)
    else { throw CocoaError(.fileWriteUnknown) }
    CGImageDestinationAddImage(file, image, nil)
    guard CGImageDestinationFinalize(file) else { throw CocoaError(.fileWriteUnknown) }
}

func decodeCover(at url: URL) async -> CGImage? {
    guard let data = try? Data(contentsOf: url), let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
    return CGImageSourceCreateImageAtIndex(source, 0, nil)
}

let artworkDir = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
try FileManager.default.createDirectory(at: artworkDir, withIntermediateDirectories: true)
let selectedCover = artworkDir.appending(path: "selected.png")
let songCover = artworkDir.appending(path: "song.png")
try generatedCover(at: songCover, width: 12)

let missingCover = await ArtworkCandidates.first(from: [selectedCover], load: decodeCover(at:))
expect(missingCover == nil, "a missing custom cover is unavailable, so the playlist can show its songs")
let missingPreferred = await ArtworkCandidates.first(from: [selectedCover, songCover], load: decodeCover(at:))
expect(missingPreferred?.url == songCover && missingPreferred?.image.width == 12, "an unreadable preferred file falls back to the song image")

try Data("not an image".utf8).write(to: selectedCover)
let corruptPreferred = await ArtworkCandidates.first(from: [selectedCover, songCover], load: decodeCover(at:))
expect(corruptPreferred?.url == songCover, "existing bytes that do not decode do not prevent fallback")

try generatedCover(at: selectedCover, width: 18)
let restoredPreferred = await ArtworkCandidates.first(from: [selectedCover, songCover], load: decodeCover(at:))
expect(restoredPreferred?.url == selectedCover && restoredPreferred?.image.width == 18, "once it is readable, retry prefers the custom cover again")
try FileManager.default.removeItem(at: artworkDir)
#endif

// A video's wide cover fills its square: its sides are cut, never squashed or left with empty bands.
let whole = CGRect(x: 0, y: 0, width: 100, height: 100), corner = CGRect(x: 50, y: 0, width: 50, height: 50)
expect(CarMenu.filling(whole, with: CGSize(width: 160, height: 90)) == CGRect(x: (100 - 1600.0 / 9) / 2, y: 0, width: 1600.0 / 9, height: 100),
       "as high as the square, and wider")
expect(CarMenu.filling(corner, with: CGSize(width: 50, height: 100)) == CGRect(x: 50, y: -25, width: 50, height: 100), "a tall one, in its corner")
expect(CarMenu.filling(corner, with: CGSize(width: 544, height: 544)) == corner, "a square one is all there")
expect(CarMenu.filling(whole, with: .zero) == whole, "an empty picture")

// The Home starts with saved playlists. Shortcuts stay at the end when they fit.
let lists = (0..<8).map { _ in UUID() }
let listCards: [CarMenu.Card] = lists.map { .playlist($0) }
let sixCards: [CarMenu.Card] = Array(listCards.prefix(4)) + [.favourites, .radio]
expect(CarMenu.cards(liked: true, playlists: lists, radio: true, most: 6) == sixCards, "saved playlists precede shortcuts")
let noFavourites: [CarMenu.Card] = Array(listCards.prefix(5)) + [.radio]
expect(CarMenu.cards(liked: false, playlists: lists, radio: true, most: 6) == noFavourites, "no liked songs: another playlist")
expect(CarMenu.cards(liked: true, playlists: [], radio: true, most: 6) == [.favourites, .radio], "no playlists")
expect(CarMenu.cards(liked: false, playlists: [], radio: false, most: 6).isEmpty, "a library still empty")
expect(CarMenu.cards(liked: true, playlists: lists, radio: true, most: 2) == [listCards[0], .favourites], "a car with little room")
expect(CarMenu.cards(liked: true, playlists: lists, radio: true, most: 1) == [listCards[0]], "one slot still shows a saved playlist")
expect(CarMenu.cards(liked: true, playlists: lists, radio: true, most: 0).isEmpty, "or none")

// Recents: playlists opened, songs and episodes heard, the last first.
func hour(_ hour: Double) -> Date { Date(timeIntervalSince1970: hour * 3600) }
let evening = UUID(), gym = UUID()
let opened: [CarMenu.Opened] = [.init(id: evening, at: hour(10), songs: ["video1", "video2"]), .init(id: gym, at: hour(20), songs: ["video5"])]
let heard: [String: Date] = ["video5": hour(20.1), "video9": hour(18), "video2": hour(10.2), "video1": hour(10.1), "video7": hour(9)]
expect(CarMenu.recents(playlists: opened, songs: [5, 9, 2, 1, 7].map(song), heard: heard, episodes: [("episode", hour(19))], most: 20)
       == [.playlist(gym), .episode("episode"), .song(song(9)), .playlist(evening), .song(song(7))],
       "a playlist's songs heard after it was opened are the playlist's")
expect(CarMenu.recents(playlists: opened, songs: [song(1)], heard: ["video1": hour(21)], episodes: [], most: 20)
       == [.song(song(1)), .playlist(gym), .playlist(evening)], "heard after another playlist was opened, it's a song of its own")
expect(CarMenu.recents(playlists: [], songs: [song(1), song(2), song(3)], heard: ["video2": hour(3)], episodes: [("episode", hour(2))], most: 20)
       == [.song(song(1)), .song(song(2)), .song(song(3)), .episode("episode")], "a song whose hour isn't known stays by the one before it")
expect(CarMenu.recents(playlists: opened, songs: songs, heard: [:], episodes: [], most: 12).count == 12, "no more than the car shows")
expect(CarMenu.recents(playlists: [], songs: [], heard: [:], episodes: [], most: 12).isEmpty, "nothing yet")

// Artists and albums: those saved, then those of the songs one listens to, so that the pages aren't empty.
func by(_ artist: String, id: String?, album: String? = nil, albumID: String? = nil) -> Track {
    Track(videoId: "\(artist)-\(album ?? "")-\(Int.random(in: 0...Int.max))", title: "T", artists: [artist, "Guest"], album: album,
          artworkURL: URL(string: "https://example.com/\(album ?? artist).jpg"), artistID: id, albumID: albumID)
}
let known = [by("Uno", id: "UC1"), by("Due", id: "UC2"), by("Due", id: "UC2"), by("Senza pagina", id: nil), by("Tre", id: "UC3")]
let followed = [CarMenu.Page(id: "UC3", title: "Tre", detail: "", artwork: nil)]
expect(CarMenu.artists(followed: followed, songs: known, most: 20).map(\.id) == ["UC3", "UC2", "UC1"], "followed first, then the most heard")
expect(CarMenu.artists(followed: followed, songs: known, most: 20)[1].title == "Due", "by the first artist's name")
expect(CarMenu.artists(followed: followed, songs: known, most: 1).map(\.id) == ["UC3"], "as many as fit")
let onAlbums = [by("Uno", id: "UC1", album: "Primo", albumID: "MPREb_1"), by("Due", id: "UC2", album: "Secondo", albumID: "MPREb_2"),
                by("Due", id: "UC2", album: "Secondo", albumID: "MPREb_2"), by("Due", id: "UC2", album: "Sconosciuto")]
let saved = [CarMenu.Page(id: "MPREb_1", title: "Primo (salvato)", detail: "Uno", artwork: nil)]
expect(CarMenu.albums(saved: saved, songs: onAlbums, most: 20).map(\.title) == ["Primo (salvato)", "Secondo"], "an album saved is listed once")
expect(CarMenu.albums(saved: [], songs: onAlbums, most: 20).map(\.detail) == ["Due", "Uno"], "under its artist's name")

// A car takes five pages, one on the other, Now Playing and what opens over it included: past them CarPlay stops the app.
expect(CarMenu.kept(of: 1, adding: 2) == 1 && CarMenu.kept(of: 3, adding: 2) == 3, "there is room")
expect(CarMenu.kept(of: 4, adding: 2) == 3 && CarMenu.kept(of: 5, adding: 1) == 4, "the last ones go")
expect(CarMenu.kept(of: 5, adding: 9) == 1, "never the first")

// What Siri was asked for (`SiriRequest`).
let summer = UUID(), trip = UUID(), one = UUID()
let own = [(id: trip, name: "Estate in viaggio 2026 🚗"), (id: summer, name: "Estate 2026"), (id: one, name: "Così così")]
func asked(_ kind: SiriRequest.Kind = .any, _ name: String = "", artist: String = "", album: String = "", mine: Bool = false) -> SiriRequest.Choice {
    SiriRequest(kind: kind, name: name, artist: artist, album: album, isMine: mine).choice(playlists: own, favourites: "Favoritos")
}
expect(asked() == .resume && asked(mine: true) == .favourites, "nothing said goes on with the music, one's own music is the liked songs")
expect(asked(.any, "cosi cosi") == .playlist(one) && asked(.song, "Così così") == .playlist(one), "a playlist of one's own, however it is written")
expect(asked(.playlist, "estate") == .playlist(summer), "part of its name is enough when a playlist was asked for: the shortest one")
expect(asked(.any, "Estate") == .named("Estate"), "but not otherwise")
expect(asked(.playlist, "in") == .list("in") && asked(.playlist, "Jazz") == .list("Jazz"), "one that isn't here is looked for on YouTube Music")
expect(asked(.any, "I miei preferiti") == .favourites && asked(.playlist, "Liked Songs") == .favourites && asked(.any, "favoritos") == .favourites, "the liked songs")
expect(asked(.song, "Yellow", artist: "Coldplay") == .song(title: "Yellow", artist: "Coldplay") && asked(.any, " Yellow ", artist: "Coldplay") == .song(title: "Yellow", artist: "Coldplay"), "a song by someone")
expect(asked(.song, "Preferiti", artist: "Tizio") == .song(title: "Preferiti", artist: "Tizio"), "an artist said makes it a song")
expect(asked(.artist, "Coldplay") == .artist("Coldplay") && asked(artist: "Coldplay") == .artist("Coldplay"), "an artist")
expect(asked(.album, "Parachutes", artist: "Coldplay") == .album("Parachutes Coldplay") && asked(album: "Parachutes") == .album("Parachutes"), "an album")
expect(asked(.genre, "jazz") == .genre("jazz") && asked(.genre) == .resume, "a genre")

print("CarPlayCheck: \(checks) checks passed")
