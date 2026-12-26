import SwiftUI

/// "Ascolta insieme" outside a room: opening one or joining someone's (once in it, `RoomPage`).
private struct RoomStart: View {
    @ObservedObject private var together = ListenTogether.shared
    @State private var name = ListenTogether.shared.name
    @State private var link = ""

    var body: some View {
        Form {
            if together.state.entering {
                Section {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text("Connessione alla stanza…")
                    }
                    Button("Annulla", role: .cancel) { together.leave() }
                }
            } else {
                outside
            }
        }
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .navigationTitle("Ascolta insieme")
        .navigationBarTitleDisplayMode(.inline)
        .animation(.default, value: together.state)
    }

    @ViewBuilder private var outside: some View {
        let isNamed = !name.trimmingCharacters(in: .whitespaces).isEmpty, code = RoomMessages.code(in: link)
        Section {
            Text("Lo stesso brano nello stesso momento, ognuno sul suo dispositivo. Apri una stanza e manda il link: può entrare chiunque abbia Seaglass, anche senza account.")
                .foregroundStyle(.secondary)
            if let message = together.state.end?.message {
                Label(message, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
            }
        }
        if !together.around.rooms.isEmpty {
            Section("Qui vicino") {
                ForEach(together.around.rooms) { room in
                    Button { together.enter(room) } label: {
                        NearbyRoomRow(room: room)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        RoomNameSection(name: $name)
        Section {
            Button {
                together.open(name: name)
            } label: {
                Label("Apri una stanza", systemImage: "person.2.fill")
                    .fontWeight(.semibold)
                    .opacity(isNamed && link.isEmpty ? 1 : 0.4)
            }
            // (One thing at a time: with a code typed, joining is what's meant.)
            .disabled(!isNamed || !link.isEmpty)
        } footer: {
            Text("Alla stanza arrivano solo il nome che scrivi e la coda, e tutto si elimina quando si chiude. La musica ognuno la riceve da sé.")
        }
        Section {
            TextField("Codice o link di una stanza", text: $link)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .submitLabel(.go)
                .onSubmit { if isNamed, let code { together.join(code, name: name) } }
                .onChange(of: link) { _, text in if text.count > 200 { link = String(text.prefix(200)) } }
            if !link.isEmpty {
                Button("Entra nella stanza") { if let code { together.join(code, name: name) } }
                    .fontWeight(.semibold)
                    .disabled(!isNamed || code == nil)
            }
        } footer: {
            Text("Solo per entrare in una stanza già aperta.")
        }
        Section {
            NearbySwitch()
        } footer: {
            Text("Con il Bluetooth trovi le stanze aperte accanto a te, e chi è vicino trova la tua. Va acceso su entrambi i dispositivi, con Seaglass aperto.")
        }
    }
}

/// "Dispositivi vicini": the switch, and what keeps it from working.
struct NearbySwitch: View {
    @ObservedObject private var together = ListenTogether.shared
    @Environment(\.openURL) private var openURL

    private var problem: String? {
        switch together.around.problem {
        case nil: nil
        case .missing: String(localized: "Questo dispositivo non ha un Bluetooth adatto.")
        case .off: String(localized: "Il Bluetooth è spento: accendilo per trovarvi.")
        case .notAllowed: String(localized: "Seaglass non ha il permesso di usare il Bluetooth.")
        }
    }

    @ViewBuilder var body: some View {
        Toggle(isOn: Binding(get: { together.findsNearby }, set: { together.findsNearby = $0 })) {
            Label("Dispositivi vicini", systemImage: "dot.radiowaves.left.and.right")
        }
        if together.findsNearby {
            if let problem {
                Label(problem, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
                if together.around.problem == .notAllowed {
                    Button("Apri impostazioni Bluetooth") { if let settings = Self.settings { openURL(settings) } }
                }
            } else if together.around.isLooking, together.around.rooms.isEmpty {
                HStack(spacing: 12) {
                    ProgressView()
                    Text("Cerco stanze qui vicino…").foregroundStyle(.secondary)
                }
            }
        }
    }

    private static let settings = URL(string: ProcessInfo.processInfo.isMacCatalystApp
        ? "x-apple.systempreferences:com.apple.preference.security?Privacy_Bluetooth" : UIApplication.openSettingsURLString)
}

extension NearbyRoom {
    /// What the room is, in words.
    var title: String {
        host.isEmpty ? String(localized: "C'è una stanza qui vicino") : String(localized: "\(host) ascolta musica qui vicino")
    }
}

private struct NearbyRoomRow: View {
    let room: NearbyRoom

    var body: some View {
        HStack(spacing: 14) {
            RoomFace(name: room.host, person: 1, size: 38).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(room.title).lineLimit(2)
                Text("Persone nella stanza: \(room.people)").font(.footnote).foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            Text("Entra").fontWeight(.semibold).foregroundStyle(.tint)
        }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// The name the others in a room see.
private struct RoomNameSection: View {
    @Binding var name: String

    var body: some View {
        Section {
            TextField("Il tuo nome", text: $name)
                .textInputAutocapitalization(.words)
                .autocorrectionDisabled()
                .submitLabel(.done)
                .onChange(of: name) { _, text in
                    if text.count > RoomMessages.nameLimit { name = String(text.prefix(RoomMessages.nameLimit)) }
                }
        } header: {
            Text("Il tuo nome")
        } footer: {
            Text("È quello che vedono gli altri nella stanza.")
        }
    }
}

/// "Ascolta insieme" over the player or any page: the question whether to join a room, the room, or how to get into one.
struct RoomSheet: View {
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var router: AppRouter
    /// The room as it was last, for while the sheet goes away with it.
    @State private var last: RoomInfo?

    var body: some View {
        ZStack {
            if let invitation = together.invitation {
                RoomJoin(invitation: invitation).id(invitation.code)
            } else if let info = together.state.info ?? (router.showRoom ? nil : last) {
                RoomPage(info: info)
            } else {
                NavigationStack {
                    RoomStart().toolbar { ToolbarItem(placement: .confirmationAction) { Button("Fine") { router.showRoom = false } } }
                }
                .presentationDetents([.large])
                // As large as the room's page it becomes: an open sheet doesn't grow.
                .classicPageSheet()
            }
        }
        .onChange(of: together.state.info, initial: true) { _, info in if let info { last = info } }
        .onAppear { together.pagesOpen += 1 }
        .onDisappear {
            together.closeInvitation()
            together.pagesOpen -= 1
            // Why the last room ended has been read once the page closes.
            if together.pagesOpen == 0 { together.forget() }
        }
    }
}

/// At the top of the player: where the music comes from; in a room, how the room is, and a tap opens it.
struct PlayerSourceLabel: View {
    var weight: Font.Weight = .semibold
    /// Only the room, for a player whose header says nothing.
    var onlyRoom = false
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var player: PlayerController
    @EnvironmentObject private var router: AppRouter

    var body: some View {
        if let info = together.state.info {
            Button { router.openRoom() } label: {
                HStack(spacing: 6) {
                    Image(systemName: "person.2.fill")
                    Text(info.line).lineLimit(1)
                }
                .font(.footnote.weight(.semibold))
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.primary.opacity(0.14), in: .capsule)
                .contentShape(.capsule)
            }
            .buttonStyle(.plain)
            .accessibilityHint(Text("Ascolta insieme"))
        } else if !onlyRoom {
            Text(player.source).font(.footnote.weight(weight)).lineLimit(1)
        }
    }
}
