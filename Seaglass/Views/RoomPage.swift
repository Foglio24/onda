import SwiftUI

/// A room, as a page: over the player or any page it's opened from.
struct RoomPage: View {
    let info: RoomInfo
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var router: AppRouter

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { router.showRoom = false } label: {
                    Image(systemName: "xmark").font(.title3.weight(.semibold)).frame(width: 44, height: 44).contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Chiudi"))
                Spacer()
            }
            .padding(.horizontal, 10)
            .padding(.top, 10)
            RoomPanel(info: info, inset: 20, isPage: true) { router.showRoom = false }
            VStack(spacing: 10) {
                if let notice = together.notice {
                    Label(notice, systemImage: "person.2.fill")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(14)
                        .styledSurface(in: .rect(cornerRadius: 18))
                        .transition(.opacity)
                }
                RoomTransport().opacity(info.queue.isEmpty ? 0.4 : 1)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
            .animation(.default, value: together.notice)
        }
        .background { BrowseBackground() }
        .presentationDetents([.large])
        // (On iPad and Mac a form's sheet would show two songs of the queue.)
        .classicPageSheet()
    }
}

/// How far the song is, the one before, play or pause and the next. A room has no shuffle and no repeat.
private struct RoomTransport: View {
    @EnvironmentObject private var player: PlayerController
    @Environment(\.interfaceStyle) private var style

    var body: some View {
        VStack(spacing: 0) {
            PlayerScrubber(classic: style.isFlat, onda: style == .onda, waving: player.isPlaying) { EmptyView() }
            HStack(spacing: 34) {
                skip("backward.fill", "Brano precedente") { player.previous() }
                Button { player.togglePlayPause() } label: {
                    if style == .onda {
                        OndaPlayDisc(symbol: player.isPlaying ? "pause.fill" : "play.fill", size: 62)
                    } else {
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 26))
                            .foregroundStyle(Color(uiColor: .systemBackground))
                            .frame(width: 62, height: 62)
                            .background(Color.primary, in: .circle)
                    }
                }
                .accessibilityLabel(player.isPlaying ? Text("Pausa") : Text("Riproduci"))
                skip("forward.fill", "Brano successivo") { player.next() }
            }
            .buttonStyle(.plain)
            // As the player's: in this order in every language.
            .environment(\.layoutDirection, .leftToRight)
        }
    }

    private func skip(_ symbol: String, _ label: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.system(size: 26)).frame(width: 56, height: 56).contentShape(.rect) }
            .accessibilityLabel(Text(label))
    }
}

/// Who's in the room, what plays and the queue everyone shares, the same on every device, with who added each song.
/// The room's page, and what the player's queue shows while in a room.
struct RoomPanel: View {
    let info: RoomInfo
    var inset: CGFloat = 16
    /// The page itself: an iPad and a Mac may have the queue's panel open behind it.
    var isPage = false
    /// Once out of the room.
    var left: () -> Void = {}

    @ObservedObject private var together = ListenTogether.shared
    @State private var over: RoomOver?
    /// The songs as they were left here, until the room's queue changes, or for a moment when it doesn't.
    @State private var held: [ComingSong]?

    private var songs: [ComingSong] { held ?? ComingSong.coming(in: info) }
    private var link: URL { together.room.link(to: info.code) }

    var body: some View {
        List {
            Group {
                header
                playing
                Text("Prossimi brani")
                    .font(.headline)
                    .padding(.top, 10)
                    .accessibilityAddTraits(.isHeader)
                if songs.isEmpty { Text("La coda è vuota").font(.subheadline).foregroundStyle(.secondary) }
            }
            .roomRow(inset)
            ForEach(songs) { song in
                RoomSongRow(track: song.track, by: person(song.by), play: info.mayChoose ? { together.choose(.jump(index: song.place, videoID: song.track.videoId ?? "")) } : nil,
                            remove: info.mayChoose ? { together.choose(.remove(index: song.place, videoID: song.track.videoId ?? "")) } : nil)
                    .deleteDisabled(true)
                    .roomRow(inset)
            }
            .onMove(perform: info.mayChoose ? { move($0, to: $1) } : nil)
            Text("Il dispositivo di chi ospita segue le sue impostazioni di AutoMix e dissolvenza. Gli altri dispositivi seguono il brano e la posizione della stanza.")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .padding(.vertical, 12)
                .roomRow(inset)
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .scrollIndicators(.hidden)
        // The songs' handles are always there, as in Classico's queue.
        .environment(\.editMode, .constant(info.mayChoose ? .active : .inactive))
        .onChange(of: info.queue) { held = nil }
        .onChange(of: info.index) { held = nil }
        .task(id: held) {
            // Refused, or lost on the way: back to the room's order.
            guard held != nil else { return }
            try? await Task.sleep(for: .seconds(3))
            if !Task.isCancelled { held = nil }
        }
        .onAppear {
            // A room just opened begins with the invitation.
            guard isPage else { return }
            if let first = LaunchScene.roomOver { over = first } else if together.takeJustOpened() { over = .invite }
        }
        .sheet(item: $over) { opened($0).appEnvironment() }
    }

    private func person(_ id: Int?) -> RoomPerson? { id.flatMap { id in info.people.first { $0.id == id } } }

    private func move(_ from: IndexSet, to: Int) {
        guard let from = from.first, let (moved, ask) = ComingSong.move(songs, from: from, to: to) else { return }
        held = moved
        together.choose(ask)
    }

    // MARK: Who's there

    private var header: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 4) {
                // Where this person hears the music: whoever holds the room, always here.
                if info.holds {
                    device
                } else {
                    Button { over = .device } label: {
                        HStack(spacing: 5) {
                            device
                            Image(systemName: "chevron.down").font(.caption.weight(.bold)).foregroundStyle(.tint)
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint(Text("Cambia"))
                }
                Text(info.holds ? String(localized: "La tua stanza") : String(localized: "Stanza di \(info.hostName)"))
                    .font(.title.bold())
                    .lineLimit(2)
                    .accessibilityAddTraits(.isHeader)
            }
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) { faces; invite; leave }
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) { faces; invite }
                    leave
                }
            }
            if !info.connected || info.pausedForMe || info.onlyHere || !info.people.contains(where: { $0.here && $0.id != info.me }) {
                Text(info.line)
                    .font(.subheadline)
                    .foregroundStyle(info.connected ? AnyShapeStyle(.secondary) : AnyShapeStyle(.red))
            }
            if info.pausedForMe, info.connected {
                Button { _ = together.pausesHere(false) } label: { RoomPill(title: Text("Riprendi con gli altri")) }.buttonStyle(.plain)
            }
            if info.holds {
                Toggle(isOn: Binding(get: { info.open }, set: { together.setOpen($0) })) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Tutti possono scegliere la musica")
                        Text("Spento, solo tu metti in pausa, salti e scegli i brani.").font(.footnote).foregroundStyle(.secondary)
                    }
                }
            } else if !info.open {
                Text("In questa stanza la musica la sceglie solo \(info.hostName).").font(.subheadline).foregroundStyle(.secondary)
            }
        }
    }

    private var device: some View {
        Label(whereHeard(info.listens, info.hostName), systemImage: info.listens ? "speaker.wave.2.fill" : "hifispeaker.2.fill")
            .font(.subheadline.weight(.semibold))
            .labelStyle(.titleAndIcon)
            .foregroundStyle(.tint)
            .lineLimit(1)
    }

    private var faces: some View {
        Button { over = .people } label: { RoomFaces(info: info) }.buttonStyle(.plain)
    }

    private var invite: some View {
        Button { over = .invite } label: { RoomPill(title: Text("Invita")) }.buttonStyle(.plain)
    }

    private var leave: some View {
        Button {
            // Alone, or a guest: just out. The holder of a room with others in it says what becomes of it.
            if info.holds, info.people.count > 1 {
                over = .leave
            } else {
                if info.holds { together.close() } else { together.leave() }
                left()
            }
        } label: {
            RoomPill(title: Text("Esci dalla stanza"))
        }
        .buttonStyle(.plain)
    }

    // MARK: What plays

    private var playing: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("In riproduzione").font(.headline).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 8)
                if info.mayChoose {
                    Button { over = .add } label: { Label("Aggiungi brani", systemImage: "plus").font(.subheadline.weight(.semibold)).labelStyle(.titleAndIcon) }
                        .buttonStyle(.borderedProminent)
                        .buttonBorderShape(.capsule)
                        .controlSize(.small)
                }
            }
            if info.queue.indices.contains(info.index) {
                RoomSongRow(track: info.queue[info.index], by: person(info.by.indices.contains(info.index) ? info.by[info.index] : nil), isPlaying: true)
            }
        }
        .padding(.top, 10)
    }

    // MARK: The sheets

    @ViewBuilder private func opened(_ shown: RoomOver) -> some View {
        switch shown {
        case .invite: RoomInvite(info: info, link: link)
        case .people: RoomPeople(info: info)
        case .device:
            RoomCard {
                RoomCardTitle(text: Text("Dove vuoi ascoltare?"))
                WhereToListen(listens: info.listens, host: info.hostName) {
                    together.setListens($0)
                    over = nil
                }
            }
        case .add: RoomAddSongs(playing: info.queue.indices.contains(info.index) ? info.queue[info.index] : nil)
        case .leave:
            RoomLeave { stays in
                over = nil
                if stays { together.leave() } else { together.close() }
                left()
            }
        }
    }
}

/// What's open over the room.
enum RoomOver: String, Identifiable {
    case invite, people, device, add, leave
    var id: Self { self }
}

/// Where a person of the room hears the music, in words.
func whereHeard(_ listens: Bool, _ host: String) -> String {
    listens ? String(localized: "Su questo dispositivo") : String(localized: "Sul dispositivo di \(host)")
}

private extension View {
    /// A row on the page itself: no card, no line under it.
    func roomRow(_ inset: CGFloat) -> some View {
        listRowBackground(Color.clear)
            .listRowSeparator(.hidden)
            .listRowInsets(EdgeInsets(top: 5, leading: inset, bottom: 5, trailing: inset))
    }
}

private struct RoomPill: View {
    let title: Text

    var body: some View {
        title
            .font(.subheadline.weight(.semibold))
            .lineLimit(1)
            .fixedSize()
            .padding(.horizontal, 14)
            .frame(minHeight: 38)
            .overlay { Capsule().strokeBorder(Color.primary.opacity(0.35), lineWidth: 1) }
            .contentShape(.capsule)
    }
}

private struct RoomSongRow: View {
    let track: Track
    let by: RoomPerson?
    var isPlaying = false
    var play: (() -> Void)?
    var remove: (() -> Void)?

    var body: some View {
        HStack(spacing: 10) {
            if let play {
                Button(action: play) { song }.buttonStyle(.plain)
            } else {
                song
            }
            if let by {
                RoomFace(name: by.name, person: by.id, size: 26).accessibilityLabel(Text("Aggiunto da \(by.name)"))
            }
            if let remove {
                Button(action: remove) {
                    Image(systemName: "xmark").font(.footnote.weight(.bold)).foregroundStyle(.secondary).frame(width: 32, height: 40).contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Rimuovi"))
            }
        }
    }

    private var song: some View {
        HStack(spacing: 12) {
            ArtworkView(track: track, size: 48, cornerRadius: 8)
            VStack(alignment: .leading, spacing: 2) {
                Text(track.title)
                    .fontWeight(.medium)
                    .foregroundStyle(isPlaying ? AnyShapeStyle(.tint) : AnyShapeStyle(.primary))
                    .lineLimit(1)
                Text(track.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

// MARK: Faces

/// Someone's face: the first letter of their name, in their colour, the same on everyone's device whatever the app.
struct RoomFace: View {
    let name: String
    let person: Int
    let size: CGFloat
    var here = true

    private static let colors: [UInt32] = [0xE0457B, 0x3D7BF0, 0x1E9E5A, 0xD9731A, 0x8A5CF0, 0x12909B, 0xD94141, 0x9A7B1C]

    private var color: Color {
        let rgb = Self.colors[((person - 1) % Self.colors.count + Self.colors.count) % Self.colors.count]
        return Color(red: Double(rgb >> 16 & 255) / 255, green: Double(rgb >> 8 & 255) / 255, blue: Double(rgb & 255) / 255)
    }

    var body: some View {
        Text(verbatim: name.trimmingCharacters(in: .whitespaces).first.map { String($0).uppercased() } ?? "?")
            .font(.system(size: size * 0.42, weight: .bold, design: .rounded))
            .foregroundStyle(.white.opacity(here ? 1 : 0.7))
            .frame(width: size, height: size)
            .background(color.opacity(here ? 1 : 0.4), in: .circle)
            // (Whole over another face, or the page.)
            .background(Color(uiColor: .systemBackground), in: .circle)
    }
}

/// Up to three people of the room, the holder first, one over the other, and how many more there are.
private struct RoomFaces: View {
    let info: RoomInfo

    var body: some View {
        let people = info.people.sorted { ($0.id == info.host ? 0 : 1) < ($1.id == info.host ? 0 : 1) }
        HStack(spacing: 6) {
            HStack(spacing: -8) {
                ForEach(Array(people.prefix(3).enumerated()), id: \.element.id) { at, person in
                    RoomFace(name: person.name, person: person.id, size: 28, here: person.here).zIndex(Double(-at))
                }
            }
            if people.count > 3 { Text(verbatim: "+\(people.count - 3)").font(.footnote.weight(.semibold)).padding(.trailing, 6) }
        }
        .padding(5)
        .overlay { Capsule().strokeBorder(Color.primary.opacity(0.2), lineWidth: 1) }
        .contentShape(.capsule)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Chi c'è nella stanza"))
        .accessibilityValue(Text(verbatim: people.map(\.name).joined(separator: ", ")))
    }
}
