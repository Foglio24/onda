import SwiftUI

/// "Ascolta insieme" outside a room: opening one or joining someone's (once in it, `RoomPage`).
private struct RoomStart: View {
    @ObservedObject private var together = ListenTogether.shared
    @Environment(\.interfaceStyle) private var style
    @State private var name = ListenTogether.shared.name
    @State private var link = ""
    @State private var joining = false

    var body: some View {
        Group {
            if style == .onda { materialContent } else { form }
        }
        .background { BrowseBackground() }
        .navigationTitle(style == .onda ? Text("") : Text("Ascolta insieme"))
        .navigationBarTitleDisplayMode(.inline)
        .animation(.default, value: together.state)
    }

    private var form: some View {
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
    }

    private var isNamed: Bool { !name.trimmingCharacters(in: .whitespaces).isEmpty }
    private var code: String? { RoomMessages.code(in: link) }

    private var introduction: some View {
        Text("Lo stesso brano nello stesso momento, ognuno sul suo dispositivo. Apri una stanza e manda il link: può entrare chiunque abbia Seaglass, anche senza account.")
            .foregroundStyle(.secondary)
    }

    private var linkField: some View {
        TextField("Codice o link di una stanza", text: $link)
            .textInputAutocapitalization(.characters)
            .autocorrectionDisabled()
            .submitLabel(.go)
            .onSubmit(join)
            .onChange(of: link) { _, text in if text.count > 200 { link = String(text.prefix(200)) } }
    }

    private func join() {
        if isNamed, let code { together.join(code, name: name) }
    }

    private var materialContent: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                HStack(alignment: .top, spacing: 16) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Ascolta insieme")
                            .font(.largeTitle.bold())
                            .accessibilityAddTraits(.isHeader)
                        introduction.font(.subheadline)
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "person.2")
                        .font(.title2.weight(.medium))
                        .frame(width: 64, height: 64)
                        .foregroundStyle(MaterialYou.onSecondaryContainer)
                        .background(MaterialYou.secondaryContainer, in: .rect(cornerRadius: 22))
                        .accessibilityHidden(true)
                }
                if together.state.entering {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text("Connessione alla stanza…")
                    }
                    roomAction("Annulla") { together.leave() }
                } else {
                    materialEntry
                }
            }
            .frame(maxWidth: 520)
            .padding(.horizontal, 20)
            .padding(.bottom, 24)
            .frame(maxWidth: .infinity)
        }
        .foregroundStyle(MaterialYou.onSurface)
        .tint(MaterialYou.primary)
    }

    private var materialEntry: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 4) {
                entryOption("Ospita", joins: false)
                entryOption("Entra", joins: true)
            }
            .padding(4)
            .background(MaterialYou.surfaceContainer, in: .capsule)
            if let message = together.state.end?.message {
                Label(message, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
            }
            VStack(alignment: .leading, spacing: 10) {
                Label("Il tuo nome", systemImage: "person.circle.fill").font(.subheadline.weight(.semibold))
                RoomNameField(name: $name)
            }
            .padding(14)
            .background(MaterialYou.surfaceContainer, in: .rect(cornerRadius: 20))
            if joining {
                linkField
                    .padding(14)
                    .background(MaterialYou.surfaceContainer, in: .rect(cornerRadius: 20))
                roomAction("Entra nella stanza", enabled: isNamed && code != nil, action: join)
            } else {
                roomAction("Apri una stanza", enabled: isNamed) { together.open(name: name) }
            }
            if !together.around.rooms.isEmpty {
                Text("Qui vicino").font(.headline)
                VStack(spacing: 12) {
                    ForEach(together.around.rooms) { room in
                        Button { together.enter(room) } label: { NearbyRoomRow(room: room) }
                            .buttonStyle(.plain)
                    }
                }
                .padding(14)
                .background(MaterialYou.surfaceContainer, in: .rect(cornerRadius: 20))
            }
            VStack(alignment: .leading, spacing: 10) {
                NearbySwitch()
                Text("Con il Bluetooth trovi le stanze aperte accanto a te, e chi è vicino trova la tua. Va acceso su entrambi i dispositivi, con Seaglass aperto.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            .padding(14)
            .background(MaterialYou.surfaceContainer, in: .rect(cornerRadius: 20))
            Text("Alla stanza arrivano solo il nome che scrivi e la coda, e tutto si elimina quando si chiude. La musica ognuno la riceve da sé.")
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }

    private func entryOption(_ title: LocalizedStringKey, joins: Bool) -> some View {
        let selected = joining == joins
        return Button { joining = joins } label: {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(selected ? MaterialYou.onPrimary : MaterialYou.onSurfaceVariant)
                .background(selected ? MaterialYou.primary : Color.clear, in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func roomAction(_ title: LocalizedStringKey, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 52)
                .foregroundStyle(enabled ? MaterialYou.onPrimary : MaterialYou.onSurfaceVariant)
                .background(enabled ? MaterialYou.primary : MaterialYou.surfaceHigh, in: .capsule)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    @ViewBuilder private var outside: some View {
        Section {
            introduction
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
            linkField
            if !link.isEmpty {
                Button("Entra nella stanza", action: join)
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
            RoomNameField(name: $name)
        } header: {
            Text("Il tuo nome")
        } footer: {
            Text("È quello che vedono gli altri nella stanza.")
        }
    }
}

private struct RoomNameField: View {
    @Binding var name: String

    var body: some View {
        TextField("Il tuo nome", text: $name)
            .textInputAutocapitalization(.words)
            .autocorrectionDisabled()
            .submitLabel(.done)
            .onChange(of: name) { _, text in
                if text.count > RoomMessages.nameLimit { name = String(text.prefix(RoomMessages.nameLimit)) }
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
    var titleOutsideRoom: LocalizedStringKey? = nil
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
        } else if let titleOutsideRoom {
            Text(titleOutsideRoom).font(.subheadline.weight(.semibold)).lineLimit(1)
        } else if !onlyRoom {
            Text(player.source).font(.footnote.weight(weight)).lineLimit(1)
        }
    }
}
