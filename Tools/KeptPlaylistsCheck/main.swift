// What "Scarica i nuovi brani" downloads, and what it never brings back.
import Foundation

var failures = 0
func check(_ good: Bool, _ what: String) {
    print("\(good ? "ok  " : "FAIL") \(what)")
    if !good { failures += 1 }
}

var device: Set<String> = ["a", "b", "x"]
let isDownloaded = { (id: String) in device.contains(id) }
var library = ["one": ["a", "b"], "two": ["x", "y"], "single": ["x"], KeptPlaylists.liked: ["a", "q"]]

var kept = KeptPlaylists()
kept.start(library, isDownloaded: isDownloaded)
check(kept.keeps("one") && !kept.keeps("two") && !kept.keeps("single") && !kept.keeps(KeptPlaylists.liked), "a playlist already whole on the device is kept, one song isn't a playlist")
check(kept.due(library, isDownloaded: isDownloaded).isEmpty, "nothing new, nothing to download")

library["one"] = ["n", "a", "b"]
check(kept.due(library, isDownloaded: isDownloaded) == ["n"], "a new song is due")
check(kept.due(library, isDownloaded: isDownloaded) == ["n"], "and still is while it isn't here")
device.insert("n")
check(kept.due(library, isDownloaded: isDownloaded).isEmpty, "until it has downloaded")

kept.left(["n"], of: library)
device.remove("n")
check(kept.keeps("one") && kept.due(library, isDownloaded: isDownloaded).isEmpty, "a song the user deletes doesn't come back")
library["one"] = ["a", "b"]
_ = kept.due(library, isDownloaded: isDownloaded)
library["one"] = ["a", "b", "n"]
check(kept.due(library, isDownloaded: isDownloaded) == ["n"], "unless it's taken away and added again")
kept.left(["n"], of: library)
check(kept.due(library, isDownloaded: isDownloaded).isEmpty, "a download the user stops isn't started again")

kept.asked(["y", "x"], of: library)
check(kept.keeps("two") && kept.due(library, isDownloaded: isDownloaded) == ["y"], "a playlist downloaded whole is kept, and finishes what was cut off")
kept.asked(["x"], of: library)
check(!kept.keeps("single"), "one song asked for is only that song")
kept.left(["x", "y", "z"], of: library)
check(!kept.keeps("two") && kept.keeps("one"), "a playlist whose downloads are deleted isn't kept any more")

kept.keep("two", true, songs: library["two"]!)
check(kept.due(library, isDownloaded: isDownloaded).isEmpty, "the switch is for the songs to come")
library["two"] = ["x", "y", "w"]
library["one"] = ["a", "w", "b", "n"]
check(kept.due(library, isDownloaded: isDownloaded) == ["w"], "a song in two playlists downloads once")
let again = try! JSONDecoder().decode(KeptPlaylists.self, from: JSONEncoder().encode(kept))
check(again == kept, "it's the same when read back")
library["two"] = nil
_ = kept.due(library, isDownloaded: isDownloaded)
check(!kept.keeps("two"), "a deleted playlist is forgotten")
kept.left(nil, of: library)
check(!kept.keeps("one"), "with every download deleted nothing is kept")
device = ["a", "b", "w", "n"]
kept.start(library, isDownloaded: isDownloaded)
check(!kept.keeps("one"), "the first look is only the first time")

print(failures == 0 ? "All passed" : "\(failures) failed")
exit(failures == 0 ? 0 : 1)
