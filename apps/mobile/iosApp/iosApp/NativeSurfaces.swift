import UIKit
import Shared

/// Registers the iPad's own engines with the shared code.
final class IosSurfaceFactory: NSObject, NativeSurfaceFactory {
    func ink() -> InkSurface { PencilInkSurface() }
    func reader() -> ReaderEngine { PdfKitReader() }

    /// A three-page PDF written on first use, so the reader can be tried without picking a book.
    func samplePdfPath() -> String {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("folio-sample.pdf")
        if !FileManager.default.fileExists(atPath: url.path) {
            let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 612, height: 792))
            try? renderer.writePDF(to: url) { context in
                for page in 1...3 {
                    context.beginPage()
                    let title = "Folio sample page \(page)" as NSString
                    title.draw(at: CGPoint(x: 72, y: 72), withAttributes: [.font: UIFont.boldSystemFont(ofSize: 28)])
                    let body = "Reading works on iPad. The quick brown fox jumps over the lazy dog. Notebook number \(page)." as NSString
                    body.draw(in: CGRect(x: 72, y: 130, width: 468, height: 300), withAttributes: [.font: UIFont.systemFont(ofSize: 16)])
                }
            }
        }
        return url.path
    }
}
