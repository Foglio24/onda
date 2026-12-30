import SwiftUI

/// "Scrivi o correggi il testo", from "Fonte del testo": the user's own words for the song, kept on this device (see
/// `LyricsEditing` for how they keep following the voice).
struct LyricsEditorView: View {
    let track: Track
    /// The lyrics as they were when the page opened: the player goes on to other songs meanwhile.
    @State private var state: LyricsState
    @Environment(\.dismiss) private var dismiss
    @State private var text: String
    @State private var confirmsRemoval = false
    @FocusState private var isTyping: Bool

    init(track: Track, state: LyricsState) {
        self.track = track
        _state = State(initialValue: state)
        _text = State(initialValue: LyricsEditing.text(of: state))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Una riga per verso: se cambi le parole, i tempi restano. Puoi anche incollare un testo con i suoi tempi (.lrc).")
                .font(.footnote)
                .foregroundStyle(.secondary)
            TextEditor(text: $text)
                .focused($isTyping)
                .scrollContentBackground(.hidden)
                .padding(8)
                .background(.primary.opacity(0.06), in: .rect(cornerRadius: 14, style: .continuous))
                .accessibilityLabel(Text("Testo del brano"))
            if LyricsService.shared.own(track) != nil {
                Button("Elimina il tuo testo", role: .destructive) { confirmsRemoval = true }
                    .font(.subheadline)
                    .confirmationDialog("Eliminare il testo che hai scritto?", isPresented: $confirmsRemoval, titleVisibility: .visible) {
                        Button("Elimina il tuo testo", role: .destructive) {
                            LyricsChooser.shared.removeOwn(of: track)
                            dismiss()
                        }
                        Button("Annulla", role: .cancel) {}
                    }
            }
        }
        .padding(16)
        .navigationTitle(Text(verbatim: track.title))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Salva") {
                    LyricsChooser.shared.write(text, over: state, for: track)
                    dismiss()
                }
                .disabled(text.allSatisfy(\.isWhitespace) || text == LyricsEditing.text(of: state))
            }
        }
        .onAppear { isTyping = text.isEmpty }
    }
}
