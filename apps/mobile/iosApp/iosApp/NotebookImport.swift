import UIKit
import PDFKit
import Shared

/// PDF and EPUB files turned into notebooks to write on, laid out as Android does it.
enum NotebookImport {
    /// One page per PDF page (500 at most), each drawn as a picture that fits the notebook's page.
    static func pdf(_ core: IosLibrary, url: URL, title: String, folder: String?) -> String? {
        guard let document = PDFDocument(url: url), let first = document.page(at: 0) else { return nil }
        let shape = size(of: first)
        let aspect: CGFloat = shape.width > shape.height ? min(max(shape.height / shape.width, 0.25), 1) : 0
        return drawn(document, on: sheet(aspect)) {
            core.createPictureNotebook(title: title, folderId: folder, pictures: $0, widths: $1, heights: $2, pageAspect: Float(aspect))
        }
    }

    /// The PDF's pages after the last page of a notebook. Returns the first one's id.
    static func pdfPages(_ core: IosLibrary, url: URL, noteId: String) -> String? {
        guard let document = PDFDocument(url: url), let note = core.notebook(id: noteId) else { return nil }
        return drawn(document, on: sheet(CGFloat(note.pageAspect))) {
            core.addPicturePages(noteId: noteId, pictures: $0, widths: $1, heights: $2)
        }
    }

    /// One page per picture after the last page of a notebook. Returns the first one's id.
    static func picturePages(_ core: IosLibrary, files: [URL], noteId: String) -> String? {
        guard let note = core.notebook(id: noteId) else { return nil }
        let page = sheet(CGFloat(note.pageAspect))
        var kept: [String] = [], widths: [KotlinFloat] = [], heights: [KotlinFloat] = []
        for file in files {
            guard let natural = UIImage(contentsOfFile: file.path)?.size, natural.width > 0, natural.height > 0 else { continue }
            let scale = min(page.width / natural.width, page.height / natural.height)
            kept.append(file.path)
            widths.append(KotlinFloat(value: Float(natural.width * scale / page.width)))
            heights.append(KotlinFloat(value: Float(natural.height * scale / page.height)))
        }
        return kept.isEmpty ? nil : core.addPicturePages(noteId: noteId, pictures: kept, widths: widths, heights: heights)
    }

    /// The pixels a page is drawn at; [aspect] is a notebook's page shape, 0 for portrait.
    private static func sheet(_ aspect: CGFloat) -> CGSize {
        let width: CGFloat = aspect > 0 ? 1920 : 1200
        return CGSize(width: width, height: width * (aspect > 0 ? aspect : 1.6))
    }

    /// Hands [use] a picture of each page, with its size as fractions of [page]; the files are gone afterwards.
    private static func drawn(_ document: PDFDocument, on page: CGSize, use: ([String], [KotlinFloat], [KotlinFloat]) -> String?) -> String? {
        guard !document.isLocked, document.pageCount > 0, document.pageCount <= 500 else { return nil }
        let work = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("import-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: work, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: work) }
        var files: [String] = [], widths: [KotlinFloat] = [], heights: [KotlinFloat] = []
        for index in 0..<document.pageCount {
            let written: Bool = autoreleasepool {
                guard let source = document.page(at: index) else { return false }
                let natural = size(of: source)
                let scale = min(page.width / natural.width, page.height / natural.height)
                let pixels = CGSize(width: max(floor(natural.width * scale), 1), height: max(floor(natural.height * scale), 1))
                let format = UIGraphicsImageRendererFormat()
                format.scale = 1
                format.opaque = true
                let data = UIGraphicsImageRenderer(size: pixels, format: format).pngData { context in
                    UIColor.white.setFill()
                    context.fill(CGRect(origin: .zero, size: pixels))
                    context.cgContext.translateBy(x: 0, y: pixels.height)
                    context.cgContext.scaleBy(x: scale, y: -scale)
                    source.draw(with: .cropBox, to: context.cgContext)
                }
                let file = work.appendingPathComponent("\(index).png")
                guard (try? data.write(to: file)) != nil else { return false }
                files.append(file.path)
                widths.append(KotlinFloat(value: Float(min(pixels.width / page.width, 1))))
                heights.append(KotlinFloat(value: Float(min(pixels.height / page.height, 1))))
                return true
            }
            if !written { return nil }
        }
        return use(files, widths, heights)
    }

    private static func size(of page: PDFPage) -> CGSize {
        let box = page.bounds(for: .cropBox).size
        return page.rotation % 180 == 0 ? box : CGSize(width: box.height, height: box.width)
    }

    /// A document's text as typed pages, one chapter per PDF page; its design and pictures are not kept.
    static func text(_ core: IosLibrary, pdf url: URL, title: String, folder: String?) -> String? {
        guard let document = PDFDocument(url: url), !document.isLocked, document.pageCount <= 500 else { return nil }
        let font = bodyFont
        let chapters: [[String]] = (0..<document.pageCount).map { index in
            (document.page(at: index)?.string ?? "").components(separatedBy: .newlines).flatMap { wrap($0, font: font, width: 0.84 * 1200) }
        }.filter { !$0.isEmpty }
        return core.createTextNotebook(title: title, folderId: folder, chapters: chapters,
                                       linesPerPage: Int32(Int((0.89 * 1920) / (font.lineHeight * 1.3))), firstBaseline: Float(0.06 + font.ascender / 1920))
    }

    // The reference page is 1200 x 1920, where a text of size 19 is 38 pixels tall.
    private static var bodyFont: UIFont {
        let system = UIFont.systemFont(ofSize: 38)
        return system.fontDescriptor.withDesign(.serif).map { UIFont(descriptor: $0, size: 38) } ?? system
    }

    /// The book's text as typed pages; images and styling are not kept.
    static func epub(_ core: IosLibrary, url: URL, title: String, folder: String?) -> String? {
        guard let book = IosEpubKt.unpackEpub(path: url.path, id: "import") else { return nil }
        let font = bodyFont
        let linesPerPage = Int((0.89 * 1920) / (font.lineHeight * 1.3))
        let chapters: [[String]] = book.chapters.map { chapter in
            let html = (try? String(contentsOfFile: chapter.file, encoding: .utf8)) ?? ""
            return EpubTextKt.epubParagraphs(html: html).enumerated().flatMap { index, paragraph in
                (index == 0 ? [] : [""]) + wrap(paragraph, font: font, width: 0.84 * 1200)
            }
        }
        return core.createTextNotebook(title: title, folderId: folder, chapters: chapters,
                                       linesPerPage: Int32(linesPerPage), firstBaseline: Float(0.06 + font.ascender / 1920))
    }

    private static func wrap(_ text: String, font: UIFont, width: CGFloat) -> [String] {
        let attributed = NSAttributedString(string: text, attributes: [.font: font])
        let typesetter = CTTypesetterCreateWithAttributedString(attributed)
        let string = text as NSString
        var lines: [String] = [], start = 0
        while start < string.length {
            let count = max(CTTypesetterSuggestLineBreak(typesetter, start, Double(width)), 1)
            let line = string.substring(with: NSRange(location: start, length: min(count, string.length - start)))
            lines.append(line.trimmingCharacters(in: .whitespacesAndNewlines))
            start += count
        }
        return lines
    }
}
