import QuickLook
import SwiftUI
import PencilKit
import PhotosUI
import UniformTypeIdentifiers
import Shared

/// A notebook's pages on PencilKit, with Folio's pen bar and tool rail.
struct NotebookScreen: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    /// Goes to another note, for links.
    var open: (String) -> Void = { _ in }
    /// Shares the notebook as "pdf" or "folio", or the page at an index as "png".
    var export: (_ format: String, _ page: Int) -> Void = { _, _ in }
    /// Opens on the page it was left on.
    @State private var index: Int
    @State private var choosingPaper = false

    init(library: LibraryModel, noteId: String, open: @escaping (String) -> Void = { _ in }, export: @escaping (_ format: String, _ page: Int) -> Void = { _, _ in }) {
        self.library = library
        self.noteId = noteId
        self.open = open
        self.export = export
        _index = State(initialValue: Int(library.core.lastPage(id: noteId)))
    }

    @State private var showingPages = false
    @State private var arranging = false
    @State private var photo: PhotosPickerItem?
    @State private var draft = ""
    @State private var mode = Mode.write
    @State private var stamping = false
    @State private var showingRecordings = false
    @State private var reading: ReadWriting?
    @StateObject private var recorder = NoteRecorder()
    @StateObject private var timer = NoteTimer()
    @StateObject private var beautify = Beautify()

    private enum Mode { case write, cover, study, laser, fill }

    /// The face of the text being edited; empty for one the app does not offer, which is then left as it is.
    private func face(of page: NotebookPage, _ id: String?) -> String {
        guard let id, let text = page.texts.first(where: { $0.id == id }) else { return "Sans" }
        guard let file = text.fontFiles.first else { return text.font }
        let name = ((file as NSString).lastPathComponent as NSString).deletingPathExtension
        return TextFace.hand.contains(name) || TextFace.own.contains(name) ? name : ""
    }
    @State private var queue: [DueCard] = []
    @AppStorage("drawing-scale") private var drawingScale = 1
    @AppStorage("note-tabs-shown") private var noteTabs = true

    private var today: Int32 { Int32((Date().timeIntervalSince1970 + Double(TimeZone.current.secondsFromGMT())) / 86400) }

    /// Turns to the page of the next card to ask.
    private func showCard() {
        guard let next = queue.first, let at = library.core.notebook(id: noteId)?.pages.firstIndex(where: { $0.id == next.pageId }) else { return }
        index = at
    }

    private func hidden(_ tool: String) -> Bool { hiddenTools.split(separator: ",").contains(Substring(tool)) }

    @ViewBuilder
    private func insertMenu(_ page: NotebookPage, run: @escaping (@escaping () -> Void) -> Void) -> some View {
        Menu("Insert", systemImage: "square.on.circle") { MenuInk {
            if UIImagePickerController.isSourceTypeAvailable(.camera) {
                Button("Take photo", systemImage: "camera") { run { takingPhoto = true } }
            }
            Button("Sticky note", systemImage: "note.text") { run { insert(page) { library.core.addSticky(noteId: noteId, pageId: page.id, text: "") } } }
            tableMenu(page, run: run)
            shapeMenu(page, run: run)
            Button("Code block", systemImage: "chevron.left.forwardslash.chevron.right") { run { draft = ""; sheet = .text(nil, code: true) } }
            Button("Date and time", systemImage: "calendar") { run { sheet = .date(nil) } }
            Section("Links and files") {
                Button("Link to a notebook", systemImage: "book.closed") { run { sheet = .linkNote } }
                Button("Link to a website", systemImage: "link") { run { draft = "https://"; linkingSite = true } }
                Button("File on the page", systemImage: "doc.badge.plus") { run { linksFile = true; pickingFile = true } }
                Button("Attach a file", systemImage: "paperclip") { run { linksFile = false; pickingFile = true } }
            }
        } }
    }

    private func tableMenu(_ page: NotebookPage, run: @escaping (@escaping () -> Void) -> Void) -> some View {
        Menu("Table", systemImage: "tablecells") {
            ForEach([(2, 2), (3, 3), (4, 3), (6, 4)], id: \.0) { rows, columns in
                Button("\(rows) × \(columns)") { run { insert(page) { library.core.addTable(noteId: noteId, pageId: page.id, rows: Int32(rows), columns: Int32(columns)) } } }
            }
        }
    }

    private func shapeMenu(_ page: NotebookPage, run: @escaping (@escaping () -> Void) -> Void) -> some View {
        Menu("Shape", systemImage: "triangle") {
            Picker("Drawing scale", selection: $drawingScale) {
                ForEach(DrawingScale.shared.scales.map(\.intValue), id: \.self) { Text(verbatim: "1:\($0)").tag($0) }
            }
            .pickerStyle(.menu)
            ForEach(ShapeKind.entries, id: \.name) { kind in
                Button(LocalizedStringKey(kind.label)) { run { insert(page) { library.core.addShape(noteId: noteId, pageId: page.id, kind: kind.name, scale: Int32(drawingScale)) } } }
            }
        }
    }

    /// Adds objects, brings them into view on an infinite canvas and leaves them chosen, ready to move.
    private func insert(_ page: NotebookPage, _ add: () -> Void) {
        let known = Set(objectFrames(page, size: CGSize(width: 1, height: 1)).map(\.id))
        add()
        guard let now = library.core.notebook(id: noteId)?.pages.first(where: { $0.id == page.id }) else { return }
        let added = objectFrames(now, size: CGSize(width: 1, height: 1)).filter { !known.contains($0.id) }
        if library.core.notebook(id: noteId)?.infiniteCanvas == true, let view = viewport.current {
            let box = added.map(\.frame).reduce(CGRect.null) { $0.union($1) }
            if !box.isNull {
                library.core.moveObjects(noteId: noteId, pageId: page.id, ids: added.map(\.id), dx: view.x - Float(box.midX), dy: view.y - Float(box.midY))
            }
        }
        chosen = Set(added.map(\.id))
        mode = .write
        arranging = true
    }

    /// Writes the draft over the object [id], or as a new text or code block.
    private func save(_ page: NotebookPage, _ id: String?, code: Bool, face: String) {
        if let id { library.core.setText(noteId: noteId, pageId: page.id, id: id, text: draft) }
        else if code { insert(page) { library.core.addCode(noteId: noteId, pageId: page.id, text: draft) } }
        else { insert(page) { _ = library.core.addText(noteId: noteId, pageId: page.id, text: draft) } }
        guard !code, !face.isEmpty, let text = id ?? chosen.first else { return }
        library.core.setTextFont(noteId: noteId, pageId: page.id, id: text, font: face, source: TextFace.source(face))
    }

    private func openCard(_ card: InkText) {
        let files = library.core.notebook(id: noteId)?.attachments ?? []
        switch card.kind {
        case "link-note":
            if library.core.allNotes().contains(where: { $0.id == card.target }) { open(card.target) } else { problem = "That notebook is no longer here" }
        case "link-web":
            guard let url = URL(string: card.target), ["http", "https"].contains(url.scheme?.lowercased()) else { problem = "Could not open that website"; return }
            UIApplication.shared.open(url)
        case "link-file":
            if let file = files.first(where: { $0.id == card.target }), let copy = attachmentCopy(file) { preview = copy } else { problem = "That file is no longer in the notebook" }
        case "audio":
            if let file = files.first(where: { $0.id == card.target }) { recorder.toggle(file.id, path: file.path) } else { problem = "That recording is no longer in the notebook" }
        default: break
        }
    }

    private func attach(_ url: URL, _ page: NotebookPage) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let type = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
        let id = library.core.addAttachment(noteId: noteId, source: url.path, name: url.lastPathComponent, mimeType: type)
        guard !id.isEmpty else { problem = "Could not add that file"; return }
        if linksFile { insert(page) { library.core.addCard(noteId: noteId, pageId: page.id, kind: "link-file", text: url.lastPathComponent, target: id) } }
        else { sheet = .attachments }
    }

    private func linkSite(_ page: NotebookPage) {
        guard let url = URL(string: draft.trimmingCharacters(in: .whitespaces)), ["http", "https"].contains(url.scheme?.lowercased()), let host = url.host() else {
            problem = "Write the whole address, starting with https://"; return
        }
        insert(page) { library.core.addCard(noteId: noteId, pageId: page.id, kind: "link-web", text: host, target: url.absoluteString) }
    }

    /// Share, as in Android's Share and export panel.
    private func shareMenu(_ page: Int) -> some View {
        Menu("Share", systemImage: "square.and.arrow.up") { MenuInk {
            Button("PDF of the notebook", systemImage: "doc.richtext") { export("pdf", page) }
            Button("Picture of this page", systemImage: "photo") { export("png", page) }
            Button("Folio file", systemImage: "archivebox") { export("folio", page) }
        } }
    }

    /// More: the tools that are not on the rail as a grid, as on Android, then the notebook's settings and actions.
    private func morePanel(_ page: NotebookPage, aspect: CGFloat, endless: Bool) -> some View {
        let spare = railOrder.filter { hidden($0) }
        return NavigationStack {
            Form {
                if !spare.isEmpty {
                    Section("Tools") {
                        LazyVGrid(columns: Array(repeating: GridItem(.fixed(72), spacing: 8), count: 4), spacing: 10) {
                            ForEach(spare, id: \.self) { id in
                                railTool(id, page, aspect: aspect, endless: endless, run: afterMore)
                            }
                        }
                        .labelStyle(ToolTileStyle())
                        .buttonStyle(.plain)
                        .padding(.vertical, 6)
                    }
                }
                Section("Page") {
                    if !endless {
                        Toggle("Scroll pages", systemImage: "arrow.up.and.down.text.horizontal", isOn: $pageScroll)
                        if pageScroll { Toggle("Page boundary line", systemImage: "rectangle.split.1x2", isOn: $boundary) }
                        else {
                            zoomMenu(run: afterMore)
                            Button("Zoom window", systemImage: "rectangle.bottomthird.inset.filled") { afterMore { arranging = false; mode = .write; zoomWindow = true } }
                        }
                    }
                    // The panel hangs from the toolbar: it closes before the toolbar changes sides.
                    Toggle("Toolbar on the right", systemImage: "sidebar.right",
                           isOn: Binding(get: { toolbarRight }, set: { right in afterMore { toolbarRight = right } }))
                    Toggle("Show recent note tabs", systemImage: "rectangle.on.rectangle", isOn: $noteTabs)
                    Button("Focus mode", systemImage: "arrow.up.left.and.arrow.down.right") { afterMore { focused = true } }
                }
                Section("Notebook") {
                    Button("Rename notebook", systemImage: "pencil") { afterMore { draft = library.core.notebook(id: noteId)?.title ?? ""; renaming = true } }
                    Button("Attachments", systemImage: "paperclip") { afterMore { sheet = .attachments } }
                    if !endless {
                        Button("Page from another notebook", systemImage: "doc.on.doc") { afterMore { sheet = .pageFromNotebook } }
                    }
                    Button(endless ? "Clear canvas" : "Clear page", systemImage: "eraser", role: .destructive) { afterMore { clearing = true } }
                    if !endless, (library.core.notebook(id: noteId)?.pages.count ?? 1) > 1 {
                        Button("Delete this page", systemImage: "trash", role: .destructive) { afterMore { deletingPage = true } }
                    }
                }
                Section("Writing") {
                    PenGesturesMenu()
                    Button("Handwriting to text", systemImage: "text.viewfinder") {
                        afterMore {
                            AppAnalytics.shared.event(name: "handwriting_converted", key: "", value: "")
                            Handwriting.read(library.core.strokes(noteId: noteId, pageId: page.id), aspect: aspect) { reading = ReadWriting(text: $0, problem: $1) }
                        }
                    }
                    Button("Beautify options", systemImage: "textformat.alt") { afterMore { choosingBeautify = true } }
                }
                Section {
                    Button("Customize toolbar", systemImage: "slider.horizontal.3") { afterMore { customizing = true } }
                }
            }
            .navigationTitle("More")
            .navigationBarTitleDisplayMode(.inline)
        }
        .frame(width: 380, height: spare.isEmpty ? 470 : 600)
    }

    private func zoomPage(_ level: Double) {
        guard let canvas = (pens.active as? PencilInkSurface)?.canvas else { return }
        let middle = CGPoint(x: canvas.contentOffset.x + canvas.bounds.width / 2, y: canvas.contentOffset.y + canvas.bounds.height / 2)
        let by = level / canvas.zoomScale
        canvas.zoomScale = level
        func held(_ at: CGFloat, _ side: CGFloat) -> CGFloat { min(max(at, 0), side * (level - 1)) }
        canvas.contentOffset = CGPoint(x: held(middle.x * by - canvas.bounds.width / 2, canvas.bounds.width),
                                       y: held(middle.y * by - canvas.bounds.height / 2, canvas.bounds.height))
    }

    /// A sideways drag on the page: it follows, and past [turn] the next page comes, or a new one after the last.
    private func swiped(_ by: CGFloat, _ ended: Bool) {
        let last = (library.core.notebook(id: noteId)?.pages.count ?? 1) - 1
        guard ended else { swipe = by > 0 && index == 0 ? by / 4 : by; return }
        if by < -Self.turn {
            if index >= last { library.core.addPage(noteId: noteId) }
            index += 1
        } else if by > Self.turn, index > 0 { index -= 1 }
        withAnimation(.easeOut(duration: 0.2)) { swipe = 0 }
    }

    @ViewBuilder
    private func swipeHint(_ last: Bool) -> some View {
        if swipe < -20, last {
            Label(swipe < -Self.turn ? "Release to add page" : "Swipe to add page", systemImage: "plus")
                .font(.callout).padding(.horizontal, 16).padding(.vertical, 10)
                .background(.regularMaterial, in: Capsule()).padding(24)
        }
    }

    /// Closes More, then runs what was picked in it: a sheet cannot open while the popover is still on screen.
    private func afterMore(_ action: @escaping () -> Void) {
        afterMoreAction = action
        showingMore = false
    }

    /// The rail's tools in Android's default order; `paper` is the template button or, on a canvas, its paper menu.
    static let railTools: [ToolChoice] = [
        ToolChoice(id: "paper", title: "Template", symbol: "doc.text"),
        ToolChoice(id: "layers", title: "Layers", symbol: "square.3.layers.3d"),
        ToolChoice(id: "text", title: "Text", symbol: "textformat"),
        ToolChoice(id: "image", title: "Image", symbol: "photo"),
        ToolChoice(id: "insert", title: "Insert", symbol: "square.on.circle"),
        ToolChoice(id: "stickers", title: "Stickers", symbol: "face.smiling"),
        ToolChoice(id: "stamps", title: "Stamps", symbol: "seal"),
        ToolChoice(id: "sticky", title: "Sticky note", symbol: "note.text"),
        ToolChoice(id: "arrange", title: "Arrange", symbol: "hand.draw"),
        ToolChoice(id: "study", title: "Study", symbol: "graduationcap"),
        ToolChoice(id: "cover", title: "Cover", symbol: "rectangle.dashed"),
        ToolChoice(id: "fill", title: "Fill", symbol: "drop.halffull"),
        ToolChoice(id: "laser", title: "Laser", symbol: "dot.radiowaves.left.and.right"),
        ToolChoice(id: "beautify", title: "Beautify while writing", symbol: "character.cursor.ibeam"),
        ToolChoice(id: "recordings", title: "Recordings", symbol: "mic"),
        ToolChoice(id: "timer", title: "Timer", symbol: "timer"),
    ]

    private var railOrder: [String] { ToolOrder.ordered(Self.railTools.map(\.id), saved: railOrderSaved) }

    @ViewBuilder
    private func studyLayer(_ page: NotebookPage, on viewport: CanvasViewport?) -> some View {
        switch mode {
                    case .write: EmptyView()
                    case .cover:
                        CoverDrawingLayer(viewport: viewport) { from, to in
                            library.core.addCover(noteId: noteId, pageId: page.id, x0: Float(from.x), y0: Float(from.y), x1: Float(to.x), y1: Float(to.y))
                        }
                    case .study:
                        StudyLayer(page: page, viewport: viewport, grade: { id, grade in
                library.core.gradeCover(noteId: noteId, pageId: page.id, id: id, grade: grade, today: today)
                guard let card = queue.first, card.id == id else { return }
                queue.removeFirst()
                if grade == 0 { queue.append(card) }
                showCard()
            }, done: { queue = []; mode = .write }, asked: queue.first?.id, left: queue.count,
               due: library.core.dueCards(noteId: noteId, today: today).count,
               review: { queue = library.core.dueCards(noteId: noteId, today: today); showCard() }).id(page.id)
                    case .laser: LaserLayer()
                    case .fill:
                        GeometryReader { box in
                            Color.clear.contentShape(Rectangle()).onTapGesture { point in
                                let color = Int32(truncatingIfNeeded: PenBox.shared.current.color)
                                let at = PagePlace(box.size, viewport).fraction(point)
                                _ = library.core.fillAt(noteId: noteId, pageId: page.id, x: Float(at.x), y: Float(at.y), color: color)
                            }
                        }
                    }
    }

    @ViewBuilder
    private func pageButtons(_ note: Notebook, endless: Bool) -> some View {
                        if !endless {
                            Button("Previous page", systemImage: "chevron.left") { index -= 1 }.disabled(index == 0)
                            Text("\(index + 1) of \(note.pages.count)").monospacedDigit()
                            Button("Next page", systemImage: "chevron.right") { index += 1 }.disabled(index >= note.pages.count - 1)
                            Button("Add page", systemImage: "plus") { library.core.addPage(noteId: noteId); index = note.pages.count }
                        }
    }

    /// The tools down the left side, in the order chosen in Customize toolbar; More stays at the bottom.
    @ViewBuilder
    private func rail(_ page: NotebookPage, aspect: CGFloat, endless: Bool) -> some View {
        ScrollView(showsIndicators: false) {
            VStack(spacing: 2) {
                if mode != .write && mode != .study { Button("Done", systemImage: "checkmark.circle.fill") { mode = .write } }
                if recorder.recording {
                    recordingButtons
                }
                ForEach(railOrder.filter { !hidden($0) }, id: \.self) { id in
                    railTool(id, page, aspect: aspect, endless: endless) { $0() }
                }
                Button("More", systemImage: "ellipsis.circle") { showingMore = true }
                    .popover(isPresented: $showingMore, arrowEdge: toolbarRight ? .trailing : .leading) { morePanel(page, aspect: aspect, endless: endless).presentationBackground(Color(.systemGroupedBackground)) }
            }
            .padding(.vertical, 8)
        }
        .labelStyle(RailLabelStyle())
        .frame(width: 66)
        .background(.bar)
        .onChange(of: showingMore) { _, open in
            if !open, let action = afterMoreAction { afterMoreAction = nil; action() }
        }
        .sheet(isPresented: $customizing) {
            ToolbarCustomizer(title: "Customize toolbar", tools: Self.railTools, order: $railOrderSaved, hidden: $hiddenTools)
        }
    }

    /// One rail tool; `run` performs its action, at once on the rail or after More has closed.
    @ViewBuilder
    private func railTool(_ id: String, _ page: NotebookPage, aspect: CGFloat, endless: Bool,
                          run: @escaping (@escaping () -> Void) -> Void) -> some View {
        switch id {
        case "paper":
            Button(endless ? "Paper" : "Template", systemImage: "doc.text") { run { choosingPaper = true } }
        case "layers": Button("Layers", systemImage: "square.3.layers.3d") { run { layering = true } }
        case "text": Button("Text", systemImage: "textformat") { run { draft = ""; sheet = .text(nil, code: false) } }
        case "image": PhotosPicker(selection: $photo, matching: .images) { Label("Image", systemImage: "photo") }
        case "insert": insertMenu(page, run: run)
        case "stickers": Button("Stickers", systemImage: "face.smiling") { run { stickerGroup = "emoji"; stamping = true } }
        case "stamps": Button("Stamps", systemImage: "seal") { run { stickerGroup = ""; stamping = true } }
        case "sticky":
            Button("Sticky note", systemImage: "note.text") { run { insert(page) { library.core.addSticky(noteId: noteId, pageId: page.id, text: "") } } }
        case "arrange":
            Button(arranging ? "Done" : "Arrange", systemImage: arranging ? "checkmark.circle.fill" : "hand.draw") { run { arranging.toggle() } }
        case "study": Button("Study", systemImage: "graduationcap") { run { arranging = false; mode = .study } }
        case "cover": Button("Cover", systemImage: "rectangle.dashed") { run { arranging = false; mode = mode == .cover ? .write : .cover } }
        case "fill": Button("Fill", systemImage: "drop.halffull") { run { arranging = false; mode = mode == .fill ? .write : .fill } }
        case "laser":
            // As on Android: one tap turns it on, another opens its options.
            LaserButton(on: mode == .laser, start: { run { arranging = false; mode = .laser } }, stop: { run { mode = .write } })
        case "beautify": BeautifyToggle(beautify: beautify, library: library.core, noteId: noteId, pageId: page.id)
        case "recordings": if !recorder.recording { Button("Recordings", systemImage: "mic") { run { showingRecordings = true } } }
        case "timer": FocusTimerButton(timer: timer)
        default: EmptyView()
        }
    }

    /// Whatever tool has the page lets it go, and the pen writes again.
    private func backToWriting() {
        queue = []
        arranging = false
        mode = .write
    }

    private func focusBar(_ page: NotebookPage, aspect: CGFloat, endless: Bool) -> some View {
        FocusToolbar(away: arranging || (mode != .write && mode != .study), back: backToWriting, leave: { focused = false }, clear: { activeOnly in
            library.core.clearPage(noteId: noteId, pageId: page.id, layerId: activeOnly ? library.core.activeLayer(noteId: noteId, pageId: page.id) : "")
        }) { id in
            switch id {
            case "shapes": shapeMenu(page) { $0() }
            case "table": tableMenu(page) { $0() }
            case "addPage":
                if !endless { Button("Add page", systemImage: "plus") { library.core.addPage(noteId: noteId); index = library.core.notebook(id: noteId).map { $0.pages.count - 1 } ?? index } }
            case "pages":
                if endless { PinsMenu(library: library, noteId: noteId, viewport: viewport) }
                else { Button("Pages", systemImage: "square.grid.2x2") { showingPages = true } }
            case "share": shareMenu(index)
            case "gestures": PenGesturesMenu()
            case "zoom": if !endless && !pageScroll { zoomMenu { $0() } }
            default: railTool(id, page, aspect: aspect, endless: endless) { $0() }
            }
        } stop: {
            if recorder.recording { recordingButtons }
        }
    }

    @ViewBuilder
    private var recordingButtons: some View {
        Button("Stop", systemImage: "stop.circle.fill") { recorder.stop() }.tint(.red)
        Button(recorder.paused ? "Resume" : "Pause", systemImage: recorder.paused ? "record.circle" : "pause.circle.fill") {
            library.core.recordingPaused(paused: recorder.togglePause())
        }
    }

    private func zoomMenu(run: @escaping (@escaping () -> Void) -> Void) -> some View {
        Menu {
            ForEach([1, 1.5, 2, 3, 4], id: \.self) { level in
                Button(level == 1 ? "Fit page" : "\(Int(level * 100)) %") { run { zoomPage(level) } }
            }
        } label: {
            // The whole row opens it, not only its words.
            Label("Zoom", systemImage: "plus.magnifyingglass").frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
        }
    }

    private func paperSheet(_ page: NotebookPage) -> some View {
        PaperSheet(picture: { image, everyPage in
                        setTemplate(image, page: page.id, aspect: CGFloat(library.core.pageAspect(noteId: noteId)), everyPage: everyPage)
                    }, template: page.template_, paperColor: page.paperColor) { template, color, everyPage in
                        library.core.setPaper(noteId: noteId, pageId: page.id, template: template, paperColor: color, allPages: everyPage)
                    }
    }

    /// Crops the picture to the page's shape and puts it under the ink, or takes the picture away.
    private func setTemplate(_ image: UIImage?, page: String, aspect: CGFloat, everyPage: Bool) {
        guard let image else { library.core.removeTemplatePicture(noteId: noteId, pageId: page, allPages: everyPage); return }
        let size = CGSize(width: 1200, height: 1200 / max(aspect, 0.1))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let data = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.85) { _ in
            let fill = max(size.width / image.size.width, size.height / image.size.height)
            let drawn = CGSize(width: image.size.width * fill, height: image.size.height * fill)
            image.draw(in: CGRect(x: (size.width - drawn.width) / 2, y: (size.height - drawn.height) / 2, width: drawn.width, height: drawn.height))
        }
        let file = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("template.jpg")
        guard (try? data.write(to: file)) != nil else { return }
        _ = library.core.setTemplatePicture(noteId: noteId, pageId: page, source: file.path, allPages: everyPage)
        try? FileManager.default.removeItem(at: file)
    }

    @State private var viewport = CanvasViewport()
    @AppStorage("toolbar-right") private var toolbarRight = false
    @AppStorage("page-boundary") private var boundary = false
    @ObservedObject private var pens = PenBox.shared
    @State private var zoomWindow = false
    /// How many times the page itself saved ink, so that the zoom window reads it again.
    @State private var writes = 0
    /// The page following a sideways drag.
    @State private var swipe: CGFloat = 0
    /// A drag this long turns the page or adds one.
    private static let turn: CGFloat = 110
    @State private var layering = false
    @AppStorage("pageScroll") private var pageScroll = false
    @State private var zoom = PageZoom()
    @State private var takingPhoto = false
    @State private var choosingBeautify = false
    @State private var focused = false
    /// Goes up when the page has changed size (a turned iPad), for a new canvas.
    @State private var canvasTurn = 0
    @State private var stickerGroup = "medical"
    /// The objects chosen in Arrange.
    @State private var chosen: Set<String> = []
    @State private var sheet: NoteSheet?
    @State private var linkingSite = false
    @State private var pickingFile = false
    /// The picked file also gets a card on the page.
    @State private var linksFile = false
    @State private var renaming = false
    @State private var clearing = false
    @State private var deletingPage = false
    @State private var preview: URL?
    @State private var problem: LocalizedStringKey?
    @AppStorage("note-toolbar-hidden") private var hiddenTools = ""
    @AppStorage("note-rail-order") private var railOrderSaved = ""
    @State private var showingMore = false
    @State private var customizing = false
    @State private var afterMoreAction: (() -> Void)?

    var body: some View {
        if let note = library.core.notebook(id: noteId) {
            let page = note.pages[min(index, note.pages.count - 1)]
            let aspect = note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625
            // Arranging replaces the canvas's touches and its tool picker with the object frames.
            let endless = note.infiniteCanvas
            let scrolling = pageScroll && !endless && !arranging && mode == .write
            Group {
                if scrolling {
                    ScrollPages(library: library, noteId: noteId, index: $index, aspect: aspect)
                } else if endless {
                    InfiniteCanvas(library: library, noteId: noteId, page: page, revision: library.revision, viewport: viewport)
                        .allowsHitTesting(mode == .write && !arranging)
                        .id(page.id + layerKey(page))
                        .overlay(alignment: .bottomTrailing) { CanvasNavigator(library: library.core, noteId: noteId, pageId: page.id, viewport: viewport) }
                } else {
                    PenPage(library: library, noteId: noteId, pageId: page.id, dark: IosPaperKt.paperIsDark(paperColor: page.paperColor),
                               version: beautify.version + library.inkVersion, wrote: { writes += 1; beautify.wrote(library.core, noteId: noteId, pageId: page.id, aspect: aspect) },
                               zoomLocked: arranging || mode != .write || recorder.playing != nil || zoomWindow, onZoom: { zoom = $0 }, onSwipe: swiped, onResized: { canvasTurn += 1 })
                        .allowsHitTesting(!arranging && mode == .write && !zoomWindow)
                        // A new canvas for the other size: PencilKit now and then leaves parts of a resized one blank.
                        .id(page.id + page.paperColor + layerKey(page) + (focused ? "focus" : "") + "\(canvasTurn)")
                        .background(PageObjectsLayer(page: page).id(library.revision).zoomed(zoom))
                        .background(PaperBackground(template: page.template_, paperColor: page.paperColor).zoomed(zoom))
                        .clipped()
                }
            }
                .overlay {
                    if arranging {
                        ArrangeLayer(library: library, noteId: noteId, page: page, picked: $chosen, viewport: endless ? viewport : nil,
                                     edit: { id, words in
                                         draft = words
                                         sheet = .text(id, code: page.blocks.contains { $0.id == id && $0.code })
                                     },
                                     editDate: { sheet = .date($0) }, open: openCard,
                                     read: { ids in
                                         Handwriting.read(library.core.strokesWithIds(noteId: noteId, pageId: page.id, ids: ids), aspect: aspect) {
                                             reading = ReadWriting(text: $0, problem: $1, ids: ids)
                                         }
                                     })
                    }
                }
                .overlay {
                    if !scrolling { studyLayer(page, on: endless ? viewport : nil) }
                }
                .overlay { if !scrolling { PlaybackVeil(library: library.core, noteId: noteId, page: page, recorder: recorder) } }
                .overlay {
                    if zoomWindow && !scrolling && !endless && !arranging && mode == .write {
                        ZoomWindow(library: library, noteId: noteId, page: page, aspect: aspect, version: library.inkVersion + beautify.version + writes) { zoomWindow = false }
                    }
                }
                .overlay(alignment: .topTrailing) { TimerChip(timer: timer) }
                .overlay(alignment: .bottom) { ReplaceBar(beautify: beautify, library: library.core, recorder: recorder) }
                .modifier(PageShape(aspect: endless || scrolling ? nil : aspect))
                .shadow(color: .black.opacity(endless ? 0 : 0.15), radius: 6)
                .offset(x: swipe)
                .padding(endless || scrolling ? 0 : 16)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color(.secondarySystemBackground))
                .overlay(alignment: .trailing) { swipeHint(index >= note.pages.count - 1) }
                .overlay(alignment: .top) {
                    if pens.pencilNotice {
                        Text("Pencil detected: your fingers and palm no longer write, they scroll and zoom. You can turn “Write with finger” back on in Pen gestures.")
                            .font(.callout).padding(14).frame(maxWidth: 460).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14)).padding()
                    }
                }
                .clipped()
                .safeAreaInset(edge: toolbarRight ? .trailing : .leading, spacing: 0) { if !focused { rail(page, aspect: aspect, endless: endless) } }
                .safeAreaInset(edge: .top, spacing: 0) { if !focused {
                    PenBar(away: arranging || mode != .write, back: backToWriting) { activeOnly in
                        library.core.clearPage(noteId: noteId, pageId: page.id, layerId: activeOnly ? library.core.activeLayer(noteId: noteId, pageId: page.id) : "")
                    }
                } }
                .modifier(ScreenBar(title: note.title, hidden: focused) {
                    if note.infiniteCanvas { PinsMenu(library: library, noteId: noteId, viewport: viewport) }
                    pageButtons(note, endless: endless)
                    if !endless { Button("Pages", systemImage: "square.grid.2x2") { showingPages = true } }
                    shareMenu(index)
                })
                .modifier(NoteDialogs(screen: self, page: page, endless: endless))
                .onChange(of: photo) { _, item in
                    guard let item else { return }
                    let pageId = page.id
                    Task { @MainActor in
                        if let file = await temporaryPhoto(item) {
                            insert(page) { _ = library.core.addImage(noteId: noteId, pageId: pageId, source: file.path, imageAspect: file.aspect) }
                            try? FileManager.default.removeItem(atPath: file.path)
                        }
                        photo = nil
                    }
                }
                .fullScreenCover(isPresented: $takingPhoto) {
                    let pageId = page.id
                    CameraPicker { image in
                        guard let file = temporaryJPEG(image) else { return }
                        insert(page) { _ = library.core.addImage(noteId: noteId, pageId: pageId, source: file.path, imageAspect: file.aspect) }
                        try? FileManager.default.removeItem(atPath: file.path)
                    }.ignoresSafeArea()
                }
                .overlay { if focused { focusBar(page, aspect: aspect, endless: endless) } }
                .sheet(isPresented: $choosingBeautify) { BeautifyOptions() }
                .sheet(isPresented: $showingRecordings) {
                    RecordingsSheet(library: library, noteId: noteId, recorder: recorder)
                }
                .sheet(item: $reading) { found in
                    ReadWritingSheet(text: found.text, problem: found.problem, replace: { words in
                        beautify.replace(library.core, noteId: noteId, pageId: page.id, ids: found.ids.isEmpty ? library.core.writingIds(noteId: noteId, pageId: page.id) : found.ids, text: words)
                    }, again: { done in
                        Handwriting.read(found.ids.isEmpty ? library.core.strokes(noteId: noteId, pageId: page.id) : library.core.strokesWithIds(noteId: noteId, pageId: page.id, ids: found.ids), aspect: aspect) { words, _ in done(words) }
                    }) { words in insert(page) { _ = library.core.addText(noteId: noteId, pageId: page.id, text: words) } }
                }
                // Ink still held by the lasso would be a second selection.
                .onChange(of: arranging) { if arranging { (PenBox.shared.active as? PencilInkSurface)?.letGo() } }
                .onDisappear { recorder.stop(); library.forgetSteps() }
                .onChange(of: page.id) { if !scrolling { library.forgetSteps() }; library.core.pageSeen(id: noteId, pageId: page.id) }
                .sheet(isPresented: $stamping) {
                    StampSheet(group: $stickerGroup, stamp: { id in insert(page) { library.core.addStamp(noteId: noteId, pageId: page.id, stampId: id) } },
                               sticker: { picture in
                        let file = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(UUID().uuidString + ".png")
                        guard (try? picture.pngData()?.write(to: file)) != nil else { return }
                        insert(page) { _ = library.core.addImage(noteId: noteId, pageId: page.id, source: file.path, imageAspect: 1) }
                        try? FileManager.default.removeItem(at: file)
                    })
                }
                .sheet(isPresented: $layering) { LayersSheet(library: library, noteId: noteId, pageId: page.id) }
                .sheet(isPresented: $showingPages) { PagesSheet(library: library, noteId: noteId, index: $index) }
                .sheet(isPresented: $choosingPaper) {
                    if library.core.notebook(id: noteId)?.infiniteCanvas == true {
                        CanvasPaperPanel(template: page.template_) {
                            library.core.setPaper(noteId: noteId, pageId: page.id, template: $0, paperColor: "", allPages: false)
                        }
                    } else {
                        paperSheet(page)
                    }
                }
        }
    }
}

/// Keeps a page's proportion; a canvas or a list of pages takes all the room. `aspectRatio(nil)` is not that: it keeps
/// the proportion the view would like, which left grey bands around the canvas.
private struct PageShape: ViewModifier {
    let aspect: CGFloat?

    func body(content: Content) -> some View {
        if let aspect { content.aspectRatio(aspect, contentMode: .fit) } else { content }
    }
}

extension NotebookScreen {
    /// The dialogs of Insert, Share and More: on their own, or the screen's body is too much for the compiler.
    fileprivate struct NoteDialogs: ViewModifier {
        let screen: NotebookScreen
        let page: NotebookPage
        let endless: Bool

        private var core: IosLibrary { screen.library.core }
        private var noteId: String { screen.noteId }

        func body(content: Content) -> some View {
            content
                // A dialog's keyboard covers the page; it must not make it smaller.
                .ignoresSafeArea(.keyboard)
                .sheet(item: screen.$sheet) { sheet in
                    switch sheet {
                    case .text(let id, let code):
                        TextSheet(title: id != nil ? "Edit text" : code ? "Code block" : "New text", text: screen.$draft, face: screen.face(of: page, id), code: code) {
                            screen.save(page, id, code: code, face: $0)
                        }
                    case .linkNote:
                        NotebookPicker(title: "Link to a notebook", notes: others) { note in
                            screen.insert(page) { core.addCard(noteId: noteId, pageId: page.id, kind: "link-note", text: note.title, target: note.id) }
                        }
                    case .pageFromNotebook:
                        NotebookPicker(title: "Page from another notebook", notes: others.filter { !$0.infiniteCanvas }) { note in
                            screen.index = Int(core.addPageFrom(noteId: noteId, pageId: page.id, source: note.id, where: "after"))
                        }
                    case .attachments: AttachmentsSheet(library: screen.library, noteId: noteId)
                    case .date(let card):
                        DateCardSheet(card: card) { text, target in
                            if let card { core.updateCard(noteId: noteId, pageId: page.id, id: card.id, text: text, target: target) }
                            else { screen.insert(page) { core.addCard(noteId: noteId, pageId: page.id, kind: "timestamp", text: text, target: target) } }
                        }
                    }
                }
                .fileImporter(isPresented: screen.$pickingFile, allowedContentTypes: [.item]) { if case .success(let url) = $0 { screen.attach(url, page) } }
                .quickLookPreview(screen.$preview)
                // Alerts are glass over the page: sage on them could not be read in the dark theme.
                .tint(Color.sage)
                .alert("Link to a website", isPresented: screen.$linkingSite) {
                    TextField("Address", text: screen.$draft).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Cancel", role: .cancel) {}
                    Button("Add") { screen.linkSite(page) }
                }
                .alert("Rename notebook", isPresented: screen.$renaming) {
                    TextField("Name", text: screen.$draft)
                    Button("Cancel", role: .cancel) {}
                    Button("Save") { core.rename(id: noteId, title: screen.draft) }
                }
                .alert(endless ? "Clear the canvas?" : "Clear this page?", isPresented: screen.$clearing) {
                    Button("Cancel", role: .cancel) {}
                    Button("Clear", role: .destructive) { core.clearPage(noteId: noteId, pageId: page.id, layerId: "") }
                } message: { Text("Ink, text and pictures on unlocked layers are removed. Undo brings them back.") }
                .alert("Delete this page?", isPresented: screen.$deletingPage) {
                    Button("Cancel", role: .cancel) {}
                    Button("Delete", role: .destructive) {
                        core.deletePages(noteId: noteId, pageIds: [page.id])
                        screen.index = min(screen.index, (core.notebook(id: noteId)?.pages.count ?? 1) - 1)
                    }
                }
                .alert(screen.problem.map { Text($0) } ?? Text(verbatim: ""), isPresented: Binding(get: { screen.problem != nil }, set: { if !$0 { screen.problem = nil } })) { Button("OK") {} }
                .tint(Color.primary)
        }

        private var others: [Notebook] { core.allNotes().filter { $0.id != noteId } }
    }
}

/// Where a zoomed page is, so what lies under the ink can follow it.
struct PageZoom: Equatable {
    var scale: CGFloat = 1
    var offset = CGPoint.zero
}

extension View {
    func zoomed(_ zoom: PageZoom) -> some View {
        scaleEffect(zoom.scale, anchor: .topLeading).offset(x: -zoom.offset.x, y: -zoom.offset.y)
    }
}

struct PenPage: UIViewRepresentable {
    let library: LibraryModel
    let noteId: String
    let pageId: String
    let dark: Bool
    var version = 0
    var wrote: () -> Void = {}
    /// In the scrolling layout fingers move the pages and only the Pencil writes.
    var pencilOnly = false
    /// Pinch to zoom; the layers over the page do not follow it, so it goes back to 1 while one is in use.
    var zoomLocked = false
    var onZoom: ((PageZoom) -> Void)?
    /// A sideways drag at zoom 1, of one finger while only the Pencil writes and of two otherwise: how far, and whether it ended.
    var onSwipe: ((CGFloat, Bool) -> Void)?
    /// The page has another size now and wants a new canvas.
    var onResized: (() -> Void)?

    final class Coordinator: NSObject, InkSurfaceListener, UIGestureRecognizerDelegate {
        let surface = PencilInkSurface()
        var swiped: ((CGFloat, Bool) -> Void)?
        let pan = UIPanGestureRecognizer()

        @objc func panned(_ pan: UIPanGestureRecognizer) {
            // In the window: the page itself moves under the finger.
            let by = pan.translation(in: pan.view?.window).x
            switch pan.state {
            case .changed: swiped?(by, false)
            case .ended: swiped?(by, true)
            case .cancelled, .failed: swiped?(0, true)
            default: break
            }
        }

        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
            let speed = pan.velocity(in: pan.view)
            let writes = PenBox.shared.fingersWrite && PenBox.shared.choice != .pan
            return surface.canvas.zoomScale <= 1.01 && abs(speed.x) > abs(speed.y) * 1.5 && pan.numberOfTouches >= (writes ? 2 : 1)
        }

        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
        var save: ([NativeStroke]) -> Void = { _ in }
        var version = 0
        func strokesChanged(strokes: [NativeStroke]) { save(strokes) }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Self.Context) -> UIView {
        let coordinator = context.coordinator
        coordinator.version = version
        coordinator.save = { library.core.saveStrokes(noteId: noteId, pageId: pageId, strokes: $0); wrote() }
        coordinator.surface.listener = coordinator
        coordinator.surface.activeLayer = { library.core.activeLayer(noteId: noteId, pageId: pageId) }
        // On dark paper PencilKit shows dark ink as light; the stored colour stays.
        coordinator.surface.canvas.overrideUserInterfaceStyle = dark ? .dark : .light
        coordinator.surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
        coordinator.surface.pencilOnly = pencilOnly
        coordinator.surface.resized = onResized
        coordinator.surface.showToolPicker()
        if let onSwipe {
            coordinator.swiped = onSwipe
            coordinator.pan.addTarget(coordinator, action: #selector(Coordinator.panned))
            coordinator.pan.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
            coordinator.pan.maximumNumberOfTouches = 2
            coordinator.pan.delegate = coordinator
            coordinator.surface.canvas.addGestureRecognizer(coordinator.pan)
        }
        if let onZoom {
            let canvas = coordinator.surface.canvas
            canvas.minimumZoomScale = 1
            canvas.maximumZoomScale = 4
            canvas.contentInsetAdjustmentBehavior = .never
            canvas.showsVerticalScrollIndicator = false
            canvas.showsHorizontalScrollIndicator = false
            coordinator.surface.onViewportChange = { [weak canvas] in
                guard let canvas else { return }
                let zoom = PageZoom(scale: canvas.zoomScale, offset: canvas.contentOffset)
                // Outside a gesture the change can come from inside a view update, where state must not be set.
                if canvas.isZooming || canvas.isDragging || canvas.isDecelerating || canvas.isZoomBouncing { onZoom(zoom) }
                else { DispatchQueue.main.async { onZoom(zoom) } }
            }
            DispatchQueue.main.async { onZoom(PageZoom()) }
        }
        return coordinator.surface.canvas
    }

    func updateUIView(_ uiView: UIView, context: Self.Context) {
        if zoomLocked, let canvas = uiView as? PKCanvasView, canvas.zoomScale != 1 || canvas.contentOffset != .zero {
            canvas.zoomScale = 1
            canvas.contentOffset = .zero
        }
        if onZoom != nil, let canvas = uiView as? PKCanvasView { canvas.maximumZoomScale = zoomLocked ? 1 : 4 }
        context.coordinator.swiped = onSwipe
        guard context.coordinator.version != version else { return }
        context.coordinator.version = version
        context.coordinator.surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
    }

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) { coordinator.surface.close() }
}

/// Typed text, with the shorthand of clinical notes one tap away.
private struct TextSheet: View {
    let title: LocalizedStringKey
    @Binding var text: String
    @State var face: String
    /// Plain typing in a fixed-width face: no fonts, symbols or corrections.
    var code = false
    @State private var adding = false
    let save: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if !code {
                    Picker("Font", selection: $face) {
                        if face.isEmpty { Text("Original").tag("") }
                        ForEach(TextFace.system + TextFace.hand + TextFace.own, id: \.self) { Text($0).tag($0) }
                    }
                    Button("Add font") { adding = true }
                        .fileImporter(isPresented: $adding, allowedContentTypes: [.font]) { result in
                            if case .success(let url) = result, let name = TextFace.add(url) { face = name }
                        }
                }
                TextEditor(text: $text).focused($focused).padding()
                    .font(code ? .system(.body, design: .monospaced) : .body)
                    .autocorrectionDisabled(code)
                    .textInputAutocapitalization(code ? .never : .sentences)
                if !code {
                    ScrollView(.horizontal) {
                        HStack(spacing: 4) {
                            ForEach(ClinicalSymbols.shared.all, id: \.self) { symbol in
                                Button(symbol) { text += symbol }.frame(minWidth: 44, minHeight: 44)
                            }
                        }
                        .padding(.horizontal)
                    }
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save") { save(face); dismiss() } }
            }
            .onAppear { focused = true }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Color(.systemGroupedBackground))
    }
}
