import SwiftUI

/// "Fonte del testo": every version of the playing song's lyrics that was found, with the one shown
/// marked. A pick shows at once behind the sheet and is remembered for the song.
struct LyricsSourceView: View {
    @EnvironmentObject private var player: PlayerController
    @ObservedObject private var chooser = LyricsChooser.shared
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @Environment(\.interfaceStyle) private var style

    private var tint: Color { style.isFlat ? ClassicPalette.accent : accent.color }
    private var shown: LyricsState { chooser.lyrics(for: chooser.track, player.lyrics) }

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
                    if let current { Text("Attuale: \(current.source.title)") }
                }
            }
            Section {
                row(String(localized: "Automatica"), String(localized: "La migliore trovata"), picked: chooser.chosen == nil) { chooser.choose(nil) }
                if let versions = chooser.versions {
                    ForEach(versions) { version in
                        row(version.source.title, detail(version), picked: chooser.chosen == version.id, shown: version == current) {
                            chooser.choose(version)
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            } footer: {
                if chooser.versions?.isEmpty == true { Text("Nessuna fonte ha il testo di questo brano.") }
            }
        }
        .navigationTitle(Text("Fonte del testo"))
        .navigationBarTitleDisplayMode(.inline)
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

/// The small "Fonte del testo" button at the end of the lyrics.
struct LyricsSourceButton: View {
    @EnvironmentObject private var player: PlayerController

    var body: some View {
        Button {
            if let track = player.current { LyricsChooser.shared.open(for: track) }
        } label: {
            Text("Fonte del testo")
                .font(.footnote.weight(.semibold))
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.white.opacity(0.14), in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .foregroundStyle(Color.white.opacity(0.8))
    }
}
