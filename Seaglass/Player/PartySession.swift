import Foundation

/// Modalità serata's side in the app: turning it on and off, and putting the queue's coming songs in
/// a DJ's order (`PartyOrder`) from what AutoMix knows of them. A song is known from its analysis:
/// made now from a file on the device (a download, the user's own song, a stream kept in the cache)
/// or kept from an earlier listen; nothing is downloaded to order the queue.
@MainActor
final class PartySession: ObservableObject {
    static let shared = PartySession()

    enum Status: Equatable {
        case idle
        case analysing(done: Int, total: Int)
        /// `placed` of `total` songs moved by their analysis (the others kept their places).
        case ordered(placed: Int, total: Int)
        /// Fewer than two songs after the next one.
        case nothingToOrder
        /// None of the coming songs is analysed yet.
        case noneAnalysed
        /// The queue changed while its songs were being looked at: nothing moved.
        case queueChanged
    }

    @Published private(set) var status: Status = .idle
    /// How many coming songs are looked at, at most.
    static let reorderLimit = 40
    private var task: Task<Void, Never>?

    private init() {}

    var settings: PartyMode.Settings { PartyMode.Settings.read() }

    /// Turns the evening on or off. On, its arc starts now and, when it is set to, the coming songs
    /// are put in order; the next transition is planned again either way (for the moment, or as
    /// AutoMix plans it).
    func setOn(_ on: Bool) {
        let defaults = UserDefaults.standard
        defaults.set(on, forKey: PartyMode.onKey)
        if on {
            defaults.set(Date.now.timeIntervalSince1970, forKey: PartyMode.startKey)
        } else {
            task?.cancel()
            task = nil
            status = .idle
        }
        objectWillChange.send()
        PlayerController.shared.applyTransitionPreference()
        if on, settings.reorder { reorderNow() }
    }

    /// The arc starts again from now (a new evening, or the hours changed).
    func restartArc() {
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: PartyMode.startKey)
        objectWillChange.send()
    }

    /// A new queue started playing: put in order when the evening is on and set to.
    func queueStarted() {
        let settings = self.settings
        guard settings.on, settings.reorder, PlayerController.shared.partyActive else { return }
        // After the queue's first song has started loading: the stretch is read from the queue as it is then.
        Task { @MainActor in self.reorderNow() }
    }

    /// Puts the coming songs in a DJ's order now.
    func reorderNow() {
        task?.cancel()
        let player = PlayerController.shared
        guard let stretch = player.partyStretch(limit: Self.reorderLimit) else {
            status = .nothingToOrder
            return
        }
        let settings = self.settings
        let total = stretch.tracks.count
        status = .analysing(done: 0, total: total)
        // Where the evening will be when the stretch's first song plays: after the playing song and the next one.
        let remaining = max(0, (player.current?.duration ?? 0) - player.progress.currentTime)
            + (stretch.before.duration ?? PartyOrder.typicalLength)
        let length = Double(settings.hours) * 3600
        let arc: PartyOrder.Arc = settings.automatic
            ? .evening(progress: PartyMode.progress(start: settings.start, hours: settings.hours, now: .now) + remaining / length,
                       length: length)
            : .moment(settings.phase)
        task = Task {
            let before = await Self.features(of: stretch.before)
            var items: [PartyOrder.Item] = []
            for (position, track) in stretch.tracks.enumerated() {
                guard !Task.isCancelled else { return }
                let features = await Self.features(of: track)
                items.append(PartyOrder.Item(position: position, features: features, duration: track.duration))
                status = .analysing(done: position + 1, total: total)
            }
            guard !Task.isCancelled else { return }
            let placed = items.filter { $0.features?.energy != nil }.count
            guard placed >= 2 else {
                status = .noneAnalysed
                return
            }
            let order = await Task.detached(priority: .utility) { [items] in PartyOrder.arrange(items, arc: arc, after: before) }.value
            guard !Task.isCancelled else { return }
            let moved = player.reorderUpcoming(from: stretch.start, expected: stretch.tracks.map(\.id), order: order)
            status = moved ? .ordered(placed: placed, total: total) : .queueChanged
            if LaunchScene.isActive { print("party: ordered \(placed) of \(total) songs: \(moved ? order.map(String.init).joined(separator: " ") : "queue changed")") }
        }
    }

    /// What AutoMix knows of a song: from a file on the device (analysed now if it wasn't), or the
    /// analysis kept from an earlier listen; nil when neither is there.
    static func features(of track: Track) async -> MixFeatures? {
        guard !track.isPodcastEpisode, (track.duration ?? 0) <= AutoMixLibrary.lengthLimit else { return nil }
        let resolved = Library.shared.resolvedTrack(matching: track) ?? track
        let file = Storage.localAudio(for: resolved) ?? resolved.videoId.flatMap { OpusPipeline.cachedFile(videoId: $0)?.url }
        if let file, let analysis = await AutoMixLibrary.shared.analysis(of: file, priority: .utility, beats: false) {
            return MixFeatures(analysis)
        }
        if let videoId = resolved.videoId, let analysis = await AutoMixLibrary.shared.savedAnalysis(videoId: videoId) {
            return MixFeatures(analysis)
        }
        return nil
    }

    /// What the order's status says, for its page.
    var statusText: String? {
        switch status {
        case .idle:
            return nil
        case .analysing(let done, let total):
            return String(localized: "Analisi dei brani in coda: \(done) di \(total)")
        case .ordered(let placed, let total):
            return placed == total
                ? String(localized: "Coda riordinata: \(placed) brani")
                : String(localized: "Coda riordinata: \(placed) brani su \(total). Gli altri restano al loro posto finché non vengono analizzati.")
        case .nothingToOrder:
            return String(localized: "Niente da riordinare: dopo il prossimo brano ce ne sono meno di due.")
        case .noneAnalysed:
            return String(localized: "I brani in coda non sono ancora analizzati: si riordinano quelli scaricati, i tuoi e quelli già ascoltati.")
        case .queueChanged:
            return String(localized: "La coda è cambiata nel frattempo: riprova.")
        }
    }
}
