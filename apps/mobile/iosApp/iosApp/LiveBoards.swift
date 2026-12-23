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

/// How the Pencil and fingers reach a board, with Android's options and defaults (`PenPressureMapper`). The page's own events
/// are changed before Excalidraw sees them, so people in a live session see the same widths.
struct BoardPen: Codable, Equatable {
    /// On until switched off: without a Pencil a board could not be used otherwise.
    var fingers = true
    var sense = 0.75
    var min = 0.05
    var max = 1.0
    var smooth = 0.0

    private static let key = "live-board-pen"
    static func load() -> BoardPen {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(BoardPen.self, from: $0) } ?? BoardPen()
    }
    func save() { UserDefaults.standard.set(try? JSONEncoder().encode(self), forKey: Self.key) }

    var json: String { (try? JSONEncoder().encode(self)).map { String(decoding: $0, as: UTF8.self) } ?? "{}" }

    /// A finger is kept from the page while fingers are off, while the Pencil draws and just after it (a resting hand);
    /// one that was panning when the Pencil landed is cancelled, or Excalidraw would take the stroke for a pinch.
    static let script = """
        (function () {
          var s = window.folioPen = __PEN__, down = false, last = -1e9, x = null, y = null;
          var blocked = new Set(), active = new Map(), moved = new WeakMap();
          function pen(e) { return e.pointerType === 'pen'; }
          function hand() { return !s.fingers || down || performance.now() - last < 500; }
          function stop(e) { e.stopImmediatePropagation(); if (e.cancelable) e.preventDefault(); }
          var px = Object.getOwnPropertyDescriptor(MouseEvent.prototype, 'clientX').get;
          var py = Object.getOwnPropertyDescriptor(MouseEvent.prototype, 'clientY').get;
          var force = Object.getOwnPropertyDescriptor(PointerEvent.prototype, 'pressure').get;
          Object.defineProperty(MouseEvent.prototype, 'clientX', { configurable: true, get: function () { var m = moved.get(this); return m ? m[0] : px.call(this); } });
          Object.defineProperty(MouseEvent.prototype, 'clientY', { configurable: true, get: function () { var m = moved.get(this); return m ? m[1] : py.call(this); } });
          Object.defineProperty(PointerEvent.prototype, 'pressure', { configurable: true, get: function () {
            var v = force.call(this);
            return pen(this) && v > 0 ? s.min + (Math.max(s.max, s.min) - s.min) * Math.pow(Math.min(v, 1), 1.8 - 1.6 * s.sense) : v;
          } });
          ['pointerdown', 'pointermove', 'pointerup', 'pointercancel'].forEach(function (type) {
            window.addEventListener(type, function (e) {
              var ending = type === 'pointerup' || type === 'pointercancel';
              if (pen(e)) {
                if (type === 'pointerdown') {
                  down = true; x = y = null;
                  active.forEach(function (target, id) {
                    active.delete(id);
                    target.dispatchEvent(new PointerEvent('pointercancel', { pointerId: id, pointerType: 'touch', bubbles: true }));
                    blocked.add(id);
                  });
                }
                if (down) last = performance.now();
                if (down && s.smooth > 0) {
                  if (x === null) { x = px.call(e); y = py.call(e); }
                  else { x += (px.call(e) - x) * (1 - s.smooth); y += (py.call(e) - y) * (1 - s.smooth); }
                  moved.set(e, [x, y]);
                }
                if (ending) down = false;
              } else if (e.pointerType === 'touch' && e.isTrusted) {
                if (type === 'pointerdown') { if (hand()) blocked.add(e.pointerId); else active.set(e.pointerId, e.target); }
                var refuse = blocked.has(e.pointerId);
                if (ending) { blocked.delete(e.pointerId); active.delete(e.pointerId); }
                if (refuse) stop(e);
              }
            }, { capture: true, passive: false });
          });
          ['touchstart', 'touchmove', 'touchend'].forEach(function (type) {
            window.addEventListener(type, function (e) {
              if (hand() && Array.from(e.touches).concat(Array.from(e.changedTouches)).every(function (t) { return t.touchType !== 'stylus'; })) stop(e);
            }, { capture: true, passive: false });
          });
        })();
        """
}

/// Excalidraw (excalidraw.com) with the board's scene put in place before its scripts run.
final class BoardPage: NSObject, ObservableObject, WKNavigationDelegate, WKUIDelegate {
    @Published var failed = false
    /// Off until Excalidraw has loaded.
    @Published private(set) var ready = false
    /// The link of the live session the board is in, if any.
    @Published private(set) var room: String?
    @Published var pen = BoardPen.load() {
        didSet { pen.save(); web.evaluateJavaScript("Object.assign(window.folioPen || {}, \(pen.json)); 0") }
    }
    let web: WKWebView
    private let store: BoardStore
    private let id: String
    private var loaded = false { didSet { if ready != loaded { ready = loaded } } }
    private var last = ""
    private var address: NSKeyValueObservation?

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
        configuration.userContentController.addUserScript(WKUserScript(
            source: BoardPen.script.replacingOccurrences(of: "__PEN__", with: BoardPen.load().json), injectionTime: .atDocumentStart, forMainFrameOnly: true))
        web = WKWebView(frame: .zero, configuration: configuration)
        super.init()
        web.navigationDelegate = self
        web.uiDelegate = self
        // A session shows as #room=… in the address.
        address = web.observe(\.url) { [weak self] web, _ in
            let link = web.url?.absoluteString
            DispatchQueue.main.async { self?.room = link?.contains("#room=") == true ? link : nil }
        }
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

    /// Excalidraw's own dialog, where a session starts or stops.
    func openSession() { web.evaluateJavaScript("document.querySelector('.collab-button')?.click(); 0") }

    /// An Excalidraw room link inside `text`, or nil.
    static func roomLink(_ text: String) -> URL? {
        guard let range = text.range(of: #"https://([\w-]+\.)?excalidraw\.com/\S*#room=\S+"#, options: .regularExpression) else { return nil }
        return URL(string: String(text[range]))
    }

    func join(_ url: URL) { web.load(URLRequest(url: url)) }

    // Without these a page's alert is dropped and its question is answered No: a session could not be stopped.
    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        ask(message, cancel: false) { _ in completionHandler() }
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        ask(message, cancel: true, done: completionHandler)
    }

    private func ask(_ message: String, cancel: Bool, done: @escaping (Bool) -> Void) {
        guard let top = topController() else { return done(false) }
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        if cancel { alert.addAction(UIAlertAction(title: String(localized: "Cancel"), style: .cancel) { _ in done(false) }) }
        alert.addAction(UIAlertAction(title: String(localized: "OK"), style: .default) { _ in done(true) })
        top.present(alert, animated: true)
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
            let file = Self.file(title, "excalidraw")
            guard (try? JSONSerialization.data(withJSONObject: document).write(to: file)) != nil else { return }
            shareFiles([file])
        }
    }

    /// The board as it looks on screen.
    func exportImage(title: String) {
        web.takeSnapshot(with: nil) { image, _ in
            let file = Self.file(title, "png")
            guard let data = image?.pngData(), (try? data.write(to: file)) != nil else { return }
            shareFiles([file])
        }
    }

    private static func file(_ title: String, _ type: String) -> URL {
        let name = title.components(separatedBy: CharacterSet(charactersIn: "/\\:?%*|\"<>")).joined(separator: "-")
        return URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("\(name).\(type)")
    }
}

private struct WebPage: UIViewRepresentable {
    let web: WKWebView
    func makeUIView(context: Context) -> WKWebView { web }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

struct BoardScreen: View {
    private let store: BoardStore
    private let id: String
    @State private var title: String
    @State private var renaming = false
    @State private var name = ""
    @State private var sharing = false
    @State private var tuning = false
    @StateObject private var page: BoardPage
    @Environment(\.scenePhase) private var scenePhase
    private let tick = Timer.publish(every: 3, on: .main, in: .common).autoconnect()

    init(store: BoardStore, id: String) {
        self.store = store
        self.id = id
        _title = State(initialValue: store.title(id))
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
                } else if !page.ready {
                    ProgressView("Loading Excalidraw…").frame(maxWidth: .infinity, maxHeight: .infinity).background(Color(.systemBackground))
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbarTitleMenu { Button("Rename board", systemImage: "pencil") { name = title; renaming = true } }
            .toolbar {
                if page.room != nil {
                    Button("Live session", systemImage: "dot.radiowaves.left.and.right") { sharing = true }.tint(.red)
                }
                Toggle(page.pen.fingers ? "Fingers on: pan and zoom" : "Fingers off: pen only",
                       systemImage: page.pen.fingers ? "hand.draw.fill" : "hand.raised.slash", isOn: $page.pen.fingers)
                Button("Pen on the board", systemImage: "applepencil.tip") { tuning = true }
                    .popover(isPresented: $tuning) { BoardPenPanel(pen: $page.pen) }
                Button("Share", systemImage: "square.and.arrow.up") { sharing = true }
            }
            .alert("Rename board", isPresented: $renaming) {
                TextField("Untitled board", text: $name)
                Button("Cancel", role: .cancel) {}
                Button("Rename") {
                    store.rename(id: id, title: name.trimmingCharacters(in: .whitespacesAndNewlines))
                    title = store.title(id)
                }
            }
            .sheet(isPresented: $sharing) { BoardShare(page: page, title: title) }
            // Saved as it changes: the page is gone by the time Back has finished.
            .onReceive(tick) { _ in page.save() }
            .onChange(of: scenePhase) { _, phase in if phase != .active { page.save() } }
            .onDisappear { page.save() }
    }
}

private struct BoardPenPanel: View {
    @Binding var pen: BoardPen

    var body: some View {
        Form {
            slider("Sensitivity", $pen.sense, 0...1)
            slider("Lightest stroke", $pen.min, 0...0.5)
            slider("Strongest stroke", $pen.max, 0.3...1)
            slider("Smoothing", $pen.smooth, 0...0.85)
            Button("Reset to defaults") {
                let fingers = pen.fingers
                pen = BoardPen()
                pen.fingers = fingers
            }
        }
        .frame(minWidth: 360, minHeight: 380)
        .presentationBackground(Color(.systemGroupedBackground))
    }

    private func slider(_ title: LocalizedStringKey, _ value: Binding<Double>, _ range: ClosedRange<Double>) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            LabeledContent(title) { Text(verbatim: String(format: "%.2f", value.wrappedValue)).monospacedDigit() }
            Slider(value: value, in: range).accessibilityLabel(title)
        }
    }
}

/// Start, send or join a live session, and export the board.
private struct BoardShare: View {
    @ObservedObject var page: BoardPage
    let title: String
    @State private var link = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if let room = page.room {
                        Text(verbatim: room).font(.footnote.monospaced()).lineLimit(2).textSelection(.enabled)
                        Button("Copy link", systemImage: "doc.on.doc") { UIPasteboard.general.string = room }
                        ShareLink("Send link…", item: String(localized: "Join my Folio board: \(room)"))
                        Button("Stop session…", systemImage: "stop.circle", role: .destructive) { dismiss(); page.openSession() }
                    } else {
                        Button("Start live session", systemImage: "dot.radiowaves.left.and.right") { dismiss(); page.openSession() }
                    }
                } header: { Text("Live session") } footer: {
                    Text(page.room == nil
                        ? "Start a session and send the link in your call. Others watch and draw from any browser; the session is end-to-end encrypted."
                        : "People with this link see the board and draw on it live, from any browser. The session is end-to-end encrypted.")
                }
                Section("Join a session") {
                    HStack {
                        TextField("", text: $link, prompt: Text(verbatim: "https://excalidraw.com/#room=…"))
                            .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                            .onSubmit(join)
                            .accessibilityLabel("Join a session")
                        // The system's own button: it reads the clipboard without asking.
                        PasteButton(payloadType: String.self) { link = $0.first?.trimmingCharacters(in: .whitespacesAndNewlines) ?? link }
                            .labelStyle(.iconOnly)
                    }
                    Button("Join", action: join).disabled(BoardPage.roomLink(link) == nil)
                }
                Section("Export") {
                    Button("Image (PNG)", systemImage: "photo") { dismiss(); page.exportImage(title: title) }
                    Button("Excalidraw file", systemImage: "doc") { dismiss(); page.export(title: title) }
                }
            }
            .navigationTitle("Share board")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
    }

    private func join() {
        guard let url = BoardPage.roomLink(link) else { return }
        dismiss()
        page.join(url)
    }
}
