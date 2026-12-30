import SwiftUI
import UniformTypeIdentifiers

/// A file of the user's playlists, for the system's save panel (see `PlaylistExport`).
struct ExportedFile: FileDocument {
    static var readableContentTypes: [UTType] { [.commaSeparatedText, .json] }
    let data: Data
    let name: String
    let type: UTType

    static func playlist(_ playlist: Playlist) -> ExportedFile {
        ExportedFile(data: PlaylistExport.csv(playlist.tracks), name: PlaylistExport.fileName(playlist.name), type: .commaSeparatedText)
    }

    @MainActor static func library(_ library: Library) -> ExportedFile {
        ExportedFile(data: PlaylistExport.library(liked: library.liked, likedName: String(localized: "Preferiti"), playlists: library.playlists),
                     name: "Seaglass", type: .json)
    }

    private init(data: Data, name: String, type: UTType) {
        self.data = data
        self.name = name
        self.type = type
    }

    init(configuration: ReadConfiguration) throws {
        data = configuration.file.regularFileContents ?? Data()
        name = ""
        type = configuration.contentType
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

extension View {
    /// Asks where to save `file`, when there is one.
    func exports(_ file: Binding<ExportedFile?>) -> some View { modifier(FileExport(file: file)) }
}

private struct FileExport: ViewModifier {
    @Binding var file: ExportedFile?
    @State private var message: String?

    func body(content: Content) -> some View {
        content
            .fileExporter(isPresented: Binding(get: { file != nil }, set: { if !$0 { file = nil } }), document: file,
                          contentType: file?.type ?? .commaSeparatedText, defaultFilename: file?.name) { result in
                if case .failure(let error) = result { message = error.localizedDescription }
            }
            .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("OK", role: .cancel) {}
            }
    }
}
