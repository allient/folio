import SwiftUI
import WebKit
import Shared

/// Live boards on disk, in the same files as Android: `liveboards/index.json` lists them and `<id>.json` holds
/// Excalidraw's own `elements` and `appState` strings.
final class BoardStore: NSObject, IosBoards {
    private var listener: () -> Void = {}
    private let folder = URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Documents/liveboards")

    private struct Board: Codable { let id: String; var title: String; var updatedAt: Int64 }
    private var index: URL { folder.appendingPathComponent("index.json") }
    private static var now: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private func read() -> [Board] {
        guard let data = try? Data(contentsOf: index) else { return [] }
        return (try? JSONDecoder().decode([Board].self, from: data)) ?? []
    }

    private func write(_ boards: [Board]) {
        // An index that exists but cannot be read must not be replaced by a shorter one.
        if FileManager.default.fileExists(atPath: index.path), (try? JSONDecoder().decode([Board].self, from: Data(contentsOf: index))) == nil { return }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? JSONEncoder().encode(boards).write(to: index, options: .atomic)
        listener()
    }

    func list() -> [HomeBoard] {
        read().sorted { $0.updatedAt > $1.updatedAt }.map { HomeBoard(id: $0.id, title: $0.title, updatedAt: $0.updatedAt) }
    }

    func observe(listener: @escaping () -> Void) { self.listener = listener }
    func title(_ id: String) -> String { read().first { $0.id == id }?.title ?? "Board" }

    func create(title: String) -> String {
        let board = Board(id: UUID().uuidString.lowercased(), title: title.isEmpty ? "Untitled board" : title, updatedAt: Self.now)
        write(read() + [board])
        return board.id
    }

    func rename(id: String, title: String) {
        write(read().map { $0.id == id && !title.isEmpty ? Board(id: id, title: title, updatedAt: Self.now) : $0 })
    }

    func delete(id: String) {
        write(read().filter { $0.id != id })
        try? FileManager.default.removeItem(at: folder.appendingPathComponent("\(id).json"))
        try? FileManager.default.removeItem(at: folder.appendingPathComponent("\(id).jpg"))
    }

    func previewPath(id: String) -> String? {
        let file = folder.appendingPathComponent("\(id).jpg")
        return FileManager.default.fileExists(atPath: file.path) ? file.path : nil
    }

    func scene(_ id: String) -> (elements: String, appState: String) {
        let file = folder.appendingPathComponent("\(id).json")
        guard let data = try? Data(contentsOf: file),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: String] else { return ("[]", "{}") }
        return (json["elements"] ?? "[]", json["appState"] ?? "{}")
    }

    func save(_ id: String, elements: String, appState: String, preview: UIImage?) {
        guard read().contains(where: { $0.id == id }),
              let data = try? JSONSerialization.data(withJSONObject: ["elements": elements, "appState": appState]) else { return }
        try? data.write(to: folder.appendingPathComponent("\(id).json"), options: .atomic)
        try? preview?.jpegData(compressionQuality: 0.85)?.write(to: folder.appendingPathComponent("\(id).jpg"), options: .atomic)
        write(read().map { $0.id == id ? Board(id: id, title: $0.title, updatedAt: Self.now) : $0 })
    }
}

/// Excalidraw (excalidraw.com) with the board's scene put in place before its scripts run.
final class BoardPage: NSObject, ObservableObject, WKNavigationDelegate {
    @Published var failed = false
    let web: WKWebView
    private let store: BoardStore
    private let id: String
    private var loaded = false
    private var last = ""

    init(store: BoardStore, id: String) {
        self.store = store
        self.id = id
        let configuration = WKWebViewConfiguration()
        let scene = store.scene(id)
        configuration.userContentController.addUserScript(WKUserScript(source: """
            (function () {
              try {
                if (sessionStorage.getItem('folio-board') !== \(Self.quote(id))) {
                  localStorage.setItem('excalidraw', \(Self.quote(scene.elements)));
                  localStorage.setItem('excalidraw-state', \(Self.quote(scene.appState)));
                  sessionStorage.setItem('folio-board', \(Self.quote(id)));
                }
                var state = JSON.parse(localStorage.getItem('excalidraw-state') || '{}');
                state.currentItemStrokeVariability = 'variable';
                localStorage.setItem('excalidraw-state', JSON.stringify(state));
              } catch (e) {}
            })();
            """, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        web = WKWebView(frame: .zero, configuration: configuration)
        super.init()
        web.navigationDelegate = self
        load()
    }

    /// A string as a JavaScript literal.
    private static func quote(_ text: String) -> String {
        let data = (try? JSONSerialization.data(withJSONObject: [text])) ?? Data("[\"\"]".utf8)
        return String(String(decoding: data, as: UTF8.self).dropFirst().dropLast())
    }

    func load() {
        failed = false
        loaded = false
        web.load(URLRequest(url: URL(string: "https://excalidraw.com/")!))
    }

    private static func isExcalidraw(_ url: URL?) -> Bool {
        guard let host = url?.host else { return false }
        return host == "excalidraw.com" || host.hasSuffix(".excalidraw.com")
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard action.targetFrame?.isMainFrame != false, let url = action.request.url, !Self.isExcalidraw(url) else { return decisionHandler(.allow) }
        if url.scheme == "https" { UIApplication.shared.open(url) }
        decisionHandler(.cancel)
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { loaded = true }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { failed = true }
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { failed = true; loaded = false }

    private func read(_ done: @escaping (String, String) -> Void) {
        // Only the page that was given this board's scene may write it back: an error page reads as an empty board.
        guard loaded, !failed, Self.isExcalidraw(web.url) else { return }
        web.evaluateJavaScript("sessionStorage.getItem('folio-board') === \(Self.quote(id)) ? JSON.stringify([localStorage.getItem('excalidraw') || '[]', localStorage.getItem('excalidraw-state') || '{}']) : null") { result, _ in
            guard let text = result as? String,
                  let scene = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String], scene.count == 2 else { return }
            done(scene[0], scene[1])
        }
    }

    func save() {
        read { elements, appState in
            if elements + appState == self.last { return }
            self.last = elements + appState
            self.web.takeSnapshot(with: nil) { image, _ in
                self.store.save(self.id, elements: elements, appState: appState, preview: image?.preparingThumbnail(of: CGSize(width: 480, height: 640)) ?? image)
            }
        }
    }

    /// An `.excalidraw` file, which excalidraw.com and the Excalidraw apps open.
    func export(title: String) {
        read { elements, appState in
            let state = (try? JSONSerialization.jsonObject(with: Data(appState.utf8))) as? [String: Any]
            let document: [String: Any] = [
                "type": "excalidraw", "version": 2, "source": "https://excalidraw.com/",
                "elements": (try? JSONSerialization.jsonObject(with: Data(elements.utf8))) ?? [Any](),
                "appState": ["viewBackgroundColor": state?["viewBackgroundColor"] ?? "#ffffff"], "files": [String: Any](),
            ]
            let name = title.components(separatedBy: CharacterSet(charactersIn: "/\\:?%*|\"<>")).joined(separator: "-")
            let file = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("\(name).excalidraw")
            guard (try? JSONSerialization.data(withJSONObject: document).write(to: file)) != nil else { return }
            shareFiles([file])
        }
    }
}

private struct WebPage: UIViewRepresentable {
    let web: WKWebView
    func makeUIView(context: Context) -> WKWebView { web }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

struct BoardScreen: View {
    let title: String
    @StateObject private var page: BoardPage
    @Environment(\.scenePhase) private var scenePhase
    private let tick = Timer.publish(every: 3, on: .main, in: .common).autoconnect()

    init(store: BoardStore, id: String) {
        title = store.title(id)
        _page = StateObject(wrappedValue: BoardPage(store: store, id: id))
    }

    var body: some View {
        WebPage(web: page.web)
            .ignoresSafeArea(edges: .bottom)
            .overlay {
                if page.failed {
                    ContentUnavailableView {
                        Label("The board could not be loaded", systemImage: "wifi.slash")
                    } description: { Text("Live boards need a connection to open excalidraw.com.") }
                    actions: { Button("Retry") { page.load() } }
                    .background(Color(.systemBackground))
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Share", systemImage: "square.and.arrow.up") { page.export(title: title) } }
            // Saved as it changes: the page is gone by the time Back has finished.
            .onReceive(tick) { _ in page.save() }
            .onChange(of: scenePhase) { _, phase in if phase != .active { page.save() } }
            .onDisappear { page.save() }
    }
}
