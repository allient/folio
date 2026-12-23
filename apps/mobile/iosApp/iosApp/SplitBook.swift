import PDFKit
import SwiftUI
import Shared

/// What is open beside a book, kept with the book as "book:<id>", "notebook:<id>" or "notes".
enum Beside: Equatable {
    case book(String), notebook(String), notes

    init?(_ saved: String) {
        let parts = saved.split(separator: ":", maxSplits: 1).map(String.init)
        switch parts.first {
        case "book" where parts.count == 2: self = .book(parts[1])
        case "notebook" where parts.count == 2: self = .notebook(parts[1])
        case "notes": self = .notes
        default: return nil
        }
    }

    var saved: String {
        switch self {
        case .book(let id): "book:" + id
        case .notebook(let id): "notebook:" + id
        case .notes: "notes"
        }
    }
}

/// A book with, when asked for, another document, a notebook or its text notes beside or below it.
struct SplitReader<Book: View>: View {
    @ObservedObject var library: LibraryModel
    let bookId: String
    @Binding var beside: Beside?
    /// Saves a text note at the place being read.
    let addNote: (String) -> Void
    let notes: [ReaderAnnotation]
    let openNote: (ReaderAnnotation) -> Void
    @ViewBuilder let book: () -> Book
    @AppStorage("split-horizontal") private var horizontal = true

    private var core: IosLibrary { library.core }

    var body: some View {
        let layout = horizontal ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        layout {
            book().frame(maxWidth: .infinity, maxHeight: .infinity)
            if let beside {
                Divider()
                pane(beside)
                    .environment(\.closePane) { self.beside = nil }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .id(beside.saved)
            }
        }
        .onAppear { beside = UserDefaults.standard.string(forKey: "split-" + bookId).flatMap(Beside.init) }
        .onChange(of: beside) { _, value in UserDefaults.standard.set(value?.saved, forKey: "split-" + bookId) }
    }

    @ViewBuilder
    private func pane(_ beside: Beside) -> some View {
        switch beside {
        case .book(let id):
            if core.books.format(id: id) == "epub" { EpubScreen(library: library, bookId: id, second: true) }
            else if let path = core.books.filePath(id: id) {
                SplitBook(books: core.books, id: id, path: path, start: Int(core.books.savedPage(id: id)))
                    .modifier(ScreenBar(title: core.books.documents.first { $0.id == id }?.title ?? "") {})
            } else { missing }
        case .notebook(let id):
            if core.notebook(id: id) != nil { NotebookScreen(library: library, noteId: id) } else { missing }
        case .notes: TextNotes(bookId: bookId, notes: notes, add: addNote, open: openNote).modifier(ScreenBar(title: String(localized: "Text notes")) {})
        }
    }

    private var missing: some View { ContentUnavailableView("File not on this iPad", systemImage: "doc.questionmark").modifier(ScreenBar(title: "") {}) }
}

extension EnvironmentValues {
    /// Set for a screen shown beside a book: closes it.
    @Entry var closePane: (() -> Void)?
}

/// A screen's title and buttons: in the navigation bar, or in a bar of its own when it is beside a book, where
/// SwiftUI would add them to the book's bar.
struct ScreenBar<Buttons: View>: ViewModifier {
    let title: String
    var hidden = false
    @ViewBuilder let buttons: () -> Buttons
    @Environment(\.closePane) private var closePane

    func body(content: Content) -> some View {
        if let closePane {
            content.safeAreaInset(edge: .top, spacing: 0) {
                if !hidden {
                    HStack(spacing: 4) {
                        Button("Close split view", systemImage: "xmark", action: closePane).frame(width: 40, height: 44)
                        // First in line for the room: the buttons scroll, and would take all of it.
                        Text(title).font(.headline).lineLimit(1).frame(maxWidth: 180, alignment: .leading).layoutPriority(2)
                        Spacer(minLength: 4)
                        ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 14) { buttons() }.frame(minHeight: 44) }
                            .defaultScrollAnchor(.trailing).fixedSize(horizontal: false, vertical: true)
                            .layoutPriority(1)
                    }
                    .labelStyle(.iconOnly).padding(.horizontal, 8).background(.bar)
                }
            }
        } else {
            content
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItemGroup(placement: .topBarTrailing) { buttons() } }
                .toolbar(hidden ? .hidden : .visible, for: .navigationBar)
        }
    }
}

/// A second PDF to read. It shows the book's marks and ink but changes neither them nor its place: it keeps its own.
private struct SplitBook: UIViewRepresentable {
    let books: IosBooks
    let id: String
    let path: String
    let start: Int

    final class Place: NSObject {
        var id = ""
        let reader = PdfKitReader()
        @objc func turned(_ note: Notification) {
            guard let view = note.object as? PDFView, let page = view.currentPage, let index = view.document?.index(for: page) else { return }
            UserDefaults.standard.set(index, forKey: "split-page." + id)
        }
    }

    func makeCoordinator() -> Place { Place() }

    func makeUIView(context: Context) -> PDFView {
        let reader = context.coordinator.reader
        let view = reader.nativeView as! PDFView
        view.backgroundColor = .secondarySystemBackground
        reader.keepInk(books: books, id: id)
        if reader.open(path: path) { reader.show(books.annotations(documentId: id), books: books) }
        context.coordinator.id = id
        let saved = UserDefaults.standard.object(forKey: "split-page." + id) as? Int ?? start
        // PDFKit can only jump once the view has been laid out.
        DispatchQueue.main.async {
            if let page = view.document?.page(at: saved) { view.go(to: page) }
            NotificationCenter.default.addObserver(context.coordinator, selector: #selector(Place.turned), name: .PDFViewPageChanged, object: view)
        }
        return view
    }

    func updateUIView(_ view: PDFView, context: Context) {}

    static func dismantleUIView(_ view: PDFView, coordinator: Place) {
        NotificationCenter.default.removeObserver(coordinator)
        coordinator.reader.close()
    }
}

/// Typed notes tied to places in the book. A draft is kept until it is saved.
private struct TextNotes: View {
    let notes: [ReaderAnnotation]
    let add: (String) -> Void
    let open: (ReaderAnnotation) -> Void
    @AppStorage private var draft: String

    init(bookId: String, notes: [ReaderAnnotation], add: @escaping (String) -> Void, open: @escaping (ReaderAnnotation) -> Void) {
        self.notes = notes
        self.add = add
        self.open = open
        _draft = AppStorage(wrappedValue: "", "split-note-draft." + bookId)
    }

    var body: some View {
        Form {
            Section {
                TextField("Write a note", text: $draft, axis: .vertical).lineLimit(4...12)
                Button("Save note at current location") { add(draft); draft = "" }
                    .disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            Section {
                ForEach(notes.filter { $0.kind == .note || !$0.note.isEmpty && $0.kind != .bookmark }, id: \.id) { note in
                    Button { open(note) } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            if !note.quote.isEmpty { Text(note.quote).font(.footnote).foregroundStyle(.secondary).lineLimit(3) }
                            Text(note.note).foregroundStyle(Color.primary)
                        }
                    }
                }
            }
        }
    }
}

/// The choices of what to read or write beside a book.
struct SplitMenu: View {
    @ObservedObject var library: LibraryModel
    let bookId: String
    @Binding var beside: Beside?
    /// Where the book is being read, for the notebook of notes: "PDF page 3".
    let place: () -> String
    @AppStorage("split-horizontal") private var horizontal = true

    private var core: IosLibrary { library.core }

    var body: some View {
        Menu("Split view", systemImage: "rectangle.split.2x1") {
            Button("Current document", systemImage: "doc.on.doc") { beside = .book(bookId) }
            Menu("Another document", systemImage: "books.vertical") {
                ForEach(core.books.documents.filter { $0.deletedAt == 0 && $0.id != bookId }, id: \.id) { book in
                    Button(book.title) { beside = .book(book.id) }
                }
            }
            Button("Handwritten notes", systemImage: "pencil.and.scribble") {
                let title = core.books.documents.first { $0.id == bookId }?.title ?? ""
                let notebook = core.readingNotebook(title: String(localized: "Notes · \(title)"), legacyTitle: "Notes · " + title,
                                                    context: String(localized: "From \(title) · \(place())"))
                // Already open: opened again, so it goes to the page just added.
                if beside == .notebook(notebook) { beside = nil }
                DispatchQueue.main.async { beside = .notebook(notebook) }
            }
            Button("Text notes", systemImage: "text.alignleft") { beside = .notes }
            Picker("Split screen style", selection: $horizontal) {
                Label("Horizontal", systemImage: "rectangle.split.2x1").tag(true)
                Label("Vertical", systemImage: "rectangle.split.1x2").tag(false)
            }
            if beside != nil { Button("Close split view", systemImage: "xmark", role: .destructive) { beside = nil } }
        }
    }
}

/// What the reader's More menu offers besides [extra].
struct ReaderExtrasMenu<Extra: View>: View {
    @Binding var laser: Bool
    let recognize: () -> Void
    @ViewBuilder let extra: () -> Extra
    @AppStorage("reader-footer") private var footer = true
    @AppStorage("reader-hide-bar") private var hideBar = false

    var body: some View {
        Menu("More", systemImage: "ellipsis.circle") { MenuInk {
            extra()
            Button("Recognize scanned page", systemImage: "text.viewfinder", action: recognize)
            Toggle("Footer", systemImage: "rectangle.bottomthird.inset.filled", isOn: $footer)
            Toggle("Hide the bar while writing", systemImage: "eye.slash", isOn: $hideBar)
            Toggle("Laser pointer", systemImage: "dot.radiowaves.left.and.right", isOn: $laser)
        } }
    }
}

/// Shares the book's marks and notes as Markdown.
func shareNotes(_ books: IosBooks, _ id: String) {
    let title = books.documents.first { $0.id == id }?.title ?? "Book"
    let name = title.components(separatedBy: CharacterSet(charactersIn: "/\\:")).joined(separator: "_")
    let url = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(name + " (notes).md")
    guard (try? books.readingNotes(id: id).write(to: url, atomically: true, encoding: .utf8)) != nil else { return }
    AppAnalytics.shared.event(name: "book_exported", key: "format", value: "notes")
    shareFiles([url])
}
