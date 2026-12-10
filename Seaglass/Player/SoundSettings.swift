import AVFoundation
import Combine

/// Keeps what the audio processing reads (`SoundParameters`) in step with Settings, the device's
/// volume (for Loudness dinamica) and the route (the crossfeed is for headphones, and not while the
/// system's spatial audio places the sound itself).
@MainActor
final class SoundSettings {
    static let shared = SoundSettings()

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

    /// Loudness dinamica or the crossfeed switched in Settings. A song playing gets the processing it
    /// needs now (it is added or taken away).
    func settingsChanged() {
        let defaults = UserDefaults.standard
        let before = SoundParameters.shared.needsProcessing
        SoundParameters.shared.update { state in
            state.loudness = defaults.bool(forKey: Preferences.loudnessCompensation)
            state.crossfeed = defaults.bool(forKey: Preferences.crossfeed)
        }
        if before != SoundParameters.shared.needsProcessing { PlayerController.shared.applyAudioEffectsPreference() }
    }

    func updateRoute() {
        let session = AVAudioSession.sharedInstance()
        let ports: [AVAudioSession.Port] = [.headphones, .bluetoothA2DP, .bluetoothLE, .bluetoothHFP]
        let headphones = session.currentRoute.outputs.contains { ports.contains($0.portType) }
        let spatial = Preferences.spatialAudioEnabled && [.spatialAudio, .dolbyAtmos].contains(session.renderingMode)
        SoundParameters.shared.update { $0.plainHeadphones = headphones && !spatial }
    }
}
