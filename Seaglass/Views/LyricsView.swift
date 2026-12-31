import NaturalLanguage
import SwiftUI
import Translation

struct LyricsView: View {
    @EnvironmentObject private var player: PlayerController
    @ObservedObject private var chooser = LyricsChooser.shared
    @Environment(\.playerTextScale) private var textScale
    @Environment(\.interfaceStyle) private var interfaceStyle

    var body: some View {
        if let lines = LaunchScene.playerPreviewLyrics {
            LyricsClock(lines: lines, textScale: textScale)
        } else {
            lyricsContent
        }
    }

    @ViewBuilder private var lyricsContent: some View {
        switch chooser.lyrics(for: player.current, player.lyrics) {
        case .idle, .loading:
            ProgressView()
                .tint(interfaceStyle == .onda ? MaterialYou.primary : .white)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .synced(let lines):
            LyricsClock(lines: lines, textScale: textScale)
        case .plain(let text):
            PlainLyrics(text: text, textScale: textScale)
        case .unavailable:
            ContentUnavailableView {
                Label("Testo non disponibile", systemImage: "quote.bubble")
            } description: {
                Text("Nessuna fonte ha il testo di questo brano.")
            } actions: {
                if let track = player.current, track.videoId != nil, !track.isPodcastEpisode {
                    Button("Aggiungi il testo") { chooser.open(for: track, editing: true) }.buttonStyle(.bordered)
                }
            }
        }
    }

    /// Fades the lines in and out at the top and bottom edges.
    static var edgeFade: some View {
        LinearGradient(stops: [
            .init(color: .clear, location: 0),
            .init(color: .black, location: 0.08),
            .init(color: .black, location: 0.92),
            .init(color: .clear, location: 1),
        ], startPoint: .top, endPoint: .bottom)
    }
}

/// Lyrics without times, one text to scroll; with "Testo in lettere latine", line by line with how each sounds.
private struct PlainLyrics: View {
    let text: String
    let textScale: CGFloat
    @Environment(\.interfaceStyle) private var interfaceStyle
    @AppStorage(Preferences.lyricsLatin) private var latinSetting = false
    @State private var latin: [String]?

    private var lines: [String] { text.components(separatedBy: "\n") }

    var body: some View {
        let lines = self.lines
        let material = interfaceStyle == .onda
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                Group {
                    if latinSetting, let latin, latin.count == lines.count {
                        VStack(alignment: .leading, spacing: 8) {
                            ForEach(lines.indices, id: \.self) { index in
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(verbatim: lines[index])
                                    if !latin[index].isEmpty {
                                        Text(verbatim: latin[index])
                                            .font(.system(size: 14 * textScale, weight: .medium))
                                            .opacity(0.75)
                                    }
                                }
                            }
                        }
                    } else {
                        Text(verbatim: text)
                    }
                }
                .font(textScale == 1 ? .title3.weight(.semibold) : .system(size: 20 * textScale, weight: .semibold))
                .multilineTextAlignment(material ? .center : .leading)
                .frame(maxWidth: .infinity, alignment: material ? .center : .leading)
                LyricsFooter(lines: lines)
            }
            .padding(.vertical, 32)
        }
        .scrollIndicators(.hidden)
        .mask { LyricsView.edgeFade }
        .task(id: latinSetting ? lines : []) { latin = latinSetting ? await LyricsRomanizer.latin(lines) : nil }
    }
}

/// Follows the position (four times a second) and hands the current line to `SyncedLyrics`,
/// which redraws only when the line changes.
private struct LyricsClock: View {
    let lines: [LyricLine]
    let textScale: CGFloat
    @EnvironmentObject private var progress: PlaybackProgress

    var body: some View {
        // Lines are sorted by time and their ids are their positions.
        let currentID = lines.last(where: { $0.time <= progress.currentTime + 0.25 })?.id
        SyncedLyrics(lines: lines, currentID: currentID, textScale: textScale)
            .equatable()
    }
}

/// Karaoke-style lyrics: the current line lights up and stays centred; tap a line to jump there.
/// With translation on, each line shows its translation underneath, made on the iPhone by Apple's
/// Translation framework (see `LyricsTranslator`, which starts as soon as the song does).
private struct SyncedLyrics: View, Equatable {
    let lines: [LyricLine]
    let currentID: Int?
    let textScale: CGFloat
    @EnvironmentObject private var translator: LyricsTranslator
    @AppStorage(Preferences.lyricsStyle) private var style: LyricsStyle = .focus
    @AppStorage(Preferences.lyricsSize) private var size: LyricsSize = .medium
    @AppStorage(Preferences.lyricsTranslate) private var translateSetting = false
    @AppStorage(Preferences.lyricsTranslationTarget) private var targetIdentifier = Preferences.defaultTranslationTarget
    @AppStorage(Preferences.lyricsLatin) private var latinSetting = false
    @ObservedObject private var account = AccountService.shared
    @Environment(\.interfaceStyle) private var interfaceStyle
    @Environment(\.translatesFromHeader) private var translatesFromHeader

    /// How the lines in another alphabet sound, by line id ("Testo in lettere latine").
    @State private var latin: [Int: String] = [:]

    /// Translation is a Premium feature where Premium can be bought.
    private var translateEnabled: Bool { translateSetting && account.unlocks(.lyricsTranslation) }

    /// Used only to download a missing language, which shows the system sheet.
    @State private var configuration: TranslationSession.Configuration?
    @State private var downloading = false

    /// Translated text by line id, once these lyrics have it.
    private var translations: [Int: String] {
        translator.isShowing(lines) ? translator.translations : [:]
    }

    /// A language that can translate these lyrics once downloaded.
    private var downloadableSource: Locale.Language? {
        guard !downloading, translator.isShowing(lines), case .needsDownload(let source) = translator.phase else {
            return nil
        }
        return source
    }

    /// Short status under the 文A button ("Il testo è già in italiano", "Traduzione…"…).
    private var translationNote: String? {
        if downloading { return String(localized: "Download della lingua…") }
        guard translator.isShowing(lines) else { return nil }
        switch translator.phase {
        case .translating: return translations.isEmpty ? String(localized: "Traduzione…") : nil
        case .note(let text): return text
        default: return nil
        }
    }

    private var inactiveOpacity: Double { style == .fade ? 0.22 : 0.32 }
    private var lyricAnchor: UnitPoint { interfaceStyle == .classic ? UnitPoint(x: 0.5, y: 0.3) : .center }

    nonisolated static func == (lhs: SyncedLyrics, rhs: SyncedLyrics) -> Bool {
        lhs.currentID == rhs.currentID && lhs.lines == rhs.lines && lhs.textScale == rhs.textScale
    }

    /// Changes whenever the song or the translation settings change.
    private var translationKey: String {
        "\(translateEnabled)|\(targetIdentifier)|\(lines.count)|\(lines.first?.text ?? "")"
    }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 26 * textScale) {
                    ForEach(lines) { line in
                        let active = line.id == currentID
                        let sung = currentID.map { line.id <= $0 } ?? false
                        let classic = interfaceStyle.isFlat
                        let material = interfaceStyle == .onda
                        let design: Font.Design = classic ? .default : .rounded
                        let upcoming = material ? MaterialYou.onSurfaceVariant.opacity(0.76) : Color.black.opacity(0.55)
                        let color = material ? (active ? MaterialYou.onSurface : upcoming)
                                             : (classic ? (sung ? Color.white : upcoming)
                                                        : Color.white.opacity(active ? 1 : inactiveOpacity))
                        VStack(alignment: material ? .center : .leading, spacing: 6) {
                            Group {
                                if active, !line.words.isEmpty {
                                    SungWords(line: line, waiting: classic ? upcoming : Color.white.opacity(inactiveOpacity + 0.08))
                                } else {
                                    Text(line.text.isEmpty ? "♪" : line.text)
                                }
                            }
                                .font(.system(size: size.points * textScale * (material ? 1.12 : 1), weight: .bold, design: design))
                                .foregroundStyle(color)
                            if let sounds = latin[line.id] {
                                underline(sounds, color: color, material: material, classic: classic, active: active, design: design)
                            }
                            if let translated = translations[line.id] {
                                underline(translated, color: color, material: material, classic: classic, active: active, design: design)
                            }
                        }
                        .blur(radius: !classic && style == .focus && !active ? 0.8 : 0)
                        .scaleEffect(classic || style == .fade || active ? 1 : 0.94, anchor: .leading)
                        .shadow(color: Color.white.opacity(!classic && style == .glow && active ? 0.75 : 0),
                                radius: !classic && style == .glow && active ? 14 : 0)
                        .padding(.horizontal, material ? 14 : 0)
                        .padding(.vertical, material ? 8 : 0)
                        .multilineTextAlignment(material ? .center : .leading)
                        .frame(maxWidth: .infinity, alignment: material ? .center : .leading)
                        .contentShape(.rect)
                        .onTapGesture { PlayerController.shared.seek(to: max(0, line.time)) }
                        .animation(.spring(duration: 0.5, bounce: 0.2), value: active)
                        .id(line.id)
                    }
                    LyricsFooter(lines: lines.map(\.text))
                }
                .padding(.vertical, 160)
            }
            .scrollIndicators(.hidden)
            .onChange(of: currentID) { _, id in
                guard let id else { return }
                // The classic style keeps the line sung a third of the way down, with what comes next under it.
                withAnimation(.spring(duration: 0.6)) { proxy.scrollTo(id, anchor: lyricAnchor) }
            }
            .onChange(of: textScale) { _, _ in
                if let currentID { proxy.scrollTo(currentID, anchor: .center) }
            }
            // The translation coming in (or going away) makes every line above taller (or shorter): the
            // one being sung stays where it was.
            .onChange(of: translations.count) { _, _ in
                if let currentID { proxy.scrollTo(currentID, anchor: lyricAnchor) }
            }
            .onChange(of: latin.count) { _, _ in
                if let currentID { proxy.scrollTo(currentID, anchor: lyricAnchor) }
            }
            .onAppear {
                if let currentID { proxy.scrollTo(currentID, anchor: .center) }
            }
        }
        .mask { LyricsView.edgeFade }
        // Outside the fade, so the controls are always fully visible.
        .overlay(alignment: .topTrailing) { translationControls }
        // Usually already done by the player when the song started; this catches setting changes.
        .task(id: translationKey) {
            translator.show(lines)
            translator.prepare(lines)
        }
        .task(id: latinSetting ? lines.map(\.text) : []) {
            guard latinSetting, let sounds = await LyricsRomanizer.latin(lines.map(\.text)) else { return latin = [:] }
            latin = Dictionary(uniqueKeysWithValues: zip(lines.map(\.id), sounds).filter { !$0.1.isEmpty })
        }
        .onChange(of: translator.phase) { _, phase in
            guard translator.userAsked, phase != .translating, phase != .off else { return }
            translator.userAsked = false
            // The user just turned translation on: ask for the missing language straight away.
            if case .needsDownload(let source) = phase { downloadAndTranslate(from: source) }
        }
        .translationTask(configuration) { session in
            await translator.translate(lines, with: session)
            downloading = false
        }
    }

    /// A line's translation, or how it sounds, under it.
    private func underline(_ text: String, color: Color, material: Bool, classic: Bool, active: Bool, design: Font.Design) -> some View {
        Text(verbatim: text)
            .font(.system(size: size.points * textScale * 0.6, weight: .semibold, design: design))
            .foregroundStyle(material ? color : (classic ? color.opacity(0.8) : Color.white.opacity(active ? 0.7 : inactiveOpacity * 0.8)))
    }

    // MARK: Translation

    private var translationControls: some View {
        VStack(alignment: .trailing, spacing: 6) {
            if !translatesFromHeader { LyricsTranslateButton() }

            if translateEnabled, let source = downloadableSource {
                Button {
                    downloadAndTranslate(from: source)
                } label: {
                    Label("Scarica \(Preferences.languageName(source.minimalIdentifier)) per tradurre",
                          systemImage: "arrow.down.circle.fill")
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(Color.black.opacity(0.45), in: .capsule)
                }
                .buttonStyle(.plain)
            } else if translateEnabled, let note = translationNote {
                Text(note)
                    .font(.caption.weight(.semibold))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(Color.black.opacity(0.45), in: .capsule)
            }
        }
        .foregroundStyle(.white)
        .padding(.top, 4)
    }

    /// The system shows its download sheet for the language, then the lines are translated.
    private func downloadAndTranslate(from source: Locale.Language) {
        downloading = true
        let target = Locale.Language(identifier: targetIdentifier)
        if configuration?.source == source, configuration?.target == target {
            // Same languages as a download the user cancelled: ask again.
            configuration?.invalidate()
        } else {
            configuration = TranslationSession.Configuration(source: source, target: target)
        }
    }
}

/// The line being sung, its words lighting up one by one as they're sung. Only this line redraws, and only
/// while the music plays: between the player's own ticks (four a second) the time goes on by itself.
private struct SungWords: View {
    let line: LyricLine
    let waiting: Color
    @EnvironmentObject private var progress: PlaybackProgress
    @EnvironmentObject private var player: PlayerController
    @State private var lastTick = Date.now

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 20, paused: !player.isPlaying)) { context in
            // No further than a tick ahead: a song that stalls doesn't run away from its words.
            let since = player.isPlaying ? min(0.3, max(0, context.date.timeIntervalSince(lastTick))) : 0
            Text(lit(line.sungLength(at: progress.currentTime + since)))
        }
        .onChange(of: progress.currentTime) { _, _ in lastTick = .now }
    }

    private func lit(_ sung: Int) -> AttributedString {
        var waitingText = AttributedString(String(line.text.dropFirst(sung)))
        waitingText.foregroundColor = waiting
        return AttributedString(String(line.text.prefix(sung))) + waitingText
    }
}

/// The 文A button, on the lyrics or (Seaglass on iPhone and iPad) in the player's header, where the heart
/// is on the other pages.
struct LyricsTranslateButton: View {
    var inHeader = false
    @Environment(\.interfaceStyle) private var interfaceStyle
    @AppStorage(Preferences.lyricsTranslate) private var translateSetting = false
    @ObservedObject private var account = AccountService.shared
    @State private var paywall: PremiumFeature?

    private var isOn: Bool { translateSetting && account.unlocks(.lyricsTranslation) }

    var body: some View {
        Button {
            guard account.unlocks(.lyricsTranslation) else {
                paywall = .lyricsTranslation
                return
            }
            UserDefaults.standard.set(true, forKey: Preferences.lyricsTranslateUsed)
            translateSetting.toggle()
            LyricsTranslator.shared.userAsked = translateSetting
        } label: {
            if inHeader {
                Image(systemName: "translate")
                    .font(.title3.weight(.semibold))
                    .modifier(LikeButtonLook(glass: true, tint: isOn ? Color.white.opacity(0.35) : nil))
            } else {
                Image(systemName: "translate")
                    .font(.footnote.weight(.semibold))
                    .frame(width: 36, height: 36)
                    .foregroundStyle(interfaceStyle == .onda ? (isOn ? MaterialYou.onSecondaryContainer : MaterialYou.onSurfaceVariant)
                                                             : Color.primary)
                    .background(interfaceStyle == .onda
                                ? (isOn ? MaterialYou.secondaryContainer : MaterialYou.surfaceHigh)
                                : Color.white.opacity(isOn ? 0.3 : 0.12), in: .circle)
                    .contentShape(.circle)
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(isOn ? "Nascondi traduzione" : "Mostra traduzione")
        .premiumPaywall($paywall)
    }
}

/// Settings row that downloads the translation language ahead of time, so lyrics translate offline.
struct TranslationDownloadRow: View {
    let targetIdentifier: String
    @State private var status: LanguageAvailability.Status?
    @State private var configuration: TranslationSession.Configuration?

    /// Most lyrics are in English: the download pairs it with the chosen language
    /// (Italian when the chosen language is English).
    private var source: Locale.Language {
        Locale.Language(identifier: targetIdentifier.hasPrefix("en") ? "it" : "en")
    }

    var body: some View {
        HStack {
            Label("Lingua offline", systemImage: "arrow.down.circle")
            Spacer()
            switch status {
            case .installed?:
                Text("Scaricata").foregroundStyle(.secondary)
            case .supported?:
                Button("Scarica") {
                    configuration = TranslationSession.Configuration(
                        source: source, target: Locale.Language(identifier: targetIdentifier))
                }
            case .unsupported?:
                Text("Non disponibile").foregroundStyle(.secondary)
            default:
                ProgressView()
            }
        }
        .task(id: targetIdentifier) { await refresh() }
        .translationTask(configuration) { session in
            try? await session.prepareTranslation()
            await refresh()
        }
    }

    private func refresh() async {
        status = await LanguageAvailability().status(from: source, to: Locale.Language(identifier: targetIdentifier))
    }
}
