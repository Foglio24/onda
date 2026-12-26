import SwiftUI

/// "Ascolta insieme": opening a room or joining one; once in it, its code, who's there and who chooses the music.
struct ListenTogetherView: View {
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var router: AppRouter
    @State private var name = ListenTogether.shared.name
    @State private var link = ""

    private var room: Room { together.room }

    var body: some View {
        Form {
            if let info = together.state.info {
                inside(info)
            } else if together.state.entering {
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
        // Why the last room ended has been read once the page closes.
        .onAppear { together.pagesOpen += 1 }
        .onDisappear {
            together.pagesOpen -= 1
            if together.pagesOpen == 0 { together.forget() }
        }
    }

    // MARK: Outside a room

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
                    Button {
                        together.enter(room)
                        router.openRoom()
                    } label: {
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
        NearbySection(footer: Text("Con il Bluetooth trovi le stanze aperte accanto a te, e chi è vicino trova la tua. Va acceso su entrambi i dispositivi, con Seaglass aperto."))
    }

    // MARK: In a room

    @ViewBuilder private func inside(_ info: RoomInfo) -> some View {
        let link = room.link(to: info.code)
        Section {
            VStack(spacing: 4) {
                Text(verbatim: info.code)
                    .font(.system(.largeTitle, design: .rounded, weight: .bold))
                    .kerning(4)
                    .textSelection(.enabled)
                Text(verbatim: link.absoluteString.replacingOccurrences(of: "https://", with: ""))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 6)
            ShareLink(item: link) {
                Label("Condividi link", systemImage: "square.and.arrow.up").fontWeight(.semibold)
            }
        }
        Section {
            ForEach(info.people.sorted { ($0.id == info.host ? 0 : 1) < ($1.id == info.host ? 0 : 1) }) { person in
                RoomPersonRow(person: person, info: info)
            }
        } header: {
            Text(info.line)
                .textCase(nil)
                .foregroundStyle(info.connected ? AnyShapeStyle(.secondary) : AnyShapeStyle(.red))
        } footer: {
            if !info.holds {
                Text(info.open ? String(localized: "Anche tu puoi mettere in pausa, saltare e scegliere i brani.")
                     : String(localized: "In questa stanza la musica la sceglie solo \(info.hostName)."))
            }
        }
        if info.holds {
            NearbySection(footer: Text("Chi è vicino e ha quest'opzione accesa riceve l'invito quando apre Seaglass. Su iPhone e iPad la stanza si trova solo finché Seaglass è sullo schermo."))
        }
        if info.pausedForMe, info.connected {
            Section {
                Button("Riprendi con gli altri") { _ = together.pausesHere(false) }.fontWeight(.semibold)
            }
        }
        if info.holds {
            Section {
                Toggle("Tutti possono scegliere la musica", isOn: Binding(get: { info.open }, set: { together.setOpen($0) }))
            } footer: {
                Text("Spento, solo tu metti in pausa, salti e scegli i brani.")
            }
        }
        Section {
            Button("Esci dalla stanza", role: .destructive) { together.leave() }
            if info.holds {
                Button("Chiudi la stanza per tutti", role: .destructive) { together.close() }
            }
        } footer: {
            Text("In una stanza i brani passano senza AutoMix né dissolvenze, senza ripetizione e a velocità normale, così i dispositivi restano insieme.")
        }
    }
}

/// "Dispositivi vicini": the switch, and what keeps it from working.
private struct NearbySection: View {
    let footer: Text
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

    var body: some View {
        Section {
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
        } footer: {
            footer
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
            AccountAvatar(name: room.host, size: 38)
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

/// A room next door, offered over whatever page is open. Entering still asks first.
struct NearbyCard: View {
    let room: NearbyRoom
    let enter: () -> Void
    let dismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: "person.2.wave.2.fill").font(.title3).foregroundStyle(.tint)
                VStack(alignment: .leading, spacing: 2) {
                    Text(room.title).font(.subheadline.weight(.semibold)).lineLimit(2)
                    Text("Vuoi ascoltare insieme?").font(.footnote).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
            }
            HStack(spacing: 10) {
                Button(action: dismiss) { Text("Non ora").frame(maxWidth: .infinity) }.buttonStyle(.bordered)
                Button(action: enter) { Text("Entra").frame(maxWidth: .infinity) }.buttonStyle(.borderedProminent)
            }
            .fontWeight(.semibold)
            .buttonBorderShape(.capsule)
        }
        .padding(16)
        .styledSurface(in: .rect(cornerRadius: 24), interactive: false)
        .frame(maxWidth: 440)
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

private struct RoomPersonRow: View {
    let person: RoomPerson
    let info: RoomInfo

    var body: some View {
        HStack(spacing: 14) {
            AccountAvatar(name: person.name, size: 38)
                .opacity(person.here ? 1 : 0.4)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: person.name + (person.id == info.me ? " · " + String(localized: "tu") : ""))
                    .foregroundStyle(person.here ? .primary : .secondary)
                    .lineLimit(1)
                if !person.here {
                    Text("Si sta ricollegando…").font(.footnote).foregroundStyle(.secondary)
                } else if person.id == info.host {
                    Text("Tiene la stanza").font(.footnote).foregroundStyle(.secondary)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// A room's link was opened: whose room it is, and the question whether to join. Nothing is joined by a link alone.
private struct RoomInvitationView: View {
    let code: String
    @ObservedObject private var together = ListenTogether.shared
    @State private var name = ListenTogether.shared.name
    @State private var answer: Result<RoomGlimpse?, Error>?

    private var glimpse: RoomGlimpse? { if case .success(let room) = answer { room } else { nil } }

    private var question: String {
        switch answer {
        case nil: return String(localized: "Cerco la stanza \(code)…")
        case .failure: return String(localized: "Connessione non riuscita. Controlla la rete e riprova.")
        case .success(nil): return String(localized: "Questa stanza non c'è più: chiedi un nuovo link.")
        case .success(let room?):
            if room.isFull { return String(localized: "Questa stanza è al completo.") }
            return room.host.isEmpty ? String(localized: "Vuoi entrare nella stanza \(code)?")
                : String(localized: "\(room.host) ti invita ad ascoltare insieme.")
        }
    }

    var body: some View {
        Form {
            Section {
                VStack(spacing: 12) {
                    if answer == nil {
                        ProgressView().controlSize(.large).frame(height: 44)
                    } else {
                        Image(systemName: "person.2.fill").font(.system(size: 34)).foregroundStyle(.tint).frame(height: 44)
                    }
                    Text(question).font(.title3.weight(.semibold)).multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .listRowBackground(Color.clear)
            }
            if let glimpse, !glimpse.isFull {
                RoomNameSection(name: $name)
                Section {
                    Button("Entra nella stanza") {
                        together.closeInvitation()
                        together.join(code, name: name)
                    }
                    .fontWeight(.semibold)
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                } footer: {
                    Text(together.state.info != nil ? String(localized: "Se entri, esci dalla stanza in cui sei ora.")
                         : String(localized: "Se entri, la musica che stai ascoltando lascia il posto a quella della stanza."))
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background { BrowseBackground() }
        .navigationTitle("Ascolta insieme")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: code) {
            answer = LaunchScene.roomGlimpse.map { .success($0) }
            guard answer == nil else { return }
            do { answer = .success(try await together.room.look(at: code)) } catch { if !Task.isCancelled { answer = .failure(error) } }
        }
    }
}

/// The room over the player or any page, and first the invitation a link brought.
struct RoomSheet: View {
    @ObservedObject private var together = ListenTogether.shared
    @EnvironmentObject private var router: AppRouter

    var body: some View {
        NavigationStack {
            Group {
                if let invitation = together.invitation {
                    RoomInvitationView(code: invitation.code)
                } else {
                    ListenTogetherView()
                }
            }
            .toolbar {
                if together.invitation != nil {
                    ToolbarItem(placement: .cancellationAction) { Button("Annulla") { router.showRoom = false } }
                } else {
                    ToolbarItem(placement: .confirmationAction) { Button("Fine") { router.showRoom = false } }
                }
            }
        }
        .onDisappear { together.closeInvitation() }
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
