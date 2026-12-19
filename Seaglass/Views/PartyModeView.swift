import SwiftUI

/// Modalità serata's page (see `PartyMode`): on or off, the evening's moment (following the hours
/// chosen, or chosen by hand) and the queue's DJ order. Opened from Settings › Riproduzione and from
/// the queue; `inSheet` adds the button that closes it there.
struct PartyModeView: View {
    var inSheet = false

    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var session = PartySession.shared
    @ObservedObject private var account = AccountService.shared
    @AppStorage(PartyMode.onKey) private var on = false
    @AppStorage(PartyMode.automaticKey) private var automatic = true
    @AppStorage(PartyMode.hoursKey) private var hours = 2
    @AppStorage(PartyMode.phaseKey) private var phase: PartyPhase = .floor
    @AppStorage(PartyMode.reorderKey) private var reorder = true
    @State private var paywall: PremiumFeature?

    private var unlocked: Bool { account.unlocks(.autoMix) }

    /// On, where AutoMix is unlocked; turning it on without Premium (where AutoMix needs it) explains Premium.
    private var onBinding: Binding<Bool> {
        Binding {
            on && unlocked
        } set: { value in
            if value, !unlocked {
                paywall = .autoMix
                return
            }
            session.setOn(value)
        }
    }

    /// The moment transitions are planned for now (the arc's, read again each time the page is drawn).
    private var currentPhase: PartyPhase { PartyMode.phase(PartyMode.Settings.read()) }

    private var analysing: Bool {
        if case .analysing = session.status { return true }
        return false
    }

    var body: some View {
        Form {
            Section {
                Toggle(isOn: onBinding) {
                    HStack(spacing: 8) {
                        Label("Modalità serata", systemImage: "party.popper")
                        BetaBadge()
                        if !unlocked { PremiumLock() }
                    }
                }
            } footer: {
                Text("Spinge AutoMix come un DJ che costruisce una serata intera: l'ordine dei brani, la durata dei mix in battute e il tipo di passaggio cambiano con il momento della serata. È separata da AutoMix: spenta, AutoMix resta com'è. Accesa, le transizioni sono quelle di AutoMix dal vivo, qualunque cosa sia scelta in Transizioni.")
            }

            Section {
                Toggle(isOn: $automatic) {
                    Label("Segui la serata", systemImage: "clock")
                }
                if automatic {
                    Picker(selection: $hours) {
                        ForEach(PartyMode.hourChoices, id: \.self) { Text("\($0) h").tag($0) }
                    } label: {
                        Label("Durata", systemImage: "hourglass")
                    }
                    if on {
                        LabeledContent {
                            Text(currentPhase.title)
                        } label: {
                            Label("Adesso", systemImage: "sparkles")
                        }
                        Button {
                            session.restartArc()
                            PlayerController.shared.applyTransitionPreference()
                        } label: {
                            Label("Ricomincia da Aperitivo", systemImage: "arrow.counterclockwise")
                        }
                    }
                } else {
                    Picker("Momento della serata", selection: $phase) {
                        ForEach(PartyPhase.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }
            } header: {
                Text("Momento della serata")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if automatic {
                        Text("Segui la serata: all'inizio Aperitivo, poi Pista, e nell'ultimo quarto Picco, che resta finché non la spegni.")
                    }
                    Text(description(of: automatic ? currentPhase : phase))
                }
            }

            Section {
                Toggle(isOn: $reorder) {
                    Label("Riordina la coda", systemImage: "arrow.up.arrow.down")
                }
                Button {
                    session.reorderNow()
                } label: {
                    Label("Riordina ora", systemImage: "wand.and.stars")
                }
                .disabled(!on || !unlocked || analysing)
                if let text = session.statusText {
                    Text(text)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            } header: {
                Text("Ordine dei brani")
            } footer: {
                Text("I prossimi brani vengono messi in ordine come in un set: BPM vicini, tonalità compatibili ed energia che sale a ondate. Il prossimo brano e quelli aggiunti con Riproduci dopo restano dove sono, e così i brani non ancora analizzati. Spento, la coda resta com'è.")
            }
        }
        .navigationTitle("Modalità serata")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if inSheet {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fine") { dismiss() }
                }
            }
        }
        .premiumPaywall($paywall)
        // A new length or moment: the arc starts again, and the next transition is planned for it.
        .onChange(of: hours) { _, _ in
            session.restartArc()
            PlayerController.shared.applyTransitionPreference()
        }
        .onChange(of: automatic) { _, _ in PlayerController.shared.applyTransitionPreference() }
        .onChange(of: phase) { _, _ in PlayerController.shared.applyTransitionPreference() }
    }

    private func description(of phase: PartyPhase) -> String {
        switch phase {
        case .warmUp:
            return String(localized: "Aperitivo: mix lunghi e morbidi, fino a 32 battute quando il ritmo lo permette, con i bassi che passano piano.")
        case .floor:
            return String(localized: "Pista: mix a tempo da 8 a 16 battute, con scambio dei bassi, filtri ed eco scelti da come sale o scende l'energia.")
        case .peak:
            return String(localized: "Picco: mix brevi e decisi, da 4 a 8 battute, con filtri che si aprono, eco in uscita e stacchi sul battere quando i brani sono troppo lontani per andare a tempo.")
        }
    }
}

/// The row that opens Modalità serata's page from the queue: its name and the moment while it is on.
struct PartyModeRow: View {
    var font: Font = .subheadline.weight(.semibold)
    var secondary: Color = .secondary
    @AppStorage(PartyMode.onKey) private var on = false
    @ObservedObject private var account = AccountService.shared
    @State private var shows = false

    var body: some View {
        Button {
            shows = true
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "party.popper")
                    .foregroundStyle(AutoMixGradient.linear)
                Text("Modalità serata")
                    .font(font)
                Spacer(minLength: 8)
                Text(on && account.unlocks(.autoMix) ? PartyMode.phase(PartyMode.Settings.read()).title : String(localized: "Spenta"))
                    .font(.caption)
                    .foregroundStyle(secondary)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(secondary)
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .sheet(isPresented: $shows) {
            NavigationStack { PartyModeView(inSheet: true) }
                .appEnvironment()
        }
    }
}
