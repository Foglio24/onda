import Foundation

/// Modalità serata: AutoMix pushed further, for an evening. It is separate from AutoMix's own settings
/// and off by default; while it is off nothing here is read and AutoMix plans as it always has.
///
/// On, it does three things, all before a transition is planned and none in how one is played:
/// - each transition is planned for the evening's moment (`PartyPhase`: its lengths in bars, its shapes,
///   which levels come first), with the same guards, thresholds and renderer as any AutoMix mix;
/// - the moment is chosen, or follows the evening's arc over the hours chosen (Aperitivo, then Pista,
///   then Picco);
/// - the queue's coming songs can be put in a DJ's order (`PartyOrder`): tempos close, keys that sit
///   together on the Camelot wheel, the energy rising in waves.
enum PartyMode {
    static let onKey = "party.on"
    /// Whether the moment follows the evening's arc (true) or stays where it was chosen.
    static let automaticKey = "party.automatic"
    /// How long the evening's arc lasts, in hours (`hourChoices`).
    static let hoursKey = "party.hours"
    /// The moment chosen by hand (`PartyPhase`'s raw value).
    static let phaseKey = "party.phase"
    /// Whether the coming songs are put in a DJ's order when the evening starts.
    static let reorderKey = "party.reorder"
    /// When the evening started (seconds since 1970), for its arc.
    static let startKey = "party.start"

    static let hourChoices = [1, 2, 3, 4]

    struct Settings: Equatable, Sendable {
        var on = false
        var automatic = true
        var hours = 2
        var phase = PartyPhase.floor
        var reorder = true
        var start: Date?

        /// As stored, read leniently: a value of the wrong kind or out of range is the default.
        static func read(_ defaults: UserDefaults = .standard) -> Settings {
            var settings = Settings()
            settings.on = defaults.object(forKey: onKey) as? Bool ?? false
            settings.automatic = defaults.object(forKey: automaticKey) as? Bool ?? true
            if let hours = defaults.object(forKey: hoursKey) as? Int, hourChoices.contains(hours) { settings.hours = hours }
            settings.phase = defaults.string(forKey: phaseKey).flatMap(PartyPhase.init(rawValue:)) ?? .floor
            settings.reorder = defaults.object(forKey: reorderKey) as? Bool ?? true
            if let seconds = defaults.object(forKey: startKey) as? Double, seconds.isFinite, seconds > 0 {
                settings.start = Date(timeIntervalSince1970: seconds)
            }
            return settings
        }
    }

    // MARK: The evening's arc

    /// Where the evening is: 0 at its start, 1 at the end of the hours chosen (and after it).
    static func progress(start: Date?, hours: Int, now: Date) -> Double {
        guard let start, hours > 0 else { return 0 }
        let elapsed = now.timeIntervalSince(start)
        guard elapsed.isFinite, elapsed > 0 else { return 0 }
        return min(1, elapsed / (Double(hours) * 3600))
    }

    /// The moment at a point of the arc: the first 30 % Aperitivo, then Pista to 75 %, then Picco
    /// (which stays until the evening is turned off).
    static func phase(progress: Double) -> PartyPhase {
        progress < 0.3 ? .warmUp : (progress < 0.75 ? .floor : .peak)
    }

    /// The moment transitions are planned for now: the one chosen, or the arc's.
    static func phase(_ settings: Settings, now: Date = .now) -> PartyPhase {
        guard settings.automatic else { return settings.phase }
        return phase(progress: progress(start: settings.start, hours: settings.hours, now: now))
    }

    /// The energy the evening asks for, from 0 (its calmest songs) to 1 (its most energetic), for the
    /// song at place `song` in the order: rising with the arc's progress, in waves of six songs (a DJ
    /// builds up, lets the floor breathe, then goes higher).
    static func targetEnergy(progress: Double, song: Int) -> Double {
        clamp(0.1 + 0.85 * max(0, min(1, progress)) + wave(song))
    }

    /// The same for a moment chosen by hand: around a quarter, the middle or the top, in waves.
    static func targetEnergy(phase: PartyPhase, song: Int) -> Double {
        let base: Double
        switch phase {
        case .warmUp: base = 0.2
        case .floor: base = 0.55
        case .peak: base = 0.85
        }
        return clamp(base + wave(song))
    }

    private static func wave(_ song: Int) -> Double { 0.1 * sin(2 * Double.pi * Double(song) / 6) }
    private static func clamp(_ x: Double) -> Double { max(0, min(1, x)) }
}

/// The order Modalità serata gives the queue's coming songs, as a DJ plans a set: each song next to
/// one close in tempo and key (`MixOrder.cost`), and the energy following the evening
/// (`PartyMode.targetEnergy`). Only songs whose analysis measured their energy move; the others stay
/// in their places, so none is lost and none is placed on invented values. The same songs always give
/// the same order.
enum PartyOrder {
    struct Item: Equatable, Sendable {
        /// The song's place in the stretch being ordered.
        let position: Int
        let features: MixFeatures?
        /// Seconds, when known (the arc's time moves on by each song's length).
        let duration: Double?
    }

    /// What the energy follows: the evening's arc (where it is when the first song plays, and its
    /// length in seconds), or a moment chosen by hand.
    enum Arc: Equatable, Sendable {
        case evening(progress: Double, length: Double)
        case moment(PartyPhase)
    }

    /// A song's length when it isn't known.
    static let typicalLength = 210.0
    /// How much fitting the song before counts against fitting the evening's energy.
    static let fitWeight = 0.55

    /// The stretch's places in the new order. `previous`: the song playing before the stretch (the
    /// first one is chosen to follow it).
    static func arrange(_ items: [Item], arc: Arc, after previous: MixFeatures?) -> [Int] {
        let n = items.count
        guard n > 1 else { return items.map(\.position) }
        // The energy as a rank within the stretch, 0 the calmest to 1 the most energetic: the evening
        // asks for "more" or "less" than the songs around, whatever their loudness in decibels.
        let movable = items.indices.filter { items[$0].features?.energy != nil }
        let ranked = movable.sorted { x, y in
            let ex = items[x].features?.energy ?? 0, ey = items[y].features?.energy ?? 0
            return ex != ey ? ex < ey : items[x].position < items[y].position
        }
        var rank = [Int: Double]()
        for (place, index) in ranked.enumerated() {
            rank[index] = ranked.count > 1 ? Double(place) / Double(ranked.count - 1) : 0.5
        }
        var left = Set(movable)
        var order: [Int] = []
        var before = previous
        var elapsed = 0.0
        for slot in 0..<n {
            let chosen: Int
            if items[slot].features?.energy == nil {
                // A song without its energy keeps its place.
                chosen = slot
            } else {
                let target: Double
                switch arc {
                case .evening(let progress, let length):
                    target = PartyMode.targetEnergy(progress: progress + (length > 0 ? elapsed / length : 0), song: slot)
                case .moment(let phase):
                    target = PartyMode.targetEnergy(phase: phase, song: slot)
                }
                func cost(_ index: Int) -> Double {
                    guard let features = items[index].features else { return .infinity }
                    let fit = before.map { MixOrder.cost($0, features) } ?? 0.5
                    return fitWeight * fit + (1 - fitWeight) * abs((rank[index] ?? 0.5) - target)
                }
                // The cheapest; between equals, the one earlier in the queue.
                guard let best = left.min(by: { a, b in
                    let ca = cost(a), cb = cost(b)
                    return ca != cb ? ca < cb : items[a].position < items[b].position
                }) else { break }
                chosen = best
                left.remove(best)
            }
            order.append(items[chosen].position)
            before = items[chosen].features
            elapsed += items[chosen].duration.flatMap { $0.isFinite && $0 > 0 ? $0 : nil } ?? typicalLength
        }
        return order
    }
}
