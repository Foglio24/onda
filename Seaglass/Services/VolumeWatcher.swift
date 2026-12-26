import AVFoundation
import Combine
import UIKit

/// "Pausa quando il volume è a zero" (see `VolumePause`): follows the iPhone's volume, or Seaglass's own on
/// a Mac, only while the setting is on. Nothing polls: the system says when the volume changes.
@MainActor
final class VolumeWatcher {
    static let shared = VolumeWatcher()

    private var gate = VolumePause()
    private var volume: AnyCancellable?
    private var playing: AnyCancellable?

    private init() {}

    /// At launch, and when the setting changes.
    func update() {
        volume = nil
        playing = nil
        gate = VolumePause()
        guard UserDefaults.standard.bool(forKey: Preferences.pauseAtZeroVolume) else { return }
        playing = PlayerController.shared.$isPlaying.sink { [weak self] isPlaying in
            if isPlaying { self?.gate.startedPlaying() }
        }
        if ProcessInfo.processInfo.isMacCatalystApp {
            volume = PlaybackVolume.shared.$value.dropFirst().sink { [weak self] value in self?.changed(to: value) }
        } else {
            volume = AVAudioSession.sharedInstance().publisher(for: \.outputVolume, options: [.new])
                .receive(on: DispatchQueue.main)
                .sink { [weak self] value in self?.changed(to: Double(value)) }
        }
    }

    private func changed(to value: Double) {
        let player = PlayerController.shared
        switch gate.changed(to: value, playing: player.isPlaying, now: ProcessInfo.processInfo.systemUptime) {
        case .pause:
            player.pauseHere()
            // The pause lets the audio session go, and without one the system doesn't say when the volume
            // is raised. In the background the app is suspended soon after pausing: there it stays paused.
            if !ProcessInfo.processInfo.isMacCatalystApp, UIApplication.shared.applicationState == .active {
                try? AVAudioSession.sharedInstance().setActive(true)
            }
        case .resume: player.resumeHere()
        case .none: break
        }
    }
}
