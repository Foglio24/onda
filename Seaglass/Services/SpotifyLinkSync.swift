import Foundation

/// A playlist's link to Spotify as the account keeps it (server/account/src/spotify.mjs), for the sync to go on from
/// there after Seaglass is installed again, and on the other devices. Nothing of the Spotify account is in it.
struct SyncedSpotifyLink: Codable, Equatable {
    var uri: String
    var name: String
    var byLink: Bool?
    /// Seconds since 1970, whole.
    var lastSync: Double?
    /// Each song's key and its YouTube Music song, two by two (see `SpotifyLink.Row`).
    var rows: [[String?]]

    init(_ link: SpotifyLink) {
        uri = link.uri
        name = link.name.utf16.count <= 500 ? link.name : String(link.name.prefix(40))
        byLink = link.byLink
        lastSync = link.lastSync.map { $0.timeIntervalSince1970.rounded(.down) }.flatMap { $0 > 0 ? $0 : nil }
        // A song the service would refuse is left out: the next sync finds it on Spotify, and here already.
        rows = link.rows.filter { row in
            row.key.utf16.count <= 1000 && row.videoId.map { $0.range(of: #"^[A-Za-z0-9_-]{11}$"#, options: .regularExpression) != nil } != false
        }.prefix(10_000).map { [$0.key, $0.videoId] }
    }

    var link: SpotifyLink {
        SpotifyLink(uri: uri, name: name, rows: rows.compactMap { row in
            guard row.count == 2, let key = row[0] else { return nil }
            return SpotifyLink.Row(key: key, videoId: row[1])
        }, lastSync: lastSync.map { Date(timeIntervalSince1970: $0) }, lastError: nil, byLink: byLink)
    }
}

/// The account's record: the links by their playlist, whose ID the service takes in lowercase.
struct SyncedSpotifyLinks: Codable, Equatable {
    var links: [String: SyncedSpotifyLink]

    static func key(_ id: UUID) -> String { id.uuidString.lowercased() }

    /// What the service takes: links to a Spotify playlist or to the liked songs, and not too much. Past it, the longest
    /// playlists go without their songs, and the first sync after a new installation looks for them again.
    func uploadable(_ bytes: Int = SyncedSpotifyLinks.bytes) -> SyncedSpotifyLinks {
        func size(_ links: SyncedSpotifyLinks) -> Int { (try? JSONEncoder().encode(links).count) ?? 0 }
        var result = SyncedSpotifyLinks(links: links.filter {
            $0.value.uri.range(of: #"^spotify:(playlist:[A-Za-z0-9]{1,64}|collection:tracks)$"#, options: .regularExpression) != nil
        })
        var longest = result.links.sorted { ($0.value.rows.count, $0.key) > ($1.value.rows.count, $1.key) }.map(\.key)
        while !longest.isEmpty, size(result) > bytes { result.links[longest.removeFirst()]?.rows = [] }
        return result
    }

    static let bytes = 1_800_000
}

/// Merges the links on this device with the account's, against the ones this device had when the two last agreed
/// (`base`: each one's Spotify address; nil: they never did). As the library's merge, a link is taken away only if its user
/// took it away, here or on another device. The rest is each playlist's last sync, whichever device made it.
enum SpotifyLinkMerge {
    /// `exists`: the playlist is in the library here. An account's link to one that isn't (another device has just made it,
    /// and its songs are still on their way) stays in the account, and isn't used here.
    static func merge(local: [UUID: SpotifyLink], base: [UUID: String]?, remote: [UUID: SyncedSpotifyLink],
                      exists: (UUID) -> Bool) -> (local: [UUID: SpotifyLink], account: [UUID: SyncedSpotifyLink]) {
        var here: [UUID: SpotifyLink] = [:]
        var account: [UUID: SyncedSpotifyLink] = [:]
        for id in Set(local.keys).union(remote.keys) {
            let before = base?[id]
            switch (local[id], remote[id]) {
            case let (mine?, theirs?):
                let link = merge(mine, theirs, before: before)
                here[id] = link
                account[id] = SyncedSpotifyLink(link)
            case let (mine?, nil):
                // Unlinked on another device; linked to something else here since, it stays.
                if let before, before == mine.uri { continue }
                here[id] = mine
                account[id] = SyncedSpotifyLink(mine)
            case let (nil, theirs?):
                // Unlinked here, or its playlist deleted; linked to something else on another device since, it comes back.
                if let before, before == theirs.uri { continue }
                account[id] = theirs
                if exists(id) { here[id] = theirs.link }
            case (nil, nil): break
            }
        }
        return (here, account)
    }

    private static func merge(_ mine: SpotifyLink, _ theirs: SyncedSpotifyLink, before: String?) -> SpotifyLink {
        let known = theirs.link
        if mine.uri != known.uri {
            // Linked again, on one of the two: that one. On both, or never compared: the last synced.
            if before == known.uri { return mine }
            if before == mine.uri { return known }
        }
        // (The account's date has no fractions: this device's own sync isn't older than itself.)
        guard let synced = known.lastSync, synced > mine.lastSync ?? .distantPast else { return mine }
        var link = known
        // Sent without its songs, being too long (see `SyncedSpotifyLinks.uploadable`).
        if link.rows.isEmpty, link.uri == mine.uri { link.rows = mine.rows }
        return link
    }
}
