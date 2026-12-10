import AVFoundation
import Combine

/// The headphones playing now, as the route names them.
struct HeadphonePort: Equatable {
    /// Stays the same for the same pair (the key of the model chosen for it).
    let id: String
    /// As the headphones call themselves ("AirPods Pro di Luca"), or the system's word for wired ones.
    let name: String
}

/// What is chosen for a pair of headphones in "Modello cuffie".
enum HeadphoneChoice {
    /// Recognized from the name (nothing stored for the pair).
    static let automatic = "auto"
    /// No correction for this pair.
    static let noCorrection = "none"
}

/// Keeps what the audio processing reads (`SoundParameters`) in step with Settings, the device's
/// volume (for Loudness dinamica) and the route: the crossfeed is for headphones, and not while the
/// system's spatial audio places the sound itself; "Correzione cuffie" follows the headphones in use.
@MainActor
final class SoundSettings: ObservableObject {
    static let shared = SoundSettings()

    /// The headphones in use, if any.
    @Published private(set) var headphones: HeadphonePort?
    /// The model their correction is for: chosen for them, or recognized from their name.
    @Published private(set) var profile: HeadphoneProfile?

    private var volumeObservation: NSKeyValueObservation?
    private var cancellables = Set<AnyCancellable>()

    private init() {}

    func start() {
        guard volumeObservation == nil else { return }
        let session = AVAudioSession.sharedInstance()
        volumeObservation = session.observe(\.outputVolume, options: [.initial, .new]) { session, _ in
            let volume = session.outputVolume
            SoundParameters.shared.update { $0.volume = volume }
        }
        NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification)
            .merge(with: NotificationCenter.default.publisher(for: AVAudioSession.renderingModeChangeNotification))
            .receive(on: DispatchQueue.main)
            .sink { _ in self.updateRoute() }
            .store(in: &cancellables)
        updateRoute()
    }

    /// A switch changed in Settings. A song playing gets the processing it needs now (it is added or
    /// taken away).
    func settingsChanged() {
        let before = SoundParameters.shared.needsProcessing
        let switches = SoundParameters.switches()
        SoundParameters.shared.update { state in
            state.loudness = switches.loudness
            state.crossfeed = switches.crossfeed
            state.nightMode = switches.nightMode
            state.restoreTreble = switches.restoreTreble
            state.headphoneCorrection = switches.headphoneCorrection
        }
        updateRoute()
        if before != SoundParameters.shared.needsProcessing { PlayerController.shared.applyAudioEffectsPreference() }
    }

    func updateRoute() {
        let session = AVAudioSession.sharedInstance()
        let ports: [AVAudioSession.Port] = [.headphones, .bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .usbAudio]
        let output = session.currentRoute.outputs.first { ports.contains($0.portType) }
        // USB audio is headphones only when it says so (a USB DAC with speakers isn't).
        let port = output.flatMap { port -> HeadphonePort? in
            if port.portType == .usbAudio && HeadphoneProfile.match(name: port.portName) == nil
                && chosenModels()[port.uid] == nil { return nil }
            return HeadphonePort(id: port.uid, name: port.portName)
        }
        if headphones != port { headphones = port }
        let resolved = port.flatMap { resolve($0) }
        if profile?.id != resolved?.id { profile = resolved }
        let spatial = Preferences.spatialAudioEnabled && [.spatialAudio, .dolbyAtmos].contains(session.renderingMode)
        let curve = resolved.map { HeadphoneCurve($0) } ?? .flat
        SoundParameters.shared.update { state in
            state.plainHeadphones = port != nil && !spatial
            state.correction = curve
        }
    }

    // MARK: Modello cuffie

    /// What is chosen for the headphones in use: `HeadphoneChoice.automatic`, `.noCorrection` or a model's id.
    var choice: String {
        guard let headphones else { return HeadphoneChoice.automatic }
        return chosenModels()[headphones.id] ?? HeadphoneChoice.automatic
    }

    /// The model recognized from the name of the headphones in use.
    var recognized: HeadphoneProfile? {
        headphones.flatMap { HeadphoneProfile.match(name: $0.name) }
    }

    func choose(_ choice: String) {
        guard let headphones else { return }
        var models = chosenModels()
        models[headphones.id] = choice == HeadphoneChoice.automatic ? nil : choice
        UserDefaults.standard.set(models, forKey: Preferences.headphoneModels)
        objectWillChange.send()
        updateRoute()
    }

    private func resolve(_ port: HeadphonePort) -> HeadphoneProfile? {
        guard let chosen = chosenModels()[port.id] else { return HeadphoneProfile.match(name: port.name) }
        if chosen == HeadphoneChoice.noCorrection { return nil }
        // A model no longer in the list (renamed in a later version): recognized by name again.
        return HeadphoneProfile.profile(id: chosen) ?? HeadphoneProfile.match(name: port.name)
    }

    private func chosenModels() -> [String: String] {
        UserDefaults.standard.dictionary(forKey: Preferences.headphoneModels) as? [String: String] ?? [:]
    }
}
