import SwiftUI
import Shared

/// A PDF book on PDFKit with native page controls and search. It reopens on the page it was left on.
struct BookScreen: View {
    let books: IosBooks
    let bookId: String
    @StateObject private var model = BookModel()
    @State private var query = ""
    @State private var hits: [ReaderHit] = []

    var body: some View {
        PdfView(view: model.reader.nativeView as! UIView)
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
                    Button("Previous page", systemImage: "chevron.left") { model.reader.goTo(page: model.page - 1) }.disabled(model.page == 0)
                    Text("\(model.page + 1) of \(model.count)").monospacedDigit()
                    Button("Next page", systemImage: "chevron.right") { model.reader.goTo(page: model.page + 1) }.disabled(model.page >= model.count - 1)
                }
            }
            .onAppear { model.open(books: books, id: bookId) }
    }
}

private final class BookModel: NSObject, ObservableObject, ReaderListener {
    let reader = PdfKitReader()
    @Published var page: Int32 = 0
    @Published var count: Int32 = 0
    private var books: IosBooks?
    private var id = ""

    func open(books: IosBooks, id: String) {
        guard self.books == nil, let path = books.filePath(id: id) else { return }
        let saved = books.savedPage(id: id)
        guard reader.open(path: path) else { return }
        reader.listener = self
        self.books = books
        self.id = id
        count = reader.pageCount()
        // PDFKit can only jump once the view has been laid out.
        DispatchQueue.main.async { self.reader.goTo(page: saved) }
    }

    func pageChanged(page: Int32, pageCount: Int32) {
        self.page = page
        count = pageCount
        books?.progress(id: id, page: page, pageCount: pageCount)
    }
}

private struct PdfView: UIViewRepresentable {
    let view: UIView
    func makeUIView(context: Self.Context) -> UIView { view }
    func updateUIView(_ uiView: UIView, context: Self.Context) {}
}
