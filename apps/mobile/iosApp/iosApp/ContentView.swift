import SwiftUI
import UniformTypeIdentifiers
import Shared

private enum Destination: Hashable {
    case notebook(String)
    case book(String)
}

/// Native navigation and file picking around the shared library, the PencilKit notebook and the PDFKit reader.
struct ContentView: View {
    @StateObject private var library = LibraryModel()
    @State private var open: [Destination] = []
    @State private var picker = PdfPicker()
    @State private var importFailed = false
    @State private var exportProblem: String?

    var body: some View {
        NavigationStack(path: $open) {
            SharedLibrary(core: library.core,
                          onOpen: { open = [.notebook($0)] },
                          onOpenBook: { open = [.book($0)] },
                          onImportBook: { folder in picker.present { url in importFailed = !importBook(url, folder) } },
                          onExport: export)
                .ignoresSafeArea()
                .toolbar(.hidden, for: .navigationBar)
                .navigationDestination(for: Destination.self) { destination in
                    switch destination {
                    case .notebook(let id): NotebookScreen(library: library, noteId: id)
                    case .book(let id): BookScreen(books: library.core.books, bookId: id)
                    }
                }
        }
        .tint(Color(red: 0x2F / 255, green: 0x7A / 255, blue: 0x68 / 255))
        .alert(exportProblem ?? "", isPresented: Binding(get: { exportProblem != nil }, set: { if !$0 { exportProblem = nil } })) { Button("OK") {} }
        .alert("Could not import that PDF", isPresented: $importFailed) { Button("OK") {} }
        .alert(library.core.error ?? "", isPresented: Binding(get: { library.core.error != nil }, set: { if !$0 { library.core.clearError() } })) {
            Button("OK") {}
        }
    }

    private func export(_ id: String, _ format: String) {
        if format == "folio" { exportProblem = "Folio files cannot be exported on iPad yet"; return }
        let files = exportNotebook(library.core, id, format: format)
        if files.isEmpty { exportProblem = "Could not export the notebook"; return }
        // After the Compose dialog that asked for it has closed.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) {
            guard let top = topController() else { return }
            let share = UIActivityViewController(activityItems: files, applicationActivities: nil)
            share.popoverPresentationController?.sourceView = top.view
            share.popoverPresentationController?.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 1, height: 1)
            share.popoverPresentationController?.permittedArrowDirections = []
            top.present(share, animated: true)
        }
    }

    private func importBook(_ url: URL, _ folder: String?) -> Bool {
        let reader = PdfKitReader()
        defer { reader.close() }
        guard reader.open(path: url.path) else { return false }
        return library.core.books.import(source: url.path, title: url.deletingPathExtension().lastPathComponent,
                                         pageCount: reader.pageCount(), folderId: folder)
    }
}

private func topController() -> UIViewController? {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    var top = scene?.keyWindow?.rootViewController
    while let next = top?.presentedViewController { top = next }
    return top
}

/// The system document picker, presented over the Compose library. It hands over a copy of the chosen PDF.
private final class PdfPicker: NSObject, UIDocumentPickerDelegate {
    private var picked: (URL) -> Void = { _ in }

    func present(_ picked: @escaping (URL) -> Void) {
        self.picked = picked
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.pdf], asCopy: true)
        picker.delegate = self
        // After the Compose menu that asked for it has closed.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) {
            topController()?.present(picker, animated: true)
        }
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        if let url = urls.first { picked(url) }
    }
}

private struct SharedLibrary: UIViewControllerRepresentable {
    let core: IosLibrary
    let onOpen: (String) -> Void
    let onOpenBook: (String) -> Void
    let onImportBook: (String?) -> Void
    let onExport: (String, String) -> Void

    func makeUIViewController(context: Self.Context) -> UIViewController {
        IosLibraryScreenKt.LibraryViewController(library: core, onOpen: onOpen, onOpenBook: onOpenBook, onImportBook: onImportBook, onExport: onExport)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}
