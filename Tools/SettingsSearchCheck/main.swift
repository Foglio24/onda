import Foundation

var failures = 0
func expect(_ condition: Bool, _ name: String) {
    print(condition ? "ok   \(name)" : "FAIL \(name)")
    if !condition { failures += 1 }
}
func finds(_ query: String, _ title: String) -> Bool { SettingsSearch.matches(query, [title]) }

// The same cases as the Kotlin apps' SettingsSearchTest.
expect(finds("bassi", "Passaggio dei bassi") && finds("  BASSI passaggio ", "Passaggio dei bassi"), "words in any order and case")
expect(finds("qualita", "Qualità") && finds("mélange", "Melange"), "with or without accents")
expect(finds("dell’inter", "Stile dell'interfaccia"), "the apostrophe the keyboard writes")
expect(finds("歌詞", "歌詞のソース") && finds("ＷＩ", "Wi-Fi"), "Japanese, and letters of another width")
expect(!finds("bassi alti", "Passaggio dei bassi") && !finds("", "Audio") && !finds("  ", "Audio"), "every word, and nothing for nothing")
expect(SettingsSearch.matches("audio zoom", ["Audio", "Zoom"]), "several titles together")
exit(failures == 0 ? 0 : 1)
