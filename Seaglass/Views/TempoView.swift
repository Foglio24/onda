import SwiftUI

/// The player's tempo fader, laid out as a DJ app's (djay Pro's): the tempo in BPM (once the song is
/// measured) with the change in percent below it and the fader's range next to it, an upright fader
/// with notches, the dot beside it to go back to 0 and the note for the key lock, and − and + to nudge.
struct TempoView: View {
    @EnvironmentObject private var player: PlayerController
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @AppStorage(Preferences.audioEngine) private var audioEngine: AudioEngineKind = .apple
    @Environment(\.interfaceStyle) private var style
    @ObservedObject private var together = ListenTogether.shared
    /// A room plays at the songs' own tempo, with nothing done to them: the devices wouldn't stay together.
    private var inRoom: Bool { together.state.info != nil }

    /// Onda draws the panel in its own way: its sea behind, round cards, the fader on the wave's colours.
    private var onda: Bool { style == .onda }
    /// What lights up (the key lock, the dot at 0): the accent, or Onda's aqua.
    private var tint: Color { onda ? ClassicPalette.accent : accent.color }
    /// The cards' colour in Onda; the system's elsewhere.
    private var cardColor: Color? { onda ? ClassicPalette.surface.opacity(0.86) : nil }

    /// The playing song's own tempo, when AutoMix's analysis has measured it.
    private var bpm: Double? {
        guard let measured = player.songBPM, measured.trackID == player.current?.id else { return nil }
        return measured.bpm
    }

    var body: some View {
        ScrollViewReader { reader in
            list.task {
                // CI's picture of what is below the fader.
                guard LaunchScene.playerPanel == "tempo-end" else { return }
                try? await Task.sleep(for: .seconds(1))
                // To the last row, as high as it goes, so that what is written under it shows too. Again
                // because the last rows are made as they come up.
                for _ in 0..<3 {
                    reader.scrollTo("end", anchor: .top)
                    try? await Task.sleep(for: .seconds(0.4))
                }
            }
        }
    }

    private var list: some View {
        List {
            if inRoom {
                Section { Label("Non disponibile in una stanza.", systemImage: "person.2.fill") }
                    .listRowBackground(cardColor)
            }
            Group { content }.disabled(inRoom)
        }
        .scrollContentBackground(onda ? .hidden : .automatic)
        .background { if onda { FlatBackground() } }
        .navigationTitle("Tempo")
        .navigationBarTitleDisplayMode(.inline)
        // Measured for each song while the panel is open, and again once a song's stream is in (a
        // song just started has no audio to measure yet).
        .task(id: "\(player.current?.id ?? "")|\(player.streamInfo ?? "")") { player.measureSongBPM() }
    }

    @ViewBuilder private var content: some View {
        Section {
            VStack(spacing: 10) {
                header
                HStack(spacing: 18) {
                    // Back to the song's own tempo.
                    Button { player.setSongTempo(0) } label: {
                        Image(systemName: player.songTempo == 0 ? "circle.fill" : "circle")
                            .font(.system(size: 12))
                            .foregroundStyle(onda && player.songTempo == 0 ? tint : Color.primary)
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel(Text("Reimposta"))
                    TempoFader(value: player.songTempo, limit: player.tempoLimit, onda: onda) { player.setSongTempo($0) }
                        .frame(width: 150, height: 230)
                    // The key lock: the note lit while voices keep their pitch.
                    Button { player.setKeyLock(!player.keyLock) } label: {
                        Image(systemName: "music.note")
                            .font(.title2)
                            .foregroundStyle(player.keyLock ? tint : Color.secondary)
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel(Text("Blocca tonalità"))
                    .accessibilityAddTraits(player.keyLock ? .isSelected : [])
                }
                .buttonStyle(.plain)
                HStack(spacing: 48) {
                    Button { player.setSongTempo(player.songTempo - 0.001) } label: {
                        Image(systemName: "minus").font(.title2.weight(.semibold)).frame(width: 52, height: 36)
                            .background(onda ? ClassicPalette.pill : Color.clear, in: .capsule)
                    }
                    Button { player.setSongTempo(player.songTempo + 0.001) } label: {
                        Image(systemName: "plus").font(.title2.weight(.semibold)).frame(width: 52, height: 36)
                            .background(onda ? ClassicPalette.pill : Color.clear, in: .capsule)
                    }
                }
                .buttonStyle(.plain)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 8)
            // The fader and its buttons the same way round in every language.
            .environment(\.layoutDirection, .leftToRight)
            .sensoryFeedback(.selection, trigger: player.songTempo == 0)
            .listRowBackground(cardColor)
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                Text("Accelera o rallenta i brani fino al \(player.tempoLimit.formatted(.percent)), come il cursore del tempo di un'app da DJ. Resta così per tutti i brani finché non lo reimposti; i podcast hanno la loro velocità.")
                if audioEngine == .seaglass {
                    Text("Con il Motore Seaglass AutoMix e la dissolvenza continuano a qualsiasi tempo.")
                } else {
                    Text("Con il tempo cambiato, AutoMix e la dissolvenza si fermano: i brani si susseguono senza mix.")
                }
            }
        }
        Section {
            Toggle(isOn: Binding(get: { player.keyLock }, set: { player.setKeyLock($0) })) {
                Label("Blocca tonalità", systemImage: "music.note")
            }
            .tint(onda ? tint : nil)
            .listRowBackground(cardColor)
        } footer: {
            Text("La voce resta alla sua altezza a qualsiasi tempo. Disattivato, cambia con il tempo come su un giradischi: più veloce è più acuta, più lenta è più grave.")
        }
        if audioEngine == .seaglass {
            loops
            key
            effects
        }
    }

    // MARK: Motore Seaglass

    /// Loops of whole bars on the beat; the one going round is lit, and a tap on it lets the song go on.
    private var loops: some View {
        Section {
            HStack(spacing: 10) {
                ForEach(EngineBars.lengths, id: \.self) { bars in
                    Button { player.setLoop(bars) } label: {
                        Group {
                            if player.loopState == .searching(bars) {
                                ProgressView()
                            } else {
                                Text(bars, format: .number).font(.title3.weight(.semibold).monospacedDigit())
                            }
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .foregroundStyle(player.loopState == .playing(bars) ? AnyShapeStyle(tint) : AnyShapeStyle(Color.primary))
                        .background(pill(lit: player.loopState == .playing(bars)), in: .capsule)
                        .contentShape(.capsule)
                    }
                    .accessibilityLabel(Text("Loop di battute: \(bars)"))
                    .accessibilityAddTraits(player.loopState == .playing(bars) ? .isSelected : [])
                }
            }
            .buttonStyle(.plain)
            .disabled(!player.isOnSeaglassEngine)
            .opacity(player.isOnSeaglassEngine ? 1 : 0.4)
            .sensoryFeedback(.selection, trigger: player.loopState)
            .listRowBackground(cardColor)
        } header: {
            Text("Loop")
        } footer: {
            if player.isPlaying, !player.isOnSeaglassEngine {
                Text("Quello che suona ora usa il Motore Apple: loop, tonalità ed effetti tornano con i brani del Motore Seaglass.")
            } else if player.loopState == .unavailable {
                Text("Qui non si può fare un loop: il ritmo non è abbastanza chiaro, o il brano sta per finire.")
            } else {
                Text("Ripete a tempo 1, 2, 4 o 8 battute, da quella che senti. Tocca di nuovo per far proseguire il brano.")
            }
        }
    }

    private var key: some View {
        Section {
            Stepper(value: Binding(get: { player.songKey }, set: { player.setSongKey($0) }), in: -PlaybackTempo.keyLimit...PlaybackTempo.keyLimit) {
                HStack {
                    Label("Tonalità", systemImage: "arrow.up.arrow.down")
                    Spacer()
                    Text(player.songKey, format: .number.sign(strategy: .always(includingZero: false)))
                        .monospacedDigit()
                        .foregroundStyle(player.songKey == 0 ? AnyShapeStyle(.secondary) : AnyShapeStyle(tint))
                        .contentTransition(.numericText())
                }
            }
            .animation(.snappy, value: player.songKey)
            .listRowBackground(cardColor)
        } footer: {
            Text("Alza o abbassa i brani fino a 6 semitoni senza cambiarne la velocità.")
        }
    }

    private var effects: some View {
        Section {
            HStack(spacing: 10) {
                ForEach(TempoPreset.allCases) { preset in
                    let lit = player.preset == preset
                    Button { player.setPreset(lit ? nil : preset) } label: {
                        Label { Text(verbatim: preset.title) } icon: { Image(systemName: preset.symbol) }
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                            .padding(.horizontal, 10)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .foregroundStyle(lit ? AnyShapeStyle(tint) : AnyShapeStyle(Color.primary))
                            .background(pill(lit: lit), in: .capsule)
                            .contentShape(.capsule)
                    }
                    .accessibilityAddTraits(lit ? .isSelected : [])
                }
            }
            .buttonStyle(.plain)
            .listRowBackground(cardColor)
            amount("Riverbero", symbol: "dot.radiowaves.left.and.right", value: player.reverb) { player.setEffects(reverb: $0) }
            amount("Eco", symbol: "repeat", value: player.echo) { player.setEffects(echo: $0) }
                .id("end")
        } header: {
            Text("Effetti")
        } footer: {
            Text("L'eco si ripete a tempo con il brano. Slowed + reverb e Nightcore cambiano insieme il tempo, l'altezza e gli effetti; tocca di nuovo per tornare al suono di prima.")
        }
    }

    private func amount(_ title: LocalizedStringKey, symbol: String, value: Float, set: @escaping (Float) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Label(title, systemImage: symbol)
                Spacer()
                Text(verbatim: Double(value).formatted(.percent.precision(.fractionLength(0))))
                    .monospacedDigit()
                    .foregroundStyle(value == 0 ? AnyShapeStyle(.secondary) : AnyShapeStyle(tint))
            }
            .accessibilityHidden(true)
            Slider(value: Binding(get: { value }, set: { set($0 < 0.02 ? 0 : $0) }), in: 0...1) { Text(title) }
                .tint(tint)
        }
        .listRowBackground(cardColor)
    }

    private func pill(lit: Bool) -> AnyShapeStyle {
        lit ? AnyShapeStyle(tint.opacity(0.22)) : onda ? AnyShapeStyle(ClassicPalette.pill) : AnyShapeStyle(Color.primary.opacity(0.08))
    }

    /// "113.7" over "−0.9 % ⌄" (the fader's range in the menu); without a BPM, the percent alone.
    private var header: some View {
        VStack(spacing: 2) {
            if let bpm {
                Text(verbatim: (bpm * (1 + player.songTempo)).formatted(.number.precision(.fractionLength(1))))
                    .font(.system(size: 44, weight: .semibold).monospacedDigit())
                    // Onda writes the tempo in the wave's colours.
                    .foregroundStyle(onda ? AnyShapeStyle(OndaColors.linear) : AnyShapeStyle(Color.primary))
                    .contentTransition(.numericText())
            } else if player.measuringBPM == player.current?.id {
                // The song's BPM on its way (its analysis).
                ProgressView()
                    .frame(height: 52)
                    .accessibilityLabel(Text(verbatim: "BPM"))
            }
            Menu {
                Picker("Intervallo", selection: Binding(get: { player.tempoLimit }, set: { player.setTempoLimit($0) })) {
                    ForEach(PlaybackTempo.ranges, id: \.self) { limit in
                        Text(verbatim: "±" + limit.formatted(.percent)).tag(limit)
                    }
                }
            } label: {
                HStack(spacing: 4) {
                    Text(verbatim: Self.percent(player.songTempo, digits: 1))
                        .font(bpm == nil ? .system(size: 44, weight: .semibold).monospacedDigit() : .title3.weight(.medium).monospacedDigit())
                        .contentTransition(.numericText())
                    Image(systemName: "chevron.down").font(.caption.weight(.bold))
                }
                .foregroundStyle(bpm == nil ? Color.primary : Color.secondary)
            }
            .buttonStyle(.plain)
        }
        .animation(.snappy, value: player.songTempo)
    }

    /// "+4.5%", "−15%", "0%".
    static func percent(_ value: Double, digits: Int) -> String {
        value.formatted(.percent.precision(.fractionLength(0...digits)).sign(strategy: .always(includingZero: false)))
    }
}

/// An upright tempo fader, as on a turntable and in djay: the handle up for slower, down for faster,
/// notches every quarter of the range (the middle one, 0, brighter). Dragging moves it from where it
/// is, wherever it's grabbed, so it never jumps.
private struct TempoFader: View {
    let value: Double
    let limit: Double
    /// Onda's fader: the travel lit in the wave's colours from 0 to the handle, the handle on them.
    var onda = false
    let onChange: (Double) -> Void
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @State private var dragStart: Double?

    private let handleHeight: CGFloat = 30

    var body: some View {
        GeometryReader { geometry in
            let width = geometry.size.width
            let travel = max(1, geometry.size.height - handleHeight)
            let top = handleHeight / 2
            // -limit (slower) at the top, +limit at the bottom.
            let position = top + travel * CGFloat((min(limit, max(-limit, value)) / limit + 1) / 2)
            ZStack {
                ForEach(0..<9, id: \.self) { notch in
                    Rectangle()
                        .fill(Color.primary.opacity(notch == 4 ? 0.55 : 0.22))
                        .frame(width: notch % 2 == 0 ? width * 0.86 : width * 0.6, height: notch == 4 ? 2 : 1.5)
                        .position(x: width / 2, y: top + travel * CGFloat(notch) / 8)
                }
                Capsule()
                    .fill(Color.black.opacity(onda ? 0.35 : 0.55))
                    .frame(width: 7, height: travel + 6)
                    .position(x: width / 2, y: geometry.size.height / 2)
                if onda {
                    // From 0, in the middle, to the handle.
                    let middle = geometry.size.height / 2
                    Capsule()
                        .fill(OndaColors.diagonal)
                        .frame(width: 7, height: max(7, abs(position - middle) + 7))
                        .position(x: width / 2, y: (position + middle) / 2)
                }
                Capsule()
                    .fill(onda ? AnyShapeStyle(OndaColors.diagonal) : AnyShapeStyle(Color.white.opacity(0.92)))
                    .overlay {
                        Capsule().fill(onda ? Color.white : accent.color).frame(width: 14, height: 4)
                    }
                    .shadow(color: onda ? OndaColors.blue.opacity(0.45) : .black.opacity(0.35), radius: onda ? 8 : 4, y: onda ? 3 : 2)
                    .frame(width: width * 0.72, height: handleHeight)
                    .position(x: width / 2, y: position)
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        let start = dragStart ?? value
                        if dragStart == nil { dragStart = start }
                        onChange(start + Double(drag.translation.height / travel) * 2 * limit)
                    }
                    .onEnded { _ in dragStart = nil }
            )
        }
        .accessibilityElement()
        .accessibilityLabel(Text("Tempo"))
        .accessibilityValue(Text(verbatim: TempoView.percent(value, digits: 1)))
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: onChange(value + 0.005)
            case .decrement: onChange(value - 0.005)
            @unknown default: break
            }
        }
    }
}
