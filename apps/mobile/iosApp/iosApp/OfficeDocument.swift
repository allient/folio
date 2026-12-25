import UIKit
import WebKit

/// Word and PowerPoint files, turned into a PDF with the system's own renderer so they import like any PDF.
/// The result looks like Quick Look's preview; its text is not editable.
enum OfficeDocument {
    static let extensions = ["doc", "docx", "ppt", "pptx"]

    static func isOffice(_ url: URL) -> Bool { extensions.contains(url.pathExtension.lowercased()) }

    /// A PDF with the same name in a temporary folder, or nil when the file can't be rendered.
    @MainActor static func pdf(from url: URL) async -> URL? {
        let slides = url.pathExtension.lowercased().hasPrefix("ppt")
        let paper = slides ? CGRect(x: 0, y: 0, width: 842, height: 595) : CGRect(x: 0, y: 0, width: 595, height: 842)
        let web = WKWebView(frame: paper)
        // The file is untrusted and needs no scripts to be drawn.
        web.configuration.defaultWebpagePreferences.allowsContentJavaScript = false
        let load = Load()
        web.navigationDelegate = load
        let loaded = await withCheckedContinuation { continuation in
            load.done = { continuation.resume(returning: $0) }
            web.loadFileURL(url, allowingReadAccessTo: url)
        }
        guard loaded else { return nil }
        // Pictures are laid out after the load reports finished.
        try? await Task.sleep(nanoseconds: 500_000_000)

        let renderer = UIPrintPageRenderer()
        renderer.addPrintFormatter(web.viewPrintFormatter(), startingAtPageAt: 0)
        renderer.setValue(paper, forKey: "paperRect")
        renderer.setValue(paper.insetBy(dx: 18, dy: 18), forKey: "printableRect")
        let count = renderer.numberOfPages
        guard count > 0, count <= 500 else { return nil }
        let data = UIGraphicsPDFRenderer(bounds: paper).pdfData { context in
            for page in 0..<count {
                context.beginPage()
                renderer.drawPage(at: page, in: context.pdfContextBounds)
            }
        }
        let folder = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("office-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let result = folder.appendingPathComponent(url.deletingPathExtension().lastPathComponent + ".pdf")
        return (try? data.write(to: result)) != nil ? result : nil
    }

    private final class Load: NSObject, WKNavigationDelegate {
        var done: ((Bool) -> Void)?

        private func finish(_ loaded: Bool) { done?(loaded); done = nil }
        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { finish(true) }
        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { finish(false) }
        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { finish(false) }
        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { finish(false) }
        /// Links inside the document are never followed.
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            decisionHandler(action.request.url?.isFileURL == true ? .allow : .cancel)
        }
    }
}
