import SwiftUI
import PDFKit
import Shared

/// A PDF book on PDFKit with native page controls and search. It reopens on the page it was left on.
struct BookScreen: View {
    @ObservedObject var library: LibraryModel
    let bookId: String
    @StateObject private var model = BookModel()
    @State private var query = ""
    @State private var hits: [ReaderHit] = []
    @State private var showingContents = false
    @State private var display = PdfDisplay()
    @State private var showingDisplay = false
    @State private var beside: Beside?
    @State private var choosingColour = false
    @State private var goingTo = false
    @State private var pageDraft = ""
    private var books: IosBooks { library.core.books }
    @State private var laser = false
    @State private var cropping = false
    @State private var savedCrop = ""
    @Environment(\.colorScheme) private var scheme

    @AppStorage("reader-toolbar-hidden") private var hiddenTools = ""
    private func hidden(_ tool: String) -> Bool { hiddenTools.split(separator: ",").contains(Substring(tool)) }
    @AppStorage("reader-toolbar-order") private var toolOrder = ""
    @State private var customizing = false

    /// The bar tools that can be hidden and reordered, as Android's Customize toolbar offers them.
    private static let barTools: [ToolChoice] = [
        ToolChoice(id: "share", title: "Share with marks", symbol: "square.and.arrow.up"),
        ToolChoice(id: "highlight", title: "Highlight", symbol: "highlighter"),
        ToolChoice(id: "underline", title: "Underline", symbol: "underline"),
        ToolChoice(id: "bookmark", title: "Bookmark", symbol: "bookmark"),
    ]

    @ViewBuilder
    private func barTool(_ id: String) -> some View {
        switch id {
        case "share": Button("Share with marks", systemImage: "square.and.arrow.up") { model.share() }
        case "highlight":
            Menu("Highlight", systemImage: "highlighter") {
                ForEach(MarkColor.all) { item in
                    Button { markColor = Int(item.value); model.mark(underline: false, color: item.value) } label: { item.label }
                }
                Button("Custom colour", systemImage: "paintpalette") { choosingColour = true }
                Button("Highlight with a note", systemImage: "note.text.badge.plus") { model.mark(underline: false, color: Int32(markColor), noting: true) }
            } primaryAction: { model.mark(underline: false, color: Int32(markColor)) }
        case "underline":
            Menu("Underline", systemImage: "underline") {
                Button("Solid") { model.mark(underline: true, color: Int32(markColor)) }
                Button("Dashed") { model.mark(underline: true, color: Int32(markColor), style: "dashed") }
                Button("Wavy") { model.mark(underline: true, color: Int32(markColor), style: "wavy") }
            } primaryAction: { model.mark(underline: true, color: Int32(markColor)) }
        case "bookmark": Button("Bookmark", systemImage: model.bookmarked ? "bookmark.fill" : "bookmark") { model.toggleBookmark() }
        default: EmptyView()
        }
    }

    private var shownDisplay: PdfDisplay {
        var shown = display
        shown.crop = savedCrop
        return shown
    }

    private func crop(_ box: CGRect?) {
        cropping = false
        guard let box, let view = model.reader.nativeView as? PDFView,
              let page = view.page(for: CGPoint(x: box.midX, y: box.midY), nearest: true) else { return }
        let whole = PageBoxes.original(page)
        let part = view.convert(box, to: page).intersection(whole)
        guard !part.isNull, part.width > 20, part.height > 20 else { return }
        savedCrop = "\((part.minX - whole.minX) / whole.width),\((part.minY - whole.minY) / whole.height),\(part.width / whole.width),\(part.height / whole.height)"
        UserDefaults.standard.set(savedCrop, forKey: "pdfCrop-" + bookId)
    }

    private func exportAdjusted() {
        guard let marked = model.reader.annotatedCopy(title: books.documents.first { $0.id == bookId }?.title ?? "Book") else { return }
        let display = shownDisplay, dark = scheme == .dark
        DispatchQueue.global(qos: .userInitiated).async {
            let url = adjustedPdf(marked, display: display, dark: dark)
            DispatchQueue.main.async { if let url { shareFiles([url]) } }
        }
    }
    @State private var recognized: ReadWriting?
    @AppStorage("reader-footer") private var footer = true
    @AppStorage("reader-hide-bar") private var hideBar = false
    @AppStorage("mark-color") private var markColor = Int(MarkColor.all[0].value)

    var body: some View {
        SplitReader(library: library, bookId: bookId, beside: $beside, addNote: model.addNote, notes: model.annotations,
                    openNote: { model.reader.goTo(page: $0.page) }) {
            PdfDisplayView(pdf: model.reader.nativeView as! UIView, display: shownDisplay, pageCount: model.count)
                .overlay { if laser { LaserLayer() } }
                .overlay { if cropping { CropLayer(done: crop) } }
                .safeAreaInset(edge: .top, spacing: 0) {
                    if model.writing { PenBar(reader: true) { _ in model.reader.clearInk() } }
                }
        }
            .ignoresSafeArea(edges: .bottom)
            .navigationTitle(books.documents.first { $0.id == bookId }?.title ?? "")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "Search in book")
            .onChange(of: query) { _, value in hits = value.count >= 2 ? model.reader.search(query: value) : [] }
            .searchSuggestions {
                ForEach(Array(hits.prefix(50).enumerated()), id: \.offset) { _, hit in
                    Button { model.reader.goTo(page: hit.page) } label: {
                        VStack(alignment: .leading) {
                            Text(hit.snippet).lineLimit(1)
                            Text("Page \(hit.page + 1)").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if laser { LaserButton(on: true, start: {}, stop: { laser = false }) }
                    Button("Write", systemImage: model.writing ? "pencil.tip.crop.circle.fill" : "pencil.tip.crop.circle") { model.toggleWriting() }
                    ForEach(ToolOrder.ordered(Self.barTools.map(\.id), saved: toolOrder).filter { !hidden($0) }, id: \.self) { barTool($0) }
                    Button("Contents", systemImage: "list.bullet") { showingContents = true }
                    Button("Display", systemImage: "circle.lefthalf.filled") { showingDisplay = true }
                        .popover(isPresented: $showingDisplay) { PdfDisplayPanel(display: $display, crop: { display.crop = ""; savedCrop = ""; cropping = true }, export: exportAdjusted).presentationBackground(Color(.systemGroupedBackground)) }
                        .onChange(of: display) { _, value in if value.fit == "normal" && value.contrast == 0 && value.brightness == 0 && value.theme == "auto" && value.layout == "scroll" { savedCrop = "" } }
                    ReaderExtrasMenu(laser: $laser) {
                        guard let picture = model.reader.pagePicture() else { return }
                        Handwriting.recognize(picture) { recognized = ReadWriting(text: $0, problem: $1) }
                    } extra: {
                        SplitMenu(library: library, bookId: bookId, beside: $beside) { String(localized: "PDF page \(Int(model.page) + 1)") }
                        Button("Go to page", systemImage: "arrow.right.to.line") { pageDraft = ""; goingTo = true }
                        Button("Export notes", systemImage: "square.and.arrow.up.on.square") { shareNotes(books, bookId) }
                        ForEach(ToolOrder.ordered(Self.barTools.map(\.id), saved: toolOrder).filter(hidden), id: \.self) { barTool($0) }
                        Button("Customize toolbar", systemImage: "slider.horizontal.3") { customizing = true }
                    }
                    Button("Previous page", systemImage: "chevron.left") { model.reader.goTo(page: model.page - 1) }.disabled(model.page == 0)
                    Button { pageDraft = ""; goingTo = true } label: { Text("\(model.page + 1) of \(model.count)").monospacedDigit() }
                        .accessibilityHint("Go to page")
                    Button("Next page", systemImage: "chevron.right") { model.reader.goTo(page: model.page + 1) }.disabled(model.page >= model.count - 1)
                }
            }
            .sheet(isPresented: $showingContents) { ContentsSheet(model: model) }
            .sheet(isPresented: $choosingColour, onDismiss: { model.mark(underline: false, color: Int32(truncatingIfNeeded: markColor)) }) { MarkColorSheet(color: $markColor) }
            .sheet(item: $model.editing) { MarkEditor(mark: $0, save: model.edit, remove: model.remove) }
            .tint(Color.sage)
            .alert("Go to page", isPresented: $goingTo) {
                TextField("1–\(Int(model.count))", text: $pageDraft).keyboardType(.numberPad)
                Button("Cancel", role: .cancel) {}
                Button("Go") { if let page = Int32(pageDraft) { model.reader.goTo(page: min(max(page, 1), model.count) - 1) } }
            }
            .tint(Color.primary) // The alert is glass over the page.
            .sheet(isPresented: $customizing) {
                ToolbarCustomizer(title: "Customize toolbar", tools: Self.barTools, order: $toolOrder, hidden: $hiddenTools)
            }
            .sheet(item: $recognized) { RecognizedSheet(found: $0) }
            .toolbar(hideBar && model.writing ? .hidden : .visible, for: .navigationBar)
            .overlay(alignment: .topTrailing) {
                if hideBar && model.writing {
                    Button("Stop writing", systemImage: "pencil.slash") { model.toggleWriting() }
                        .labelStyle(.iconOnly).buttonStyle(.borderedProminent).padding()
                }
            }
            .overlay {
                if books.filePath(id: bookId) == nil {
                    ContentUnavailableView("File not on this iPad", systemImage: "book.closed",
                                           description: Text("Import the same file again to read this book with its bookmarks and marks."))
                        .background(.background)
                }
            }
            .safeAreaInset(edge: .bottom) {
                if footer && !model.writing {
                    VStack(spacing: 2) {
                        if model.count > 1 {
                            HStack {
                                Slider(value: Binding(get: { Double(model.page) }, set: { model.reader.goTo(page: Int32($0.rounded())) }),
                                       in: 0...Double(model.count - 1))
                                Text("\(model.page + 1) / \(model.count)").monospacedDigit()
                            }
                        }
                        ReaderStatus(chapter: model.chapter)
                    }
                    .font(.footnote).foregroundStyle(.secondary)
                    .padding(.horizontal).padding(.vertical, 6).background(.bar)
                }
            }
            .onChange(of: savedCrop) { _, value in if value.isEmpty { UserDefaults.standard.removeObject(forKey: "pdfCrop-" + bookId) } }
            .onAppear { savedCrop = UserDefaults.standard.string(forKey: "pdfCrop-" + bookId) ?? "" }
            .onAppear { model.open(books: books, id: bookId) }
    }
}

fileprivate final class BookModel: NSObject, ObservableObject, ReaderListener {
    let reader = PdfKitReader()
    @Published var page: Int32 = 0
    @Published var count: Int32 = 0
    @Published var annotations: [ReaderAnnotation] = []
    @Published var writing = false
    /// The mark whose colour and note are being changed.
    @Published var editing: ReaderAnnotation?
    private var books: IosBooks?
    private var id = ""

    func open(books: IosBooks, id: String) {
        guard self.books == nil, let path = books.filePath(id: id) else { return }
        let saved = books.savedPage(id: id)
        reader.keepInk(books: books, id: id)
        guard reader.open(path: path) else { return }
        reader.listener = self
        reader.onMark = { [weak self] id in self?.editing = self?.annotations.first { $0.id == id } }
        self.books = books
        self.id = id
        count = reader.pageCount()
        refresh()
        // PDFKit can only jump once the view has been laid out.
        DispatchQueue.main.async { self.reader.goTo(page: saved) }
    }

    /// The last chapter that starts at or before the page being read.
    var chapter: String { reader.chapters().last { $0.page <= page }?.title ?? "" }

    var bookmarked: Bool { annotations.contains { $0.kind == .bookmark && $0.page == page } }

    private func refresh() {
        guard let books else { return }
        annotations = books.annotations(documentId: id)
        reader.show(marks: annotations.filter { $0.kind == .highlight || $0.kind == .underline }.map {
            ($0.id, $0.page, books.rects(annotation: $0), $0.color, $0.kind == .underline, books.underlineStyle(annotation: $0))
        })
    }

    func toggleWriting() {
        writing.toggle()
        reader.writing = writing
    }

    func share() {
        AppAnalytics.shared.event(name: "book_exported", key: "format", value: "pdf")
        let title = books?.documents.first { $0.id == id }?.title ?? "Book"
        if let url = reader.annotatedCopy(title: title) { shareFiles([url]) }
    }

    var handwritten: [Int32] { books?.inkPages(documentId: id).map { $0.int32Value } ?? [] }

    func rename(_ bookmark: ReaderAnnotation, _ title: String) {
        books?.renameBookmark(id: bookmark.id, documentId: id, title: title)
        refresh()
    }

    func toggleBookmark() {
        books?.toggleBookmark(documentId: id, page: page, label: "Page \(page + 1)")
        refresh()
    }

    func edit(_ mark: ReaderAnnotation, color: Int32, note: String) {
        books?.setMarkColor(id: mark.id, documentId: id, color: color)
        books?.setNote(id: mark.id, documentId: id, note: note)
        refresh()
    }

    func addNote(_ text: String) {
        books?.addNote(documentId: id, anchor: "{\"page\":\(page)}", note: text)
        refresh()
    }

    /// Marks the selected text; [noting] then asks for a note on it.
    func mark(underline: Bool, color: Int32, style: String = "solid", noting: Bool = false) {
        let before = Set(annotations.map(\.id))
        for part in reader.selectedText() {
            books?.mark(documentId: id, page: part.page, rects: part.rects, quote: part.quote, underline: underline, color: color, style: style)
        }
        reader.clearSelection()
        refresh()
        if noting { editing = annotations.first { !before.contains($0.id) } }
    }

    func remove(_ annotation: ReaderAnnotation) {
        books?.removeAnnotation(id: annotation.id)
        refresh()
    }

    func pageChanged(page: Int32, pageCount: Int32) {
        self.page = page
        count = pageCount
        books?.progress(id: id, page: page, pageCount: pageCount)
    }
}

/// The book's chapters, bookmarks and marked text.
private struct ContentsSheet: View {
    @ObservedObject var model: BookModel
    @State private var tab = 0
    @State private var renaming: ReaderAnnotation?
    @State private var editing: ReaderAnnotation?
    @State private var filter = 0
    @State private var reversed = false
    @State private var title = ""
    @State private var query = ""
    @State private var opened: Set<Int> = []
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let chapters = model.reader.chapters()
        let parents = Set(zip(chapters, chapters.dropFirst()).filter { $1.depth > $0.depth }.map(\.0.id))
        NavigationStack {
            List {
                switch tab {
                case 0: contents(chapters, parents)
                case 3:
                    let pages = ordered(model.handwritten.filter { matches(String($0 + 1)) })
                    ForEach(pages, id: \.self) { page in row(String(localized: "Page \(page + 1)"), page: page) }
                    if pages.isEmpty { empty("No handwritten pages yet") }
                default: annotations
                }
            }
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Filter")
            .safeAreaInset(edge: .top) {
                Picker("Show", selection: $tab) { Text("Contents").tag(0); Text("Bookmarks").tag(1); Text("Marks").tag(2); Text("Handwriting").tag(3) }
                    .pickerStyle(.segmented).padding(.horizontal)
            }
            .sheet(item: $editing) { mark in MarkEditor(mark: mark, save: model.edit, remove: model.remove) }
            .alert("Rename bookmark", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
                TextField("Bookmark name", text: $title)
                Button("Cancel", role: .cancel) {}
                Button("Save") { if let renaming { model.rename(renaming, title) } }
            }
            .navigationTitle("Contents")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItemGroup(placement: .topBarLeading) {
                    Button("Reverse order", systemImage: "arrow.up.arrow.down") { reversed.toggle() }
                    if tab == 0 && !parents.isEmpty {
                        let all = opened.isSuperset(of: parents)
                        Button(all ? "Collapse all sections" : "Expand all sections", systemImage: all ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right") {
                            withAnimation { opened = all ? [] : parents }
                        }
                    }
                }
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
        }
    }

    @ViewBuilder
    private func contents(_ chapters: [Chapter], _ parents: Set<Int>) -> some View {
        if chapters.isEmpty {
            // Without a table of contents every page is listed.
            let pages = ordered((0..<model.count).filter { matches(String($0 + 1)) })
            ForEach(pages, id: \.self) { page in row(String(localized: "Page \(page + 1)"), page: page) }
            if pages.isEmpty { empty("No matches") }
        } else {
            let current = chapters.last { $0.page <= model.page }?.id
            let shown = query.isEmpty ? visible(chapters) : ordered(chapters.filter { matches($0.title) })
            ForEach(shown) { chapter in
                HStack(spacing: 4) {
                    if query.isEmpty {
                        Button { withAnimation { if opened.remove(chapter.id) == nil { opened.insert(chapter.id) } } } label: {
                            Image(systemName: "chevron.right").rotationEffect(.degrees(opened.contains(chapter.id) ? 90 : 0)).frame(width: 32, height: 32)
                        }
                        .accessibilityLabel(opened.contains(chapter.id) ? "Collapse" : "Expand")
                        .opacity(parents.contains(chapter.id) ? 1 : 0).disabled(!parents.contains(chapter.id))
                    }
                    row(chapter.title, page: chapter.page).fontWeight(chapter.id == current ? .semibold : .regular)
                }
                .buttonStyle(.borderless)
                .padding(.leading, query.isEmpty ? CGFloat(min(chapter.depth, 6)) * 16 : 0)
            }
            if shown.isEmpty { empty("No matches") }
        }
    }

    /// The chapters whose sections are open; reversed, each section still comes before its own chapters.
    private func visible(_ chapters: [Chapter]) -> [Chapter] {
        func walk(_ range: Range<Int>, _ depth: Int) -> [Chapter] {
            let heads = range.filter { chapters[$0].depth == depth }
            let groups = heads.enumerated().map { index, head -> [Chapter] in
                let end = index + 1 < heads.count ? heads[index + 1] : range.upperBound
                return [chapters[head]] + (opened.contains(chapters[head].id) ? walk(head + 1..<end, depth + 1) : [])
            }
            return ordered(groups).flatMap { $0 }
        }
        return walk(0..<chapters.count, 0)
    }

    @ViewBuilder
    private var annotations: some View {
        let items = ordered(model.annotations.filter {
            guard matches($0.quote) || matches($0.note) else { return false }
            if tab == 1 { return $0.kind == .bookmark }
            guard $0.kind != .bookmark && $0.kind != .ink else { return false }
            return filter == 0 || filter == 1 && $0.kind == .highlight || filter == 2 && $0.kind == .underline || filter == 3 && !$0.note.isEmpty
        }.sorted { $0.page < $1.page })
        if tab == 2 {
            Picker("Filter", selection: $filter) { Text("All").tag(0); Text("Highlight").tag(1); Text("Underline").tag(2); Text("Notes").tag(3) }
                .pickerStyle(.segmented)
        }
        ForEach(items, id: \.id) { item in
            VStack(alignment: .leading, spacing: 2) {
                row(item.quote.isEmpty ? item.note : item.quote, page: item.page, color: tab == 2 && item.kind != .note ? MarkColor.color(item.color) : nil)
                if tab == 2 && !item.note.isEmpty && !item.quote.isEmpty { Text(item.note).font(.footnote).foregroundStyle(.secondary) }
            }
            .contextMenu { if tab == 2 { Button("Edit mark", systemImage: "pencil") { editing = item } } }
            .swipeActions {
                Button("Delete", role: .destructive) { model.remove(item) }
                if tab == 1 { Button("Rename") { renaming = item; title = item.quote } }
                else { Button("Edit mark") { editing = item } }
            }
        }
        if items.isEmpty { empty(tab == 1 ? "No bookmarks yet" : "No marked text yet") }
    }

    private func empty(_ text: LocalizedStringKey) -> some View { Text(query.isEmpty ? text : "No matches").foregroundStyle(.secondary) }

    private func matches(_ text: String) -> Bool { query.isEmpty || text.localizedStandardContains(query) }

    private func ordered<T>(_ items: [T]) -> [T] { reversed ? items.reversed() : items }

    private func row(_ title: String, page: Int32, color: UIColor? = nil) -> some View {
        Button { model.reader.goTo(page: page); dismiss() } label: {
            HStack {
                if let color { Circle().fill(Color(color)).frame(width: 12, height: 12) }
                Text(title).foregroundStyle(Color.primary).lineLimit(3)
                Spacer()
                Text("\(page + 1)").foregroundStyle(.secondary)
            }
        }
    }
}

/// Android's mark colours, so a mark keeps its swatch on both.
struct MarkColor: Identifiable {
    let name: LocalizedStringKey
    let value: Int32
    var id: Int32 { value }

    init(_ name: LocalizedStringKey, _ rgb: UInt32) {
        self.name = name
        value = Int32(bitPattern: 0xFF00_0000 | rgb)
    }

    var color: UIColor { Self.color(value) }

    static func color(_ value: Int32) -> UIColor {
        let rgb = UInt32(bitPattern: value)
        return UIColor(red: CGFloat((rgb >> 16) & 255) / 255, green: CGFloat((rgb >> 8) & 255) / 255, blue: CGFloat(rgb & 255) / 255, alpha: 1)
    }

    var label: some View {
        Label { Text(name) } icon: { Image(uiImage: UIImage(systemName: "circle.fill")!.withTintColor(color, renderingMode: .alwaysOriginal)) }
    }

    static let all = [
        MarkColor("Yellow", 0xFFD85A), MarkColor("Orange", 0xFFB870), MarkColor("Coral", 0xFF9C94), MarkColor("Pink", 0xF0A6BD),
        MarkColor("Purple", 0xC9AEF2), MarkColor("Blue", 0x8FC7F4), MarkColor("Cyan", 0x86DDE6), MarkColor("Green", 0x93D9AF),
        MarkColor("Lime", 0xD5E88A), MarkColor("Sand", 0xE8D5A3), MarkColor("Gray", 0xC9CED6),
    ]
}

/// A mark's colour and note; also the way to delete it.
struct MarkEditor: View {
    let mark: ReaderAnnotation
    let save: (ReaderAnnotation, Int32, String) -> Void
    let remove: (ReaderAnnotation) -> Void
    @State private var color: Int32
    @State private var note: String
    @Environment(\.dismiss) private var dismiss

    init(mark: ReaderAnnotation, save: @escaping (ReaderAnnotation, Int32, String) -> Void, remove: @escaping (ReaderAnnotation) -> Void) {
        self.mark = mark
        self.save = save
        self.remove = remove
        _color = State(initialValue: mark.color)
        _note = State(initialValue: mark.note)
    }

    var body: some View {
        NavigationStack {
            Form {
                if !mark.quote.isEmpty { Section { Text(mark.quote).lineLimit(4).foregroundStyle(.secondary) } }
                if mark.kind != .note { Section("Colour") { MarkPalette(color: $color) } }
                TextField("Note", text: $note, axis: .vertical).lineLimit(3...8)
                Button("Delete", role: .destructive) { remove(mark); dismiss() }
            }
            .navigationTitle(mark.kind == .note ? "Note" : "Edit mark")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save") { save(mark, color, note); dismiss() } }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Color(.systemGroupedBackground))
    }
}

/// The mark colours and one of the person's own.
struct MarkPalette: View {
    @Binding var color: Int32

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 44))], spacing: 8) {
            ForEach(MarkColor.all) { item in
                Button { color = item.value } label: {
                    Circle().fill(Color(item.color)).frame(width: 32, height: 32)
                        .overlay { if item.value == color { Image(systemName: "checkmark").font(.footnote.bold()).foregroundStyle(.black) } }
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.name)
                .accessibilityAddTraits(item.value == color ? .isSelected : [])
            }
        }
        ColorPicker("Custom colour", selection: Binding(get: { Color(MarkColor.color(color)) }, set: { color = $0.argb }), supportsOpacity: false)
    }
}

/// The colour new highlights and underlines get.
private struct MarkColorSheet: View {
    @Binding var color: Int
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form { MarkPalette(color: Binding(get: { Int32(truncatingIfNeeded: color) }, set: { color = Int($0) })) }
                .navigationTitle("Colour")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .presentationDetents([.medium])
        .presentationBackground(Color(.systemGroupedBackground))
    }
}

extension ReaderAnnotation: @retroactive Identifiable {}

/// The chapter being read, the time and the battery.
private struct ReaderStatus: View {
    let chapter: String

    var body: some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            HStack(spacing: 12) {
                Text(context.date, style: .time)
                if UIDevice.current.batteryLevel >= 0 { Label("\(Int(UIDevice.current.batteryLevel * 100))%", systemImage: "battery.75percent") }
                Spacer()
                Text(chapter).lineLimit(1)
            }
        }
        .onAppear { UIDevice.current.isBatteryMonitoringEnabled = true }
    }
}

private struct RecognizedSheet: View {
    let found: ReadWriting
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                if let problem = found.problem { ContentUnavailableView("Could not read the page", systemImage: "exclamationmark.triangle", description: Text(problem)) }
                else if found.text.isEmpty { ContentUnavailableView("No text found", systemImage: "text.viewfinder") }
                else { ScrollView { Text(found.text).textSelection(.enabled).frame(maxWidth: .infinity, alignment: .leading).padding() } }
            }
            .navigationTitle("Recognized text")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Copy") { UIPasteboard.general.string = found.text; dismiss() }.disabled(found.text.isEmpty) }
            }
        }
    }
}
