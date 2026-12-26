import CoreImage.CIFilterBuiltins
import SwiftUI

/// The sheets of "Ascolta insieme": from the bottom of the screen, as tall as what's in them.
struct RoomCard<Content: View>: View {
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 420

    var body: some View {
        ScrollView {
            VStack(spacing: 18) { content }
                .padding(.horizontal, 24)
                .padding(.top, 32)
                .padding(.bottom, 16)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        // On an iPad and a Mac the sheet has a size of its own.
        .defaultScrollAnchor(.center, for: .alignment)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
    }
}

struct RoomCardTitle: View {
    let text: Text

    var body: some View {
        text.font(.title2.bold()).multilineTextAlignment(.center).frame(maxWidth: .infinity).accessibilityAddTraits(.isHeader)
    }
}

/// A group of lines in a sheet.
private struct RoomGroup<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .background(Color.primary.opacity(0.07), in: .rect(cornerRadius: 20, style: .continuous))
    }
}

/// The look of a sheet's buttons, as wide as the sheet.
private struct RoomWideButton: ViewModifier {
    var prominent = true

    @ViewBuilder func body(content: Content) -> some View {
        if prominent {
            content.buttonStyle(.borderedProminent).modifier(Rounded())
        } else {
            content.buttonStyle(.bordered).tint(Color.primary).modifier(Rounded())
        }
    }

    private struct Rounded: ViewModifier {
        func body(content: Content) -> some View { content.buttonBorderShape(.capsule).controlSize(.large).fontWeight(.semibold) }
    }
}

// MARK: Inviting

/// The three ways into the room: its link, the devices nearby and the code to point a phone at.
struct RoomInvite: View {
    let info: RoomInfo
    let link: URL

    var body: some View {
        RoomCard {
            RoomCardTitle(text: Text("Invita nella stanza"))
            ShareLink(item: link) {
                Label("Condividi link", systemImage: "square.and.arrow.up").frame(maxWidth: .infinity)
            }
            .modifier(RoomWideButton())
            // (Only whoever holds the room is found by the others.)
            if info.holds {
                RoomGroup {
                    NearbySwitch()
                    Text("Chi è vicino e ha quest'opzione accesa riceve l'invito quando apre Seaglass. Su iPhone e iPad la stanza si trova solo finché Seaglass è sullo schermo.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            RoomGroup {
                HStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Codice QR").font(.headline)
                        Text("Fai inquadrare questo codice con la fotocamera del telefono.").font(.footnote).foregroundStyle(.secondary)
                        Text(verbatim: info.code)
                            .font(.system(.title3, design: .rounded, weight: .bold))
                            .kerning(2)
                            .textSelection(.enabled)
                            .padding(.top, 4)
                    }
                    Spacer(minLength: 0)
                    RoomQRCode(link: link).frame(width: 136, height: 136)
                }
            }
        }
    }
}

/// A code for a phone's camera: always dark on white, whatever the look, with the white margin cameras need. Drawn here:
/// nothing asks a server for it.
private struct RoomQRCode: View {
    let link: URL
    @State private var image: CGImage?

    var body: some View {
        Color.white
            .overlay {
                if let image {
                    Image(decorative: image, scale: 1).interpolation(.none).resizable().scaledToFit().padding(12)
                }
            }
            .clipShape(.rect(cornerRadius: 12, style: .continuous))
            .task(id: link) { image = Self.draw(link.absoluteString) }
            .accessibilityElement()
            .accessibilityLabel(Text("Codice QR"))
            .accessibilityAddTraits(.isImage)
    }

    private static func draw(_ text: String) -> CGImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let code = filter.outputImage else { return nil }
        return CIContext().createCGImage(code, from: code.extent)
    }
}

// MARK: Where to listen

/// This device, or only that of who holds the room: with both in the same place the music would be heard twice.
struct WhereToListen: View {
    let listens: Bool
    let host: String
    let choose: (Bool) -> Void

    var body: some View {
        RoomGroup {
            row(true, "speaker.wave.2.fill", Text("La musica si sente qui, insieme agli altri."))
            row(false, "hifispeaker.2.fill", Text("Questo resta in silenzio: vedi la coda e scegli i brani."))
        }
    }

    private func row(_ here: Bool, _ symbol: String, _ note: Text) -> some View {
        let chosen = here == listens
        return Button { choose(here) } label: {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.title3).frame(width: 30).foregroundStyle(chosen ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                VStack(alignment: .leading, spacing: 2) {
                    Text(whereHeard(here, host)).fontWeight(.semibold).lineLimit(2)
                    note.font(.footnote).foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: chosen ? "checkmark.circle.fill" : "circle").font(.title2).foregroundStyle(chosen ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
            }
            .padding(.vertical, 2)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

// MARK: Who's there, and going

struct RoomPeople: View {
    let info: RoomInfo

    var body: some View {
        RoomCard {
            RoomCardTitle(text: Text("Chi c'è nella stanza"))
            RoomGroup {
                // Who holds it first, then as they came.
                ForEach(info.people.sorted { ($0.id == info.host ? 0 : 1) < ($1.id == info.host ? 0 : 1) }) { person in
                    HStack(spacing: 14) {
                        RoomFace(name: person.name, person: person.id, size: 38, here: person.here).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: person.name + (person.id == info.me ? " · " + String(localized: "tu") : ""))
                                .foregroundStyle(person.here ? .primary : .secondary)
                                .lineLimit(1)
                            if let note = note(person) { Text(note).font(.footnote).foregroundStyle(.secondary) }
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }

    private func note(_ person: RoomPerson) -> String? {
        if !person.here { return String(localized: "Si sta ricollegando…") }
        if person.id == info.host { return String(localized: "Tiene la stanza") }
        return person.listens ? nil : String(localized: "Ascolta dal dispositivo di \(info.hostName)")
    }
}

/// The holder goes: the others keep the room, or it closes for everyone.
struct RoomLeave: View {
    /// True: the room stays, with the others.
    let choose: (Bool) -> Void

    var body: some View {
        RoomCard {
            RoomCardTitle(text: Text("Esci dalla stanza"))
            VStack(spacing: 10) {
                Button { choose(true) } label: { Text("Esci e lascia la stanza agli altri").frame(maxWidth: .infinity) }.modifier(RoomWideButton())
                Button(role: .destructive) { choose(false) } label: {
                    Text("Chiudi la stanza per tutti").foregroundStyle(.red).frame(maxWidth: .infinity)
                }
                .modifier(RoomWideButton(prominent: false))
            }
        }
    }
}

// MARK: Coming in

/// A room found nearby, or whose link was opened: whose it is, where to listen, and the question whether to join.
/// Nothing is joined by itself.
struct RoomJoin: View {
    let invitation: ListenTogether.Invitation
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var router: AppRouter
    @State private var answer: Result<RoomGlimpse?, Error>?
    @State private var listens: Bool
    @State private var name = ListenTogether.shared.name
    @State private var isTyping = ListenTogether.shared.name.isEmpty
    @State private var isJoining = false

    init(invitation: ListenTogether.Invitation) {
        self.invitation = invitation
        // Next to the holder's device this one would only double the music; from far away it's the only one heard.
        _listens = State(initialValue: invitation.nearby == nil)
        _answer = State(initialValue: invitation.nearby.map { .success(RoomGlimpse(people: $0.people, host: $0.host, isFull: false)) })
    }

    private var room: RoomGlimpse? { if case .success(let room?) = answer, !room.isFull { room } else { nil } }

    private var waiting: String {
        switch answer {
        case nil: String(localized: "Cerco la stanza \(invitation.code)…")
        case .failure: String(localized: "Connessione non riuscita. Controlla la rete e riprova.")
        case .success(nil): String(localized: "Questa stanza non c'è più: chiedi un nuovo link.")
        case .success: String(localized: "Questa stanza è al completo.")
        }
    }

    var body: some View {
        RoomCard {
            if let room { question(room) } else {
                RoomCardTitle(text: Text("Ascolta insieme"))
                Text(waiting).foregroundStyle(.secondary).multilineTextAlignment(.center)
                if answer == nil { ProgressView().padding(.vertical, 6) }
                Button { router.showRoom = false } label: { Text("Chiudi").frame(maxWidth: .infinity) }.modifier(RoomWideButton(prominent: false))
            }
        }
        .task(id: invitation.code) {
            guard answer == nil else { return }
            if let glimpse = LaunchScene.roomGlimpse { return answer = .success(glimpse) }
            do { answer = .success(try await together.room.look(at: invitation.code)) } catch { if !Task.isCancelled { answer = .failure(error) } }
        }
        // In: the sheet becomes the room's page.
        .onChange(of: together.state.info?.code) { _, code in if isJoining, code == invitation.code { together.closeInvitation() } }
    }

    @ViewBuilder private func question(_ room: RoomGlimpse) -> some View {
        HStack(spacing: -16) {
            RoomFace(name: room.host, person: 1, size: 68)
            if room.people > 1 {
                Text(verbatim: "+\(room.people - 1)")
                    .font(.system(size: 22, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)
                    .frame(width: 68, height: 68)
                    .background(.tint, in: .circle)
                    .overlay { Circle().strokeBorder(Color(uiColor: .systemBackground), lineWidth: 2) }
            }
        }
        .accessibilityHidden(true)
        RoomCardTitle(text: Text(room.host.isEmpty ? String(localized: "Vuoi entrare nella stanza \(invitation.code)?") : String(localized: "Vuoi entrare nella stanza di \(room.host)?")))
        VStack(alignment: .leading, spacing: 8) {
            Text("Dove vuoi ascoltare?").font(.subheadline.weight(.semibold)).accessibilityAddTraits(.isHeader)
            WhereToListen(listens: listens, host: room.host.isEmpty ? invitation.code : room.host) { listens = $0 }
        }
        if isTyping {
            VStack(alignment: .leading, spacing: 6) {
                TextField("Il tuo nome", text: $name)
                    .textInputAutocapitalization(.words)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .onChange(of: name) { _, text in if text.count > RoomMessages.nameLimit { name = String(text.prefix(RoomMessages.nameLimit)) } }
                    .padding(14)
                    .background(Color.primary.opacity(0.07), in: .rect(cornerRadius: 14, style: .continuous))
                Text("È quello che vedono gli altri nella stanza.").font(.footnote).foregroundStyle(.secondary)
            }
        } else {
            HStack(spacing: 8) {
                Text("Entri come \(name)").foregroundStyle(.secondary).lineLimit(1)
                Button("Cambia") { isTyping = true }.fontWeight(.semibold)
            }
            .font(.subheadline)
        }
        if isJoining, let message = together.state.end?.message { Text(message).font(.subheadline).foregroundStyle(.red).multilineTextAlignment(.center) }
        VStack(spacing: 10) {
            Button {
                isJoining = true
                together.join(invitation.code, name: name, listens: listens)
            } label: {
                ZStack {
                    Text("Entra").opacity(isEntering ? 0 : 1)
                    if isEntering { ProgressView() }
                }
                .frame(maxWidth: .infinity)
            }
            .modifier(RoomWideButton())
            .disabled(isEntering || name.trimmingCharacters(in: .whitespaces).isEmpty)
            Button { router.showRoom = false } label: { Text("Non ora").frame(maxWidth: .infinity) }.modifier(RoomWideButton(prominent: false))
        }
        VStack(spacing: 2) {
            Text(together.inRoom ? String(localized: "Se entri, esci dalla stanza in cui sei ora.")
                 : String(localized: "Se entri, la musica che stai ascoltando lascia il posto a quella della stanza."))
            Text("Gli altri vedono il nome che scrivi e i brani che aggiungi.")
        }
        .font(.footnote)
        .foregroundStyle(.secondary)
        .multilineTextAlignment(.center)
    }

    private var isEntering: Bool { isJoining && together.state.entering }
}

// MARK: Adding songs

/// "Aggiungi brani": songs like the one playing, or those found by searching, each added with a tap.
struct RoomAddSongs: View {
    let playing: Track?
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var found: Result<[Track], Error>?
    @State private var added: Set<String> = []
    /// (The song that plays at the start: a new list for each one would take the songs away from under the finger.)
    @State private var seed: Track?

    private var query: String { text.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        NavigationStack {
            List {
                if case .success(let songs) = found, !songs.isEmpty {
                    Section {
                        ForEach(Array(songs.enumerated()), id: \.offset) { _, track in row(track) }
                    } header: {
                        if query.isEmpty { Text("Simili a quello che ascoltate") }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .overlay {
                switch found {
                case nil where !query.isEmpty || playing != nil: ProgressView()
                case .failure: Text("Connessione non riuscita. Controlla la rete e riprova.").foregroundStyle(.secondary).multilineTextAlignment(.center).padding(30)
                default: EmptyView()
                }
            }
            .background { BrowseBackground() }
            .searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always), prompt: Text("Cerca su YouTube Music"))
            .navigationTitle("Aggiungi brani")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Fine") { dismiss() } } }
        }
        .task(id: query) { await look() }
    }

    private func look() async {
        found = nil
        if seed == nil { seed = playing }
        if let songs = LaunchScene.roomSuggestions { return found = .success(songs) }
        do {
            if query.isEmpty {
                guard let id = seed?.videoId else { return }
                found = .success(Array(try await InnerTube.shared.radio(for: id).dropFirst()))
            } else {
                try await Task.sleep(for: .seconds(0.35))
                found = .success(try await InnerTube.shared.searchSongs(query))
            }
        } catch {
            if !Task.isCancelled { found = .failure(error) }
        }
    }

    private func row(_ track: Track) -> some View {
        let isAdded = added.contains(track.id)
        return Button {
            added.insert(track.id)
            _ = ListenTogether.shared.takes(.add([track]))
        } label: {
            HStack(spacing: 12) {
                ArtworkView(track: track, size: 48, cornerRadius: 8)
                VStack(alignment: .leading, spacing: 2) {
                    Text(track.title).fontWeight(.medium).lineLimit(1)
                    Text(track.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: isAdded ? "checkmark" : "plus")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(.tint)
                    .contentTransition(.symbolEffect(.replace))
                    .accessibilityLabel(isAdded ? Text("Aggiunto alla coda") : Text("Aggiungi in coda"))
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .listRowBackground(Color.clear)
    }
}
