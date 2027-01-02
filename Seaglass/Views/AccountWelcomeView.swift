import AuthenticationServices
import SwiftUI

/// Registration and sign-in on iPhone and iPad, also used for the optional invitation on Mac.
struct AccountWelcomeView: View {
    let required: Bool
    @EnvironmentObject private var account: AccountService
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.interfaceStyle) private var style
    @Environment(\.webAuthenticationSession) private var webAuthenticationSession
    @AppStorage(Preferences.accent) private var accent: AccentChoice = .pink
    @State private var size = CGSize.zero
    @State private var fits = true

    /// Wide and low (an iPhone on its side, a Mac's small window): the buttons go beside the text.
    private var wide: Bool { size.width > 700 && size.height < 720 }
    /// Less air on most iPhones, so that everything fits without scrolling.
    private var tight: Bool { size.height < 770 }
    /// On the smallest ones the badge gives its place to the text.
    private var showsLogo: Bool { size.height >= (wide ? 480 : 680) }
    private var tint: Color { style.isFlat ? ClassicPalette.accent : accent.color }
    private var primary: Color { style.isFlat ? ClassicPalette.primaryText : .primary }
    private var secondary: Color { style.isFlat ? ClassicPalette.secondaryText : .secondary }

    var body: some View {
        let layout = wide ? AnyLayout(HStackLayout(spacing: 32)) : AnyLayout(VStackLayout(spacing: 20))
        layout {
            ScrollView {
                VStack(spacing: tight ? 18 : 28) {
                    header
                    advantages
                }
                .padding(.vertical, tight ? 8 : 12)
                .frame(maxWidth: .infinity)
            }
            // In the middle while it fits, scrolling when the text is large.
            .defaultScrollAnchor(.center, for: .alignment)
            .scrollBounceBehavior(.basedOnSize)
            // Not cut at its edges, the card's shadow with it, unless there is something to scroll.
            .onScrollGeometryChange(for: Bool.self) { $0.contentSize.height <= $0.containerSize.height + 1 } action: { fits = $1 }
            .scrollClipDisabled(fits)
            .scrollIndicators(.hidden)
            actions
                .frame(maxWidth: wide ? 300 : .infinity)
        }
        .padding(.horizontal, 24)
        .padding(.bottom, 16)
        .frame(maxWidth: wide ? 820 : 480, maxHeight: 820)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
        .background {
            Group {
                if style.isFlat { FlatBackground() } else { BrowseBackground() }
            }
            .ignoresSafeArea()
        }
        .tint(tint)
        .onChange(of: account.isSignedIn) { _, signedIn in
            if signedIn && !required { dismiss() }
        }
        .onAppear { account.signInError = nil }
        .task { await account.refreshStatus() }
    }

    private var header: some View {
        VStack(spacing: 14) {
            if showsLogo {
                Image("Logo")
                    .resizable()
                    .scaledToFit()
                    .frame(width: tight ? 64 : 92, height: tight ? 64 : 92)
                    .shadow(color: .black.opacity(0.18), radius: 16, y: 8)
                    .accessibilityHidden(true)
            }
            Text("Crea il tuo account Seaglass")
                .font(.title.weight(.bold))
                .foregroundStyle(primary)
                .accessibilityAddTraits(.isHeader)
            Group {
                if required {
                    Text("Per usare Seaglass, accedi o crea un account gratuito.")
                } else {
                    Text("È gratis e facoltativo: Seaglass funziona anche senza.")
                }
            }
            .font(.body)
            .foregroundStyle(secondary)
        }
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
    }

    private var advantages: some View {
        VStack(alignment: .leading, spacing: 20) {
            advantage("square.stack.fill", "La tua libreria al sicuro",
                      "Preferiti, playlist e cronologia restano salvati, anche se cambi dispositivo.")
            // App Review (2.3.10): an app it checks doesn't name other companies' systems.
            if Distribution.current == .testFlight {
                advantage("laptopcomputer.and.iphone", "Uguale dappertutto",
                          "La stessa libreria su tutti i tuoi dispositivi.")
            } else {
                advantage("laptopcomputer.and.iphone", "Uguale dappertutto",
                          "La stessa libreria su iPhone, iPad, Mac, Android e Windows.")
            }
            if !required, account.premiumEnabled, account.trialDays > 0 {
                advantage("crown.fill", "Premium gratis per \(account.trialDays) giorni",
                          "Lo provi quando vuoi: nessuna carta, nessun rinnovo.")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(20)
        .styledSurface(in: .rect(cornerRadius: 24))
        .animation(.smooth(duration: 0.3), value: account.trialDays)
    }

    private func advantage(_ symbol: String, _ title: LocalizedStringKey, _ text: LocalizedStringKey) -> some View {
        HStack(alignment: .top, spacing: 16) {
            Image(systemName: symbol)
                .font(.title2)
                .foregroundStyle(tint)
                .frame(width: 36)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.headline)
                    .foregroundStyle(primary)
                Text(text)
                    .font(.subheadline)
                    .foregroundStyle(secondary)
            }
            .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }

    private var actions: some View {
        VStack(spacing: 10) {
            if let error = account.signInError {
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            Button { signIn(newAccount: true) } label: {
                Group {
                    if account.isSigningIn {
                        ProgressView()
                    } else if style.isFlat {
                        // Black on the flat styles' green and aqua, as on their round buttons.
                        Text("Crea account").foregroundStyle(.black)
                    } else {
                        Text("Crea account")
                    }
                }
                .fontWeight(.semibold)
                .frame(maxWidth: .infinity)
            }
            // Solid in every style: prominent glass turns grey with the system's "Reduce Transparency".
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(.capsule)
            .keyboardShortcut(.defaultAction)
            Button { signIn(newAccount: false) } label: {
                Text("Accedi")
                    .fontWeight(.semibold)
                    .frame(maxWidth: .infinity)
            }
            .styledButton()
            if !required {
                Button("Più tardi") { dismiss() }
                    .buttonStyle(.plain)
                    .foregroundStyle(secondary)
                    .padding(8)
                    .keyboardShortcut(.cancelAction)
            }
            if let privacyURL = account.privacyURL {
                Button("Informativa sulla privacy") { openURL(privacyURL) }
                    .buttonStyle(.plain)
                    .font(.footnote)
                    .foregroundStyle(secondary)
                    .underline()
            }
        }
        .controlSize(.large)
        .disabled(account.isSigningIn)
    }

    private func signIn(newAccount: Bool) {
        Task { await account.signIn(using: webAuthenticationSession, newAccount: newAccount) }
    }
}
