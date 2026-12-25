import Foundation

/// "Testo in lettere latine": Cyrillic, Greek and Korean lyrics as they sound, by tables of our own, so they
/// read the same here and in the Android and Windows apps; Chinese and Japanese as the system reads them. Arabic
/// and Hebrew aren't offered: they don't write their short vowels.
enum LyricsRomanizer {
    /// Each of `lines` in Latin letters, empty where the line already is; nil when no line needs it.
    /// `chinese` and `japanese` read those languages; without one, it isn't offered.
    static func romanize(_ lines: [String], chinese: ((String) -> String)? = nil,
                         japanese: ((String) -> String)? = nil) -> [String]? {
        let all = lines.joined(separator: "\n").unicodeScalars
        // A song with any kana is Japanese, whichever its other characters are.
        let isJapanese = all.contains(where: isKana)
        if isJapanese, japanese == nil { return nil }
        let table = cyrillicTable(String(all))
        let result = lines.map { line in
            var text = line
            if text.unicodeScalars.contains(where: isHangul) { text = korean(text) }
            if text.unicodeScalars.contains(where: isCyrillic) { text = cyrillic(text, table) }
            if text.unicodeScalars.contains(where: isGreek) { text = greek(text) }
            if text.unicodeScalars.contains(where: { isHan($0) || isKana($0) }), let read = isJapanese ? japanese : chinese {
                text = read(text)
            }
            return text == line ? "" : text
        }
        return result.contains { !$0.isEmpty } ? result : nil
    }

    private static func isKana(_ scalar: Unicode.Scalar) -> Bool { ("\u{3040}"..."\u{30ff}").contains(scalar) }

    private static func isHan(_ scalar: Unicode.Scalar) -> Bool {
        ("\u{4e00}"..."\u{9fff}").contains(scalar) || ("\u{3400}"..."\u{4dbf}").contains(scalar) || scalar == "\u{3005}"
            || ("\u{f900}"..."\u{faff}").contains(scalar) || ("\u{20000}"..."\u{323af}").contains(scalar)
    }

    private static func letters(_ pairs: String) -> [Unicode.Scalar: String] {
        let parts = pairs.split(separator: " ")
        var table: [Unicode.Scalar: String] = [:]
        for index in stride(from: 0, to: parts.count - 1, by: 2) {
            guard let letter = parts[index].unicodeScalars.first else { continue }
            table[letter] = parts[index + 1] == "-" ? "" : String(parts[index + 1])
        }
        return table
    }

    private static func lowercase(_ scalar: Unicode.Scalar) -> Unicode.Scalar {
        let mapping = scalar.properties.lowercaseMapping.unicodeScalars
        return mapping.count == 1 ? mapping.first ?? scalar : scalar
    }

    /// `latin` with `source`'s case: all of it when the letters beside are capitals too.
    private static func cased(_ latin: String, _ source: Unicode.Scalar, next: Unicode.Scalar?, before: Unicode.Scalar?) -> String {
        guard source.properties.isUppercase, let first = latin.first else { return latin }
        if next?.properties.isUppercase == true || (next?.properties.isAlphabetic != true && before?.properties.isUppercase == true) {
            return latin.uppercased()
        }
        return first.uppercased() + latin.dropFirst()
    }

    // MARK: Cyrillic

    private static func isCyrillic(_ scalar: Unicode.Scalar) -> Bool { ("\u{0400}"..."\u{04ff}").contains(scalar) }

    private struct Cyrillic {
        let letters: [Unicode.Scalar: String]
        var isRussian = false
    }

    private static let common = letters(
        "а a б b в v г g д d е e ж zh з z и i й y к k л l м m н n о o п p р r с s т t у u ф f х kh ц ts ч ch ш sh щ shch ъ - ы y ь - э e ю yu я ya ё yo "
            + "і i ї yi є ye ґ g ў u ј j љ lj њ nj ћ ć ђ đ џ dž ѓ gj ќ kj ѕ dz")
    private static let russian = Cyrillic(letters: common, isRussian: true)
    private static let ukrainian = Cyrillic(letters: common.merging(letters("г h и y х kh")) { $1 })
    private static let bulgarian = Cyrillic(letters: common.merging(letters("щ sht ъ a ь y х h")) { $1 })
    private static let serbian = Cyrillic(letters: common.merging(letters("ж ž ч č ш š ц c х h")) { $1 })

    /// The language, by the letters only it uses; Russian otherwise.
    private static func cyrillicTable(_ text: String) -> Cyrillic {
        let lower = Array(text.unicodeScalars.map(lowercase))
        func has(_ letters: String) -> Bool { lower.contains { letters.unicodeScalars.contains($0) } }
        if has("їєґ") || (has("і") && !has("ыэё")) { return ukrainian }
        if has("јљњћђџѓќѕ") { return serbian }
        let hardSign = lower.indices.contains { index in
            lower[index] == "ъ" && !(lower.indices.contains(index + 1) && "еёюя".unicodeScalars.contains(lower[index + 1]))
        }
        return !has("ыэё") && hardSign ? bulgarian : russian
    }

    private static func cyrillic(_ text: String, _ table: Cyrillic) -> String {
        let scalars = Array(text.precomposedStringWithCanonicalMapping.unicodeScalars)
        var result = ""
        for (index, scalar) in scalars.enumerated() {
            let lower = lowercase(scalar)
            guard var latin = table.letters[lower] else {
                result.unicodeScalars.append(scalar)
                continue
            }
            let before = index > 0 ? lowercase(scalars[index - 1]) : nil
            // Russian е is "ye" at the start of a word and after a vowel or a sign; Ukrainian ї is "i" after и (Kyiv).
            if table.isRussian, lower == "е", before.map({ !isCyrillic($0) || "аеёиоуыэюяъь".unicodeScalars.contains($0) }) ?? true { latin = "ye" }
            if lower == "ї", before == "и" { latin = "i" }
            result += cased(latin, scalar, next: index + 1 < scalars.count ? scalars[index + 1] : nil, before: index > 0 ? scalars[index - 1] : nil)
        }
        return result
    }

    // MARK: Greek

    private static func isGreek(_ scalar: Unicode.Scalar) -> Bool {
        ("\u{0370}"..."\u{03ff}").contains(scalar) || ("\u{1f00}"..."\u{1fff}").contains(scalar)
    }

    private static let greekLetters = letters(
        "α a β v γ g δ d ε e ζ z η i θ th ι i κ k λ l μ m ν n ξ x ο o π p ρ r σ s ς s τ t υ y φ f χ ch ψ ps ω o")

    private static func greek(_ text: String) -> String {
        // Apart from its accents, which say where a pair of vowels isn't one sound (άυ, αϊ).
        var letters: [(base: Unicode.Scalar, marks: [Unicode.Scalar])] = []
        for scalar in text.decomposedStringWithCanonicalMapping.unicodeScalars {
            if scalar.properties.generalCategory == .nonspacingMark, !letters.isEmpty {
                letters[letters.count - 1].marks.append(scalar)
            } else {
                letters.append((scalar, []))
            }
        }
        var result = ""
        var index = 0
        while index < letters.count {
            let letter = letters[index]
            let next = index + 1 < letters.count ? letters[index + 1] : nil
            let starts = index == 0 || !isGreek(letters[index - 1].base)
            var pair: String?
            if let next, !letter.marks.contains("\u{0301}"), !next.marks.contains("\u{0308}") {
                switch (lowercase(letter.base), lowercase(next.base)) {
                case ("ο", "υ"): pair = "ou"
                case ("α", "υ"), ("ε", "υ"), ("η", "υ"):
                    let after = index + 2 < letters.count ? lowercase(letters[index + 2].base) : nil
                    let voiceless = after.map { !isGreek($0) || "θκξπσςτφχψ".unicodeScalars.contains($0) } ?? true
                    pair = (greekLetters[lowercase(letter.base)] ?? "") + (voiceless ? "f" : "v")
                case ("γ", "γ"): pair = "ng"
                case ("γ", "ξ"): pair = "nx"
                case ("γ", "χ"): pair = "nch"
                case ("μ", "π"): pair = starts ? "b" : "mp"
                case ("ν", "τ"): pair = starts ? "d" : "nt"
                case ("γ", "κ"): pair = starts ? "g" : "gk"
                default: break
                }
            }
            let used = pair == nil ? 1 : 2
            if let latin = pair ?? greekLetters[lowercase(letter.base)] {
                result += cased(latin, letter.base, next: index + used < letters.count ? letters[index + used].base : nil,
                                before: index > 0 ? letters[index - 1].base : nil)
            } else {
                result.unicodeScalars.append(letter.base)
                result.unicodeScalars.append(contentsOf: letter.marks)
            }
            index += used
        }
        return result.precomposedStringWithCanonicalMapping
    }

    // MARK: Korean (the Revised Romanization, as it is spoken)

    private static func isHangul(_ scalar: Unicode.Scalar) -> Bool { ("\u{ac00}"..."\u{d7a3}").contains(scalar) }

    private static let initials = "g kk n d tt r m b pp s ss - j jj ch k t p h".split(separator: " ").map { $0 == "-" ? "" : String($0) }
    private static let vowels = "a ae ya yae eo e yeo ye o wa wae oe yo u wo we wi yu eu ui i".split(separator: " ").map(String.init)

    /// A syllable's last consonants: how they close it, and what is left to close it and what moves on before a vowel.
    private struct Final {
        let closed, stays, moves: String
        let h: Bool

        init(_ closed: String, _ stays: String, _ moves: String, h: Bool = false) {
            self.closed = closed
            self.stays = stays
            self.moves = moves
            self.h = h
        }
    }

    private static let finals = [
        Final("", "", ""), Final("k", "", "g"), Final("k", "", "kk"), Final("k", "k", "s"), Final("n", "", "n"), Final("n", "n", "j"),
        Final("n", "", "n", h: true), Final("t", "", "d"), Final("l", "", "r"), Final("k", "l", "g"), Final("m", "l", "m"), Final("l", "l", "b"),
        Final("l", "l", "s"), Final("l", "l", "t"), Final("p", "l", "p"), Final("l", "", "r", h: true), Final("m", "", "m"), Final("p", "", "b"),
        Final("p", "p", "s"), Final("t", "", "s"), Final("t", "", "ss"), Final("ng", "ng", ""), Final("t", "", "j"), Final("t", "", "ch"),
        Final("k", "", "k"), Final("t", "", "t"), Final("p", "", "p"), Final("", "", "", h: true),
    ]

    private static func korean(_ text: String) -> String {
        let scalars = Array(text.precomposedStringWithCanonicalMapping.unicodeScalars)
        var result = ""
        /// What the next syllable starts with, when the one before changed it.
        var carried: String?
        for (index, scalar) in scalars.enumerated() {
            guard isHangul(scalar) else {
                result.unicodeScalars.append(scalar)
                carried = nil
                continue
            }
            let code = Int(scalar.value) - 0xac00
            result += carried ?? initials[code / 588]
            carried = nil
            result += vowels[code % 588 / 28]
            let final = finals[code % 28]
            guard index + 1 < scalars.count, isHangul(scalars[index + 1]) else {
                result += final.closed
                continue
            }
            let next = Int(scalars[index + 1].value) - 0xac00
            let (close, open) = joined(final, initials[next / 588], beforeI: next % 588 / 28 == 20)
            result += close
            carried = open
        }
        return result
    }

    /// How `final` and the next syllable's `start` sound together: what closes the first, what opens the second.
    private static func joined(_ final: Final, _ start: String, beforeI: Bool) -> (String, String) {
        let closed = final.closed
        if start.isEmpty {
            // 같이 is "gachi": t and d soften before "i".
            if beforeI, final.stays != "l", final.moves == "d" { return (final.stays, "j") }
            if beforeI, final.stays != "l", final.moves == "t" { return (final.stays, "ch") }
            return (final.stays, final.moves)
        }
        if final.h {
            switch start {
            case "g": return (closed, "k")
            case "d": return (closed, "t")
            case "j": return (closed, "ch")
            case "s": return (closed, "ss")
            case "n": return closed == "l" ? ("l", "l") : ("n", "n")
            default: return (closed, start)
            }
        }
        if start == "h", final.moves == "j" { return (final.stays, "ch") }
        if start == "h", ["k", "t", "p"].contains(closed) { return (final.stays == "l" ? "l" : "", closed) }
        if start == "n" || start == "m" {
            switch closed {
            case "k": return ("ng", start)
            case "t": return ("n", start)
            case "p": return ("m", start)
            case "l" where start == "n": return ("l", "l")
            default: return (closed, start)
            }
        }
        if start == "r" {
            switch closed {
            case "": return ("", "r")
            case "k": return ("ng", "n")
            case "t": return ("n", "n")
            case "p": return ("m", "n")
            case "n", "l": return ("l", "l")
            default: return (closed, "n")
            }
        }
        return (closed, start)
    }
}

#if canImport(Darwin)
extension LyricsRomanizer {
    /// `lines` in Latin letters, Chinese and Japanese too.
    static func romanizeWithSystem(_ lines: [String]) -> [String]? {
        romanize(lines, chinese: { $0.applyingTransform(.mandarinToLatin, reverse: false) ?? $0 }, japanese: readJapanese)
    }

    /// The same, away from the main thread.
    static func latin(_ lines: [String]) async -> [String]? {
        guard !lines.isEmpty else { return nil }
        return await Task.detached(priority: .userInitiated) { romanizeWithSystem(lines) }.value
    }

    /// Japanese as it's read, by the system's dictionary: the one way to know how a kanji sounds.
    static func readJapanese(_ text: String) -> String {
        let string = text as NSString
        guard let tokenizer = CFStringTokenizerCreate(kCFAllocatorDefault, string as CFString, CFRange(location: 0, length: string.length),
                                                      kCFStringTokenizerUnitWordBoundary, Locale(identifier: "ja") as CFLocale) else { return text }
        var result = ""
        /// The word before ended in っ: the next one starts with a longer consonant ("itte"), with no space.
        var doubles = false
        var afterWord = false
        while !CFStringTokenizerAdvanceToNextToken(tokenizer).isEmpty {
            let range = CFStringTokenizerGetCurrentTokenRange(tokenizer)
            let token = string.substring(with: NSRange(location: range.location, length: range.length))
            guard token.unicodeScalars.contains(where: { isHan($0) || isKana($0) }),
                  var latin = CFStringTokenizerCopyCurrentTokenAttribute(tokenizer, kCFStringTokenizerAttributeLatinTranscription) as? String,
                  !latin.isEmpty else {
                // Latin words stand apart from the Japanese ones beside them; spaces and marks are as they are.
                if afterWord, token.first?.isLetter == true { result += " " }
                result += token
                afterWord = token.last?.isLetter == true
                doubles = false
                continue
            }
            switch token {
            // The particles, read otherwise than they're written.
            case "は" where afterWord: latin = "wa"
            case "へ" where afterWord: latin = "e"
            case "を": latin = "o"
            default: break
            }
            let small = token.hasSuffix("っ") || token.hasSuffix("ッ")
            if small, let cut = latin.range(of: "[~x']*tsu$", options: .regularExpression) { latin.removeSubrange(cut) }
            if doubles, let first = latin.first, !"aiueon".contains(first) {
                result += latin.hasPrefix("ch") ? "t" : String(first)
            } else if afterWord {
                result += " "
            }
            result += latin
            doubles = small
            afterWord = true
        }
        return result
    }
}
#endif
