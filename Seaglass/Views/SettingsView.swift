import SwiftUI
import UIKit

/// Settings as the iPhone's own: a short list of topics, each opening its page.
struct SettingsView: View {
    @EnvironmentObject private var lastfm: LastFM
    @ObservedObject private var listenBrainz = ListenBrainz.shared
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: DownloadManager
    @EnvironmentObject private var updater: AppUpdater
    @EnvironmentObject private var account: AccountService

    @AppStorage(Preferences.wifiQuality) private var wifiQuality = Preferences.defaultWifiQuality
    @AppStorage(Preferences.songTransition) private var transition: SongTransition = Preferences.songTransitionSetting
    @AppStorage(PartyMode.onKey) private var partyOn = false
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @Environment(\.interfaceStyle) private var interfaceStyle
    @AppStorage(Preferences.lyricsTranslate) private var translateLyrics = false

    @State private var showEqualizer = false
    @State private var showAccount = false
    @State private var query = ""

    private var classic: Bool { interfaceStyle.isFlat }

    var body: some View {
        NavigationStack {
            List {
                if !query.allSatisfy(\.isWhitespace) {
                    SettingsResults(query: query, together: account.isAvailable).classicSettingsSection(classic)
                } else {
                    // Only in builds that know the account service (see build.yml).
                    if account.isAvailable {
                        Section {
                            NavigationLink { AccountSettingsView() } label: { AccountSettingsRow() }
                        }
                        .classicSettingsSection(classic)
                    }
                    Section {
                        NavigationLink { AudioSettingsView() } label: {
                            SettingsRow("Audio", symbol: "waveform", tint: .pink, value: wifiQuality.title)
                        }
                        NavigationLink { PlaybackSettingsView() } label: {
                            SettingsRow("Riproduzione", symbol: "play.fill", tint: .orange,
                                        value: TransitionRules.playing(chosen: transition, partyOn: partyOn,
                                                                       autoMixUnlocked: account.unlocks(.autoMix)).title)
                        }
                        NavigationLink { LyricsSettingsView() } label: {
                            SettingsRow("Testi", symbol: "quote.bubble.fill", tint: .purple,
                                        value: translateLyrics && account.unlocks(.lyricsTranslation)
                                            ? String(localized: "Tradotti") : nil)
                        }
                        if account.isAvailable {
                            // The room's page takes the place of the settings.
                            Button { AppRouter.shared.openRoom() } label: {
                                SettingsRow("Ascolta insieme", symbol: "person.2.fill", tint: .green, value: together.state.info?.code)
                            }
                            .foregroundStyle(.primary)
                        }
                    }
                    .classicSettingsSection(classic)
                    Section {
                        NavigationLink { AppearanceSettingsView() } label: {
                            SettingsRow("Aspetto", symbol: "paintbrush.fill", tint: .blue,
                                        value: interfaceStyle.isFlat ? interfaceStyle.title : accent.title)
                        }
                        LanguageSettingsButton()
                    }
                    .classicSettingsSection(classic)
                    Section {
                        NavigationLink { LastFMSettingsView() } label: {
                            SettingsRow("Last.fm", symbol: "dot.radiowaves.left.and.right", tint: .red,
                                        value: lastfm.isConnected ? lastfm.username : String(localized: "Non connesso"))
                        }
                        NavigationLink { ListenBrainzSettingsView() } label: {
                            SettingsRow("ListenBrainz", symbol: "headphones", tint: .orange,
                                        value: listenBrainz.username ?? String(localized: "Non connesso"))
                        }
                        NavigationLink { StorageSettingsView() } label: {
                            SettingsRow("Spazio", symbol: "internaldrive.fill", tint: .gray,
                                        value: library.showsDownloads
                                            ? ByteCountFormatter.string(fromByteCount: downloads.totalSize, countStyle: .file) : nil)
                        }
                        if Distribution.current.updatesItself {
                            NavigationLink { UpdatesSettingsView() } label: {
                                SettingsRow("Aggiornamenti", symbol: "arrow.down.app.fill", tint: .green,
                                            value: updater.status == .available ? String(localized: "Nuova versione") : nil)
                            }
                        }
                    }
                    .classicSettingsSection(classic)
                    Section {
                        NavigationLink { AboutSettingsView() } label: {
                            SettingsRow("Informazioni", symbol: "info.circle.fill", tint: .indigo, value: Bundle.main.appVersion)
                        }
                    }
                    .classicSettingsSection(classic)
                }
            }
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: Text("Cerca nelle impostazioni"))
            .modifier(SettingsListStyle(classic: classic))
            .scrollContentBackground(.hidden)
            .background {
                if classic {
                    FlatBackground()
                } else {
                    BrowseBackground()
                }
            }
            .navigationTitle("Impostazioni")
            .toolbarBackground(interfaceStyle == .onda ? MaterialYou.surfaceLow
                               : interfaceStyle.isFlat ? ClassicPalette.background : Color.clear, for: .navigationBar)
            // Opened directly only by the CI screenshots (see `LaunchScene`).
            .navigationDestination(isPresented: $showEqualizer) { EqualizerView() }
            .navigationDestination(isPresented: $showAccount) { AccountSettingsView() }
            .task {
                if LaunchScene.opensEqualizer { showEqualizer = true }
                if LaunchScene.opensAccount { showAccount = true }
            }
        }
    }
}

/// The settings that answer "Cerca nelle impostazioni", each opening the page it is on.
private struct SettingsResults: View {
    let query: String
    let together: Bool

    var body: some View {
        let found = SettingsPlace.allCases.filter(\.isHere).flatMap { place in
            // A page's own name first; its settings after it, those of a page looked for by name included.
            ([place.title] + place.settings).filter { SettingsSearch.matches(query, [$0]) }.map { (place, $0) }
        }
        let rooms = together && SettingsSearch.matches(query, [String(localized: "Ascolta insieme")])
        let language = SettingsSearch.matches(query, [String(localized: "Lingua")])
        Section {
            if rooms {
                Button { AppRouter.shared.openRoom() } label: { SettingsRow("Ascolta insieme", symbol: "person.2.fill", tint: .green) }
                    .foregroundStyle(.primary)
            }
            if language { LanguageSettingsButton() }
            ForEach(Array(found.enumerated()), id: \.offset) { _, item in
                let (place, title) = item
                NavigationLink { place.page } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: title)
                        if title != place.title { Text(verbatim: place.title).font(.footnote).foregroundStyle(.secondary) }
                    }
                }
            }
            if found.isEmpty && !rooms && !language { Text("Nessuna impostazione trovata").foregroundStyle(.secondary) }
        }
    }
}

/// A page of the settings and what is on it, for the search. Tools/check_settings_search.py sees that no setting is missing.
private enum SettingsPlace: CaseIterable {
    case audio, equalizer, headphones, car, playback, mixLab, party, hiddenArtists, lyrics, appearance, lastFM, listenBrainz, storage, updates, about

    var isHere: Bool { self != .updates || Distribution.current.updatesItself }

    var title: String {
        switch self {
        case .audio: String(localized: "Audio")
        case .equalizer: String(localized: "Equalizzatore")
        case .headphones: String(localized: "Modello cuffie")
        case .car: String(localized: "Modalità auto")
        case .playback: String(localized: "Riproduzione")
        case .mixLab: String(localized: "Mix Lab")
        case .party: String(localized: "Modalità serata")
        case .hiddenArtists: String(localized: "Artisti nascosti")
        case .lyrics: String(localized: "Testi")
        case .appearance: String(localized: "Aspetto")
        case .lastFM: "Last.fm"
        case .listenBrainz: "ListenBrainz"
        case .storage: String(localized: "Spazio")
        case .updates: String(localized: "Aggiornamenti")
        case .about: String(localized: "Informazioni")
        }
    }

    @MainActor @ViewBuilder var page: some View {
        switch self {
        case .audio: AudioSettingsView()
        case .equalizer: EqualizerView()
        case .headphones: HeadphoneModelView()
        case .car: CarModeView()
        case .playback: PlaybackSettingsView()
        // Where AutoMix is chosen, while its mixes don't play: Mix Lab alone would change nothing.
        case .mixLab: if PlaybackSettingsView.playsLiveMixes { MixLabSettingsView() } else { PlaybackSettingsView() }
        case .party: PartyModeView().settingsPage("Modalità serata")
        case .hiddenArtists: HiddenArtistsSettingsView()
        case .lyrics: LyricsSettingsView()
        case .appearance: AppearanceSettingsView()
        case .lastFM: LastFMSettingsView()
        case .listenBrainz: ListenBrainzSettingsView()
        case .storage: StorageSettingsView()
        case .updates: UpdatesSettingsView()
        case .about: AboutSettingsView()
        }
    }

    /// Its settings, but for those this device or this version of the app doesn't have.
    @MainActor var settings: [String] {
        let isMac = ProcessInfo.processInfo.isMacCatalystApp
        let downloads = Distribution.current.allowsDownloads
        switch self {
        case .audio:
            return [
                String(localized: "Qualità"), "Wi-Fi", String(localized: "Rete cellulare"),
                String(localized: "Audio spaziale"), String(localized: "Volume uniforme"), String(localized: "Livello del volume"),
                String(localized: "Dolby quando disponibile"), String(localized: "Opus dal primo suono"), String(localized: "Motore audio"),
                String(localized: "Audio spaziale Seaglass"), String(localized: "Crossfeed per cuffie"), String(localized: "Correzione cuffie"),
                String(localized: "Restauro alti"), String(localized: "Modalità notte"),
            ] + (downloads ? [String(localized: "Download")] : [])
                + (isMac ? [] : [String(localized: "Volume nel player"), String(localized: "Loudness dinamica")])
        case .car: return [String(localized: "Posto di guida"), String(localized: "Rumore della strada")]
        case .playback:
            return [
                String(localized: "Transizioni"), String(localized: "AutoMix"), String(localized: "Dissolvenza incrociata"),
                String(localized: "Durata della dissolvenza"), String(localized: "Mix dal vivo"), String(localized: "Stile"),
                String(localized: "Durata del mix"), String(localized: "Variazione di tempo"), String(localized: "Equalizzazione automatica"),
                String(localized: "Mix armonico"), String(localized: "Tieni l'album intero"), String(localized: "Avanti"),
                String(localized: "Segna il mix sulla barra"), String(localized: "Radio automatica"), String(localized: "Salta le compilation lunghe"),
                String(localized: "Pausa quando il volume è a zero"), String(localized: "Nuove uscite"),
            ] + (isMac || !AccountService.shared.isAvailable ? [] : [String(localized: "Apri una stanza all'avvio")])
        case .mixLab:
            return [
                String(localized: "Passaggio dei bassi"), String(localized: "Voci pulite"), String(localized: "Coda d'eco"),
                String(localized: "Dissolvenza sul beat"), String(localized: "Stile per energia"),
            ]
        case .lyrics:
            return [
                String(localized: "Dimensione"), String(localized: "Animazione"), String(localized: "Anteprima nel player"),
                String(localized: "Traduci i testi"), String(localized: "Traduci in"), String(localized: "Testo in lettere latine"),
                String(localized: "Fonte dei testi"),
            ] + (downloads ? [String(localized: "Scarica anche i testi")] : [])
        case .appearance:
            return [
                String(localized: "Stile dell'interfaccia"), String(localized: "Modalità"), String(localized: "Colore del tema"),
                String(localized: "Colori dalla copertina"), String(localized: "Copertina interattiva"),
            ] + (isMac ? [String(localized: "Zoom")] : [])
        case .lastFM: return [String(localized: "Scrobbling")]
        case .listenBrainz: return [String(localized: "Invia gli ascolti")]
        case .storage:
            return [String(localized: "Tracce karaoke salvate"), String(localized: "Cancella ricerche recenti"), String(localized: "Cancella cronologia ascolti")]
                + (downloads ? [String(localized: "Brani scaricati"), String(localized: "Salva i brani che ascolti")] : [])
        case .updates: return [String(localized: "Nuove versioni"), String(localized: "Cerca aggiornamenti")]
        case .about: return [String(localized: "Versione"), String(localized: "Consiglia Seaglass"), String(localized: "Diagnostica")]
        case .equalizer, .headphones, .party, .hiddenArtists: return []
        }
    }
}

/// Where the app's language is chosen: the system's settings.
private struct LanguageSettingsButton: View {
    var body: some View {
        Button {
            // On a Mac an app's language is in System Settings › General › Language & Region.
            let settings = ProcessInfo.processInfo.isMacCatalystApp
                ? "x-apple.systempreferences:com.apple.Localization-Settings.extension"
                : UIApplication.openSettingsURLString
            if let url = URL(string: settings) { UIApplication.shared.open(url) }
        } label: {
            SettingsRow("Lingua", symbol: "globe", tint: .teal, value: Self.appLanguage)
        }
        .foregroundStyle(.primary)
    }

    /// The app's language (the iPhone's, or the one chosen for Seaglass in iOS's settings).
    private static var appLanguage: String {
        let code = Bundle.main.preferredLocalizations.first ?? "en"
        return Locale.current.localizedString(forIdentifier: code)?.capitalized(with: Locale.current) ?? code
    }
}

/// A row of the settings' list: a coloured icon, the topic and, on the right, its current value.
struct SettingsRow: View {
    let title: LocalizedStringKey
    let symbol: String
    let tint: Color
    var value: String?
    @Environment(\.interfaceStyle) private var interfaceStyle

    init(_ title: LocalizedStringKey, symbol: String, tint: Color, value: String? = nil) {
        self.title = title
        self.symbol = symbol
        self.tint = tint
        self.value = value
    }

    var body: some View {
        HStack(spacing: 12) {
            if interfaceStyle == .onda {
                Image(systemName: symbol)
                    .font(.title3.weight(.medium))
                    .foregroundStyle(MaterialYou.primary)
                    .frame(width: 32, height: 44)
            } else {
                Image(systemName: symbol)
                    .font(.callout.weight(.semibold))
                    .foregroundStyle(interfaceStyle.isFlat ? ClassicPalette.accent : Color.primary)
                    .frame(width: 30, height: 30)
                    .background(
                        interfaceStyle.isFlat
                            ? AnyShapeStyle(ClassicPalette.elevated)
                            : AnyShapeStyle(tint.opacity(0.15)),
                        in: .rect(cornerRadius: 7)
                    )
            }
            Text(title)
                .foregroundStyle(interfaceStyle.isFlat ? ClassicPalette.primaryText : Color.primary)
            Spacer(minLength: 8)
            if let value {
                Text(value)
                    .foregroundStyle(interfaceStyle.isFlat ? ClassicPalette.secondaryText : Color.secondary)
                    .lineLimit(1)
            }
        }
    }
}

/// The settings' pages share the app's background.
private extension View {
    func settingsPage(_ title: LocalizedStringKey) -> some View {
        modifier(SettingsPageChrome(title: title))
    }

    func classicSettingsSection(_ classic: Bool) -> some View {
        modifier(SettingsSectionSurface(classic: classic))
    }
}

private struct SettingsSectionSurface: ViewModifier {
    let classic: Bool
    @Environment(\.interfaceStyle) private var style

    @ViewBuilder func body(content: Content) -> some View {
        if style == .onda {
            content.listRowBackground(MaterialYou.surfaceLow)
                .listRowSeparator(.hidden)
        } else if classic {
            content.listRowBackground(ClassicPalette.surface)
                .listRowSeparatorTint(ClassicPalette.separator)
        } else {
            content
        }
    }
}

private struct SettingsPageChrome: ViewModifier {
    let title: LocalizedStringKey
    @Environment(\.interfaceStyle) private var interfaceStyle

    func body(content: Content) -> some View {
        let classic = interfaceStyle.isFlat
        content
            .scrollContentBackground(.hidden)
            .background {
                if classic {
                    FlatBackground()
                } else {
                    BrowseBackground()
                }
            }
            .toolbarBackground(interfaceStyle == .onda ? MaterialYou.surfaceLow
                               : interfaceStyle.isFlat ? ClassicPalette.background : Color.clear, for: .navigationBar)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
    }
}

/// Inset grouped cards in Classico; leave the system default in Seaglass (the two ListStyle
/// types can't share a ternary).
private struct SettingsListStyle: ViewModifier {
    let classic: Bool

    @ViewBuilder func body(content: Content) -> some View {
        if classic {
            content.listStyle(.insetGrouped)
        } else {
            content.listStyle(.insetGrouped)
        }
    }
}

// MARK: Audio

/// "Modello cuffie": which model the headphones in use are, for "Correzione cuffie". Remembered for
/// each pair; "Riconosci dal nome" leaves it to their Bluetooth name.
private struct HeadphoneModelView: View {
    @ObservedObject private var sound = SoundSettings.shared

    var body: some View {
        Form {
            Section {
                if let headphones = sound.headphones {
                    LabeledContent("Cuffie collegate") { Text(verbatim: headphones.name) }
                } else {
                    Text("Collega le cuffie per scegliere il modello.")
                        .foregroundStyle(.secondary)
                }
            }
            Section {
                row(HeadphoneChoice.automatic) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Riconosci dal nome")
                        if let recognized = sound.recognized {
                            Text(verbatim: recognized.name).font(.caption).foregroundStyle(.secondary)
                        } else if sound.headphones != nil {
                            Text("Nome non riconosciuto").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                row(HeadphoneChoice.noCorrection) { Text("Nessuna correzione") }
            } footer: {
                Text("Le curve vengono da AutoEq e dalle misure che riporta (oratory1990, Rtings e altri): portano ogni modello verso la risposta che la maggior parte degli ascoltatori preferisce. La scelta vale per queste cuffie e viene ricordata.")
            }
            ForEach(HeadphoneProfile.brands, id: \.self) { brand in
                Section {
                    ForEach(HeadphoneProfile.all.filter { $0.brand == brand }) { profile in
                        row(profile.id) { Text(verbatim: profile.model) }
                    }
                } header: {
                    Text(verbatim: brand)
                }
            }
        }
        .disabled(sound.headphones == nil)
        .settingsPage("Modello cuffie")
    }

    private func row<Content: View>(_ choice: String, @ViewBuilder label: () -> Content) -> some View {
        Button {
            sound.choose(choice)
        } label: {
            HStack {
                label()
                Spacer()
                if sound.headphones != nil, sound.choice == choice {
                    Image(systemName: "checkmark").foregroundStyle(.tint)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// "Modalità auto": the car connected (and whether a Bluetooth device is one), the driver's seat and
/// the road's compression.
private struct CarModeView: View {
    @ObservedObject private var sound = SoundSettings.shared
    @AppStorage(Preferences.carSeat) private var seat = CarSeat.standard.rawValue
    @AppStorage(Preferences.roadNoise) private var roadNoise = true

    var body: some View {
        Form {
            Section {
                if let car = sound.car, car.isCarPlay {
                    LabeledContent("Auto collegata") { Text(verbatim: car.name) }
                } else if let device = sound.bluetooth {
                    LabeledContent("Dispositivo collegato") { Text(verbatim: device.name) }
                    Toggle("È un'auto", isOn: Binding(get: { sound.car != nil }, set: { sound.setIsCar($0) }))
                } else {
                    Text("Nessuna auto collegata")
                        .foregroundStyle(.secondary)
                }
            } footer: {
                Text("Seaglass riconosce l'auto da CarPlay o dal nome del Bluetooth. Se sbaglia, correggilo qui: la scelta viene ricordata per questo dispositivo.")
            }
            Section {
                Picker("Posto di guida", selection: $seat) {
                    Text("Guida a sinistra").tag(CarSeat.left.rawValue)
                    Text("Guida a destra").tag(CarSeat.right.rawValue)
                    Text("Tutti i posti").tag(CarSeat.all.rawValue)
                }
            } footer: {
                Text("Chi guida è più vicino agli altoparlanti del suo lato, e la voce sembra uscire dalla portiera: Seaglass li fa suonare poco più di un millesimo di secondo dopo, così la voce torna al centro del cruscotto. Per chi siede dietro, scegli Tutti i posti.")
            }
            Section {
                Toggle("Rumore della strada", isOn: $roadNoise)
            } footer: {
                Text("Avvicina i passaggi piano a quelli forti, più delicatamente della Modalità notte, così restano udibili sopra il rumore del viaggio. Con la Modalità notte accesa vale quella.")
            }
        }
        .settingsPage("Modalità auto")
        .onChange(of: seat) { _, _ in SoundSettings.shared.settingsChanged() }
        .onChange(of: roadNoise) { _, _ in SoundSettings.shared.settingsChanged() }
    }
}

private struct AudioSettingsView: View {
    @EnvironmentObject private var player: PlayerController
    @ObservedObject private var equalizer = Equalizer.shared
    @AppStorage(Preferences.wifiQuality) private var wifiQuality = Preferences.defaultWifiQuality
    @AppStorage(Preferences.cellularQuality) private var cellularQuality = Preferences.defaultCellularQuality
    @AppStorage(Preferences.downloadQuality) private var downloadQuality = Preferences.defaultDownloadQuality
    @AppStorage(Preferences.preferDolby) private var preferDolby = true
    @AppStorage(Preferences.opusFromStart) private var opusFromStart = true
    @AppStorage(Preferences.audioEngine) private var audioEngine: AudioEngineKind = .apple
    @AppStorage(Preferences.spatialAudio) private var spatialAudio = true
    @AppStorage(Preferences.normalizeVolume) private var normalizeVolume = true
    @AppStorage(Preferences.volumeLevel) private var volumeLevel: VolumeLevel = .normal
    @AppStorage(Preferences.playerVolumeBar) private var playerVolumeBar = false
    @AppStorage(Preferences.seaglassSpatial) private var seaglassSpatial = false
    @AppStorage(Preferences.seaglassSpatialWidth) private var spatialWidth = 0.7
    @AppStorage(Preferences.loudnessCompensation) private var loudness = false
    @AppStorage(Preferences.crossfeed) private var crossfeed = false
    @AppStorage(Preferences.headphoneCorrection) private var headphoneCorrection = false
    @AppStorage(Preferences.nightMode) private var nightMode = false
    @AppStorage(Preferences.restoreTreble) private var restoreTreble = false
    @AppStorage(Preferences.carMode) private var carMode = false
    @ObservedObject private var sound = SoundSettings.shared

    var body: some View {
        Form {
            Section {
                Picker(selection: $wifiQuality) {
                    ForEach(AudioQuality.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Wi-Fi", systemImage: "wifi")
                }
                Picker(selection: $cellularQuality) {
                    ForEach(AudioQuality.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Rete cellulare", systemImage: "antenna.radiowaves.left.and.right")
                }
                if Distribution.current.allowsDownloads {
                    Picker(selection: $downloadQuality) {
                        ForEach(AudioQuality.downloadCases) { Text($0.downloadTitle).tag($0) }
                    } label: {
                        Label("Download", systemImage: "arrow.down.circle")
                    }
                }
            } header: {
                Text("Qualità")
            } footer: {
                Text("«Massima» usa Opus a 160 kbps, la qualità più alta di YouTube senza Premium.")
            }

            Section {
                Toggle(isOn: $spatialAudio) {
                    Label("Audio spaziale", systemImage: "headphones")
                }
                Toggle(isOn: $normalizeVolume) {
                    Label("Volume uniforme", systemImage: "speaker.wave.2")
                }
                // As Spotify's volume level, it sets how loud "Volume uniforme" plays the songs.
                Picker(selection: $volumeLevel) {
                    ForEach(VolumeLevel.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Livello del volume", systemImage: "dial.medium")
                }
                .disabled(!normalizeVolume)
                // A Mac's player always has its volume, in its corner and in the player bar.
                if !ProcessInfo.processInfo.isMacCatalystApp {
                    Toggle(isOn: $playerVolumeBar) {
                        Label("Volume nel player", systemImage: "speaker.wave.3")
                    }
                }
                NavigationLink { EqualizerView() } label: {
                    LabeledContent {
                        Text(equalizer.isOn ? equalizer.title : String(localized: "Disattivato"))
                    } label: {
                        Label("Equalizzatore", systemImage: "slider.vertical.3")
                    }
                }
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Volume uniforme porta tutti i brani allo stesso livello.")
                    Text("Con Livello del volume i brani più forti scendono a -11 LUFS (Volume forte), a -14 LUFS come su YouTube (Volume normale) o a -19 LUFS (Volume basso); quelli più bassi restano come sono.")
                }
            }

            soundSection

            Section {
                Toggle(isOn: $preferDolby) {
                    Label("Dolby quando disponibile", systemImage: "hifispeaker.2")
                }
                Toggle(isOn: $opusFromStart) {
                    Label("Opus dal primo suono", systemImage: "waveform")
                }
                // Motore Seaglass always streams so.
                .disabled(audioEngine == .seaglass)
            } header: {
                Text("Formato")
            } footer: {
                Text("Con Opus dal primo suono i brani partono subito in Opus invece che in AAC.")
            }

            Section {
                Picker(selection: $audioEngine) {
                    ForEach(AudioEngineKind.allCases) { Text(verbatim: engineTitle($0)).tag($0) }
                } label: {
                    Label("Motore audio", systemImage: "cpu")
                }
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Il Motore Seaglass unisce i brani e i mix di AutoMix al campione esatto e legge i FLAC così come sono. In streaming suona in Opus, anche con la qualità Alta.")
                    Text("Con il Motore Seaglass AutoMix funziona anche con il Tempo cambiato e con il Karaoke, e il pannello Tempo ha in più loop, tonalità, riverbero ed eco.")
                    Text("Con il Motore Seaglass anche i podcast e i brani lunghi partono subito e saltano subito in ogni punto. L'Audio spaziale Seaglass nasce mentre ascolti e funziona insieme ad AutoMix, Tempo e Karaoke; se cambi la tonalità, i brani suonano in stereo.")
                    Text("Il Dolby resta al Motore Apple, e così l'audio spaziale del sistema.")
                }
            }
        }
        .settingsPage("Audio")
        .onChange(of: audioEngine) { _, _ in player.applyEnginePreference() }
        .onChange(of: spatialAudio) { _, _ in player.applySpatialAudioPreference() }
        .onChange(of: normalizeVolume) { _, _ in player.applyAudioEffectsPreference() }
        .onChange(of: volumeLevel) { _, _ in player.applyAudioEffectsPreference() }
        .onChange(of: seaglassSpatial) { _, _ in player.updateSeaglassSpatial() }
        .onChange(of: spatialWidth) { _, _ in player.updateSeaglassSpatial() }
        .onChange(of: loudness) { _, _ in SoundSettings.shared.settingsChanged() }
        .onChange(of: crossfeed) { _, _ in SoundSettings.shared.settingsChanged() }
        .onChange(of: headphoneCorrection) { _, _ in SoundSettings.shared.settingsChanged() }
        .onChange(of: nightMode) { _, _ in SoundSettings.shared.settingsChanged() }
        .onChange(of: restoreTreble) { _, _ in SoundSettings.shared.settingsChanged() }
        .onChange(of: carMode) { _, _ in SoundSettings.shared.settingsChanged() }
    }

    /// An engine's name in the picker: Seaglass's is a beta.
    private func engineTitle(_ kind: AudioEngineKind) -> String {
        kind == .seaglass ? "\(kind.title) · \(String(localized: "Beta"))" : kind.title
    }

    /// Seaglass's own sound: its five-channel remix, Loudness dinamica, the crossfeed, the headphone
    /// correction, the treble restoration, the night and the car modes.
    private var soundSection: some View {
        Section {
            Toggle(isOn: $seaglassSpatial) {
                Label("Audio spaziale Seaglass", systemImage: "person.wave.2")
            }
            .disabled(!spatialAudio)
            if seaglassSpatial && spatialAudio {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Ampiezza")
                    Slider(value: $spatialWidth, in: 0.2...1, step: 0.1) {
                        Text("Ampiezza")
                    } minimumValueLabel: {
                        Image(systemName: "person")
                    } maximumValueLabel: {
                        Image(systemName: "person.wave.2")
                    }
                }
            }
            // The device's volume, which it follows, is an iPhone's and an iPad's.
            if !ProcessInfo.processInfo.isMacCatalystApp {
                Toggle(isOn: $loudness) {
                    Label("Loudness dinamica", systemImage: "ear")
                }
            }
            Toggle(isOn: $crossfeed) {
                Label("Crossfeed per cuffie", systemImage: "headphones")
            }
            Toggle(isOn: $headphoneCorrection) {
                Label("Correzione cuffie", systemImage: "slider.vertical.3")
            }
            if headphoneCorrection {
                NavigationLink { HeadphoneModelView() } label: {
                    LabeledContent("Modello cuffie") {
                        if let profile = sound.profile {
                            Text(verbatim: profile.name)
                        } else if sound.headphones == nil {
                            Text("Nessuna cuffia collegata")
                        } else {
                            Text("Non riconosciute")
                        }
                    }
                }
            }
            Toggle(isOn: $restoreTreble) {
                Label("Restauro alti", systemImage: "sparkles")
            }
            Toggle(isOn: $nightMode) {
                Label("Modalità notte", systemImage: "moon.zzz")
            }
            Toggle(isOn: $carMode) {
                Label("Modalità auto", systemImage: "car")
            }
            if carMode {
                NavigationLink { CarModeView() } label: {
                    LabeledContent("Auto collegata") {
                        if let car = sound.car {
                            Text(verbatim: car.name)
                        } else {
                            Text("Nessuna auto collegata")
                        }
                    }
                }
            }
        } header: {
            Text("Suono")
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                Text("Audio spaziale Seaglass rimescola ogni brano su cinque canali (la voce al centro, gli strumenti davanti, l'ambiente dietro) per l'audio spaziale di iOS, con cuffie che lo supportano. Ogni brano viene preparato la prima volta, in qualche secondo, mentre suona com'è; intanto AutoMix si ferma. Non è Dolby Atmos: i brani sono stereo, e qui vengono aperti nello spazio.")
                Text("Loudness dinamica rinforza bassi e alti quando il volume è basso, come li sente l'orecchio a volume alto. Crossfeed per cuffie porta un po' di ogni canale nell'altro orecchio, come dalle casse: meno stanchezza con i dischi in cui uno strumento suona da un lato solo.")
                Text("Correzione cuffie rende neutro il suono del tuo modello di cuffie, con le misure pubblicate da AutoEq. Restauro alti ricrea gli acuti che lo streaming a 128 kbps taglia sopra i 16 kHz, solo quando mancano. Modalità notte avvicina i passaggi piano e quelli forti, per ascoltare a basso volume senza sobbalzi.")
                Text("Modalità auto si accende da sola in auto, con CarPlay o col Bluetooth: mette la voce al centro per chi guida, tiene udibili i passaggi piano e lascia un po' di margine contro la distorsione del Bluetooth. In auto Loudness dinamica e Audio spaziale Seaglass restano spenti.")
            }
        }
    }
}

// MARK: Playback

/// AutoMix's extra ideas, each on or off: what the live mix does in its transitions.
private struct MixLabSettingsView: View {
    @EnvironmentObject private var player: PlayerController
    @AppStorage(Preferences.mixLabBassKey) private var bass = true
    @AppStorage(Preferences.mixLabVocalsKey) private var vocals = false
    @AppStorage(Preferences.mixLabEchoKey) private var echo = true
    @AppStorage(Preferences.mixLabBeatFadeKey) private var beatFade = false
    @AppStorage(Preferences.mixLabEnergyKey) private var energy = false

    var body: some View {
        Form {
            Section {
                Toggle(isOn: $bass) {
                    Label("Passaggio dei bassi", systemImage: "speaker.wave.3")
                }
                Toggle(isOn: $vocals) {
                    Label("Voci pulite", systemImage: "music.mic")
                }
                Toggle(isOn: $echo) {
                    Label("Coda d'eco", systemImage: "dot.radiowaves.right")
                }
                Toggle(isOn: $beatFade) {
                    Label("Dissolvenza sul beat", systemImage: "metronome")
                }
                Toggle(isOn: $energy) {
                    Label("Stile per energia", systemImage: "bolt")
                }
            } footer: {
                Text("Passaggio dei bassi: nei mix a tempo i bassi passano da un brano all'altro su un battere. Voci pulite: due voci non si sovrappongono quasi mai. Coda d'eco: il brano che finisce può uscire con un'eco a tempo. Dissolvenza sul beat: le dissolvenze partono dal primo tempo di una battuta. Stile per energia: se l'energia sale il brano nuovo si apre, se scende quello in corso si allontana. Per un tempo gentile, scegli Variazione di tempo Delicata.")
            }
        }
        .settingsPage("Mix Lab")
        .onChange(of: bass) { _, _ in player.applyTransitionPreference() }
        .onChange(of: vocals) { _, _ in player.applyTransitionPreference() }
        .onChange(of: echo) { _, _ in player.applyTransitionPreference() }
        .onChange(of: beatFade) { _, _ in player.applyTransitionPreference() }
        .onChange(of: energy) { _, _ in player.applyTransitionPreference() }
    }
}

private struct PlaybackSettingsView: View {
    @EnvironmentObject private var player: PlayerController
    @AppStorage(Preferences.songTransition) private var transition: SongTransition = Preferences.songTransitionSetting
    @AppStorage(Preferences.crossfade) private var crossfade = Preferences.defaultCrossfade
    @AppStorage(Preferences.skipLongMixes) private var skipLongMixes = true
    @AppStorage(Preferences.liveMix) private var liveMix = true
    @AppStorage(Preferences.mixLengthKey) private var mixLength = SegueLength.normal.rawValue
    @AppStorage(Preferences.autoMixEqualiserKey) private var autoMixEqualiser = true
    @AppStorage(Preferences.transitionMark) private var transitionMark = true
    @AppStorage(Preferences.autoMixStyleKey) private var autoMixStyle: AutoMixStyle = .automatic
    @AppStorage(Preferences.autoMixTempoBendKey) private var tempoBend: AutoMixTempoBend = .normal
    @AppStorage(Preferences.autoMixHarmonicKey) private var harmonic = true
    @AppStorage(Preferences.autoMixKeepAlbumKey) private var keepAlbum = true
    @AppStorage(Preferences.skipMixKey) private var skipMix: SkipMix = .cut
    @AppStorage(PartyMode.onKey) private var partyOn = false
    @AppStorage(Preferences.pauseAtZeroVolume) private var pauseAtZeroVolume = false
    @AppStorage(Preferences.newReleases) private var newReleases = false
    @State private var notificationsRefused = false
    @ObservedObject private var hiddenArtists = HiddenArtists.shared
    @ObservedObject private var account = AccountService.shared
    @State private var paywall: PremiumFeature?

    /// AutoMix plays, with its own mixes.
    static var playsLiveMixes: Bool {
        Preferences.liveMixEnabled && TransitionRules.playing(chosen: Preferences.songTransitionSetting, partyOn: PartyMode.Settings.read().on,
                                                              autoMixUnlocked: AccountService.shared.unlocks(.autoMix)) == .autoMix
    }

    /// The transitions that play: AutoMix's while Modalità serata is on (another choice turns it off);
    /// without Premium (where AutoMix needs it) AutoMix is a crossfade, and choosing it explains Premium.
    private var shownTransition: Binding<SongTransition> {
        Binding(get: { TransitionRules.playing(chosen: transition, partyOn: partyOn, autoMixUnlocked: account.unlocks(.autoMix)) },
                set: { value in
                    if value == .autoMix, !account.unlocks(.autoMix) { paywall = .autoMix } else { player.chooseTransition(value) }
                })
    }

    /// A choice's name in the picker: AutoMix is a beta feature, and a Premium one.
    private func pickerTitle(_ option: SongTransition) -> String {
        guard option == .autoMix else { return option.title }
        let beta = "\(option.title) · \(String(localized: "Beta"))"
        return account.unlocks(.autoMix) ? beta : "\(beta) · Premium"
    }

    var body: some View {
        Form {
            Section {
                Picker(selection: shownTransition) {
                    ForEach(SongTransition.allCases) { option in
                        Text(verbatim: pickerTitle(option)).tag(option)
                    }
                } label: {
                    Label("Transizioni", systemImage: "waveform.path")
                }
                if shownTransition.wrappedValue == .crossfade {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Label("Durata della dissolvenza", systemImage: "timer")
                            Spacer()
                            Text("\(Int(crossfade)) s")
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                        }
                        Slider(value: $crossfade, in: 1...12, step: 1)
                    }
                }
            } footer: {
                if partyOn, account.unlocks(.autoMix) {
                    Text("Modalità serata è accesa e usa sempre AutoMix. Se scegli un'altra transizione, si spegne.")
                } else if player.playsPlaylistMix, shownTransition.wrappedValue != .autoMix {
                    Text("La playlist in ascolto ha il Mix attivo: suonano le sue transizioni, non questa. Si spegne dal menu Mix della playlist.")
                } else if shownTransition.wrappedValue == .autoMix {
                    Text("AutoMix sceglie come passare da un brano all'altro, a tempo come un DJ quando il ritmo lo permette.")
                } else if !account.unlocks(.autoMix) {
                    Text(String(localized: "\(PremiumFeature.autoMix.title) fa parte di Premium."))
                }
            }

            if shownTransition.wrappedValue == .autoMix {
                Section {
                    Toggle(isOn: $liveMix) {
                        Label("Mix dal vivo", systemImage: "dial.medium")
                    }
                    if liveMix {
                        Picker(selection: $autoMixStyle) {
                            ForEach(AutoMixStyle.allCases) { Text($0.title).tag($0) }
                        } label: {
                            Label("Stile", systemImage: "wand.and.stars")
                        }
                        Picker(selection: $mixLength) {
                            Text("Breve").tag(SegueLength.short.rawValue)
                            Text("Normale").tag(SegueLength.normal.rawValue)
                            Text("Lunga").tag(SegueLength.long.rawValue)
                        } label: {
                            Label("Durata del mix", systemImage: "ruler")
                        }
                        Picker(selection: $tempoBend) {
                            ForEach(AutoMixTempoBend.allCases) { Text($0.title).tag($0) }
                        } label: {
                            Label("Variazione di tempo", systemImage: "metronome")
                        }
                        Toggle(isOn: $autoMixEqualiser) {
                            Label("Equalizzazione automatica", systemImage: "slider.vertical.3")
                        }
                        Toggle(isOn: $harmonic) {
                            Label("Mix armonico", systemImage: "pianokeys")
                        }
                        Toggle(isOn: $keepAlbum) {
                            Label("Tieni l'album intero", systemImage: "square.stack")
                        }
                        NavigationLink {
                            MixLabSettingsView()
                        } label: {
                            Label("Mix Lab", systemImage: "flask")
                        }
                    }
                    Picker(selection: $skipMix) {
                        ForEach(SkipMix.allCases) { Text($0.title).tag($0) }
                    } label: {
                        Label("Avanti", systemImage: "forward.end")
                    }
                } header: {
                    HStack(spacing: 6) {
                        Text("AutoMix")
                        BetaBadge()
                    }
                } footer: {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("AutoMix prepara il passaggio al brano successivo a tempo con quello in corso, con livelli, bassi e filtri automatici: il tempo dei due brani cambia gradualmente, senza scatti, e torna al loro. Spento, usa i mix del modello precedente.")
                        if liveMix {
                            Text("Stile: Automatico sceglie il meglio (a tempo, filtrato, taglio, dissolvenza); Blend sovrappone i brani sul ritmo; Taglio passa sul primo tempo della battuta; Dissolvenza sfuma. Breve: fino a 8 battute. Normale: fino a 16. Lunga: fino a 32, quando i due brani tengono il tempo così a lungo. Variazione di tempo: quanto il brano successivo può accelerare o rallentare per andare a tempo (4, 8 o 12 %). Con l'equalizzazione automatica bassi, medi, alti, filtri ed eco passano da un brano all'altro; spenta, cambiano solo i volumi. Il mix armonico tiene conto delle tonalità; tieni l'album intero lascia come sono i brani di un album ascoltato in ordine.")
                        }
                        Text("Avanti: Taglio passa subito al brano successivo; Mix veloce lo fa entrare in tre secondi; Mix a tempo lo fa entrare in una battuta, dal primo tempo della prossima.")
                    }
                }
                .onChange(of: mixLength) { _, _ in player.applyTransitionPreference() }
                .onChange(of: autoMixEqualiser) { _, _ in player.applyTransitionPreference() }
                .onChange(of: autoMixStyle) { _, _ in player.applyTransitionPreference() }
                .onChange(of: tempoBend) { _, _ in player.applyTransitionPreference() }
                .onChange(of: harmonic) { _, _ in player.applyTransitionPreference() }
                .onChange(of: keepAlbum) { _, _ in player.applyTransitionPreference() }
            }

            // Its own section, whatever Transizioni says: on, it plays AutoMix's transitions by itself.
            Section {
                NavigationLink {
                    PartyModeView().settingsPage("Modalità serata")
                } label: {
                    HStack(spacing: 8) {
                        Label("Modalità serata", systemImage: "party.popper")
                        BetaBadge()
                        Spacer(minLength: 8)
                        Text(partyOn && account.unlocks(.autoMix) ? PartyMode.phase(PartyMode.Settings.read()).title : String(localized: "Spenta"))
                            .foregroundStyle(.secondary)
                    }
                }
            }

            if shownTransition.wrappedValue != .off {
                Section {
                    Toggle(isOn: $transitionMark) {
                        Label("Segna il mix sulla barra", systemImage: "point.topleft.down.to.point.bottomright.curvepath")
                    }
                } footer: {
                    Text("Quando si avvicina, la barra di avanzamento del player mostra dove avverrà il mix.")
                }
            }

            if account.isAvailable, ListenTogether.canOpenAtLaunch { RoomAtLaunchSection() }

            Section {
                Toggle(isOn: $player.autoRadio) {
                    Label("Radio automatica", systemImage: "infinity")
                }
            } footer: {
                Text("Quando la coda finisce, continua con brani simili.")
            }

            Section {
                Toggle(isOn: $skipLongMixes) {
                    Label("Salta le compilation lunghe", systemImage: "forward.end")
                }
            } footer: {
                Text("Tiene fuori da radio e consigli i video di oltre 15 minuti.")
            }

            Section {
                NavigationLink { HiddenArtistsSettingsView() } label: {
                    HStack {
                        Label("Artisti nascosti", systemImage: "hand.thumbsdown")
                        Spacer(minLength: 8)
                        Text(verbatim: hiddenArtists.names.count.formatted()).foregroundStyle(.secondary)
                    }
                }
            } footer: {
                Text("Gli artisti che hai scelto di non sentire più in radio, mix e consigli. Si aggiungono dal menu ··· di un brano.")
            }

            Section {
                Toggle(isOn: $pauseAtZeroVolume) {
                    Label("Pausa quando il volume è a zero", systemImage: "speaker.slash")
                }
                .onChange(of: pauseAtZeroVolume) { _, _ in VolumeWatcher.shared.update() }
            } footer: {
                Text("Mette in pausa quando abbassi del tutto il volume. Con Seaglass aperta, riprende quando lo rialzi.")
            }

            Section {
                Toggle(isOn: Binding(get: { newReleases }, set: { on in
                    // On at once under the finger; off again if notifications are refused.
                    newReleases = on
                    Task { notificationsRefused = !(await NewReleases.shared.set(on)) }
                })) {
                    Label("Nuove uscite", systemImage: "bell")
                }
            } footer: {
                Text("Una notifica quando esce un album o un singolo degli artisti che ascolti di più. Seaglass guarda le loro pagine una volta al giorno.")
            }
        }
        .alert("Nuove uscite", isPresented: $notificationsRefused) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Per riceverle, consenti le notifiche di Seaglass nelle impostazioni del dispositivo.")
        }
        .settingsPage("Riproduzione")
        .premiumPaywall($paywall)
    }
}

/// "Apri una stanza all'avvio", and the name the others see in it.
private struct RoomAtLaunchSection: View {
    @AppStorage(Preferences.roomAtLaunch) private var isOn = false
    @State private var name = ListenTogether.shared.name

    var body: some View {
        Section {
            Toggle(isOn: $isOn) {
                Label("Apri una stanza all'avvio", systemImage: "person.2")
            }
            if isOn {
                LabeledContent("Il tuo nome") {
                    TextField(ListenTogether.shared.nameWithoutTyping, text: $name)
                        .multilineTextAlignment(.trailing)
                        .textInputAutocapitalization(.words)
                        .autocorrectionDisabled()
                        .submitLabel(.done)
                        .onChange(of: name) { _, text in
                            if text.count > RoomMessages.nameLimit { name = String(text.prefix(RoomMessages.nameLimit)) }
                            ListenTogether.shared.keep(name)
                        }
                }
            }
        } header: {
            Text("Ascolta insieme")
        } footer: {
            Text("Ogni volta che apri Seaglass si apre una stanza. Puoi condividere il link dal player. Le transizioni scelte da chi ospita si sentono sul suo dispositivo.")
        }
    }
}

/// "Artisti nascosti": the artists left out of the radios and the recommendations, each a tap away from
/// coming back.
private struct HiddenArtistsSettingsView: View {
    @ObservedObject private var hidden = HiddenArtists.shared

    var body: some View {
        Form {
            Section {
                if hidden.names.isEmpty { Text("Nessun artista nascosto").foregroundStyle(.secondary) }
                ForEach(hidden.names, id: \.self) { name in
                    HStack {
                        Text(verbatim: name).lineLimit(2)
                        Spacer(minLength: 8)
                        Button("Mostra di nuovo") { withAnimation { hidden.show(name) } }
                            .buttonStyle(.borderless)
                    }
                }
            } footer: {
                Text(hidden.names.isEmpty ? "Per nasconderne uno, apri il menu ··· di un suo brano."
                     : "Restano fuori da radio, mix e consigli. Album, playlist e ricerche che apri tu li suonano come sempre.")
            }
        }
        .settingsPage("Artisti nascosti")
    }
}

// MARK: Lyrics

private struct LyricsSettingsView: View {
    @AppStorage(Preferences.lyricsLatin) private var latin = false
    @AppStorage(Preferences.lyricsSize) private var lyricsSize: LyricsSize = .medium
    @AppStorage(Preferences.lyricsStyle) private var lyricsStyle: LyricsStyle = .focus
    @AppStorage(Preferences.lyricsTranslate) private var translateLyrics = false
    @AppStorage(Preferences.lyricsTranslationTarget) private var translationTarget = Preferences.defaultTranslationTarget
    @AppStorage(Preferences.lyricsInPlayer) private var lyricsInPlayer = false
    @AppStorage(Preferences.lyricsSource) private var source: LyricsSource = .auto
    @AppStorage(Preferences.saveLyrics) private var saveLyrics = true
    @ObservedObject private var account = AccountService.shared
    @State private var paywall: PremiumFeature?

    /// Translation is a Premium feature where Premium can be bought: the switch explains it then.
    private var translation: Binding<Bool> {
        Binding(get: { translateLyrics && account.unlocks(.lyricsTranslation) },
                set: { on in
                    if on, !account.unlocks(.lyricsTranslation) { paywall = .lyricsTranslation } else { translateLyrics = on }
                })
    }

    var body: some View {
        Form {
            Section {
                Picker(selection: $lyricsSize) {
                    ForEach(LyricsSize.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Dimensione", systemImage: "textformat.size")
                }
                Picker(selection: $lyricsStyle) {
                    ForEach(LyricsStyle.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Animazione", systemImage: "sparkles")
                }
            }

            Section {
                Toggle(isOn: $lyricsInPlayer) {
                    Label("Anteprima nel player", systemImage: "quote.bubble")
                }
            } footer: {
                Text("La riga che si sta cantando, e la prossima, sotto la copertina del player. L'anteprima sotto il player resta.")
            }

            Section {
                Toggle(isOn: translation) {
                    HStack {
                        Label("Traduci i testi", systemImage: "translate")
                        if !account.unlocks(.lyricsTranslation) { PremiumBadge() }
                    }
                }
                if translation.wrappedValue {
                    Picker(selection: $translationTarget) {
                        ForEach(Preferences.translationLanguages, id: \.self) { identifier in
                            Text(Preferences.languageName(identifier)).tag(identifier)
                        }
                    } label: {
                        Label("Traduci in", systemImage: "globe")
                    }
                    TranslationDownloadRow(targetIdentifier: translationTarget)
                }
            } footer: {
                Text("La traduzione avviene sul dispositivo, anche offline.")
            }

            Section {
                Toggle(isOn: $latin) {
                    Label("Testo in lettere latine", systemImage: "textformat.abc")
                }
            } footer: {
                Text("Sotto le righe in cirillico, greco, coreano, cinese e giapponese, come si leggono.")
            }

            Section {
                Picker(selection: $source) {
                    ForEach(LyricsSource.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Fonte dei testi", systemImage: "text.magnifyingglass")
                }
            } footer: {
                Text("Automatica cerca su LRCLIB, che ha i testi a tempo, anche parola per parola, e poi su YouTube Music. Per un singolo brano puoi scegliere un'altra versione dal menu ··· del player.")
            }

            if Distribution.current.allowsDownloads {
                Section {
                    Toggle(isOn: $saveLyrics) {
                        Label("Scarica anche i testi", systemImage: "arrow.down.circle")
                    }
                } footer: {
                    Text("I testi dei brani scaricati restano sul dispositivo e si leggono anche senza connessione.")
                }
            }
        }
        .settingsPage("Testi")
        .premiumPaywall($paywall)
    }
}

// MARK: Appearance

private struct AppearanceSettingsView: View {
    @EnvironmentObject private var player: PlayerController
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @AppStorage(Preferences.interfaceStyle) private var style: InterfaceStyle = .seaglass
    @AppStorage(Preferences.appearanceMode) private var mode: AppearanceMode = .automatic
    @AppStorage(Preferences.interactiveArtwork) private var interactiveArtwork = true
    @AppStorage(Preferences.dynamicColors) private var dynamicColors = true
    @AppStorage(Preferences.macZoom) private var zoom = 100

    var body: some View {
        Form {
            if ProcessInfo.processInfo.isMacCatalystApp {
                Section {
                    Picker(selection: $zoom) {
                        ForEach(MacZoom.levels, id: \.self) { level in
                            Text(verbatim: "\(level) %").tag(level)
                        }
                    } label: {
                        Label("Zoom", systemImage: "plus.magnifyingglass")
                    }
                } footer: {
                    Text("Ingrandisce o riduce testi e pulsanti, come su Spotify. Anche con ⌘+, ⌘− e ⌘0.")
                }
                .classicSettingsSection(style == .onda)
            }
            Section {
                Picker(selection: $style) {
                    ForEach(InterfaceStyle.allCases) { choice in
                        Text(choice.title).tag(choice)
                    }
                } label: {
                    Label("Stile dell'interfaccia", systemImage: "rectangle.3.group")
                }
                .pickerStyle(.inline)
                .labelsHidden()
            } header: {
                Text("Stile dell'interfaccia")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Classico è piatto, in verde, come le app di streaming più diffuse: sull'iPhone con Home, Cerca e La tua libreria e il mini player; sul Mac con la barra laterale e il player in basso.")
                }
            }
            .classicSettingsSection(style == .onda)
            Section {
                Picker(selection: $mode) {
                    ForEach(AppearanceMode.allCases) { choice in
                        Text(choice.title).tag(choice)
                    }
                } label: {
                    Label("Modalità", systemImage: "circle.lefthalf.filled")
                }
                .pickerStyle(.segmented)
            } header: {
                Text("Modalità")
            } footer: {
                if style == .onda {
                    Text("Automatica segue la modalità chiara o scura del dispositivo.")
                } else {
                    Text("Automatica segue il dispositivo, chiara o scura. Il player resta scuro, sui colori della copertina.")
                }
            }
            .classicSettingsSection(style == .onda)
            Section {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 6), spacing: 12) {
                    ForEach(AccentChoice.allCases) { choice in
                        Button { accent = choice } label: {
                            Circle()
                                .fill(choice.color.gradient)
                                .frame(width: 34, height: 34)
                                .overlay {
                                    if choice == accent {
                                        Image(systemName: "checkmark")
                                            .font(.footnote.weight(.bold))
                                            .foregroundStyle(.white)
                                    }
                                }
                                .overlay {
                                    Circle().strokeBorder(Color.primary.opacity(choice == accent ? 0.6 : 0), lineWidth: 2)
                                        .padding(-4)
                                }
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(choice.title)
                    }
                }
                .padding(.vertical, 6)
            } header: {
                Text("Colore del tema")
            } footer: {
                if style == .classic { Text("Nello stile Classico il colore è il verde.") }
            }
            .classicSettingsSection(style == .onda)
            .disabled(style.isFlat)

            Section {
                Toggle(isOn: $dynamicColors) {
                    Label("Colori dalla copertina", systemImage: "paintpalette")
                }
                Toggle(isOn: $interactiveArtwork) {
                    Label("Copertina interattiva", systemImage: "rotate.3d")
                }
            } footer: {
                Text("La copertina interattiva si inclina con il dispositivo; con un doppio tocco metti Mi piace.")
            }
            .classicSettingsSection(style == .onda)
        }
        .settingsPage("Aspetto")
        .onChange(of: dynamicColors) { _, _ in player.applyThemePreference() }
    }
}

// MARK: Last.fm

private struct LastFMSettingsView: View {
    @EnvironmentObject private var lastfm: LastFM
    @State private var keyDraft = ""
    @State private var secretDraft = ""
    @State private var editingKeys = false
    @State private var authURL: IdentifiedURL?
    /// On a Mac: the Last.fm page is open in the browser, waiting for the user to come back.
    @State private var authInBrowser = false
    @State private var working = false
    @State private var alertText: String?
    @Environment(\.openURL) private var openURL

    var body: some View {
        Form {
            Section {
                if !lastfm.hasCredentials || editingKeys {
                    TextField("API key", text: $keyDraft)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .font(.body.monospaced())
                    SecureField("Shared secret", text: $secretDraft)
                        .font(.body.monospaced())
                    Button("Salva chiavi") {
                        lastfm.saveCredentials(key: keyDraft, secret: secretDraft)
                        secretDraft = ""
                        editingKeys = false
                    }
                    .disabled(keyDraft.trimmed.isEmpty || secretDraft.trimmed.isEmpty)
                    Link("Crea una API key su last.fm",
                         destination: URL(string: "https://www.last.fm/api/account/create")!)
                } else if let username = lastfm.username, lastfm.isConnected {
                    LabeledContent("Account", value: username)
                    Toggle("Scrobbling", isOn: $lastfm.scrobblingEnabled)
                    if lastfm.pendingCount > 0 {
                        LabeledContent("Scrobble in attesa", value: "\(lastfm.pendingCount)")
                    }
                    Button("Disconnetti", role: .destructive) { lastfm.signOut() }
                } else {
                    Button(action: connect) {
                        HStack {
                            Text("Connetti account Last.fm")
                            if working {
                                Spacer()
                                ProgressView()
                            }
                        }
                    }
                    .disabled(working)
                    Button("Modifica chiavi API") {
                        keyDraft = lastfm.apiKey
                        editingKeys = true
                    }
                }
            } footer: {
                Text("Serve una API key gratuita di Last.fm. Un brano viene registrato dopo metà ascolto o 4 minuti.")
            }
        }
        .settingsPage("Last.fm")
        .sheet(item: $authURL, onDismiss: finishAuth) { item in
            SafariView(url: item.url).ignoresSafeArea()
        }
        .alert("Last.fm", isPresented: $authInBrowser) {
            Button("Annulla", role: .cancel) {}
            Button("OK") { finishAuth() }
        } message: {
            Text("Consenti l'accesso a Seaglass nella pagina di Last.fm aperta nel browser, poi torna qui e fai clic su OK.")
        }
        .alert("Last.fm", isPresented: Binding(get: { alertText != nil }, set: { if !$0 { alertText = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(alertText ?? "")
        }
    }

    private func connect() {
        working = true
        Task {
            do {
                let url = try await lastfm.beginAuth()
                if ProcessInfo.processInfo.isMacCatalystApp {
                    // On a Mac, Safari's sheet would hand the page to the browser anyway (and stay empty).
                    openURL(url)
                    authInBrowser = true
                } else {
                    authURL = IdentifiedURL(url: url)
                }
            } catch {
                alertText = error.localizedDescription
            }
            working = false
        }
    }

    /// Called when the Last.fm page is closed: the user has (hopefully) allowed access.
    private func finishAuth() {
        Task {
            do {
                try await lastfm.completeAuth()
            } catch {
                alertText = error.localizedDescription
            }
        }
    }
}

// MARK: ListenBrainz

private struct ListenBrainzSettingsView: View {
    @ObservedObject private var listenBrainz = ListenBrainz.shared
    @State private var token = ""
    @State private var working = false
    @State private var errorText: String?

    var body: some View {
        Form {
            Section {
                if let username = listenBrainz.username {
                    LabeledContent("Account", value: username)
                    Toggle("Invia gli ascolti", isOn: $listenBrainz.sendingEnabled)
                    if listenBrainz.pendingCount > 0 {
                        LabeledContent("Ascolti in attesa", value: "\(listenBrainz.pendingCount)")
                    }
                    Button("Disconnetti", role: .destructive) { listenBrainz.disconnect() }
                } else {
                    SecureField("Token utente", text: $token)
                        .font(.body.monospaced())
                    if let errorText { Text(verbatim: errorText).font(.footnote).foregroundStyle(.red) }
                    Button(action: connect) {
                        HStack {
                            Text("Connetti")
                            if working {
                                Spacer()
                                ProgressView()
                            }
                        }
                    }
                    .disabled(working || token.trimmed.isEmpty)
                    if let page = URL(string: "https://listenbrainz.org/settings/") { Link("Apri la pagina con il tuo token", destination: page) }
                }
            } footer: {
                Text("ListenBrainz è un registro degli ascolti libero e gratuito, un'alternativa a Last.fm: si possono usare insieme. Un brano viene registrato dopo metà ascolto o 4 minuti.")
            }
        }
        .settingsPage("ListenBrainz")
        .onChange(of: token) { _, _ in errorText = nil }
    }

    private func connect() {
        working = true
        errorText = nil
        Task {
            do {
                try await listenBrainz.connect(token)
                token = ""
            } catch {
                errorText = error.localizedDescription
            }
            working = false
        }
    }
}

// MARK: Storage

private struct StorageSettingsView: View {
    @EnvironmentObject private var downloads: DownloadManager
    @EnvironmentObject private var library: Library
    @AppStorage(Preferences.recentSearches) private var recentSearches = ""
    @AppStorage(Preferences.recentSearchItems) private var recentSearchItems = Data()
    @AppStorage(Preferences.saveWhatPlays) private var saveWhatPlays = false
    @State private var confirmDeleteDownloads = false
    @State private var cacheCleared = false
    /// Bumped after deleting files, so sizes read from disk refresh.
    @State private var storageRevision = 0

    var body: some View {
        Form {
            if library.showsDownloads {
                Section {
                    NavigationLink { DownloadStorageView() } label: {
                        LabeledContent("Brani scaricati",
                                       value: ByteCountFormatter.string(fromByteCount: downloads.totalSize, countStyle: .file))
                    }
                    Button("Elimina tutti i download", role: .destructive) { confirmDeleteDownloads = true }
                        .disabled(downloads.totalSize == 0)
                }
            }

            if Distribution.current.allowsDownloads {
                Section {
                    Toggle(isOn: $saveWhatPlays) {
                        Label("Salva i brani che ascolti", systemImage: "square.and.arrow.down.on.square")
                    }
                } footer: {
                    Text("Scarica i brani che ascolti per almeno metà, solo in Wi-Fi. Occupano spazio: li trovi tra i brani scaricati, dove puoi eliminarli.")
                }
            }

            Section {
                LabeledContent("Tracce karaoke salvate",
                               value: ByteCountFormatter.string(fromByteCount: StemSeparator.cacheSize, countStyle: .file))
                    .id(storageRevision)
                Button("Elimina le tracce karaoke") {
                    StemSeparator.clearCache()
                    storageRevision += 1
                }
                Button(cacheCleared ? "Cache svuotata" : "Svuota cache (copertine e brani Opus)") {
                    URLCache.shared.removeAllCachedResponses()
                    OpusPipeline.clearCache()
                    cacheCleared = true
                }
                .disabled(cacheCleared)
            }

            Section {
                Button("Cancella ricerche recenti") {
                    recentSearches = ""
                    recentSearchItems = Data()
                }
                .disabled(recentSearches.isEmpty && RecentSearch.decode(recentSearchItems).isEmpty)
                Button("Cancella cronologia ascolti", role: .destructive) { library.clearHistory() }
                    .disabled(library.history.isEmpty)
            }
        }
        .settingsPage("Spazio")
        .confirmationDialog("Eliminare tutti i brani scaricati?", isPresented: $confirmDeleteDownloads,
                            titleVisibility: .visible) {
            Button("Elimina", role: .destructive) { downloads.removeAll() }
        }
    }
}

// MARK: Updates

private struct UpdatesSettingsView: View {
    @EnvironmentObject private var updater: AppUpdater
    @AppStorage(Preferences.updateMode) private var updateMode: UpdateMode = .standard

    var body: some View {
        Form {
            Section {
                Picker(selection: $updateMode) {
                    ForEach(UpdateMode.allCases) { Text($0.title).tag($0) }
                } label: {
                    Label("Nuove versioni", systemImage: "arrow.down.app")
                }
                Button {
                    Task { await updater.check(userInitiated: true) }
                } label: {
                    LabeledContent {
                        status
                    } label: {
                        Label("Cerca aggiornamenti", systemImage: "arrow.clockwise")
                            .foregroundStyle(.primary)
                    }
                }
                .disabled(updater.status == .checking)
                if updater.status == .available, let latest = updater.latest {
                    Button {
                        updater.showsNotice = true
                    } label: {
                        Label("Novità della \(latest.version)", systemImage: "sparkles")
                    }
                }
                if case .failed(let message) = updater.status {
                    Text(message)
                        .font(.footnote)
                        .foregroundStyle(.orange)
                }
                MacInstallStatus()
            } footer: {
                if ProcessInfo.processInfo.isMacCatalystApp {
                    Text("Con «Installa in automatico» gli aggiornamenti si scaricano e si preparano da soli. Seaglass ti chiede prima di riavviarsi, oppure li installa quando esci dall'app.")
                } else {
                    Text("Gli aggiornamenti si installano con Sideloadly, AltStore o SideStore. Quelli scaricati sono nell'app File, in Seaglass › \(Storage.updatesFolderName).")
                }
            }
        }
        .settingsPage("Aggiornamenti")
    }

    @ViewBuilder private var status: some View {
        switch updater.status {
        case .checking:
            ProgressView()
        case .upToDate:
            Text("Aggiornata").foregroundStyle(.secondary)
        case .available:
            Text("Nuova versione").foregroundStyle(.tint)
        case .failed:
            Text("Non riuscito").foregroundStyle(.secondary)
        case .idle:
            EmptyView()
        }
    }
}

// MARK: About

private struct AboutSettingsView: View {
    var body: some View {
        Form {
            Section {
                LabeledContent("Versione", value: Bundle.main.appVersion)
                Link("Licenza e crediti", destination: AppUpdater.licenseURL)
                Link("Codice sorgente su GitHub", destination: AppUpdater.repositoryURL)
            } footer: {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Catalogo: YouTube Music · Testi: LRCLIB · Scrobbling: Last.fm")
                    Text("Progetto personale, non affiliato a Google, YouTube o Last.fm.")
                    Text(verbatim: "© 2026 Foglio24")
                }
            }

            Section {
                ShareLink(item: SeaglassSite.invitation) {
                    Label("Consiglia Seaglass", systemImage: "square.and.arrow.up")
                }
            }

            Section {
                NavigationLink { DiagnosticsSettingsView() } label: {
                    Label("Diagnostica", systemImage: "stethoscope")
                }
            }
        }
        .settingsPage("Informazioni")
    }
}

// MARK: Diagnostics

/// What only helps when something goes wrong: crash reports, start times and the last decisions
/// of the player, AutoMix and the karaoke.
private struct DiagnosticsSettingsView: View {
    @ObservedObject private var diagnostics = Diagnostics.shared
    @ObservedObject private var startupMetrics = PlaybackStartupMetrics.shared
    @AppStorage(Preferences.lastOpusFallback) private var lastOpusFallback = ""
    @AppStorage(Preferences.lastCutSong) private var lastCutSong = ""
    @AppStorage(Preferences.opusLastError) private var opusLastError = ""
    @AppStorage(Preferences.nowPlayingAccepted) private var nowPlayingAccepted = -1
    @AppStorage(Preferences.nowPlayingBackend) private var nowPlayingBackend = ""
    @AppStorage(Preferences.lastRouteChange) private var lastRouteChange = ""
    @AppStorage(Preferences.lastHandover) private var lastHandover = ""
    @AppStorage(Preferences.lastEngineFallback) private var lastEngineFallback = ""
    @AppStorage(Preferences.lastAutoMixChoice) private var lastAutoMixChoice = ""

    var body: some View {
        Form {
            Section {
                if diagnostics.reports.isEmpty {
                    Text("Nessun rapporto")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(diagnostics.reports) { report in
                        ShareLink(item: report.file) {
                            LabeledContent {
                                Image(systemName: "square.and.arrow.up")
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(report.summary)
                                        .foregroundStyle(.primary)
                                    Text(report.date, format: .dateTime.day().month().year().hour().minute())
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                    Button("Elimina i rapporti", role: .destructive) { diagnostics.removeAll() }
                }
            } header: {
                Text("Rapporti")
            } footer: {
                Text("Se Seaglass si chiude da sola, iOS prepara un rapporto tecnico: toccalo per condividerlo.")
            }

            Section {
                startupTimes
            } header: {
                Text("Avvio dei brani")
            }

            Section {
                if !opusLastError.isEmpty {
                    LabeledContent("Ultimo errore Opus", value: opusLastError)
                        .textSelection(.enabled)
                }
                if !lastOpusFallback.isEmpty {
                    LabeledContent("Ultimo ripiego su AAC", value: lastOpusFallback)
                        .textSelection(.enabled)
                }
                if !lastCutSong.isEmpty {
                    LabeledContent("Ultimo brano interrotto da YouTube", value: lastCutSong)
                        .textSelection(.enabled)
                }
                LabeledContent {
                    Text(StemSeparator.isAvailable ? "Incluso nell'app" : "Non disponibile")
                } label: {
                    Text("Modello AI (UVR MDX-Net)")
                }
                if let lastRun = StemSeparator.lastRun {
                    LabeledContent("Ultima preparazione", value: lastRun)
                }
                if let note = StemSeparator.interruptedRun {
                    VStack(alignment: .leading, spacing: 4) {
                        Label("L'ultima preparazione si è interrotta", systemImage: "exclamationmark.triangle")
                        Text(note).font(.caption).foregroundStyle(.secondary)
                    }
                }
            } header: {
                Text("Audio e karaoke")
            }

            Section {
                LabeledContent("Player di sistema", value: nowPlayingStatus)
                LabeledContent("Sistema usato", value: nowPlayingBackend.isEmpty ? "—" : nowPlayingBackend)
                LabeledContent("Ultimo cambio di uscita audio", value: lastRouteChange.isEmpty ? "—" : lastRouteChange)
                    .textSelection(.enabled)
                if !lastEngineFallback.isEmpty {
                    LabeledContent("Ultimo ripiego sul Motore Apple", value: lastEngineFallback)
                        .textSelection(.enabled)
                }
                LabeledContent("Ultimo passaggio AutoMix", value: lastHandover.isEmpty ? "—" : lastHandover)
                    .textSelection(.enabled)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Ultima scelta AutoMix")
                    Text(lastAutoMixChoice.isEmpty ? "—" : lastAutoMixChoice)
                        .foregroundStyle(.secondary)
                        .textSelection(.enabled)
                }
                LabeledContent("Bundle ID", value: Bundle.main.bundleIdentifier ?? "—")
                    .textSelection(.enabled)
                // The folder the widgets read the song from (see `SharedStore`): "—" when the signer made none.
                if !ProcessInfo.processInfo.isMacCatalystApp {
                    LabeledContent("Widget", value: SharedStore.activeGroup ?? "—")
                        .textSelection(.enabled)
                }
            } header: {
                Text("Sistema")
            }
            .font(.footnote)
        }
        .settingsPage("Diagnostica")
    }

    /// How long songs take to start (see `PlaybackStartupMetrics`), once there is something to show.
    @ViewBuilder private var startupTimes: some View {
        if let median = startupMetrics.manualMedian {
            LabeledContent("Avvio dei brani scelti",
                           value: String(localized: "\(Self.seconds(median)) · mediana di \(startupMetrics.manualCount)"))
        }
        if let median = startupMetrics.automaticMedian {
            LabeledContent("Passaggio automatico",
                           value: String(localized: "\(Self.seconds(median)) · mediana di \(startupMetrics.automaticCount)"))
        }
        // Each way a song can start, on its own: prepared or not, Opus or not.
        ForEach(Self.sources, id: \.self) { source in
            if let median = startupMetrics.manualMedian(for: source), let name = Self.sourceName(source) {
                LabeledContent(name, value: String(localized: "\(Self.seconds(median.median)) · mediana di \(median.count)"))
            }
        }
        if let last = startupMetrics.last {
            LabeledContent("Ultimo avvio", value: Self.describe(last))
            Button("Azzera i tempi di avvio") { startupMetrics.removeAll() }
        } else {
            Text("Nessun dato")
                .foregroundStyle(.secondary)
        }
    }

    private static let sources: [StartupSource] = [.opusPrepared, .opusResolvedURL, .opusNetwork, .prepared,
                                                   .resolvedURL, .network, .localFile]

    /// The last start, and for Opus its steps: first byte, first decoded audio, first audio played.
    private static func describe(_ sample: PlaybackStartupMetrics.Sample) -> String {
        var parts = [seconds(sample.playingAfter), sourceName(sample.source)].compactMap { $0 }
        if let value = sample.firstByteAfter { parts.append(String(localized: "primo byte \(seconds(value))")) }
        if let value = sample.firstDecodedAfter { parts.append(String(localized: "primo audio decodificato \(seconds(value))")) }
        if let value = sample.firstAudioAfter { parts.append(String(localized: "primo audio \(seconds(value))")) }
        if sample.fellBack { parts.append(String(localized: "Opus non riuscito: AAC")) }
        return parts.joined(separator: " · ")
    }

    private static func seconds(_ value: TimeInterval) -> String {
        value.formatted(.number.precision(.fractionLength(2))) + " s"
    }

    private static func sourceName(_ source: StartupSource?) -> String? {
        switch source {
        case .prepared?, .preparing?: return String(localized: "già preparato")
        case .resolvedURL?: return String(localized: "link già pronto")
        case .network?: return String(localized: "da internet")
        case .localFile?: return String(localized: "file sull'iPhone")
        case .opusPrepared?: return String(localized: "Opus, già preparato")
        case .opusResolvedURL?: return String(localized: "Opus, link già pronto")
        case .opusNetwork?: return String(localized: "Opus, da internet")
        case nil: return nil
        }
    }

    private var nowPlayingStatus: String {
        switch nowPlayingAccepted {
        case 1: return String(localized: "Seaglass (accettato da iOS)")
        case 0: return String(localized: "Rifiutato da iOS")
        default: return "—"
        }
    }
}
