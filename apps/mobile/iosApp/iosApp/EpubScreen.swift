import SwiftUI
import WebKit
import Shared

/// An EPUB, chapter by chapter in a web view that runs none of the book's scripts and loads nothing from the network.
struct EpubScreen: View {
    let books: IosBooks
    let bookId: String
    @StateObject private var model = EpubModel()
    @State private var showingContents = false
    @State private var note = ""

    var body: some View {
        VStack(spacing: 0) {
            if let web = model.web { WebPage(view: web) }
            if model.chapters.count > 0 {
                VStack(spacing: 4) {
                    Slider(value: Binding(get: { model.total }, set: { model.jump(to: $0) }), in: 0...1)
                        .accessibilityLabel("Place in the book")
                    HStack {
                        Text(model.chapters[model.index].title).lineLimit(1)
                        Spacer()
                        Text("\(Int((model.total * 100).rounded()))%").monospacedDigit()
                    }
                    .font(.caption).foregroundStyle(.secondary)
                }
                .padding(.horizontal).padding(.vertical, 6)
            }
        }
        .navigationTitle(books.documents.first { $0.id == bookId }?.title ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button("Smaller text", systemImage: "textformat.size.smaller") { model.resizeText(by: -10) }
                Button("Larger text", systemImage: "textformat.size.larger") { model.resizeText(by: 10) }
                Button("Bookmark", systemImage: model.bookmark == nil ? "bookmark" : "bookmark.fill") { model.toggleBookmark() }
                Button("Contents", systemImage: "list.bullet") { showingContents = true }
                Button("Previous chapter", systemImage: "chevron.left") { model.show(model.index - 1, at: 0) }.disabled(model.index == 0)
                Button("Next chapter", systemImage: "chevron.right") { model.show(model.index + 1, at: 0) }.disabled(model.index >= model.chapters.count - 1)
            }
        }
        .sheet(isPresented: $showingContents) { EpubPanel(model: model) { showingContents = false } }
        .alert("Note", isPresented: Binding(get: { model.noting != nil }, set: { if !$0 { model.noting = nil } })) {
            TextField("Note", text: $note)
            Button("Save") { model.saveNote(note); note = "" }
            Button("Cancel", role: .cancel) { note = "" }
        } message: { Text(model.noting?.quote ?? "") }
        .overlay {
            if let problem = model.problem {
                ContentUnavailableView(problem, systemImage: "book.closed",
                                       description: Text("Import the same file again to read this book."))
                    .background(.background)
            }
        }
        .onAppear { model.open(books: books, id: bookId) }
    }
}

private struct WebPage: UIViewRepresentable {
    let view: WKWebView
    func makeUIView(context: Context) -> WKWebView { view }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

final class EpubModel: NSObject, ObservableObject, WKNavigationDelegate, UIScrollViewDelegate {
    @Published var web: WKWebView?
    @Published var chapters: [EpubChapter] = []
    @Published var index = 0
    @Published var total = 0.0
    @Published var problem: String?
    @Published var marks: [ReaderAnnotation] = []
    @Published var hits: [EpubHit] = []
    @Published var noting: EpubSelection?
    private var reveal: String?
    private var found: EpubHit?
    private var books: IosBooks?
    private var id = ""
    private var directory = ""
    private var progression = 0.0
    private var restoring = true
    private var textSize = UserDefaults.standard.object(forKey: "epubTextSize") as? Int ?? 120

    func open(books: IosBooks, id: String) {
        guard self.books == nil else { return }
        guard let path = books.filePath(id: id), let book = IosEpubKt.unpackEpub(path: path, id: id) else {
            problem = String(localized: "This book can't be opened")
            return
        }
        self.books = books
        self.id = id
        marks = books.annotations(documentId: id)
        directory = book.directory
        chapters = book.chapters
        let saved = books.epubPlace(id: id)
        let start = chapters.firstIndex { $0.href == saved?.href } ?? 0
        // A book is untrusted: nothing in it may reach the network.
        // WebKit's filters have no "|", so there is one rule per scheme.
        let rules = "[" + ["^https?:", "^wss?:", "^ftp:"].map { "{\"trigger\":{\"url-filter\":\"\($0)\"},\"action\":{\"type\":\"block\"}}" }.joined(separator: ",") + "]"
        WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "epub-offline", encodedContentRuleList: rules) { [weak self] list, _ in
            guard let self else { return }
            guard let list else { problem = String(localized: "This book can't be opened"); return }
            let configuration = WKWebViewConfiguration()
            configuration.defaultWebpagePreferences.allowsContentJavaScript = false
            configuration.websiteDataStore = .nonPersistent()
            configuration.userContentController.add(list)
            let view = MarkingWebView(frame: .zero, configuration: configuration)
            view.onMark = { [weak self] in self?.mark($0) }
            view.navigationDelegate = self
            view.scrollView.delegate = self
            web = view
            show(start, at: saved?.progression ?? 0)
        }
    }

    func show(_ chapter: Int, at place: Double) {
        guard chapters.indices.contains(chapter), let web else { return }
        index = chapter
        progression = min(max(place, 0), 1)
        restoring = true
        updateTotal()
        web.loadFileURL(URL(fileURLWithPath: chapters[chapter].file), allowingReadAccessTo: URL(fileURLWithPath: directory))
    }

    /// Chapters weigh as much as their files, so the slider moves evenly through the text.
    private var weights: [Double] { chapters.map { max(Double($0.size), 1) } }

    private func updateTotal() {
        let all = weights
        total = (all.prefix(index).reduce(0, +) + progression * all[index]) / all.reduce(0, +)
    }

    func jump(to value: Double) {
        let all = weights
        var before = value * all.reduce(0, +)
        var chapter = 0
        while chapter < all.count - 1, before >= all[chapter] { before -= all[chapter]; chapter += 1 }
        let place = before / all[chapter]
        if chapter == index { progression = min(max(place, 0), 1); updateTotal(); scrollToPlace(); save() }
        else { show(chapter, at: place) }
    }

    func resizeText(by step: Int) {
        textSize = min(max(textSize + step, 80), 220)
        UserDefaults.standard.set(textSize, forKey: "epubTextSize")
        applyStyle()
    }

    private func applyStyle() {
        let script = """
        var s = document.getElementById('folio-style') || document.head.appendChild(document.createElement('style'));
        s.id = 'folio-style';
        s.textContent = 'html { -webkit-text-size-adjust: \(textSize)% } body { margin: 24px auto !important; padding: 0 24px !important; max-width: 42em; line-height: 1.5; overflow-wrap: break-word } img, svg { max-width: 100% !important; height: auto }';
        var m = document.querySelector('meta[name=viewport]') || document.head.appendChild(document.createElement('meta'));
        m.name = 'viewport'; m.content = 'width=device-width, initial-scale=1';
        """
        web?.evaluateJavaScript(script) { [weak self] _, _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { self?.scrollToPlace(); self?.paint(); self?.restoring = false }
        }
    }

    private var scrollRange: CGFloat {
        guard let scroll = web?.scrollView else { return 0 }
        return scroll.contentSize.height + scroll.adjustedContentInset.top + scroll.adjustedContentInset.bottom - scroll.bounds.height
    }

    private func scrollToPlace() {
        guard let scroll = web?.scrollView else { return }
        scroll.setContentOffset(CGPoint(x: 0, y: max(scrollRange, 0) * progression - scroll.adjustedContentInset.top), animated: false)
    }

    private func save() {
        books?.epubProgress(id: id, href: chapters[index].href, progression: progression, total: total)
    }

    private var href: String { chapters[index].href }

    private func paint() {
        var painted: [[String: Any]] = marks.compactMap { mark in
            guard !mark.quote.isEmpty, let anchor = EpubAnchor(mark.anchor), anchor.href == href else { return nil }
            return ["id": mark.id, "quote": mark.quote, "before": anchor.before,
                    "color": String(format: "#%06X", UInt32(bitPattern: mark.color) & 0xffffff), "underline": mark.kind == .underline]
        }
        if let found, found.chapter == index {
            painted.append(["id": "search", "quote": found.quote, "before": found.before, "color": "#7FB8FF", "underline": false])
        }
        web?.evaluateJavaScript(EpubScripts.paint(painted, reveal: reveal))
        reveal = nil
    }

    private func refresh() {
        marks = books?.annotations(documentId: id) ?? []
        paint()
    }

    private func mark(_ kind: String) {
        web?.evaluateJavaScript(EpubScripts.selection) { [weak self] result, _ in
            guard let self, let text = result as? String,
                  let parts = try? JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String], parts.count == 3,
                  !parts[0].trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
            let selection = EpubSelection(quote: parts[0], before: parts[1], after: parts[2])
            if kind == "note" { noting = selection } else { add(selection, underline: kind == "underline", note: "") }
        }
    }

    private func add(_ selection: EpubSelection, underline: Bool, note: String) {
        books?.epubMark(documentId: id, anchor: EpubAnchor.json(href: href, progression: progression, total: total, selection: selection),
                        quote: selection.quote, note: note, underline: underline)
        refresh()
    }

    func saveNote(_ note: String) {
        if let noting { add(noting, underline: false, note: note) }
        noting = nil
    }

    func setNote(_ mark: ReaderAnnotation, _ note: String) { books?.setNote(id: mark.id, documentId: id, note: note); refresh() }
    func remove(_ mark: ReaderAnnotation) { books?.removeAnnotation(id: mark.id); refresh() }

    /// The bookmark at this place, if there is one.
    var bookmark: ReaderAnnotation? {
        marks.first { mark in
            guard mark.kind == .bookmark, chapters.indices.contains(index), let anchor = EpubAnchor(mark.anchor) else { return false }
            return anchor.href == href && abs(anchor.progression - progression) < 0.02
        }
    }

    func toggleBookmark() {
        guard chapters.indices.contains(index) else { return }
        if let bookmark { remove(bookmark); return }
        books?.epubBookmark(documentId: id, anchor: EpubAnchor.json(href: href, progression: progression, total: total, selection: nil),
                            label: "\(chapters[index].title) · \(Int((total * 100).rounded()))%")
        refresh()
    }

    func open(_ mark: ReaderAnnotation) {
        guard let anchor = EpubAnchor(mark.anchor), let chapter = chapters.firstIndex(where: { $0.href == anchor.href }) else { return }
        reveal = mark.quote.isEmpty ? nil : mark.id
        show(chapter, at: anchor.progression)
    }

    func open(_ hit: EpubHit) {
        found = hit
        reveal = "search"
        show(hit.chapter, at: hit.progression)
    }

    func search(_ query: String) {
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines)
        hits = []
        guard needle.count > 1 else { return }
        for (number, chapter) in chapters.enumerated() {
            guard let html = try? String(contentsOfFile: chapter.file, encoding: .utf8) else { continue }
            let text = EpubTextKt.epubParagraphs(html: html).joined(separator: " ")
            var from = text.startIndex
            while hits.count < 200, let range = text.range(of: needle, options: [.caseInsensitive, .diacriticInsensitive], range: from..<text.endIndex) {
                let start = text.index(range.lowerBound, offsetBy: -40, limitedBy: text.startIndex) ?? text.startIndex
                let end = text.index(range.upperBound, offsetBy: 40, limitedBy: text.endIndex) ?? text.endIndex
                hits.append(EpubHit(id: hits.count, chapter: number,
                                    progression: Double(text.distance(from: text.startIndex, to: range.lowerBound)) / Double(max(text.count, 1)),
                                    before: String(text[start..<range.lowerBound]), quote: String(text[range]), after: String(text[range.upperBound..<end])))
                from = range.upperBound
            }
        }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { applyStyle() }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = action.request.url, url.isFileURL else { decisionHandler(.cancel); return }
        // A link to another chapter goes through the chapter list, so the place stays known.
        if action.navigationType == .linkActivated, url.path != web?.url?.path {
            if let chapter = chapters.firstIndex(where: { URL(fileURLWithPath: $0.file).standardizedFileURL == url.standardizedFileURL }) {
                show(chapter, at: 0)
            }
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }

    func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) { if !decelerate { scrolled(scrollView) } }
    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) { scrolled(scrollView) }

    private func scrolled(_ scroll: UIScrollView) {
        guard !restoring else { return }
        let range = scrollRange
        progression = range > 1 ? min(max((scroll.contentOffset.y + scroll.adjustedContentInset.top) / range, 0), 1) : 1
        updateTotal()
        save()
    }
}
