import SwiftUI
import WebKit
import Shared

/// An EPUB, chapter by chapter in a web view that runs none of the book's scripts and loads nothing from the network.
struct EpubScreen: View {
    @ObservedObject var library: LibraryModel
    let bookId: String
    /// Beside another book: it keeps a place of its own and offers no second split.
    var second = false
    @StateObject private var model = EpubModel()
    @State private var beside: Beside?
    @State private var showingDisplay = false
    private var books: IosBooks { library.core.books }
    @State private var showingContents = false
    @State private var note = ""

    var body: some View {
        if second { screen } else {
            SplitReader(library: library, bookId: bookId, beside: $beside, addNote: model.addNote, notes: model.marks, openNote: model.open) { screen }
        }
    }

    private var screen: some View {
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
        .modifier(ScreenBar(title: books.documents.first { $0.id == bookId }?.title ?? "") {
            Button("Display", systemImage: "textformat.size") { showingDisplay = true }
                .popover(isPresented: $showingDisplay) { EpubDisplayPanel(display: $model.display).presentationBackground(Color(.systemGroupedBackground)) }
            Button("Bookmark", systemImage: model.bookmark == nil ? "bookmark" : "bookmark.fill") { model.toggleBookmark() }
            Button("Contents", systemImage: "list.bullet") { showingContents = true }
            Button("Previous chapter", systemImage: "chevron.left") { model.show(model.index - 1, at: 0) }.disabled(model.index == 0)
            Button("Next chapter", systemImage: "chevron.right") { model.show(model.index + 1, at: 0) }.disabled(model.index >= model.chapters.count - 1)
            if !second {
                Menu("More", systemImage: "ellipsis.circle") { MenuInk {
                    SplitMenu(library: library, bookId: bookId, beside: $beside) { "EPUB · \(Int((model.total * 100).rounded()))%" }
                    Button("Export notes", systemImage: "square.and.arrow.up.on.square") { shareNotes(books, bookId) }
                } }
            }
        })
        .sheet(isPresented: $showingContents) { EpubPanel(model: model) { showingContents = false } }
        .sheet(item: $model.editing) { MarkEditor(mark: $0, save: model.edit, remove: model.remove) }
        .tint(Color.sage)
        .alert("Note", isPresented: Binding(get: { model.noting != nil }, set: { if !$0 { model.noting = nil } })) {
            TextField("Note", text: $note)
            Button("Save") { model.saveNote(note); note = "" }
            Button("Cancel", role: .cancel) { note = "" }
        } message: { Text(model.noting?.quote ?? "") }
        .tint(Color.primary) // The alert is glass over the page.
        .overlay {
            if let problem = model.problem {
                ContentUnavailableView(problem, systemImage: "book.closed",
                                       description: Text("Import the same file again to read this book."))
                    .background(.background)
            }
        }
        .onAppear { model.open(books: books, id: bookId, second: second) }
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
    /// The mark whose colour and note are being changed.
    @Published var editing: ReaderAnnotation?
    @Published var display = EpubDisplay() { didSet { if display != oldValue { display.save(); applyStyle() } } }
    private var second = false
    private var reveal: String?
    private var found: EpubHit?
    private var books: IosBooks?
    private var id = ""
    private var directory = ""
    private var progression = 0.0
    private var restoring = true

    func open(books: IosBooks, id: String, second: Bool) {
        guard self.books == nil else { return }
        guard let path = books.filePath(id: id), let book = IosEpubKt.unpackEpub(path: path, id: id) else {
            problem = String(localized: "This book can't be opened")
            return
        }
        self.books = books
        self.id = id
        self.second = second
        marks = books.annotations(documentId: id)
        directory = book.directory
        chapters = book.chapters
        let saved = books.epubPlace(id: id)
        let own = second ? UserDefaults.standard.array(forKey: "split-place." + id) : nil
        let href = own?.first as? String ?? saved?.href
        let place = own?.last as? Double ?? saved?.progression ?? 0
        let start = chapters.firstIndex { $0.href == href } ?? 0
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
            view.onTap = { [weak self] in self?.tapped($0) }
            view.scrollView.delegate = self
            web = view
            show(start, at: place)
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

    private func applyStyle() {
        guard let web else { return }
        restoring = true
        let css = display.css.replacingOccurrences(of: "\n", with: " ")
        web.backgroundColor = display.paper
        web.scrollView.backgroundColor = display.paper
        web.underPageBackgroundColor = display.paper
        web.scrollView.isPagingEnabled = !display.scrolls
        web.scrollView.alwaysBounceHorizontal = !display.scrolls
        web.scrollView.alwaysBounceVertical = display.scrolls
        let script = """
        var s = document.getElementById('folio-style') || document.head.appendChild(document.createElement('style'));
        s.id = 'folio-style';
        s.textContent = '\(css)';
        var m = document.querySelector('meta[name=viewport]') || document.head.appendChild(document.createElement('meta'));
        m.name = 'viewport'; m.content = 'width=device-width, initial-scale=1';
        """
        web.evaluateJavaScript(script) { [weak self] _, _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { self?.scrollToPlace(); self?.paint(); self?.restoring = false }
        }
    }

    /// How far the chapter scrolls: down, or across when it is read page by page.
    private var scrollRange: CGFloat {
        guard let scroll = web?.scrollView else { return 0 }
        if !display.scrolls { return scroll.contentSize.width - scroll.bounds.width }
        return scroll.contentSize.height + scroll.adjustedContentInset.top + scroll.adjustedContentInset.bottom - scroll.bounds.height
    }

    private func scrollToPlace() {
        guard let scroll = web?.scrollView else { return }
        let offset = max(scrollRange, 0) * progression
        if display.scrolls { scroll.setContentOffset(CGPoint(x: 0, y: offset - scroll.adjustedContentInset.top), animated: false) }
        else {
            let page = max(scroll.bounds.width, 1)
            scroll.setContentOffset(CGPoint(x: (offset / page).rounded() * page, y: -scroll.adjustedContentInset.top), animated: false)
        }
    }

    /// A swipe past the last page of a chapter opens the next one, and before the first the one before.
    func scrollViewWillEndDragging(_ scrollView: UIScrollView, withVelocity velocity: CGPoint, targetContentOffset: UnsafeMutablePointer<CGPoint>) {
        guard !display.scrolls, !restoring else { return }
        if scrollView.contentOffset.x > scrollRange + 40, index < chapters.count - 1 { show(index + 1, at: 0) }
        else if scrollView.contentOffset.x < -40, index > 0 { show(index - 1, at: 1) }
    }

    private func save() {
        if second { UserDefaults.standard.set([href, progression], forKey: "split-place." + id); return }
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
                        quote: selection.quote, note: note, underline: underline,
                        color: Int32(truncatingIfNeeded: UserDefaults.standard.object(forKey: "mark-color") as? Int ?? Int(MarkColor.all[0].value)))
        refresh()
    }

    func saveNote(_ note: String) {
        if let noting { add(noting, underline: false, note: note) }
        noting = nil
    }

    func setNote(_ mark: ReaderAnnotation, _ note: String) { books?.setNote(id: mark.id, documentId: id, note: note); refresh() }
    func remove(_ mark: ReaderAnnotation) { books?.removeAnnotation(id: mark.id); refresh() }

    func edit(_ mark: ReaderAnnotation, _ color: Int32, _ note: String) {
        if color != mark.color { books?.setMarkColor(id: mark.id, documentId: id, color: color) }
        books?.setNote(id: mark.id, documentId: id, note: note)
        refresh()
    }
    func rename(_ bookmark: ReaderAnnotation, _ title: String) { books?.renameBookmark(id: bookmark.id, documentId: id, title: title); refresh() }

    /// A note on this place rather than on some words.
    func addNote(_ text: String) {
        guard chapters.indices.contains(index) else { return }
        books?.addNote(documentId: id, anchor: EpubAnchor.json(href: href, progression: progression, total: total, selection: nil), note: text)
        refresh()
    }

    /// A tap on marked words opens the mark.
    private func tapped(_ point: CGPoint) {
        web?.evaluateJavaScript("(function () { var e = document.elementFromPoint(\(point.x), \(point.y)), m = e && e.closest('[data-folio]'); return m && m.getAttribute('data-folio'); })()") { [weak self] result, _ in
            guard let self, let mark = result as? String else { return }
            editing = marks.first { $0.id == mark }
        }
    }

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
        let offset = display.scrolls ? scroll.contentOffset.y + scroll.adjustedContentInset.top : scroll.contentOffset.x
        progression = range > 1 ? min(max(offset / range, 0), 1) : 1
        updateTotal()
        save()
    }
}

/// How an EPUB looks, one choice for every book.
struct EpubDisplay: Equatable {
    var size = UserDefaults.standard.object(forKey: "epubTextSize") as? Int ?? 120
    /// Hundredths of the letters' height.
    var spacing = UserDefaults.standard.object(forKey: "epubLineHeight") as? Int ?? 150
    var theme = UserDefaults.standard.string(forKey: "epubTheme") ?? "Light"
    /// Chapters scroll down; off, they are read page by page.
    var scrolls = UserDefaults.standard.object(forKey: "epubScroll") as? Bool ?? true

    func save() {
        UserDefaults.standard.set(size, forKey: "epubTextSize")
        UserDefaults.standard.set(spacing, forKey: "epubLineHeight")
        UserDefaults.standard.set(theme, forKey: "epubTheme")
        UserDefaults.standard.set(scrolls, forKey: "epubScroll")
    }

    private var colors: (paper: String, ink: String) {
        switch theme {
        case "Dark": ("#000000", "#FEFEFE")
        case "Sepia": ("#FAF4E8", "#121212")
        default: ("#FFFFFF", "#121212")
        }
    }

    var paper: UIColor {
        switch theme {
        case "Dark": .black
        case "Sepia": UIColor(red: 0xFA / 255, green: 0xF4 / 255, blue: 0xE8 / 255, alpha: 1)
        default: .white
        }
    }

    var css: String {
        let layout = scrolls
            ? "body { margin: 24px auto !important; padding: 0 24px !important; max-width: 42em }"
            : """
              html { height: calc(100vh - 48px) !important; margin: 0 !important; padding: 24px 0 !important; box-sizing: content-box; column-width: calc(100vw - 48px); column-gap: 48px; column-fill: auto }
              body { margin: 0 !important; padding: 0 !important; width: auto !important; height: auto !important }
              html { padding-left: 24px !important; padding-right: 24px !important; width: calc(100vw - 48px) }
              img, svg { max-height: calc(100vh - 60px) !important }
              """
        // A book's own backgrounds would hide the theme.
        let recolour = theme == "Light" ? "" : "body, body *:not(img):not(svg):not([data-folio]) { background-color: transparent !important; color: inherit !important }"
        return """
        html { -webkit-text-size-adjust: \(size)%; background: \(colors.paper) !important; color: \(colors.ink) !important }
        body { background: transparent !important; color: \(colors.ink) !important; line-height: \(Double(spacing) / 100) !important; overflow-wrap: break-word }
        p, li, blockquote, div { line-height: inherit !important }
        \(layout)
        img, svg { max-width: 100% !important; height: auto }
        \(recolour)
        """
    }
}

private struct EpubDisplayPanel: View {
    @Binding var display: EpubDisplay

    var body: some View {
        Form {
            Stepper("Text size: \(display.size)%", value: $display.size, in: 70...220, step: 10)
            Stepper("Line spacing: \(display.spacing)%", value: $display.spacing, in: 120...220, step: 10)
            Picker("Page theme", selection: $display.theme) {
                Text("Light").tag("Light")
                Text("Sepia").tag("Sepia")
                Text("Dark").tag("Dark")
            }
            .pickerStyle(.segmented)
            Toggle("Continuous scroll", isOn: $display.scrolls)
        }
        .frame(minWidth: 360, minHeight: 280)
    }
}
