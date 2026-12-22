import UIKit
import PDFKit
import Shared

/// The iPad reader: PDFKit behind the shared `ReaderEngine` interface. PDFKit draws, scrolls, zooms and selects text;
/// the shared code only asks it to open a book, go to a page and search.
final class PdfKitReader: NSObject, ReaderEngine {
    private let view = PDFView()
    var nativeView: Any { view }
    var listener: ReaderListener?
    private var drawn: [PDFAnnotation] = []
    /// The saved mark each drawn annotation belongs to.
    private var markIds: [ObjectIdentifier: String] = [:]
    /// A tap on marked text.
    var onMark: (String) -> Void = { _ in }
    private var ink: PdfInkOverlay?

    override init() {
        super.init()
        view.autoScales = true
        view.displayMode = .singlePageContinuous
        view.displayDirection = .vertical
        NotificationCenter.default.addObserver(self, selector: #selector(pageChanged), name: .PDFViewPageChanged, object: view)
        let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
        tap.cancelsTouchesInView = false
        tap.delegate = self
        view.addGestureRecognizer(tap)
    }

    @objc private func tapped(_ tap: UITapGestureRecognizer) {
        let point = tap.location(in: view)
        guard !writing, view.currentSelection == nil, let page = view.page(for: point, nearest: false) else { return }
        let place = view.convert(point, to: page)
        if let mark = drawn.last(where: { $0.page == page && $0.bounds.contains(place) }), let id = markIds[ObjectIdentifier(mark)] { onMark(id) }
    }

    func clearInk() { ink?.clear(page: Int(page())) }

    func open(path: String) -> Bool {
        guard let document = PDFDocument(url: URL(fileURLWithPath: path)), document.pageCount > 0 else { return false }
        view.pageOverlayViewProvider = ink
        view.document = document
        pageChanged()
        return true
    }

    /// Puts a pen canvas over every page; call before [open].
    func keepInk(books: IosBooks, id: String) { ink = PdfInkOverlay(books: books, id: id) }

    /// While writing, the pen draws on the pages instead of selecting and scrolling them.
    var writing: Bool {
        get { ink?.writing ?? false }
        set { view.isInMarkupMode = newValue; ink?.writing = newValue }
    }

    /// A copy of the book with its marks and ink drawn into it, for sharing; the stored file is never written.
    func annotatedCopy(title: String) -> URL? {
        guard let source = view.document?.documentURL, let copy = PDFDocument(url: source) else { return nil }
        for mark in drawn {
            guard let page = mark.page, let index = view.document?.index(for: page), let target = copy.page(at: index),
                  let clone = mark.copy() as? PDFAnnotation else { continue }
            target.addAnnotation(clone)
        }
        ink?.draw(into: copy)
        let name = title.components(separatedBy: CharacterSet(charactersIn: "/\\:")).joined(separator: "_")
        let url = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(name + " (annotated).pdf")
        return copy.write(to: url) ? url : nil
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

    /// Text boxes of the current selection, one list per page, in PDF page space.
    func selectedText() -> [(page: Int32, rects: [PdfMarkRect], quote: String)] {
        guard let document = view.document, let selection = view.currentSelection else { return [] }
        return selection.pages.map { page in
            let lines = selection.selectionsByLine().filter { $0.pages.contains(page) }
            let rects = lines.map { line -> PdfMarkRect in
                let box = line.bounds(for: page)
                return PdfMarkRect(left: Float(box.minX), top: Float(box.maxY), right: Float(box.maxX), bottom: Float(box.minY))
            }
            let quote = lines.compactMap(\.string).joined(separator: " ")
            return (Int32(document.index(for: page)), rects, quote)
        }
    }

    func clearSelection() { view.clearSelection() }

    /// The page being read, as a picture large enough to read text from.
    func pagePicture() -> CGImage? {
        guard let page = view.currentPage else { return nil }
        let bounds = page.bounds(for: .cropBox)
        let scale = 2000 / max(bounds.width, bounds.height, 1)
        return page.thumbnail(of: CGSize(width: bounds.width * scale, height: bounds.height * scale), for: .cropBox).cgImage
    }

    /// Draws the saved marks over the pages; the PDF file itself is never written.
    func show(marks: [(id: String, page: Int32, rects: [PdfMarkRect], color: Int32, underline: Bool, style: String)]) {
        drawn.forEach { $0.page?.removeAnnotation($0) }
        drawn = []
        markIds = [:]
        for mark in marks {
            guard let page = view.document?.page(at: Int(mark.page)) else { continue }
            let value = UInt32(bitPattern: mark.color)
            let color = UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                                blue: CGFloat(value & 255) / 255, alpha: mark.underline ? 1 : 0.5)
            for rect in mark.rects {
                let bounds = CGRect(x: CGFloat(rect.left), y: CGFloat(rect.bottom),
                                    width: CGFloat(rect.right - rect.left), height: CGFloat(rect.top - rect.bottom))
                let annotation: PDFAnnotation
                if mark.underline && mark.style != "solid" {
                    // PDF has no dashed or wavy underline: they are drawn as ink, which the shared copy keeps.
                    annotation = PDFAnnotation(bounds: bounds.insetBy(dx: 0, dy: -3), forType: .ink, withProperties: nil)
                    let line = UIBezierPath()
                    let base = CGFloat(3)
                    if mark.style == "wavy" {
                        line.move(to: CGPoint(x: 0, y: base))
                        for x in stride(from: CGFloat(1), through: bounds.width, by: 1) { line.addLine(to: CGPoint(x: x, y: base + sin(x / 6 * 2 * .pi) * 1.5)) }
                    } else {
                        for x in stride(from: CGFloat(0), to: bounds.width, by: 6) {
                            line.move(to: CGPoint(x: x, y: base))
                            line.addLine(to: CGPoint(x: min(x + 4, bounds.width), y: base))
                        }
                    }
                    let border = PDFBorder()
                    border.lineWidth = 1.2
                    annotation.border = border
                    annotation.add(line)
                } else {
                    annotation = PDFAnnotation(bounds: bounds, forType: mark.underline ? .underline : .highlight, withProperties: nil)
                }
                annotation.color = color
                page.addAnnotation(annotation)
                drawn.append(annotation)
                markIds[ObjectIdentifier(annotation)] = mark.id
            }
        }
    }

    /// The document's table of contents, flattened with each entry's depth.
    func chapters() -> [Chapter] {
        guard let document = view.document, let root = document.outlineRoot else { return [] }
        var result: [Chapter] = []
        func walk(_ node: PDFOutline, _ depth: Int) {
            for index in 0..<node.numberOfChildren {
                guard let child = node.child(at: index) else { continue }
                if let page = child.destination?.page { result.append(Chapter(id: result.count, title: child.label ?? "", depth: depth, page: Int32(document.index(for: page)))) }
                walk(child, depth + 1)
            }
        }
        walk(root, 0)
        return result
    }

    func close() { listener = nil; NotificationCenter.default.removeObserver(self); view.document = nil }

    @objc private func pageChanged() {
        listener?.pageChanged(page: page(), pageCount: pageCount())
    }
}

extension PdfKitReader: UIGestureRecognizerDelegate {
    func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}

struct Chapter: Identifiable {
    let id: Int
    let title: String
    let depth: Int
    let page: Int32
}
