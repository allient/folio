import SwiftUI
import Shared

/// A PDF book on PDFKit with native page controls and search. It reopens on the page it was left on.
struct BookScreen: View {
    let books: IosBooks
    let bookId: String
    @StateObject private var model = BookModel()
    @State private var query = ""
    @State private var hits: [ReaderHit] = []
    @State private var showingContents = false
    @State private var display = PdfDisplay()
    @State private var showingDisplay = false
    @State private var beside: String?
    @State private var laser = false

    var body: some View {
        HStack(spacing: 0) {
            PdfDisplayView(pdf: model.reader.nativeView as! UIView, display: display)
                .overlay { if laser { LaserLayer() } }
            if let beside {
                Divider()
                SplitBook(path: beside)
            }
        }
            .ignoresSafeArea(edges: .bottom)
            .navigationTitle(books.documents.first { $0.id == bookId }?.title ?? "")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "Search in book")
            .onChange(of: query) { _, value in hits = value.count >= 2 ? model.reader.search(query: value) : [] }
            .searchSuggestions {
                ForEach(Array(hits.prefix(50).enumerated()), id: \.offset) { _, hit in
                    Button { model.reader.goTo(page: hit.page) } label: {
                        VStack(alignment: .leading) {
                            Text(hit.snippet).lineLimit(1)
                            Text("Page \(hit.page + 1)").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button("Write", systemImage: model.writing ? "pencil.tip.crop.circle.fill" : "pencil.tip.crop.circle") { model.toggleWriting() }
                    Button("Share with marks", systemImage: "square.and.arrow.up") { model.share() }
                    Button("Highlight", systemImage: "highlighter") { model.mark(underline: false) }
                    Button("Underline", systemImage: "underline") { model.mark(underline: true) }
                    Button("Bookmark", systemImage: model.bookmarked ? "bookmark.fill" : "bookmark") { model.toggleBookmark() }
                    Button("Contents", systemImage: "list.bullet") { showingContents = true }
                    Button("Display", systemImage: "circle.lefthalf.filled") { showingDisplay = true }
                        .popover(isPresented: $showingDisplay) { PdfDisplayPanel(display: $display) }
                    ReaderExtrasMenu(books: books, bookId: bookId, beside: $beside, laser: $laser)
                    Button("Previous page", systemImage: "chevron.left") { model.reader.goTo(page: model.page - 1) }.disabled(model.page == 0)
                    Text("\(model.page + 1) of \(model.count)").monospacedDigit()
                    Button("Next page", systemImage: "chevron.right") { model.reader.goTo(page: model.page + 1) }.disabled(model.page >= model.count - 1)
                }
            }
            .sheet(isPresented: $showingContents) { ContentsSheet(model: model) }
            .overlay {
                if books.filePath(id: bookId) == nil {
                    ContentUnavailableView("File not on this iPad", systemImage: "book.closed",
                                           description: Text("Import the same file again to read this book with its bookmarks and marks."))
                        .background(.background)
                }
            }
            .safeAreaInset(edge: .bottom) {
                if model.count > 1 && !model.writing {
                    HStack {
                        Slider(value: Binding(get: { Double(model.page) }, set: { model.reader.goTo(page: Int32($0.rounded())) }),
                               in: 0...Double(model.count - 1))
                        Text("\(model.page + 1) / \(model.count)").font(.footnote.monospacedDigit()).foregroundStyle(.secondary)
                    }
                    .padding(.horizontal).padding(.vertical, 6).background(.bar)
                }
            }
            .onAppear { model.open(books: books, id: bookId) }
    }
}

fileprivate final class BookModel: NSObject, ObservableObject, ReaderListener {
    let reader = PdfKitReader()
    @Published var page: Int32 = 0
    @Published var count: Int32 = 0
    @Published var annotations: [ReaderAnnotation] = []
    @Published var writing = false
    private var books: IosBooks?
    private var id = ""

    func open(books: IosBooks, id: String) {
        guard self.books == nil, let path = books.filePath(id: id) else { return }
        let saved = books.savedPage(id: id)
        reader.keepInk(books: books, id: id)
        guard reader.open(path: path) else { return }
        reader.listener = self
        self.books = books
        self.id = id
        count = reader.pageCount()
        refresh()
        // PDFKit can only jump once the view has been laid out.
        DispatchQueue.main.async { self.reader.goTo(page: saved) }
    }

    var bookmarked: Bool { annotations.contains { $0.kind == .bookmark && $0.page == page } }

    private func refresh() {
        guard let books else { return }
        annotations = books.annotations(documentId: id)
        reader.show(marks: annotations.filter { $0.kind == .highlight || $0.kind == .underline }.map {
            ($0.page, books.rects(annotation: $0), $0.color, $0.kind == .underline)
        })
    }

    func toggleWriting() {
        writing.toggle()
        reader.writing = writing
    }

    func share() {
        AppAnalytics.shared.event(name: "book_exported", key: "format", value: "pdf")
        let title = books?.documents.first { $0.id == id }?.title ?? "Book"
        if let url = reader.annotatedCopy(title: title) { shareFiles([url]) }
    }

    var handwritten: [Int32] { books?.inkPages(documentId: id).map { $0.int32Value } ?? [] }

    func rename(_ bookmark: ReaderAnnotation, _ title: String) {
        books?.renameBookmark(id: bookmark.id, documentId: id, title: title)
        refresh()
    }

    func toggleBookmark() {
        books?.toggleBookmark(documentId: id, page: page, label: "Page \(page + 1)")
        refresh()
    }

    func mark(underline: Bool) {
        for part in reader.selectedText() {
            books?.mark(documentId: id, page: part.page, rects: part.rects, quote: part.quote, underline: underline)
        }
        reader.clearSelection()
        refresh()
    }

    func remove(_ annotation: ReaderAnnotation) {
        books?.removeAnnotation(id: annotation.id)
        refresh()
    }

    func pageChanged(page: Int32, pageCount: Int32) {
        self.page = page
        count = pageCount
        books?.progress(id: id, page: page, pageCount: pageCount)
    }
}

/// The book's chapters, bookmarks and marked text.
private struct ContentsSheet: View {
    @ObservedObject var model: BookModel
    @State private var tab = 0
    @State private var renaming: ReaderAnnotation?
    @State private var title = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if tab == 0 {
                    let chapters = model.reader.chapters()
                    ForEach(Array(chapters.enumerated()), id: \.offset) { _, chapter in
                        row(chapter.title, page: chapter.page).padding(.leading, CGFloat(chapter.depth) * 16)
                    }
                    if chapters.isEmpty { Text("This book has no table of contents").foregroundStyle(.secondary) }
                } else if tab == 3 {
                    let pages = model.handwritten
                    ForEach(pages, id: \.self) { page in row(String(localized: "Page \(page + 1)"), page: page) }
                    if pages.isEmpty { Text("No handwritten pages yet").foregroundStyle(.secondary) }
                } else {
                    let items = model.annotations.filter { tab == 1 ? $0.kind == .bookmark : ($0.kind == .highlight || $0.kind == .underline) }
                    ForEach(items, id: \.id) { item in
                        row(tab == 1 ? (item.quote.isEmpty ? item.note : item.quote) : item.quote, page: item.page)
                            .swipeActions {
                                Button("Delete", role: .destructive) { model.remove(item) }
                                if tab == 1 { Button("Rename") { renaming = item; title = item.quote } }
                            }
                    }
                    if items.isEmpty { Text(tab == 1 ? "No bookmarks yet" : "No marked text yet").foregroundStyle(.secondary) }
                }
            }
            .safeAreaInset(edge: .top) {
                Picker("Show", selection: $tab) { Text("Contents").tag(0); Text("Bookmarks").tag(1); Text("Marks").tag(2); Text("Handwriting").tag(3) }
                    .pickerStyle(.segmented).padding(.horizontal)
            }
            .alert("Rename bookmark", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
                TextField("Bookmark name", text: $title)
                Button("Cancel", role: .cancel) {}
                Button("Save") { if let renaming { model.rename(renaming, title) } }
            }
            .navigationTitle("Contents")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
    }

    private func row(_ title: String, page: Int32) -> some View {
        Button { model.reader.goTo(page: page); dismiss() } label: {
            HStack { Text(title).foregroundStyle(.primary).lineLimit(3); Spacer(); Text("\(page + 1)").foregroundStyle(.secondary) }
        }
    }
}
