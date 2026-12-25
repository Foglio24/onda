import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// Pictures the size of a phone's story (1080 × 1920 pixels), made on the device to share: the recap's
/// (`RecapStoryCard`) and a verse's (`VerseStoryCard`).
@MainActor
enum StoryImage {
    /// In points: drawn at three times that.
    static let size = CGSize(width: 360, height: 640)

    static func render(_ content: some View) -> UIImage? {
        let renderer = ImageRenderer(content: content)
        renderer.scale = 3
        renderer.isOpaque = true
        return renderer.uiImage
    }

    /// The PNG in the temporary folder, as `name` (what the share sheet shows and saves).
    static func file(for data: Data, name: String) throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appending(path: "Recap", directoryHint: .isDirectory)
        try? FileManager.default.removeItem(at: folder)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = folder.appending(path: name + ".png")
        try data.write(to: url, options: .atomic)
        return url
    }
}

/// Saves an image in the Photos library, saying when it is done (the system asks for permission the
/// first time: see NSPhotoLibraryAddUsageDescription).
final class PhotoSaver: NSObject {
    private var done: ((Error?) -> Void)?

    func save(_ image: UIImage, done: @escaping (Error?) -> Void) {
        self.done = done
        UIImageWriteToSavedPhotosAlbum(image, self, #selector(saved(_:didFinishSavingWithError:contextInfo:)), nil)
    }

    @objc private func saved(_ image: UIImage, didFinishSavingWithError error: Error?, contextInfo: UnsafeRawPointer) {
        done?(error)
        done = nil
    }
}

/// The image as a document, for a Mac's save panel.
struct PNGFile: FileDocument {
    static var readableContentTypes: [UTType] { [.png] }
    var data: Data

    init(data: Data) { self.data = data }

    init(configuration: ReadConfiguration) throws {
        data = configuration.file.regularFileContents ?? Data()
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

/// A story picture's buttons: shared through the system's menu or saved, as the listener chooses.
struct StoryImageActions: View {
    let image: UIImage?
    /// The file's name, without its extension.
    let name: String
    let title: LocalizedStringKey
    @State private var file: URL?
    @State private var png: Data?
    @State private var message: String?
    @State private var exporting = false
    @State private var saver = PhotoSaver()
    private static let isMac = ProcessInfo.processInfo.isMacCatalystApp

    var body: some View {
        HStack(spacing: 12) {
            if let file, let image {
                ShareLink(item: file, preview: SharePreview(Text(title), image: Image(uiImage: image))) {
                    Label("Condividi", systemImage: "square.and.arrow.up")
                        .frame(maxWidth: .infinity)
                }
                .styledButton(prominent: true)
            }
            Button(action: save) {
                Label(Self.isMac ? "Salva immagine…" : "Salva nelle Foto", systemImage: "square.and.arrow.down")
                    .frame(maxWidth: .infinity)
            }
            .styledButton()
            .disabled(image == nil)
        }
        .controlSize(.large)
        .onChange(of: image, initial: true) { _, image in
            png = image?.pngData()
            file = png.flatMap { try? StoryImage.file(for: $0, name: name) }
        }
        .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
            Button("OK", role: .cancel) {}
        }
        .fileExporter(isPresented: $exporting, document: png.map(PNGFile.init(data:)), contentType: .png, defaultFilename: name) { result in
            if case .failure(let error) = result { message = error.localizedDescription }
        }
    }

    private func save() {
        guard let image else { return }
        if Self.isMac {
            exporting = true
            return
        }
        saver.save(image) { error in
            Task { @MainActor in
                message = error?.localizedDescription ?? String(localized: "Immagine salvata nelle Foto.")
            }
        }
    }
}
