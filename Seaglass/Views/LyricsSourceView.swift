import SwiftUI

/// "Fonte del testo": every version of the playing song's lyrics that was found, with the one shown
/// marked. A pick shows at once behind the sheet and is remembered for the song.
struct LyricsSourceView: View {
    @EnvironmentObject private var player: PlayerController
    @ObservedObject private var chooser = LyricsChooser.shared
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @Environment(\.interfaceStyle) private var style

    private var tint: Color { style.isFlat ? ClassicPalette.accent : accent.color }
    /// As they were written: the versions are told apart by their times too.
    private var shown: LyricsState { chooser.shown(playing: player.current, player.lyrics) }

    var body: some View {
        List {
            let current = chooser.current(showing: shown)
            if let versions = chooser.versions, versions.count > 1 {
                Section {
                    Button {
                        chooser.tryAnother(showing: shown)
                    } label: {
                        Label {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Prova un'altra fonte").foregroundStyle(Color.primary)
                                Text("Passa alla versione successiva, se questa non va bene").font(.footnote).foregroundStyle(.secondary)
                            }
                        } icon: {
                            Image(systemName: "arrow.triangle.2.circlepath").foregroundStyle(tint)
                        }
                    }
                } header: {
                    if let current { Text("Attuale: \(current.title)") }
                }
            }
            if let track = chooser.track, case .synced = shown { timing(of: track) }
            Section {
                row(String(localized: "Automatica"), String(localized: "La migliore trovata"), picked: chooser.chosen == nil) { chooser.choose(nil) }
                if let versions = chooser.versions {
                    ForEach(versions) { version in
                        row(version.title, detail(version), picked: chooser.chosen == version.id, shown: version == current) {
                            chooser.choose(version)
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            } footer: {
                if chooser.versions?.isEmpty == true { Text("Nessuna fonte ha il testo di questo brano.") }
            }
            if chooser.track?.videoId != nil {
                Section {
                    Button { chooser.isEditing = true } label: {
                        Label {
                            Text("Scrivi o correggi il testo").foregroundStyle(Color.primary)
                        } icon: {
                            Image(systemName: "square.and.pencil").foregroundStyle(tint)
                        }
                    }
                }
            }
        }
        .navigationDestination(isPresented: $chooser.isEditing) {
            if let track = chooser.track { LyricsEditorView(track: track, state: shown) }
        }
        .navigationTitle(Text("Fonte del testo"))
        .navigationBarTitleDisplayMode(.inline)
    }

    /// "Tempo del testo": lyrics written for another edition of the song run early or late on this one.
    private func timing(of track: Track) -> some View {
        let delay = chooser.delay(of: track)
        let value = Measurement(value: delay, unit: UnitDuration.seconds)
            .formatted(.measurement(width: .narrow, usage: .asProvided,
                                    numberFormatStyle: .number.precision(.fractionLength(1)).sign(strategy: .always(includingZero: false))))
        return Section {
            Stepper(value: Binding(get: { chooser.delay(of: track) }, set: { chooser.setDelay($0, of: track) }),
                    in: -LyricsDelays.limit...LyricsDelays.limit, step: LyricsDelays.step) {
                HStack {
                    Label("Tempo del testo", systemImage: "timer")
                    Spacer(minLength: 8)
                    Text(verbatim: value).monospacedDigit().foregroundStyle(.secondary)
                }
            }
            .accessibilityValue(Text(verbatim: value))
            if delay != 0 {
                Button("Rimetti a posto") { chooser.setDelay(0, of: track) }.foregroundStyle(tint)
            }
        } footer: {
            Text("Se non segue la voce, spostalo per questo brano")
        }
    }

    /// "3:21 · Parola per parola".
    private func detail(_ version: LyricsVersion) -> String {
        [version.duration.map { Duration.seconds($0).formatted(.time(pattern: .minuteSecond)) }, version.timing.title]
            .compactMap { $0 }.joined(separator: " · ")
    }

    private func row(_ title: String, _ detail: String, picked: Bool, shown: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: title).foregroundStyle(Color.primary)
                    Text(verbatim: detail).font(.footnote).foregroundStyle(.secondary)
                }
                Spacer()
                if picked {
                    Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(tint)
                } else if shown {
                    // The one Seaglass chose.
                    Image(systemName: "checkmark").foregroundStyle(.secondary)
                }
            }
            .contentShape(.rect)
        }
        .accessibilityAddTraits(picked || shown ? .isSelected : [])
    }
}

/// The small buttons at the end of the lyrics: where they come from, and a verse of `lines` to share.
struct LyricsFooter: View {
    let lines: [String]
    @EnvironmentObject private var player: PlayerController

    var body: some View {
        // One under the other where they don't fit beside each other.
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 10) { buttons }
            VStack(alignment: .leading, spacing: 10) { buttons }
        }
    }

    @ViewBuilder private var buttons: some View {
        button("Fonte del testo") {
            if let track = player.current { LyricsChooser.shared.open(for: track) }
        }
        button("Condividi una strofa") {
            if let track = player.current { LyricsChooser.shared.sharing = VerseSource(track: track, lines: lines) }
        }
    }

    private func button(_ title: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.footnote.weight(.semibold))
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.white.opacity(0.14), in: .capsule)
                .contentShape(.capsule)
                .fixedSize()
        }
        .buttonStyle(.plain)
        .foregroundStyle(Color.white.opacity(0.8))
    }
}
