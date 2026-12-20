import PDFKit
import SwiftUI
import Shared

/// A second PDF book to read beside the open one. It only reads: its marks and place are not changed.
struct SplitBook: UIViewRepresentable {
    let path: String

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.backgroundColor = .secondarySystemBackground
        view.document = PDFDocument(url: URL(fileURLWithPath: path))
        return view
    }

    func updateUIView(_ view: PDFView, context: Context) {
        if view.document?.documentURL?.path != path { view.document = PDFDocument(url: URL(fileURLWithPath: path)) }
    }
}

/// The split view and laser choices of the reader's toolbar.
struct ReaderExtrasMenu<Extra: View>: View {
    let books: IosBooks
    let bookId: String
    @Binding var beside: String?
    @Binding var laser: Bool
    let recognize: () -> Void
    @ViewBuilder let extra: () -> Extra
    @AppStorage("reader-footer") private var footer = true
    @AppStorage("reader-hide-bar") private var hideBar = false

    var body: some View {
        Menu("More", systemImage: "ellipsis.circle") {
            extra()
            Button("Recognize scanned page", systemImage: "text.viewfinder", action: recognize)
            Toggle("Footer", systemImage: "rectangle.bottomthird.inset.filled", isOn: $footer)
            Toggle("Hide the bar while writing", systemImage: "eye.slash", isOn: $hideBar)
            Toggle("Laser pointer", systemImage: "dot.radiowaves.left.and.right", isOn: $laser)
            Menu("Split view", systemImage: "rectangle.split.2x1") {
                ForEach(books.documents.filter { $0.format != "epub" && $0.deletedAt == 0 && $0.id != bookId }, id: \.id) { book in
                    Button(book.title) { beside = books.filePath(id: book.id) }
                }
                if beside != nil { Button("Close split view", role: .destructive) { beside = nil } }
            }
        }
    }
}
