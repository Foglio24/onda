import SwiftUI

// Home's tonal hero, compact mix cards, and wrapped category chips for Material You.

struct OndaMixHero: View {
    let mix: DailyMix
    let busy: Bool
    let action: () -> Void

    private static let radius = MaterialYou.extraLarge

    var body: some View {
        Button(action: action) {
            HStack(alignment: .center, spacing: 4) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Il tuo mix di oggi")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(MaterialYou.onPrimaryContainer)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Text("Mix \(mix.number)")
                        .font(.largeTitle.weight(.semibold))
                        .foregroundStyle(MaterialYou.onPrimaryContainer)
                        .lineLimit(1)
                    Text("\(mix.artist) e simili")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(MaterialYou.onPrimaryContainer)
                        .lineLimit(2)
                    Spacer(minLength: 12)
                    ZStack {
                        RoundedRectangle(cornerRadius: MaterialYou.medium).fill(MaterialYou.primary)
                        if busy {
                            ProgressView().tint(MaterialYou.onPrimary)
                        } else {
                            Image(systemName: "play.fill")
                                .font(.title2)
                                .foregroundStyle(MaterialYou.onPrimary)
                                .offset(x: 1)
                        }
                    }
                    .frame(width: 54, height: 54)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                fan
            }
            .padding(20)
            .frame(minHeight: 206)
            .background(MaterialYou.primaryContainer, in: .rect(cornerRadius: Self.radius))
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
                    .rotationEffect(.degrees(Double(place) * 8))
                    .offset(x: place * 28, y: abs(place) * 10)
                    .zIndex(place == 0 ? 1 : 0)
            }
        }
        .frame(width: 146, height: 150)
        .accessibilityHidden(true)
    }
}

/// One of the other daily mixes, with a square cover and its artist beneath it.
struct OndaMixBubble: View {
    let mix: DailyMix
    let busy: Bool

    var body: some View {
        VStack(spacing: 8) {
            PlaylistArtwork(playlist: Playlist(id: UUID(), name: mix.artist, tracks: mix.covers, createdAt: .distantPast),
                            size: 92, cornerRadius: MaterialYou.medium)
                .padding(4)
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
        .padding(.vertical, 6)
        .frame(width: 112)
        .background(MaterialYou.surfaceLow, in: .rect(cornerRadius: MaterialYou.large))
        .contentShape(.rect(cornerRadius: MaterialYou.large))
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
                Circle().fill(MaterialYou.harmonized(MaterialYou.secondaryContainer, with: tint))
                if busy {
                    ProgressView().controlSize(.mini).tint(MaterialYou.onSecondaryContainer)
                } else {
                    Image(systemName: symbol)
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(MaterialYou.onSecondaryContainer)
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
        .background(MaterialYou.surfaceContainer, in: .capsule)
        .overlay { Capsule().strokeBorder(MaterialYou.outlineVariant, lineWidth: 1) }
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
