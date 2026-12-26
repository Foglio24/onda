// Tests how the library on a device and the account's are merged (LibraryMerge), and what is
// sent to the account service (SyncLimits). Run from the repository root:
// bash Tools/AccountSyncCheck/run.sh
import Foundation

var checks = 0
func expect(_ condition: @autoclosure () -> Bool, _ message: String) {
    checks += 1
    guard condition() else {
        fputs("FAIL: \(message)\n", stderr)
        exit(1)
    }
}

func song(_ n: Int) -> Track {
    let id = String(format: "song%07d", n)
    var track = Track(videoId: id, title: "Song \(n)", artists: ["Artist \(n)"], album: "Album", duration: 200,
                      artworkURL: URL(string: "https://lh3.googleusercontent.com/\(n)"))
    track.artistID = "UC\(n)"
    return track
}
func ids(_ tracks: [Track]) -> [String] { tracks.map(LibraryMerge.key) }
func snapshot(liked: [Track] = [], playlists: [SyncedPlaylist] = [], history: [Track] = [],
              preferences: [String: SyncValue]? = nil) -> LibrarySnapshot {
    LibrarySnapshot(liked: liked, playlists: playlists, history: history, preferences: preferences)
}

let a = song(1), b = song(2), c = song(3), d = song(4), e = song(5)

// First sync with an account: nothing is lost, from either side.
var merged = LibraryMerge.merge(local: snapshot(liked: [a, b]), base: nil, remote: snapshot(liked: [c, b]))
expect(ids(merged.liked) == ids([a, b, c]), "First sync joins both libraries")
merged = LibraryMerge.merge(local: snapshot(liked: [a]), base: nil, remote: nil)
expect(ids(merged.liked) == ids([a]), "An empty account keeps the device's library")

// One side changed: the other follows, removals included.
let base = snapshot(liked: [a, b, c])
merged = LibraryMerge.merge(local: base, base: base, remote: snapshot(liked: [d, a, c]))
expect(ids(merged.liked) == ids([d, a, c]), "Another device's like and unlike arrive")
merged = LibraryMerge.merge(local: snapshot(liked: [e, a, c]), base: base, remote: base)
expect(ids(merged.liked) == ids([e, a, c]), "This device's changes are kept when the account didn't change")

// Both changed: each side's additions and removals.
merged = LibraryMerge.merge(local: snapshot(liked: [e, a, b]), base: base, remote: snapshot(liked: [d, a, c, b]))
expect(ids(merged.liked) == ids([d, e, a, b]), "Both devices' likes are kept, both removals applied")
expect(!ids(merged.liked).contains(LibraryMerge.key(c)), "A song unliked here doesn't come back")

// A library emptied at once on the account isn't taken as deletions.
merged = LibraryMerge.merge(local: base, base: base, remote: .empty)
expect(ids(merged.liked) == ids([a, b, c]), "An emptied account doesn't empty the device")

// Playlists.
let mix = SyncedPlaylist(id: UUID(), title: "Mix", tracks: [a, b])
let road = SyncedPlaylist(id: UUID(), title: "Road", tracks: [c])
let pBase = snapshot(playlists: [mix, road])
var renamed = mix; renamed.title = "Summer Mix"
var grown = mix; grown.tracks = [a, b, d]
merged = LibraryMerge.merge(local: snapshot(playlists: [grown, road]), base: pBase, remote: snapshot(playlists: [renamed, road]))
expect(merged.playlists.count == 2 && merged.playlists[0].title == "Summer Mix" && ids(merged.playlists[0].tracks) == ids([a, b, d]),
       "A rename on one device and new songs on the other are both kept")
var reordered = mix; reordered.tracks = [b, a]
merged = LibraryMerge.merge(local: pBase, base: pBase, remote: snapshot(playlists: [reordered, road]))
expect(ids(merged.playlists[0].tracks) == ids([b, a]), "A reorder on another device arrives")
merged = LibraryMerge.merge(local: pBase, base: pBase, remote: snapshot(playlists: [mix]))
expect(merged.playlists.map(\.id) == [mix.id], "A playlist deleted on another device goes")
merged = LibraryMerge.merge(local: snapshot(playlists: [mix, SyncedPlaylist(id: road.id, title: "Road", tracks: [c, e])]),
                            base: pBase, remote: snapshot(playlists: [mix]))
expect(merged.playlists.map(\.id) == [mix.id, road.id], "A playlist changed here survives its deletion elsewhere")
merged = LibraryMerge.merge(local: snapshot(playlists: [mix]), base: pBase, remote: pBase)
expect(merged.playlists.map(\.id) == [mix.id], "A playlist deleted here stays deleted")
let fresh = SyncedPlaylist(id: UUID(), title: "New", tracks: [e])
merged = LibraryMerge.merge(local: pBase, base: pBase, remote: snapshot(playlists: [fresh, mix, road]))
expect(merged.playlists.map(\.id) == [fresh.id, mix.id, road.id], "A new playlist from another device arrives on top")

// History: newest first, capped.
let long = (0..<250).map(song)
merged = LibraryMerge.merge(local: snapshot(history: Array(long.prefix(150))), base: nil,
                            remote: snapshot(history: Array(long.suffix(150))))
expect(merged.history.count == LibraryMerge.historyLimit, "The history stays within its limit")

// Preferences: the account's on a new device, then each side's changes.
merged = LibraryMerge.merge(local: snapshot(preferences: ["playback.crossfade": .number(4), "theme.accent": .string("pink")]),
                            base: nil, remote: snapshot(preferences: ["playback.crossfade": .number(8)]))
expect(merged.preferences?["playback.crossfade"] == .number(8) && merged.preferences?["theme.accent"] == .string("pink"),
       "A new device takes the account's preferences and keeps its others")
let prefBase = snapshot(preferences: ["audio.spatial": .bool(false), "theme.accent": .string("pink")])
merged = LibraryMerge.merge(local: snapshot(preferences: ["audio.spatial": .bool(true), "theme.accent": .string("pink")]),
                            base: prefBase,
                            remote: snapshot(preferences: ["audio.spatial": .bool(false), "theme.accent": .string("blue")]))
expect(merged.preferences == ["audio.spatial": .bool(true), "theme.accent": .string("blue")], "Each side's preference changes are kept")

// What's sent: songs the service would refuse stay on the device, out of the upload.
var noTitle = song(9); noTitle.title = " "
var lastfm = Track(videoId: nil, title: "Old Song", artists: ["Someone"])
var oddVideo = song(10); oddVideo.videoId = "not-a-video-id"
var plainArtwork = song(11); plainArtwork.artworkURL = URL(string: "http://example.com/a.jpg")
let upload = SyncLimits.uploadable(snapshot(liked: [a, noTitle, lastfm, oddVideo, plainArtwork],
                                            playlists: [SyncedPlaylist(id: mix.id, title: "  ", tracks: [a])]))
expect(ids(upload.liked) == ids([a, lastfm, plainArtwork]), "Only songs the service takes are sent")
expect(upload.liked[2].artworkURL == nil, "Artwork that isn't https is left out")
expect(upload.playlists[0].title == "Playlist", "A blank playlist name is sent as a name")
// Which song it was on Spotify: how a playlist is told on the user's other devices (SpotifyLink.rows(recognizing:in:)).
let imported = a.retainingIdentity(of: Track(videoId: nil, title: "Spotify's title", artists: ["Someone"]))
expect(SyncLimits.uploadable(snapshot(liked: [imported])).liked.first?.sourceIDs == ["someone|spotify's title"],
       "An imported song keeps its Spotify identity in the account")
merged = LibraryMerge.merge(local: snapshot(liked: [a, noTitle]), base: upload, remote: upload)
expect(ids(merged.liked) == ids([a, noTitle]), "A song never sent isn't removed from the device")

// The JSON the service reads and returns.
let encoded = try JSONEncoder().encode(snapshot(liked: [a], playlists: [mix], preferences: ["audio.spatial": .bool(true), "playback.crossfade": .number(6)]))
let object = try JSONSerialization.jsonObject(with: encoded) as? [String: Any]
let playlistID = ((object?["playlists"] as? [[String: Any]])?.first?["id"] as? String) ?? ""
expect(playlistID == mix.id.uuidString.lowercased(), "Playlist identifiers are sent lowercase")
let fromService = """
{"liked":[{"id":"song0000001","videoId":"song0000001","title":"Song 1","artist":"Artist 1","primaryArtist":"Artist 1",
"album":null,"duration":null,"artworkURL":null,"sourceIDs":null,"artistID":null,"albumID":null,"podcastID":null}],
"playlists":[{"id":"\(mix.id.uuidString.lowercased())","title":"Mix","tracks":[]}],"history":[],
"preferences":{"audio.spatial":true,"playback.crossfade":6,"theme.accent":"blue"}}
"""
let decoded = try JSONDecoder().decode(LibrarySnapshot.self, from: Data(fromService.utf8))
expect(decoded.liked.first?.videoId == "song0000001" && decoded.playlists.first?.id == mix.id, "The service's JSON reads back")
expect(decoded.preferences?["audio.spatial"] == .bool(true) && decoded.preferences?["playback.crossfade"] == .number(6),
       "Booleans and numbers keep their type")
let older = try JSONDecoder().decode(LibrarySnapshot.self, from: Data(#"{"liked":[],"playlists":[],"history":[]}"#.utf8))
expect(older.preferences == nil, "Snapshots from before preferences still read")

// The free Premium trial: what the service says of it, and that its Premium ends by itself, offline too.
let now = Date(timeIntervalSince1970: 1_800_000_000)
func trial(_ json: String) throws -> PremiumTrial { try JSONDecoder().decode(PremiumTrial.self, from: Data(json.utf8)) }
let offered = try trial(#"{"available":true,"active":false,"endsAt":null,"days":7}"#)
expect(offered.isAvailable && !offered.isActive && !offered.hasEnded && offered.days == 7, "The trial is offered")
let running = try trial(#"{"available":false,"active":true,"endsAt":1800000060,"days":7}"#)
expect(running.isActive && running.end == Date(timeIntervalSince1970: 1_800_000_060), "The trial runs until its end")
expect(PremiumTrial.premiumHolds(true, trial: running, now: now), "Premium during the trial")
expect(!PremiumTrial.premiumHolds(true, trial: running, now: now.addingTimeInterval(60)), "The trial's Premium ends by itself")
let ended = try trial(#"{"available":false,"active":false,"endsAt":1700000000,"days":7}"#)
expect(ended.hasEnded && PremiumTrial.premiumHolds(true, trial: ended, now: now), "A paid Premium doesn't end with an old trial")
expect(!PremiumTrial.premiumHolds(false, trial: offered, now: now), "An offered trial isn't Premium")
expect(PremiumTrial.premiumHolds(true, trial: nil, now: now), "A service without trials still gives Premium")
let endless = try trial(#"{"active":true}"#)
expect(!PremiumTrial.premiumHolds(true, trial: endless, now: now), "A trial without an end isn't Premium")

// What the app says of itself to the service, which reads exactly this form (server/account/src/activity.mjs).
expect(AppHeader.value(platform: .iphone, version: "1.53.0", look: "onda") == "iphone/1.53.0; look=onda", "Platform, version and look")
expect(AppHeader.value(platform: .mac, version: "1.53.0", look: "a new look") == "mac/1.53.0", "A look the service doesn't know is left out")
expect(AppHeader.value(platform: .ipad, version: "1.53.0", look: nil) == "ipad/1.53.0; look=seaglass", "The look nobody changed")

// The account's welcome screen: when it is due, and that it never insists.
let day: TimeInterval = 86_400
func welcomeIsDue(signedIn: Bool = false, serviceAnswers: Bool = true, shownAt: Date?) -> Bool {
    AccountWelcome.isDue(signedIn: signedIn, serviceAnswers: serviceAnswers, shownAt: shownAt, now: now)
}
expect(welcomeIsDue(shownAt: nil), "Shown to who never saw it: a new installation, or after an update")
expect(!welcomeIsDue(signedIn: true, shownAt: nil), "Never to who has an account")
expect(!welcomeIsDue(serviceAnswers: false, shownAt: nil), "Not offline, or while the service doesn't answer")
expect(!welcomeIsDue(shownAt: now.addingTimeInterval(-60)), "Not at the next opening, after \"Più tardi\"")
expect(!welcomeIsDue(shownAt: now.addingTimeInterval(-7 * day + 1)), "Not within the week")
expect(welcomeIsDue(shownAt: now.addingTimeInterval(-7 * day)), "Again after a week")
expect(welcomeIsDue(shownAt: now.addingTimeInterval(30 * day)), "A clock that was ahead doesn't hide it for good")

print("AccountSyncCheck: \(checks) checks passed")
