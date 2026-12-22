import SwiftUI

// The pieces of the Home in Seaglass's style and in Classico: the day's mix as a big card, covers with
// their name under them, the moods as capsules. Onda's are in `OndaHome.swift`.

extension DailyMix {
    /// The first of its songs that has a cover (an imported one can be without).
    var coverURL: URL? { covers.lazy.compactMap(\.coverURL).first }
}

/// The day's mix in Seaglass's style: its cover across the page, with the name and play on a bar of glass.
struct MixHeroCard: View {
    let mix: DailyMix
    let busy: Bool
    let action: () -> Void

    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink

    private static let radius: CGFloat = 34

    var body: some View {
        Button(action: action) {
            Color.clear
                .frame(maxWidth: .infinity)
                .frame(height: 252)
                .overlay {
                    CachedImage(url: mix.coverURL, pixels: 1080) {
                        // No cover (or still loading): the theme's colour, not a grey card.
                        Rectangle().fill(LinearGradient(colors: [accent.color.mix(with: .white, by: 0.15), accent.color.mix(with: .black, by: 0.55)],
                                                        startPoint: .topLeading, endPoint: .bottomTrailing))
                    }
                }
                .clipped()
                .overlay(alignment: .bottom) { bar }
                .clipShape(.rect(cornerRadius: Self.radius, style: .continuous))
                .shadow(color: .black.opacity(0.32), radius: 22, y: 14)
                .contentShape(.rect(cornerRadius: Self.radius))
        }
        .buttonStyle(.browsePress)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Il tuo mix di oggi"))
        .accessibilityValue(Text("\(mix.artist) e simili"))
        .accessibilityAddTraits(.isButton)
    }

    private var bar: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 1) {
                Text("Il tuo mix di oggi")
                    .font(.caption.weight(.semibold))
                    .opacity(0.8)
                Text("\(mix.artist) e simili")
                    .font(.title3.weight(.bold))
                    .minimumScaleFactor(0.75)
            }
            .lineLimit(1)
            .foregroundStyle(.primary)
            .frame(maxWidth: .infinity, alignment: .leading)
            PlayDisc(size: 50, busy: busy)
        }
        .padding(.leading, 18)
        .padding(.trailing, 12)
        .padding(.vertical, 12)
        .glassEffect(.regular, in: .rect(cornerRadius: Self.radius - 9, style: .continuous))
        .padding(9)
    }
}

/// A round play button in the text's colour (white in the dark, black in the light), a spinner while busy.
struct PlayDisc: View {
    var size: CGFloat = 44
    var busy = false
    /// White whatever the mode, on a card with colours of its own.
    var white = false

    var body: some View {
        ZStack {
            // `label`, not `primary`: on glass that one is thinned to a grey.
            Circle().fill(white ? Color.white : Color(uiColor: .label))
            if busy {
                ProgressView()
                    .tint(white ? .black : Color(uiColor: .systemBackground))
            } else {
                Image(systemName: "play.fill")
                    .font(.system(size: size * 0.42, weight: .semibold))
                    .foregroundStyle(white ? Color.black : Color(uiColor: .systemBackground))
                    .offset(x: size * 0.04)
            }
        }
        .frame(width: size, height: size)
    }
}

/// The day's mix in Classico: the cover on the left, on a panel of its colour its name, the songs it
/// starts from, "save as a playlist" and play.
struct ClassicMixCard: View {
    let mix: DailyMix
    let busy: Bool
    let saved: Bool
    let save: () -> Void
    let action: () -> Void

    @State private var tone: CoverTone?
    @ScaledMetric(relativeTo: .body) private var side: CGFloat = 158

    var body: some View {
        let cover = mix.coverURL
        HStack(spacing: 0) {
            Color.clear
                .frame(width: 158)
                .overlay { CachedImage(url: cover, pixels: 474) { Rectangle().fill(ClassicPalette.elevated) } }
                .clipped()
            VStack(alignment: .leading, spacing: 5) {
                Text("\(mix.artist) e simili")
                    .font(.title3.bold())
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                Text(verbatim: mix.covers.prefix(4).map(\.title).joined(separator: ", "))
                    .font(.footnote)
                    .foregroundStyle(.white.opacity(0.72))
                    .lineLimit(2)
                Spacer(minLength: 6)
                HStack {
                    Button(action: save) {
                        Image(systemName: saved ? "checkmark.circle.fill" : "plus.circle")
                            .font(.title2)
                            .contentTransition(.symbolEffect(.replace))
                            .foregroundStyle(saved ? ClassicPalette.accent : Color.white.opacity(0.85))
                            .frame(width: 44, height: 44, alignment: .leading)
                            .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .disabled(saved || busy)
                    .accessibilityLabel(Text(saved ? "Salvato" : "Salva come playlist"))
                    Spacer(minLength: 0)
                    Button(action: action) { PlayDisc(size: 44, busy: busy, white: true) }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("Riproduci"))
                }
            }
            .foregroundStyle(.white)
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(height: max(158, side))
        .background((tone?.tint ?? Color(white: 0.3)).mix(with: .black, by: 0.5))
        .clipShape(.rect(cornerRadius: 14, style: .continuous))
        .contentShape(.rect(cornerRadius: 14))
        .onTapGesture(perform: action)
        .coverTone(of: cover, into: $tone)
    }
}

/// A cover with its name and a line under it, in Seaglass's rows and grids. As wide as `size`, or as its
/// column when there is none.
struct CoverCard<Artwork: View>: View {
    let title: String
    var subtitle: String?
    var size: CGFloat? = 148
    var round = false
    var busy = false
    @ViewBuilder let artwork: Artwork

    var body: some View {
        VStack(alignment: round ? .center : .leading, spacing: 9) {
            Color.clear
                .aspectRatio(1, contentMode: .fit)
                .overlay { artwork }
                .overlay {
                    if busy {
                        ProgressView()
                            .controlSize(.large)
                            .tint(.white)
                            .frame(width: 56, height: 56)
                            .background(Color.black.opacity(0.4), in: .circle)
                    }
                }
                .clipShape(round ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: 24, style: .continuous)))
                .shadow(color: .black.opacity(0.22), radius: 12, y: 8)
            VStack(alignment: round ? .center : .leading, spacing: 2) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                if let subtitle {
                    Text(subtitle)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .lineLimit(1)
        }
        .frame(width: size, alignment: round ? .center : .leading)
        .contentShape(.rect)
    }
}

/// The song to carry on with, first of the Home's covers in Seaglass's style: play on the cover, and how
/// far it had got along its bottom.
struct ResumeCoverCard: View {
    let point: PlayerController.ResumePoint
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            CoverCard(title: point.track.title, subtitle: point.track.artist) {
                ArtworkView(track: point.track, cornerRadius: 0)
                    .overlay {
                        PlayDisc(size: 48, white: true)
                            .shadow(color: .black.opacity(0.3), radius: 8, y: 3)
                    }
                    .overlay(alignment: .bottom) {
                        if let length = point.track.duration, length > 0 {
                            GeometryReader { geometry in
                                let share = min(max(point.time / length, 0), 1)
                                ZStack(alignment: .leading) {
                                    Capsule().fill(.white.opacity(0.35))
                                    Capsule().fill(.white).frame(width: geometry.size.width * share)
                                }
                            }
                            .frame(height: 4)
                            .padding(.horizontal, 16)
                            .padding(.bottom, 14)
                        }
                    }
            }
        }
        .buttonStyle(.browsePress)
        .accessibilityLabel(Text("Riprendi \(point.track.title)"))
        .accessibilityValue(Text(verbatim: point.track.artist))
    }
}

/// A capsule of glass with a word on it: a mood on the Home, a filter in the library (solid when chosen).
struct GlassChip: View {
    let title: Text
    var selected = false
    var busy = false

    var body: some View {
        title
            .font(.subheadline.weight(.semibold))
            .lineLimit(1)
            .foregroundStyle(selected ? Color(uiColor: .systemBackground) : Color.primary)
            .opacity(busy ? 0 : 1)
            .overlay { if busy { ProgressView().controlSize(.small) } }
            .padding(.horizontal, 17)
            .padding(.vertical, 10)
            .contentShape(.capsule)
            .modifier(GlassChipLook(selected: selected))
    }
}

private struct GlassChipLook: ViewModifier {
    let selected: Bool

    func body(content: Content) -> some View {
        if selected {
            content.background(Color.primary, in: .capsule)
        } else {
            content.glassEffect(.regular.interactive(), in: .capsule)
        }
    }
}
