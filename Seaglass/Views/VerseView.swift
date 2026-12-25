import SwiftUI
import UIKit

/// The song and the lines "Condividi una strofa" was opened with (see `LyricsChooser.sharing`).
struct VerseSource: Identifiable {
    let id = UUID()
    let track: Track
    let lines: [String]
}

/// The verse's picture: the song on top, the lines as large as they fit, Seaglass's name at the foot. The same
/// in every style (see `StoryImage`).
struct VerseStoryCard: View {
    let track: Track
    let lines: [String]
    let tint: Color
    let cover: UIImage?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 14) {
                if let cover {
                    Image(uiImage: cover)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 64, height: 64)
                        .clipShape(.rect(cornerRadius: 10, style: .continuous))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: track.title)
                        .font(.system(size: 17, weight: .bold))
                        .lineLimit(2)
                    Text(verbatim: track.artist)
                        .font(.system(size: 14, weight: .medium))
                        .opacity(0.8)
                        .lineLimit(1)
                }
            }
            .frame(height: 64)
            Spacer(minLength: 0)
            words
                .frame(width: StoryImage.size.width - 56, height: 420, alignment: .leading)
            Spacer(minLength: 0)
            HStack(spacing: 8) {
                Image(systemName: "waveform")
                    .font(.system(size: 15, weight: .bold))
                Text(verbatim: "Seaglass")
                    .font(.system(size: 15, weight: .bold))
                Spacer(minLength: 8)
                Text(verbatim: SeaglassSite.host)
                    .font(.system(size: 11, weight: .medium))
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .opacity(0.75)
            }
        }
        .padding(28)
        .foregroundStyle(.white)
        .frame(width: StoryImage.size.width, height: StoryImage.size.height)
        .background(LinearGradient(colors: [tint.mix(with: .black, by: 0.1), tint.mix(with: .black, by: 0.62), Color.black],
                                   startPoint: .top, endPoint: .bottom))
        .environment(\.colorScheme, .dark)
    }

    /// The largest letters with which every line fits.
    private var words: some View {
        ViewThatFits(in: .vertical) {
            ForEach([34, 30, 27, 24, 21, 18, 16, 14] as [CGFloat], id: \.self) { size in
                VStack(alignment: .leading, spacing: 14) {
                    ForEach(lines.indices, id: \.self) { index in
                        Text(verbatim: lines[index])
                            .font(.system(size: size, weight: .heavy))
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
    }
}

/// "Condividi una strofa": tap a few lines in a row (see `Verse`), then the picture of them on the cover's
/// colour, to share or to keep. Made on the device; nothing leaves it until the listener shares it.
struct VerseSheet: View {
    let source: VerseSource
    @Environment(\.dismiss) private var dismiss
    @Environment(\.interfaceStyle) private var style
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @State private var verse = LaunchScene.previewVerse
    @State private var drawn = LaunchScene.previewVerse != nil
    @State private var cover: LoadedArtwork?
    @State private var image: UIImage?

    private var tint: Color { style.isFlat ? ClassicPalette.accent : accent.color }
    private var picked: [String] { verse.map { Verse.text($0, in: source.lines) } ?? [] }

    var body: some View {
        NavigationStack {
            Group {
                if drawn { picture } else { picker }
            }
            .navigationTitle("Condividi una strofa")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fine") { dismiss() }
                }
            }
        }
        .tint(tint)
        // Its own song's cover, whatever plays by now.
        .task { cover = await ArtworkLoader.shared.artwork(for: source.track) }
    }

    private var picker: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 2) {
                Text("Tocca le righe da mettere nell'immagine: fino a \(Verse.mostLines) di seguito.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 12)
                    .padding(.bottom, 10)
                ForEach(source.lines.indices, id: \.self) { index in
                    if source.lines[index].allSatisfy(\.isWhitespace) {
                        Color.clear.frame(height: 16)
                    } else {
                        row(index)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(maxWidth: 640)
            .frame(maxWidth: .infinity)
        }
        .safeAreaInset(edge: .bottom) {
            Button { drawn = true } label: {
                Label(picked.isEmpty ? "Scegli almeno una riga" : "Crea l'immagine", systemImage: "photo")
                    .frame(maxWidth: .infinity)
            }
            .styledButton(prominent: true)
            .controlSize(.large)
            .disabled(picked.isEmpty)
            .frame(maxWidth: 420)
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
        }
    }

    private func row(_ index: Int) -> some View {
        let on = verse?.contains(index) == true
        return Button {
            verse = Verse.toggled(verse, index, in: source.lines)
        } label: {
            Text(verbatim: source.lines[index])
                .font(.title3.weight(on ? .bold : .medium))
                .foregroundStyle(Color.primary.opacity(on ? 1 : 0.7))
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(on ? tint.opacity(0.28) : .clear, in: .rect(cornerRadius: 12, style: .continuous))
                .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private var picture: some View {
        ScrollView {
            VStack(spacing: 18) {
                Group {
                    if let image {
                        Image(uiImage: image)
                            .resizable()
                            .scaledToFit()
                            .accessibilityLabel(Text(verbatim: picked.joined(separator: "\n")))
                    } else {
                        ProgressView()
                            .frame(maxWidth: .infinity)
                            .aspectRatio(9 / 16, contentMode: .fit)
                    }
                }
                .frame(maxWidth: 320)
                .clipShape(.rect(cornerRadius: 26, style: .continuous))
                .shadow(color: .black.opacity(0.25), radius: 18, y: 8)
                StoryImageActions(image: image, name: fileName, title: "Condividi una strofa")
                    .frame(maxWidth: 340)
                Button {
                    drawn = false
                    image = nil
                } label: {
                    Label("Scegli altre righe", systemImage: "quote.bubble").frame(maxWidth: .infinity)
                }
                .styledButton()
                .controlSize(.large)
                .frame(maxWidth: 340)
                Text("L'immagine resta sul dispositivo finché non scegli tu di condividerla o salvarla.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: 340, alignment: .leading)
            }
            .padding(20)
            .frame(maxWidth: .infinity)
        }
        // Again once the cover is there.
        .task(id: cover != nil) {
            image = StoryImage.render(VerseStoryCard(track: source.track, lines: picked, tint: cover?.tint.map(Color.init(uiColor:)) ?? PlayerController.defaultTint,
                                                     cover: cover?.image))
        }
    }

    private var fileName: String {
        let title = String(source.track.title.filter { $0.isLetter || $0.isNumber || $0 == " " }.prefix(40)).trimmingCharacters(in: .whitespaces)
        return title.isEmpty ? "Seaglass" : "Seaglass \(title)"
    }
}
