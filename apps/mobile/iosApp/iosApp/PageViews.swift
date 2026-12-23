import SwiftUI
import PencilKit
import Shared

/// A page as a picture: its paper and template with the ink on top, [width] points wide.
func pageImage(_ library: IosLibrary, _ note: Notebook, _ page: NotebookPage, width: CGFloat, scale: CGFloat) -> UIImage {
    let aspect = note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625
    let size = CGSize(width: width, height: width / aspect)
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.opaque = true
    let paper = UIImage(data: IosPaperKt.paperPng(template: page.template_, paperColor: page.paperColor,
                                                  width: Int32(size.width * scale), height: Int32(size.height * scale)))
    // Ink is laid out on the 600-wide page and scaled with the picture: PencilKit drops hairlines on tiny pages.
    let sheet = CGSize(width: 600, height: 600 / aspect)
    let drawing = PencilInkSurface.drawing(library.visibleStrokes(noteId: note.id, pageId: page.id), size: sheet)
    var ink = UIImage()
    // PencilKit shows dark ink as light on dark paper, as the editor does.
    UITraitCollection(userInterfaceStyle: IosPaperKt.paperIsDark(paperColor: page.paperColor) ? .dark : .light).performAsCurrent {
        ink = drawing.image(from: CGRect(origin: .zero, size: sheet), scale: scale * max(width / 600, 0.25))
    }
    return UIGraphicsImageRenderer(size: size, format: format).image { _ in
        paper?.draw(in: CGRect(origin: .zero, size: size))
        drawPageObjects(page, size: size)
        ink.draw(in: CGRect(origin: .zero, size: size))
    }
}

/// A notebook as a PDF, or its first page as a PNG, in the temporary folder, ready to share.
/// A PDF of every page, or a picture of the page at [page].
func exportNotebook(_ library: IosLibrary, _ id: String, format: String, page: Int = 0) -> [URL] {
    guard let note = library.notebook(id: id) else { return [] }
    let name = note.title.components(separatedBy: CharacterSet(charactersIn: "/:\\")).joined(separator: "-")
    let folder = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("export-\(UUID().uuidString)")
    do {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        if format == "png" {
            let at = min(max(page, 0), note.pages.count - 1)
            let url = folder.appendingPathComponent(at == 0 ? "\(name).png" : "\(name) \(at + 1).png")
            try pageImage(library, note, note.pages[at], width: 800, scale: 2).pngData()?.write(to: url)
            return [url]
        }
        let url = folder.appendingPathComponent("\(name).pdf")
        let aspect = note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625
        let bounds = CGRect(x: 0, y: 0, width: 600, height: 600 / aspect)
        try UIGraphicsPDFRenderer(bounds: bounds).writePDF(to: url) { pdf in
            for page in note.pages {
                autoreleasepool {
                    pdf.beginPage()
                    pageImage(library, note, page, width: 600, scale: 3).draw(in: bounds)
                }
            }
        }
        return [url]
    } catch {
        return []
    }
}
