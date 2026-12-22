import SwiftUI
import UniformTypeIdentifiers
import Shared

private enum Destination: Hashable {
    case notebook(String)
    case book(String)
    case board(String)
}

/// Native navigation and file picking around the shared library, the PencilKit notebook and the PDFKit reader.
struct ContentView: View {
    @StateObject private var library = LibraryModel()
    @State private var open: [Destination] = []
    @State private var picker = DocumentPicker()
    @State private var templates = TemplateAdder()
    @State private var notice: String?
    @State private var officeChoice: OfficeChoice?
    @State private var importFailed = false
    @State private var exportProblem: String?
    @State private var backups: BackupKeeper?
    @State private var boards = BoardStore()
    @State private var ink: InkIndex?
    @Environment(\.scenePhase) private var scenePhase

    /// Goes to the tab's note or book.
    private func show(_ id: String) {
        open = [library.core.books.documents.contains { $0.id == id } ? .book(id) : .notebook(id)]
    }

    var body: some View {
        NavigationStack(path: $open) {
            Group {
                if let backups, let ink { sharedLibrary(backups, ink) }
            }
                .ignoresSafeArea()
                .toolbar(.hidden, for: .navigationBar)
                .navigationDestination(for: Destination.self) { destination in
                    switch destination {
                    case .board(let id): BoardScreen(store: boards, id: id).onAppear { AppAnalytics.shared.screen(name: "live_boards") }
                    case .notebook(let id):
                        NotebookScreen(library: library, noteId: id, open: show, export: { export(id, $0, page: $1) })
                            .onAppear { AppAnalytics.shared.screen(name: library.core.notebook(id: id)?.infiniteCanvas == true ? "canvas" : "notebook") }
                            .safeAreaInset(edge: .top, spacing: 0) { NoteTabs(library: library, current: id, open: show) }
                            // Another note is another screen: its page and tool state start over.
                            .id(id)
                    case .book(let id):
                        Group {
                            if library.core.books.format(id: id) == "epub" { EpubScreen(library: library, bookId: id) }
                            else { BookScreen(library: library, bookId: id) }
                        }
                        .onAppear { AppAnalytics.shared.screen(name: "reader") }
                        .safeAreaInset(edge: .top, spacing: 0) { NoteTabs(library: library, current: id, open: show) }
                        .id(id)
                    }
                }
        }
        .onOpenURL(perform: openFile)
        .onAppear {
            guard backups == nil else { return }
            let keeper = BackupKeeper(library: library)
            keeper.restoreFile = importArchive
            keeper.chooseArchive = { picker.present([.folio, .knotes], importArchive) }
            keeper.exportLibrary = exportLibrary
            backups = keeper
            ink = InkIndex(library: library)
        }
        .onChange(of: scenePhase) { _, phase in if phase == .background { backups?.backUpIfChanged() } }
        .tint(Color.sage)
        .confirmationDialog("Import as notebook", isPresented: Binding(get: { officeChoice != nil }, set: { if !$0 { officeChoice = nil } }), presenting: officeChoice) { choice in
            Button("Editable text") { importOffice(choice, editable: true) }
            Button("Pictures") { importOffice(choice, editable: false) }
        }
        .alert(exportProblem ?? "", isPresented: Binding(get: { exportProblem != nil }, set: { if !$0 { exportProblem = nil } })) { Button("OK") {} }
        .alert(notice ?? "", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) { Button("OK") {} }
        .alert("Could not import that book", isPresented: $importFailed) { Button("OK") {} }
        .alert(library.core.error ?? "", isPresented: Binding(get: { library.core.error != nil }, set: { if !$0 { library.core.clearError() } })) {
            Button("OK") {}
        }
    }

    private func sharedLibrary(_ backups: BackupKeeper, _ ink: InkIndex) -> SharedLibrary {
        SharedLibrary(core: library.core,
                      onOpen: { open = [.notebook($0)] },
                      onOpenBook: { open = [.book($0)] },
                      onImportBook: { folder in picker.present([.pdf, .epub] + UTType.office) { url in openBook(url, folder) } },
                      onImportNotebook: { folder in picker.present([.pdf, .epub] + UTType.office) { importNotebook($0, folder) } },
                      onExport: { export($0, $1) },
                      onImport: { picker.present([.folio, .knotes], importArchive) },
                      onExportLibrary: exportLibrary, backups: backups, boards: boards, onOpenBoard: { open = [.board($0)] }, ink: ink,
                      templates: templates)
    }

    private func export(_ id: String, _ format: String, page: Int = 0) {
        AppAnalytics.shared.event(name: "notebook_exported", key: "format", value: format)
        if format == "folio" {
            guard let note = library.core.notebook(id: id) else { return }
            let archives = library.core.archives
            Task.detached {
                do {
                    let path = try archives.export(note: note)
                    await MainActor.run { share([URL(fileURLWithPath: path)]) }
                } catch {
                    let message = error.localizedDescription
                    await MainActor.run { exportProblem = message }
                }
            }
            return
        }
        let files = exportNotebook(library.core, id, format: format, page: page)
        if files.isEmpty { exportProblem = "Could not export the notebook"; return }
        share(files)
    }

    private func exportLibrary() {
        let copy = library.core.backup()
        let archives = library.core.archives
        Task.detached {
            do {
                let path = try copy.write(archives: archives)
                await MainActor.run { share([URL(fileURLWithPath: path)]) }
            } catch {
                let message = error.localizedDescription
                await MainActor.run { notice = message }
            }
        }
    }

    private func importArchive(_ url: URL) {
        let archives = library.core.archives
        let path = url.path
        Task.detached {
            do {
                let imported = try archives.read(path: path)
                await MainActor.run {
                    library.core.add(imported: imported)
                    if !imported.books.isEmpty {
                        notice = "Imported. A backup has no book files: import each PDF again to read it with its marks."
                    }
                }
            } catch {
                let message = error.localizedDescription
                await MainActor.run { notice = message }
            }
        }
    }

    /// A file handed over by another app: a book opens in the reader, a Folio archive is imported.
    private func openFile(_ url: URL) {
        guard url.isFileURL else { return }
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let copy = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(url.lastPathComponent)
        if copy.path != url.path {
            try? FileManager.default.removeItem(at: copy)
            guard (try? FileManager.default.copyItem(at: url, to: copy)) != nil else { notice = "Could not open that file"; return }
        }
        switch copy.pathExtension.lowercased() {
        case "pdf", "epub", "doc", "docx", "ppt", "pptx": openBook(copy, nil)
        case "folio", "knotes": importArchive(copy)
        default: notice = "Folio can't open that file"
        }
    }

    private func openBook(_ url: URL, _ folder: String?) {
        asPdf(url) { importFailed = !importBook($0, folder) }
    }

    /// Word and PowerPoint files are turned into a PDF first; anything else is passed on as it is.
    private func asPdf(_ url: URL, then use: @escaping (URL) -> Void) {
        guard OfficeDocument.isOffice(url) else { use(url); return }
        Task { @MainActor in
            guard let pdf = await OfficeDocument.pdf(from: url) else { notice = String(localized: "Folio can't open that file"); return }
            use(pdf)
            try? FileManager.default.removeItem(at: pdf.deletingLastPathComponent())
        }
    }

    private func importNotebook(_ source: URL, _ folder: String?) {
        guard OfficeDocument.isOffice(source) else { makeNotebook(source, folder); return }
        // The picked copy is kept while the person chooses.
        officeChoice = OfficeChoice(url: source, folder: folder)
    }

    private func importOffice(_ choice: OfficeChoice, editable: Bool) {
        asPdf(choice.url) { pdf in
            guard editable else { makeNotebook(pdf, choice.folder); return }
            let title = choice.url.deletingPathExtension().lastPathComponent
            if let id = NotebookImport.text(library.core, pdf: pdf, title: title, folder: choice.folder) { open = [.notebook(id)] }
            else { notice = String(localized: "Could not import that file as a notebook") }
        }
    }

    private func makeNotebook(_ url: URL, _ folder: String?) {
        let title = url.deletingPathExtension().lastPathComponent
        let id = url.pathExtension.lowercased() == "epub"
            ? NotebookImport.epub(library.core, url: url, title: title, folder: folder)
            : NotebookImport.pdf(library.core, url: url, title: title, folder: folder)
        if let id { open = [.notebook(id)] } else { notice = "Could not import that file as a notebook" }
    }

    private func share(_ files: [Any]) { shareFiles(files) }

    private func importBook(_ url: URL, _ folder: String?) -> Bool {
        if url.pathExtension.lowercased() == "epub" {
            guard IosEpubKt.unpackEpub(path: url.path, id: "import") != nil else { return false }
            return library.core.books.import(source: url.path, title: url.deletingPathExtension().lastPathComponent,
                                             pageCount: 0, folderId: folder)
        }
        let reader = PdfKitReader()
        defer { reader.close() }
        guard reader.open(path: url.path) else { return false }
        return library.core.books.import(source: url.path, title: url.deletingPathExtension().lastPathComponent,
                                         pageCount: reader.pageCount(), folderId: folder)
    }
}

/// The system share sheet, over whatever is on screen.
func shareFiles(_ files: [Any]) {
    // After the dialog, menu or sheet that asked for it has closed: UIKit drops what is presented over a closing one.
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) {
        guard let top = topController() else { return }
        guard !top.isBeingDismissed else { return shareFiles(files) }
        let share = UIActivityViewController(activityItems: files, applicationActivities: nil)
        share.popoverPresentationController?.sourceView = top.view
        share.popoverPresentationController?.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 1, height: 1)
        share.popoverPresentationController?.permittedArrowDirections = []
        top.present(share, animated: true)
    }
}

func topController() -> UIViewController? {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    var top = scene?.keyWindow?.rootViewController
    while let next = top?.presentedViewController { top = next }
    return top
}

private extension UTType {
    static let folio = UTType(filenameExtension: "folio") ?? .zip
    static let epub = UTType(filenameExtension: "epub") ?? .zip
    static let knotes = UTType(filenameExtension: "knotes") ?? .zip
    static let office = OfficeDocument.extensions.compactMap { UTType(filenameExtension: $0) }
}

/// The system document picker, presented over the Compose library. It hands over a copy of the chosen file.
private final class DocumentPicker: NSObject, UIDocumentPickerDelegate {
    private var picked: (URL) -> Void = { _ in }

    func present(_ types: [UTType], _ picked: @escaping (URL) -> Void) {
        self.picked = picked
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: types, asCopy: true)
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
    let onImportNotebook: (String?) -> Void
    let onExport: (String, String) -> Void
    let onImport: () -> Void
    let onExportLibrary: () -> Void
    let backups: IosBackups
    let boards: IosBoards
    let onOpenBoard: (String) -> Void
    let ink: IosInkIndex
    let templates: TemplateAdder

    func makeUIViewController(context: Self.Context) -> UIViewController {
        IosLibraryScreenKt.LibraryViewController(library: core, onOpen: onOpen, onOpenBook: onOpenBook, onImportBook: onImportBook, onImportNotebook: onImportNotebook, onExport: onExport, onImport: onImport, onExportLibrary: onExportLibrary, backups: backups, boards: boards, onOpenBoard: onOpenBoard, ink: ink, analytics: AppAnalytics.shared, templates: templates.templates,
            onAddTemplate: { source, aspect in templates.add(from: source, aspect: CGFloat(truncating: aspect)) },
            pagePicture: { note in note.pages.first.map { pageImage(core, note, $0, width: 200, scale: 2) } })
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}

private struct OfficeChoice {
    let url: URL
    let folder: String?
}
