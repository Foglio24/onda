import Foundation

/// Version numbers as the app and GitHub tags write them ("1.5.0", "v1.5.0").
enum AppVersion {
    static func components(_ version: String) -> [Int] {
        version.trimmingCharacters(in: .whitespaces)
            .drop { $0 == "v" || $0 == "V" }
            .split(separator: ".")
            .map { Int($0.prefix { $0.isNumber }) ?? 0 }
    }

    /// True when `candidate` is a later version than `current` ("1.10.0" is later than "1.9.2").
    static func isNewer(_ candidate: String, than current: String) -> Bool {
        let new = components(candidate)
        let old = components(current)
        for index in 0..<max(new.count, old.count) {
            let a = index < new.count ? new[index] : 0
            let b = index < old.count ? old[index] : 0
            if a != b { return a > b }
        }
        return false
    }
}

/// A release body from GitHub (Markdown), split into the blocks the update sheet shows.
enum ReleaseNoteBlock: Equatable {
    case heading(String)
    /// `level` 0 for top-level items, 1 for items nested under them, and so on.
    case bullet(String, level: Int)
    case paragraph(String)

    static func parse(_ markdown: String) -> [ReleaseNoteBlock] {
        markdown.components(separatedBy: .newlines).compactMap { line in
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            guard !trimmed.isEmpty else { return nil }
            if trimmed.hasPrefix("#") {
                return .heading(trimmed.drop { $0 == "#" }.trimmingCharacters(in: .whitespaces))
            }
            if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") {
                let indent = line.prefix { $0 == " " }.count
                return .bullet(String(trimmed.dropFirst(2)), level: min(indent / 2, 3))
            }
            return .paragraph(trimmed)
        }
    }
}

/// The small description file each release carries beside its files (`Seaglass-release.json`, written
/// by `Tools/release_manifest.py`): the version, its notes, and each file's size and SHA-256. The
/// updater reads it from the latest release's downloads, which GitHub serves without the limit of its
/// API (60 requests an hour for each network's address, shared by every app and device on it).
/// Nothing in it is trusted as an address: the files' links are built from the tag, on this repository.
struct ReleaseManifest: Decodable, Equatable {
    struct Asset: Decodable, Equatable {
        let name: String
        let size: Int
        /// "sha256:…", as GitHub's API gives it.
        let digest: String
    }

    let tag: String
    let notes: String
    let assets: [Asset]

    /// The manifest, if it is one: a tag that is only "v" and a version number, and files with plain names.
    static func parse(_ data: Data) -> ReleaseManifest? {
        guard let manifest = try? JSONDecoder().decode(ReleaseManifest.self, from: data),
              manifest.tag.range(of: #"^v\d+(\.\d+){0,3}$"#, options: .regularExpression) != nil,
              manifest.assets.allSatisfy({ $0.name.range(of: #"^[A-Za-z0-9._-]+$"#, options: .regularExpression) != nil
                  && $0.size > 0 && $0.digest.range(of: #"^sha256:[0-9a-f]{64}$"#, options: .regularExpression) != nil })
        else { return nil }
        return manifest
    }

    /// Where a file of this release is downloaded from.
    func url(of asset: Asset, repository: String) -> URL? {
        URL(string: "https://github.com/\(repository)/releases/download/\(tag)/\(asset.name)")
    }
}
