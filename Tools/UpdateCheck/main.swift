// Tests version comparison and release-note parsing used by the in-app update check.
// Run from the repository root: bash Tools/UpdateCheck/run.sh
import CryptoKit
import Foundation

var checks = 0
func expect(_ condition: @autoclosure () -> Bool, _ message: String) {
    checks += 1
    guard condition() else {
        fputs("FAIL: \(message)\n", stderr)
        exit(1)
    }
}

expect(AppVersion.isNewer("v1.5.1", than: "1.5.0"), "a patch release is newer")
expect(AppVersion.isNewer("1.10.0", than: "1.9.2"), "versions compare as numbers, not text")
expect(AppVersion.isNewer("2", than: "1.9.9"), "a shorter version can be newer")
expect(!AppVersion.isNewer("v1.5.0", than: "1.5.0"), "the same version is not an update")
expect(!AppVersion.isNewer("1.5", than: "1.5.0"), "missing parts count as zero")
expect(!AppVersion.isNewer("1.4.9", than: "1.5.0"), "an older release is not an update")
expect(AppVersion.components("V1.6.0-beta") == [1, 6, 0], "suffixes after the number are ignored")

// run.sh builds this check for each distribution.
#if TESTFLIGHT
expect(Distribution.current == .testFlight, "TESTFLIGHT selects the edition for Apple review")
#elseif TESTFLIGHT_INTERNAL
expect(Distribution.current == .testFlightInternal, "TESTFLIGHT_INTERNAL selects the internal testing edition")
#else
expect(Distribution.current == .github, "any other build is GitHub's: the published IPA and the Mac app")
#endif
expect(Distribution.github.updatesItself && !Distribution.testFlight.updatesItself && !Distribution.testFlightInternal.updatesItself,
       "only the GitHub versions look for updates on GitHub")
expect(Distribution.github.allowsDownloads && Distribution.testFlightInternal.allowsDownloads && !Distribution.testFlight.allowsDownloads,
       "the complete editions include downloads")
expect(Distribution.github.sellsPremium && Distribution.testFlightInternal.sellsPremium && !Distribution.testFlight.sellsPremium,
       "the edition for Apple review has every feature open and nothing to buy")

let body = """
A new Home.\r
\r
## Changed\r
- **A new Home**, all on Liquid Glass:\r
  - **Quick access.** Tiles.\r
* Star bullets work too\r
### Install\r
**Full changelog:** https://github.com/Foglio24/onda/compare/v1.4.1...v1.5.0\r
"""
let blocks = ReleaseNoteBlock.parse(body)
expect(blocks == [
    .paragraph("A new Home."),
    .heading("Changed"),
    .bullet("**A new Home**, all on Liquid Glass:", level: 0),
    .bullet("**Quick access.** Tiles.", level: 1),
    .bullet("Star bullets work too", level: 0),
    .heading("Install"),
    .paragraph("**Full changelog:** https://github.com/Foglio24/onda/compare/v1.4.1...v1.5.0"),
], "release notes split into paragraphs, headings and nested bullets (CRLF too): \(blocks)")
expect(ReleaseNoteBlock.parse("").isEmpty, "an empty body has no blocks")

// The release's description file, as Tools/release_manifest.py wrote it (run.sh passes its path).
if CommandLine.arguments.count > 1, let data = FileManager.default.contents(atPath: CommandLine.arguments[1]) {
    let manifest = ReleaseManifest.parse(data)
    expect(manifest?.tag == "v1.38.1" && manifest?.notes == "## Fixed\n- Something.\n", "the manifest has the tag and the notes")
    expect(manifest?.assets.map(\.name) == ["Seaglass.ipa", "Seaglass-mac.zip"], "the manifest lists the release's files")
    let mac = manifest?.assets.last
    let expected = "sha256:" + SHA256.hash(data: Data("a mac app".utf8)).map { String(format: "%02x", $0) }.joined()
    expect(mac?.size == 9 && mac?.digest == expected, "each file has its size and SHA-256, as GitHub's API writes it")
    expect(mac.flatMap { manifest?.url(of: $0, repository: "Foglio24/onda") }?.absoluteString
           == "https://github.com/Foglio24/onda/releases/download/v1.38.1/Seaglass-mac.zip",
           "a file's link is built from the tag, on the repository")
} else {
    expect(false, "run.sh passes the manifest written by Tools/release_manifest.py")
}

func manifestData(tag: String = "v1.2.3", name: String = "Seaglass.ipa", size: Int = 10,
              digest: String = "sha256:" + String(repeating: "a", count: 64)) -> Data {
    let object: [String: Any] = ["tag": tag, "notes": "", "assets": [["name": name, "size": size, "digest": digest]]]
    return (try? JSONSerialization.data(withJSONObject: object)) ?? Data()
}
expect(ReleaseManifest.parse(manifestData()) != nil, "a well-formed manifest is read")
expect(ReleaseManifest.parse(manifestData(tag: "v1.2.3/../../evil")) == nil, "a tag that isn't a version is refused")
expect(ReleaseManifest.parse(manifestData(name: "../Seaglass.ipa")) == nil, "a file name with a path is refused")
expect(ReleaseManifest.parse(manifestData(digest: "md5:abc")) == nil, "a digest that isn't SHA-256 is refused")
expect(ReleaseManifest.parse(manifestData(size: 0)) == nil, "an empty file is refused")
expect(ReleaseManifest.parse(Data("<html>Not Found</html>".utf8)) == nil, "a page that isn't a manifest is ignored")

print("UpdateCheck: \(checks) checks passed")
