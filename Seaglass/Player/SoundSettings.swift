import AVFoundation
import Combine

/// The headphones playing now, as the route names them.
struct HeadphonePort: Equatable {
    /// Stays the same for the same pair (the key of the model chosen for it).
    let id: String
    /// As the headphones call themselves ("AirPods Pro di Luca"), or the system's word for wired ones.
    let name: String
}

/// The car the sound plays in: through CarPlay, or a Bluetooth device taken for a car.
struct CarPort: Equatable {
    let id: String
    /// As the car calls itself ("Uconnect 5170", "BMW 12345", or the car's name in CarPlay).
    let name: String
    let isCarPlay: Bool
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
/// system's spatial audio places the sound itself; "Correzione cuffie" follows the headphones in use;
/// "Modalità auto" comes on in a car (CarPlay, or a Bluetooth device taken for one, which then isn't
/// headphones).
@MainActor
final class SoundSettings: ObservableObject {
    static let shared = SoundSettings()

    /// The headphones in use, if any.
    @Published private(set) var headphones: HeadphonePort?
    /// The model their correction is for: chosen for them, or recognized from their name.
    @Published private(set) var profile: HeadphoneProfile?
    /// The car the sound plays in, if any.
    @Published private(set) var car: CarPort?
    /// The Bluetooth device in use, car or not (Settings can say whether it is a car).
    @Published private(set) var bluetooth: HeadphonePort?

    private static let bluetoothPorts: [AVAudioSession.Port] = [.bluetoothA2DP, .bluetoothLE, .bluetoothHFP]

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
        let carBefore = Self.carModeActive
        let saved = SoundParameters.saved()
        SoundParameters.shared.update { $0.takeSwitches(from: saved) }
        updateRoute()
        if before != SoundParameters.shared.needsProcessing { PlayerController.shared.applyAudioEffectsPreference() }
        // In the car the five-channel remix gives way, and comes back when the car mode goes.
        if carBefore != Self.carModeActive, Preferences.seaglassSpatialEnabled { PlayerController.shared.updateSeaglassSpatial() }
    }

    /// "Modalità auto" applies now: switched on, and the sound plays in a car.
    static var carModeActive: Bool {
        UserDefaults.standard.bool(forKey: Preferences.carMode) && car(in: AVAudioSession.sharedInstance().currentRoute.outputs) != nil
    }

    /// The car among the route's outputs: CarPlay, or a Bluetooth device said to be a car in Settings
    /// or recognized by its name.
    static func car(in outputs: [AVAudioSessionPortDescription]) -> CarPort? {
        if let carPlay = outputs.first(where: { $0.portType == .carAudio }) {
            return CarPort(id: carPlay.uid, name: carPlay.portName, isCarPlay: true)
        }
        guard let device = outputs.first(where: { bluetoothPorts.contains($0.portType) }) else { return nil }
        let said = UserDefaults.standard.dictionary(forKey: Preferences.carDevices)?[device.uid] as? Bool
        guard said ?? CarNames.matches(device.portName) else { return nil }
        return CarPort(id: device.uid, name: device.portName, isCarPlay: false)
    }

    func updateRoute() {
        let session = AVAudioSession.sharedInstance()
        let outputs = session.currentRoute.outputs
        let wireless = outputs.first(where: { Self.bluetoothPorts.contains($0.portType) })
            .map { HeadphonePort(id: $0.uid, name: $0.portName) }
        if bluetooth != wireless { bluetooth = wireless }
        let car = Self.car(in: outputs)
        if self.car != car { self.car = car }
        let ports: [AVAudioSession.Port] = [.headphones, .bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .usbAudio]
        // A car isn't headphones: no crossfeed, no correction.
        let output = car != nil ? nil : outputs.first(where: { ports.contains($0.portType) })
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
            state.inCar = car != nil
        }
    }

    // MARK: Modalità auto

    /// Says whether the Bluetooth device in use is a car (remembered for it).
    func setIsCar(_ isCar: Bool) {
        guard let bluetooth else { return }
        let carBefore = Self.carModeActive
        var said = UserDefaults.standard.dictionary(forKey: Preferences.carDevices) as? [String: Bool] ?? [:]
        said[bluetooth.id] = isCar
        UserDefaults.standard.set(said, forKey: Preferences.carDevices)
        updateRoute()
        if carBefore != Self.carModeActive, Preferences.seaglassSpatialEnabled { PlayerController.shared.updateSeaglassSpatial() }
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
