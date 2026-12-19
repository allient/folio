import UIKit
import PDFKit
import Shared

/// The iPad reader: PDFKit behind the shared `ReaderEngine` interface. PDFKit draws, scrolls, zooms and selects text;
/// the shared code only asks it to open a book, go to a page and search.
final class PdfKitReader: NSObject, ReaderEngine {
    private let view = PDFView()
    var nativeView: Any { view }
    var listener: ReaderListener?

    override init() {
        super.init()
        view.autoScales = true
        view.displayMode = .singlePageContinuous
        view.displayDirection = .vertical
        NotificationCenter.default.addObserver(self, selector: #selector(pageChanged), name: .PDFViewPageChanged, object: view)
    }

    func open(path: String) -> Bool {
        guard let document = PDFDocument(url: URL(fileURLWithPath: path)), document.pageCount > 0 else { return false }
        view.document = document
        pageChanged()
        return true
    }

    func pageCount() -> Int32 { Int32(view.document?.pageCount ?? 0) }

    func page() -> Int32 {
        guard let document = view.document, let page = view.currentPage else { return 0 }
        return Int32(document.index(for: page))
    }

    func goTo(page: Int32) {
        guard let document = view.document, let target = document.page(at: Int(page)) else { return }
        view.go(to: target)
    }

    func search(query: String) -> [ReaderHit] {
        guard let document = view.document, !query.isEmpty else { return [] }
        return document.findString(query, withOptions: .caseInsensitive).compactMap { selection in
            guard let page = selection.pages.first else { return nil }
            let text = (page.string ?? "") as NSString
            let found = text.range(of: query, options: .caseInsensitive)
            var snippet = selection.string ?? query
            if found.location != NSNotFound {
                let start = max(found.location - 20, 0)
                let end = min(found.location + found.length + 20, text.length)
                snippet = text.substring(with: NSRange(location: start, length: end - start)).replacingOccurrences(of: "\n", with: " ")
            }
            return ReaderHit(page: Int32(document.index(for: page)), snippet: snippet)
        }
    }

    func close() { listener = nil; NotificationCenter.default.removeObserver(self); view.document = nil }

    @objc private func pageChanged() {
        listener?.pageChanged(page: page(), pageCount: pageCount())
    }
}
