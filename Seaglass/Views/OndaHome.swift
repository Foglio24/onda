import SwiftUI

/// A recommendation cover with the mix and artist over the artwork.
struct OndaMixBubble: View {
    let mix: DailyMix
    let busy: Bool

    var body: some View {
        PlaylistArtwork(playlist: Playlist(id: UUID(), name: mix.artist, tracks: mix.covers, createdAt: .distantPast),
                        cornerRadius: MaterialYou.small)
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Mix \(mix.number)")
                        .font(.caption.weight(.semibold))
                    Text(mix.artist)
                        .font(.subheadline.weight(.semibold))
                }
                .lineLimit(1)
                .foregroundStyle(.white)
                .padding(8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background {
                    LinearGradient(colors: [.clear, .black.opacity(0.82)], startPoint: .top, endPoint: .bottom)
                }
            }
            .overlay {
                if busy {
                    ProgressView()
                        .tint(.white)
                        .frame(width: 44, height: 44)
                        .background(Color.black.opacity(0.4), in: .circle)
                }
            }
            .clipShape(.rect(cornerRadius: MaterialYou.small))
            .contentShape(.rect(cornerRadius: MaterialYou.small))
    }
}

/// A mood: a capsule of the card colour with the mood's symbol in a little circle of its colour.
struct OndaMoodChip: View {
    let title: String
    let busy: Bool

    var body: some View {
        HStack(spacing: 6) {
            if busy {
                ProgressView().controlSize(.mini).tint(MaterialYou.onSurfaceVariant)
            }
            Text(title)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(MaterialYou.onSurface)
                .lineLimit(1)
        }
        .padding(.horizontal, 13)
        .padding(.vertical, 8)
        .background(MaterialYou.surfaceLow, in: .capsule)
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
