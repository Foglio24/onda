import Foundation

var failures = 0
func expect(_ value: @autoclosure () -> Bool, _ message: String) {
    if value() { print("ok   \(message)") }
    else { failures += 1; print("FAIL \(message)") }
}
func song(_ id: String) -> Track { Track(videoId: id, title: "Song \(id)", artists: ["Artist"]) }
func data(_ text: String) -> Data { Data(text.utf8) }

// The playlists: broken entries are skipped, the liked videos are left to the sheet.
let listing = YouTubeAccountData.listing(from: data("""
{"channel":"A channel","liked":"LL","playlists":[
  {"id":"PLaaaaaaaaaaaaaaaa","title":" Road trip ","count":42,"privacy":"private","thumbnail":"https://i.ytimg.com/vi/x/mqdefault.jpg"},
  {"id":"PLaaaaaaaaaaaaaaaa","title":"The same again","count":1},
  {"id":"bad id!","title":"Not an id"},
  {"id":"PLbbbbbbbbbbbbbbbb","title":""},
  {"id":"PLcccccccccccccccc","title":"No count","count":null,"thumbnail":"http://insecure.example/x.jpg"},
  {"id":"PLdddddddddddddddd","title":"A Bool is no count","count":true},
  {"id":"LL","title":"Liked, listed by the sheet itself"},
  "not an object", null
]}
"""))
expect(listing?.channel == "A channel", "the channel's name is read")
expect(listing?.playlists.map(\.id) == ["PLaaaaaaaaaaaaaaaa", "PLcccccccccccccccc", "PLdddddddddddddddd"],
       "playlists without an id or a title, repeated ones and LL are skipped")
expect(listing?.playlists.first?.title == "Road trip" && listing?.playlists.first?.count == 42,
       "a playlist's title is trimmed and its count read")
expect(listing?.playlists.first?.thumbnail?.absoluteString == "https://i.ytimg.com/vi/x/mqdefault.jpg", "an https thumbnail is kept")
expect(listing?.playlists[1].count == nil && listing?.playlists[1].thumbnail == nil, "a null count and an http thumbnail are dropped")
expect(listing?.playlists[2].count == nil, "a Bool isn't a count")
let empty = YouTubeAccountData.listing(from: data(#"{"channel":null}"#))
expect(empty?.channel == nil && empty?.playlists.isEmpty == true, "an answer without playlists is an empty list")
expect(YouTubeAccountData.listing(from: data("[1,2]")) == nil && YouTubeAccountData.listing(from: data("{not json")) == nil,
       "an answer that isn't an object is no list, not a crash")

// The songs of a playlist and the next page.
let page = YouTubeAccountData.page(from: data("""
{"id":"PLaaaaaaaaaaaaaaaa","next":"CDIQAA","tracks":[
  {"videoId":"abcdefghijk","title":"First song","artist":"First artist","thumbnail":"https://i.ytimg.com/vi/abcdefghijk/mqdefault.jpg"},
  {"videoId":"short","title":"Not a video id"},
  {"videoId":"bcdefghijkl","title":"No artist"},
  {"videoId":"cdefghijklm"},
  {"title":"No id"}
]}
"""))
expect(page?.next == "CDIQAA", "the next page is read")
expect(page?.tracks.map { $0.videoId ?? "" } == ["abcdefghijk", "bcdefghijkl"], "songs without a valid id or a title are skipped")
expect(page?.tracks.first?.primaryArtist == "First artist"
       && page?.tracks.first?.artworkURL?.absoluteString == "https://i.ytimg.com/vi/abcdefghijk/mqdefault.jpg",
       "a song's artist and thumbnail are read")
expect(page?.tracks.last?.primaryArtist == "", "a song without an artist keeps none")
expect(YouTubeAccountData.page(from: data(#"{"tracks":[],"next":null}"#))?.next == nil, "the last page has no next")

// Imported again: only the songs added on YouTube since, once each; nothing comes back or goes.
let existing = ["aaaaaaaaaaa", "bbbbbbbbbbb", "xxxxxxxxxxx"].map(song)
let seen: Set<String> = ["aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc"]
let incoming = ["ccccccccccc", "ddddddddddd", "xxxxxxxxxxx", "ddddddddddd", "eeeeeeeeeee"].map(song)
let added = YouTubeAccountData.additions(to: existing, from: incoming, seen: seen)
expect(added.map { $0.videoId ?? "" } == ["ddddddddddd", "eeeeeeeeeee"],
       "a song removed in Seaglass stays out, one already there isn't repeated, new ones come once each")
expect(YouTubeAccountData.additions(to: existing, from: existing, seen: seen.union(["xxxxxxxxxxx"])).isEmpty,
       "nothing new adds nothing")

// The record of imports survives a round trip.
let link = YouTubeAccountData.Link(playlist: UUID(), seen: ["abcdefghijk", "bcdefghijkl"])
let encoded = try! JSONEncoder().encode(["PLaaaaaaaaaaaaaaaa": link])
expect((try? JSONDecoder().decode([String: YouTubeAccountData.Link].self, from: encoded))?["PLaaaaaaaaaaaaaaaa"] == link,
       "the record of an import is read back as written")

// The service's refusals.
expect(YouTubeAccountData.problem(status: 401, code: nil) == .notSignedIn, "401 is signed out")
expect(YouTubeAccountData.problem(status: 409, code: "youtube_not_linked") == .notLinked, "not linked")
expect(YouTubeAccountData.problem(status: 409, code: "youtube_reconnect") == .reconnect, "to link again")
expect(YouTubeAccountData.problem(status: 503, code: "youtube_quota") == .quota, "the daily quota")
expect(YouTubeAccountData.problem(status: 503, code: "youtube_unconfigured") == .unavailable
       && YouTubeAccountData.problem(status: 0, code: nil) == .unavailable, "anything else is unavailable")

if failures > 0 {
    print("\(failures) check(s) failed")
    exit(1)
}
print("All YouTube import checks passed")
