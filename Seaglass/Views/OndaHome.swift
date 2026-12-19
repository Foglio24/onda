import SwiftUI

// The pieces of Onda's Home: the day's first mix as a big card on the wave's colours, the other mixes
// as round bubbles, the moods as capsules that wrap over as many lines as they need.

/// The day's first mix, big: its name and artist on the aqua-blue-violet gradient, a wave of light
/// across it, its covers fanned out on the right and a round play button.
struct OndaMixHero: View {
    let mix: DailyMix
    let busy: Bool
    let action: () -> Void

    private static let radius: CGFloat = 30

    var body: some View {
        Button(action: action) {
            HStack(alignment: .center, spacing: 4) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Il tuo mix di oggi")
                        .font(.caption.weight(.heavy))
                        .tracking(1.1)
                        .textCase(.uppercase)
                        .foregroundStyle(.white.opacity(0.85))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Text("Mix \(mix.number)")
                        .font(.system(size: 34, weight: .heavy, design: .rounded))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                    Text("\(mix.artist) e simili")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.white.opacity(0.92))
                        .lineLimit(2)
                    Spacer(minLength: 12)
                    ZStack {
                        Circle().fill(OndaColors.ink)
                        if busy {
                            ProgressView().tint(.white)
                        } else {
                            Image(systemName: "play.fill")
                                .font(.title2)
                                .foregroundStyle(.white)
                                .offset(x: 2)
                        }
                    }
                    .frame(width: 54, height: 54)
                    .shadow(color: .black.opacity(0.25), radius: 8, y: 4)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                fan
            }
            .padding(20)
            .frame(minHeight: 206)
            .background {
                ZStack {
                    OndaColors.diagonal
                    // A wave of light rising from the bottom.
                    OndaWave(depth: 0.6, swell: 0.12, phase: 0.2)
                        .fill(.white.opacity(0.13))
                        .rotationEffect(.degrees(180))
                }
            }
            .clipShape(.rect(cornerRadius: Self.radius, style: .continuous))
            .shadow(color: OndaColors.blue.opacity(0.35), radius: 18, y: 10)
            .contentShape(.rect(cornerRadius: Self.radius))
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Mix \(mix.number)"))
        .accessibilityValue(Text("\(mix.artist) e simili"))
        .accessibilityAddTraits(.isButton)
    }

    /// Up to three of the artist's covers, fanned out, the middle one on top.
    private var fan: some View {
        let covers = Array(mix.covers.prefix(3))
        let middle = CGFloat(covers.count - 1) / 2
        return ZStack {
            ForEach(Array(covers.enumerated()), id: \.offset) { index, track in
                let place = CGFloat(index) - middle
                ArtworkView(track: track, size: 88, cornerRadius: 18)
                    .shadow(color: .black.opacity(0.3), radius: 8, y: 5)
                    .rotationEffect(.degrees(Double(place) * 13))
                    .offset(x: place * 28, y: abs(place) * 10)
                    .zIndex(place == 0 ? 1 : 0)
            }
        }
        .frame(width: 146, height: 150)
        .accessibilityHidden(true)
    }
}

/// One of the other daily mixes: its covers in a circle inside a ring of the wave's colours, its
/// number and artist under it.
struct OndaMixBubble: View {
    let mix: DailyMix
    let busy: Bool

    var body: some View {
        VStack(spacing: 8) {
            PlaylistArtwork(playlist: Playlist(id: UUID(), name: mix.artist, tracks: mix.covers, createdAt: .distantPast),
                            size: 88, cornerRadius: 44)
                .clipShape(.circle)
                .padding(5)
                .overlay {
                    Circle().strokeBorder(AngularGradient(colors: OndaColors.wave + [OndaColors.aqua], center: .center),
                                          lineWidth: 3)
                }
                .overlay {
                    if busy {
                        ProgressView()
                            .tint(.white)
                            .frame(width: 44, height: 44)
                            .background(Color.black.opacity(0.4), in: .circle)
                    }
                }
            Text("Mix \(mix.number)")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(ClassicPalette.primaryText)
                .lineLimit(1)
            Text(mix.artist)
                .font(.caption)
                .foregroundStyle(ClassicPalette.secondaryText)
                .lineLimit(1)
        }
        .frame(width: 104)
        .contentShape(.rect)
    }
}

/// A mood: a capsule of the card colour with the mood's symbol in a little circle of its colour.
struct OndaMoodChip: View {
    let title: String
    let symbol: String
    let tint: Color
    let busy: Bool

    var body: some View {
        HStack(spacing: 8) {
            ZStack {
                Circle().fill(LinearGradient(colors: [tint, tint.mix(with: OndaColors.violet, by: 0.4)],
                                             startPoint: .topLeading, endPoint: .bottomTrailing))
                if busy {
                    ProgressView().controlSize(.mini).tint(.white)
                } else {
                    Image(systemName: symbol)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(.white)
                }
            }
            .frame(width: 30, height: 30)
            Text(title)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(ClassicPalette.primaryText)
                .lineLimit(1)
        }
        .padding(.leading, 5)
        .padding(.trailing, 16)
        .padding(.vertical, 5)
        .background(ClassicPalette.surface, in: .capsule)
        .contentShape(.capsule)
    }
}

/// Lays its views out in rows, left to right, starting a new row when the next one wouldn't fit.
struct OndaFlowLayout: Layout {
    var spacing: CGFloat = 10

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var widest: CGFloat = 0
        for view in subviews {
            let size = fitted(view, in: width)
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            widest = max(widest, x + size.width)
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
        return CGSize(width: proposal.width ?? widest, height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        var y = bounds.minY
        var rowHeight: CGFloat = 0
        for view in subviews {
            let size = fitted(view, in: bounds.width)
            if x > bounds.minX, x + size.width > bounds.maxX {
                x = bounds.minX
                y += rowHeight + spacing
                rowHeight = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }

    /// A view's own size, no wider than the row.
    private func fitted(_ view: LayoutSubview, in width: CGFloat) -> CGSize {
        let ideal = view.sizeThatFits(.unspecified)
        guard ideal.width > width, width.isFinite else { return ideal }
        return view.sizeThatFits(ProposedViewSize(width: width, height: nil))
    }
}
