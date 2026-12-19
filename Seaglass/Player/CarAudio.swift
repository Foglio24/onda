import Foundation

/// Where the driver sits, for "Posto di guida" in "Modalità auto" (see `SoundProcessor`).
enum CarSeat: Int, Sendable, CaseIterable {
    /// No alignment: the same for every seat.
    case all = 0
    /// The driver sits on the left (traffic on the right, as in Italy): the left speakers are nearer.
    case left = 1
    /// The driver sits on the right (traffic on the left, as in the UK and Japan).
    case right = 2

    /// How much sooner the nearer side's sound reaches the driver, in seconds: the front doors are
    /// about 0.8 m and 1.3 m away, half a metre apart at 343 m/s. Delaying the nearer side by as much
    /// brings a voice from the driver's door back to the middle of the dashboard, as the time alignment
    /// of a car's sound processor does.
    static let delay = 0.001_4

    /// Where the driver sits in the device's region: on the right where traffic keeps left.
    static func standard(region: String?) -> CarSeat {
        guard let region else { return .left }
        return keepsLeft.contains(region.uppercased()) ? .right : .left
    }

    static var standard: CarSeat { standard(region: Locale.current.region?.identifier) }

    /// The regions where traffic keeps left (their cars have the wheel on the right).
    static let keepsLeft: Set<String> = [
        "AG", "AI", "AU", "BB", "BD", "BM", "BN", "BS", "BT", "BW", "CC", "CK", "CX", "CY", "DM", "FJ", "FK", "GB",
        "GD", "GG", "GY", "HK", "ID", "IE", "IM", "IN", "JE", "JM", "JP", "KE", "KI", "KN", "KY", "LC", "LK", "LS",
        "MO", "MS", "MT", "MU", "MV", "MW", "MY", "MZ", "NA", "NF", "NP", "NR", "NU", "NZ", "PG", "PK", "SB", "SC",
        "SG", "SH", "SR", "SZ", "TC", "TH", "TL", "TO", "TT", "TV", "TZ", "UG", "VC", "VG", "VI", "WS", "ZA", "ZM",
        "ZW",
    ]
}

/// Recognizes a car's Bluetooth by the name it gives ("Uconnect 5170", "Audi MMI 3815", "VW BT 1234",
/// "BMW 12345", "My Car"), so that "Modalità auto" comes on by itself. Short or common words (brands
/// such as "Kia" or "Seat", Ford's "SYNC") count only as whole words, so JBL's "Synchros" isn't a
/// Ford; long names count anywhere. A car this misses, or headphones it takes for a car, are set right
/// in Settings, per device.
enum CarNames {
    static let words: Set<String> = [
        "abarth", "acura", "alfa", "audi", "bmw", "buick", "byd", "cadillac", "car", "chevrolet", "chevy", "cupra",
        "dacia", "dodge", "fiat", "ford", "honda", "infiniti", "jaguar", "jeep", "kia", "lancia", "lexus", "lincoln",
        "mazda", "mbux", "mmi", "nissan", "opel", "pcm", "polestar", "porsche", "seat", "skoda", "subaru", "suzuki",
        "sync", "tesla", "toyota", "volvo", "vw",
    ]
    static let fragments = [
        "blueme", "caraudio", "carkit", "carmultimedia", "carstereo", "chrysler", "citroen", "handsfreelink",
        "hondalink", "hyundai", "intellilink", "landrover", "maserati", "mbbluetooth", "medianav", "mercedes",
        "mitsubishi", "nissanconnect", "peugeot", "rangerover", "renault", "uconnect", "volkswagen",
    ]

    static func matches(_ name: String) -> Bool {
        let folded = name.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).lowercased()
        var joined = ""
        var parts: [String] = []
        var part = ""
        var partIsDigits = false
        for scalar in folded.unicodeScalars {
            guard CharacterSet.alphanumerics.contains(scalar) else {
                if !part.isEmpty { parts.append(part) }
                part = ""
                continue
            }
            joined.unicodeScalars.append(scalar)
            // "UConnect5170" is the word "uconnect" and a number.
            let isDigit = CharacterSet.decimalDigits.contains(scalar)
            if !part.isEmpty, isDigit != partIsDigits {
                parts.append(part)
                part = ""
            }
            part.unicodeScalars.append(scalar)
            partIsDigits = isDigit
        }
        if !part.isEmpty { parts.append(part) }
        return parts.contains { words.contains($0) } || fragments.contains { joined.contains($0) }
    }
}
