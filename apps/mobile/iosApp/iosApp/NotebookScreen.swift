import SwiftUI
import PencilKit
import PhotosUI
import Shared

/// A notebook's pages on PencilKit, with the system tool picker. Ink only for now.
struct NotebookScreen: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @State private var index = 0
    @State private var choosingPaper = false
    @State private var showingPages = false
    @State private var arranging = false
    @State private var photo: PhotosPickerItem?
    @State private var typing = false
    @State private var draft = ""
    @State private var editedText: String?
    @State private var mode = Mode.write
    @State private var stamping = false
    @State private var writingCode = false
    @State private var showingRecordings = false
    @State private var reading: ReadWriting?
    @StateObject private var recorder = NoteRecorder()
    @StateObject private var beautify = Beautify()

    private enum Mode { case write, cover, study, laser, fill }

    /// The face of the text being edited; empty for one the app does not offer, which is then left as it is.
    private func face(of page: NotebookPage) -> String {
        guard let id = editedText, let text = page.texts.first(where: { $0.id == id }) else { return "Sans" }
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
        Menu("Insert", systemImage: "square.on.circle") {
                            if UIImagePickerController.isSourceTypeAvailable(.camera) {
                                Button("Take photo", systemImage: "camera") { run { takingPhoto = true } }
                            }
                            Button("Sticky note", systemImage: "note.text") {
                                library.core.addSticky(noteId: noteId, pageId: page.id, text: ""); arranging = true
                            }
                            Menu("Table", systemImage: "tablecells") {
                                ForEach([(2, 2), (3, 3), (4, 3), (6, 4)], id: \.0) { rows, columns in
                                    Button("\(rows) × \(columns)") {
                                        library.core.addTable(noteId: noteId, pageId: page.id, rows: Int32(rows), columns: Int32(columns)); arranging = true
                                    }
                                }
                            }
                            Menu("Shape", systemImage: "triangle") {
                                Picker("Drawing scale", selection: $drawingScale) {
                                    ForEach(DrawingScale.shared.scales.map(\.intValue), id: \.self) { Text(verbatim: "1:\($0)").tag($0) }
                                }
                                .pickerStyle(.menu)
                                ForEach(ShapeKind.entries, id: \.name) { kind in
                                    Button(LocalizedStringKey(kind.label)) {
                                        library.core.addShape(noteId: noteId, pageId: page.id, kind: kind.name, scale: Int32(drawingScale)); arranging = true
                                    }
                                }
                            }
                        }
    }

    /// More: the tools that are not on the rail as a grid, as on Android, then the notebook's settings and actions.
    private func morePanel(_ page: NotebookPage, aspect: CGFloat, endless: Bool) -> some View {
        let spare = railOrder(endless: endless).filter { hidden($0) }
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
                    if !endless { Toggle("Scroll pages", systemImage: "arrow.up.and.down.text.horizontal", isOn: $pageScroll) }
                    Toggle("Show recent note tabs", systemImage: "rectangle.on.rectangle", isOn: $noteTabs)
                    Button("Focus mode", systemImage: "arrow.up.left.and.arrow.down.right") { afterMore { focused = true } }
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
                    Button("Code block", systemImage: "chevron.left.forwardslash.chevron.right") { afterMore { draft = ""; writingCode = true } }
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

    /// Closes More, then runs what was picked in it: a sheet cannot open while the popover is still on screen.
    private func afterMore(_ action: @escaping () -> Void) {
        afterMoreAction = action
        showingMore = false
    }

    /// The rail's tools in Android's default order; `paper` is the template button or, on a canvas, its paper menu.
    private static let railTools: [ToolChoice] = [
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

    /// Tools that do nothing on the infinite canvas are left out there.
    private func railOrder(endless: Bool) -> [String] {
        let pagesOnly: Set = ["arrange", "study", "cover", "fill"]
        return ToolOrder.ordered(Self.railTools.map(\.id), saved: railOrderSaved).filter { !endless || !pagesOnly.contains($0) }
    }

    @ViewBuilder
    private func studyLayer(_ page: NotebookPage) -> some View {
        switch mode {
                    case .write: EmptyView()
                    case .cover:
                        CoverDrawingLayer { from, to in
                            library.core.addCover(noteId: noteId, pageId: page.id, x0: Float(from.x), y0: Float(from.y), x1: Float(to.x), y1: Float(to.y))
                        }
                    case .study:
                        StudyLayer(page: page, grade: { id, grade in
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
                                if library.core.fillAt(noteId: noteId, pageId: page.id, x: Float(point.x / box.size.width),
                                                       y: Float(point.y / box.size.height), color: color) { filled += 1 }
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
                if recorder.recording { Button("Stop", systemImage: "stop.circle.fill") { recorder.stop() }.tint(.red) }
                ForEach(railOrder(endless: endless).filter { !hidden($0) }, id: \.self) { id in
                    railTool(id, page, aspect: aspect, endless: endless) { $0() }
                }
                Button("More", systemImage: "ellipsis.circle") { showingMore = true }
                    .popover(isPresented: $showingMore, arrowEdge: .leading) { morePanel(page, aspect: aspect, endless: endless) }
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
            if endless {
                CanvasPaperMenu(template: page.template_) { library.core.setPaper(noteId: noteId, pageId: page.id, template: $0, paperColor: "", allPages: false) }
            } else {
                Button("Template", systemImage: "doc.text") { run { choosingPaper = true } }
            }
        case "layers": Button("Layers", systemImage: "square.3.layers.3d") { run { layering = true } }
        case "text": Button("Text", systemImage: "textformat") { run { editedText = nil; draft = ""; typing = true } }
        case "image": PhotosPicker(selection: $photo, matching: .images) { Label("Image", systemImage: "photo") }
        case "insert": insertMenu(page, run: run)
        case "stickers": Button("Stickers", systemImage: "face.smiling") { run { stickerGroup = "emoji"; stamping = true } }
        case "stamps": Button("Stamps", systemImage: "seal") { run { stickerGroup = "medical"; stamping = true } }
        case "sticky":
            Button("Sticky note", systemImage: "note.text") { run { library.core.addSticky(noteId: noteId, pageId: page.id, text: ""); arranging = true } }
        case "arrange":
            Button(arranging ? "Done" : "Arrange", systemImage: arranging ? "checkmark.circle.fill" : "hand.draw") { run { arranging.toggle() } }
        case "study": Button("Study", systemImage: "graduationcap") { run { arranging = false; mode = .study } }
        case "cover": Button("Cover", systemImage: "rectangle.dashed") { run { arranging = false; mode = mode == .cover ? .write : .cover } }
        case "fill": Button("Fill", systemImage: "drop.halffull") { run { arranging = false; mode = mode == .fill ? .write : .fill } }
        case "laser": Button("Laser", systemImage: "dot.radiowaves.left.and.right") { run { arranging = false; mode = mode == .laser ? .write : .laser } }
        case "beautify": BeautifyToggle(beautify: beautify, library: library.core, noteId: noteId, pageId: page.id)
        case "recordings": if !recorder.recording { Button("Recordings", systemImage: "mic") { run { showingRecordings = true } } }
        case "timer": FocusTimerButton()
        default: EmptyView()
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
    @State private var layering = false
    @AppStorage("pageScroll") private var pageScroll = false
    @State private var zoom = PageZoom()
    @State private var takingPhoto = false
    @State private var choosingBeautify = false
    @State private var focused = false
    @State private var stickerGroup = "medical"
    /// Counts fills, so the canvas reloads the page a fill changed.
    @State private var filled = 0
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
                        .allowsHitTesting(mode == .write)
                        .id(page.id + page.template_ + layerKey(page))
                        .overlay(alignment: .bottomTrailing) { CanvasNavigator(library: library.core, noteId: noteId, pageId: page.id, viewport: viewport) }
                } else {
                    PenPage(library: library, noteId: noteId, pageId: page.id, dark: IosPaperKt.paperIsDark(paperColor: page.paperColor),
                               version: beautify.version + filled, wrote: { beautify.wrote(library.core, noteId: noteId, pageId: page.id, aspect: aspect) },
                               zoomLocked: arranging || mode != .write || recorder.playing != nil, onZoom: { zoom = $0 })
                        .allowsHitTesting(!arranging && mode == .write)
                        .id(page.id + page.paperColor + layerKey(page))
                        .background(PageObjectsLayer(page: page).id(library.revision).zoomed(zoom))
                        .background(PaperBackground(template: page.template_, paperColor: page.paperColor).zoomed(zoom))
                        .clipped()
                }
            }
                .overlay {
                    if arranging {
                        ArrangeLayer(library: library.core, noteId: noteId, page: page) { id, words in
                            editedText = id; draft = words; typing = true
                        }
                    }
                }
                .overlay {
                    if !scrolling { studyLayer(page) }
                }
                .overlay { if !scrolling { PlaybackVeil(library: library.core, noteId: noteId, page: page, recorder: recorder) } }
                .overlay(alignment: .bottom) { ReplaceBar(beautify: beautify, library: library.core, recorder: recorder) }
                .aspectRatio(endless || scrolling ? nil : aspect, contentMode: .fit)
                .shadow(color: .black.opacity(endless ? 0 : 0.15), radius: 6)
                .padding(endless || scrolling ? 0 : 16)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color(.secondarySystemBackground))
                .safeAreaInset(edge: .leading, spacing: 0) { if !focused { rail(page, aspect: aspect, endless: endless) } }
                .safeAreaInset(edge: .top, spacing: 0) { if !focused { PenBar() } }
                .navigationTitle(note.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        if note.infiniteCanvas { PinsMenu(library: library, noteId: noteId, viewport: viewport) }
                        pageButtons(note, endless: endless)
                        if !endless { Button("Pages", systemImage: "square.grid.2x2") { showingPages = true } }
                    }
                }
                .sheet(isPresented: $typing) {
                    TextSheet(title: editedText == nil ? "New text" : "Edit text", text: $draft, face: face(of: page)) { face in
                        var id = editedText
                        if let id { library.core.setText(noteId: noteId, pageId: page.id, id: id, text: draft) }
                        else { id = library.core.addText(noteId: noteId, pageId: page.id, text: draft); arranging = true }
                        if let id, !face.isEmpty {
                            library.core.setTextFont(noteId: noteId, pageId: page.id, id: id, font: face,
                                                     source: TextFace.source(face))
                        }
                    }
                }
                .onChange(of: photo) { _, item in
                    guard let item else { return }
                    let pageId = page.id
                    Task { @MainActor in
                        if let file = await temporaryPhoto(item) {
                            _ = library.core.addImage(noteId: noteId, pageId: pageId, source: file.path, imageAspect: file.aspect)
                            try? FileManager.default.removeItem(atPath: file.path)
                            arranging = true
                        }
                        photo = nil
                    }
                }
                .fullScreenCover(isPresented: $takingPhoto) {
                    let pageId = page.id
                    CameraPicker { image in
                        guard let file = temporaryJPEG(image) else { return }
                        _ = library.core.addImage(noteId: noteId, pageId: pageId, source: file.path, imageAspect: file.aspect)
                        try? FileManager.default.removeItem(atPath: file.path)
                        arranging = true
                    }.ignoresSafeArea()
                }
                .toolbar(focused ? .hidden : .visible, for: .navigationBar)
                .overlay(alignment: .topTrailing) {
                    if focused {
                        Button("Leave focus mode", systemImage: "arrow.down.right.and.arrow.up.left") { focused = false }
                            .labelStyle(.iconOnly).buttonStyle(.bordered).padding()
                    }
                }
                .sheet(isPresented: $choosingBeautify) { BeautifyOptions() }
                .sheet(isPresented: $showingRecordings) {
                    RecordingsSheet(library: library, noteId: noteId, recorder: recorder)
                }
                .sheet(item: $reading) { found in
                    ReadWritingSheet(text: found.text, problem: found.problem, replace: { words in
                        beautify.replace(library.core, noteId: noteId, pageId: page.id, ids: library.core.writingIds(noteId: noteId, pageId: page.id), text: words)
                    }, again: { done in
                        Handwriting.read(library.core.strokes(noteId: noteId, pageId: page.id), aspect: aspect) { words, _ in done(words) }
                    }) { library.core.addText(noteId: noteId, pageId: page.id, text: $0); arranging = true }
                }
                .onDisappear { recorder.stop() }
                .sheet(isPresented: $stamping) {
                    StampSheet(group: $stickerGroup, stamp: { library.core.addStamp(noteId: noteId, pageId: page.id, stampId: $0); arranging = true },
                               sticker: { picture in
                        let file = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(UUID().uuidString + ".png")
                        guard (try? picture.pngData()?.write(to: file)) != nil else { return }
                        _ = library.core.addImage(noteId: noteId, pageId: page.id, source: file.path, imageAspect: 1)
                        try? FileManager.default.removeItem(at: file)
                        arranging = true
                    })
                }
                .alert("Code block", isPresented: $writingCode) {
                    TextField("Code", text: $draft, axis: .vertical).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Cancel", role: .cancel) {}
                    Button("Add") { library.core.addCode(noteId: noteId, pageId: page.id, text: draft); arranging = true }
                }
                .sheet(isPresented: $layering) { LayersSheet(library: library, noteId: noteId, pageId: page.id) }
                .sheet(isPresented: $showingPages) { PagesSheet(library: library, noteId: noteId, index: $index) }
                .sheet(isPresented: $choosingPaper) {
                    paperSheet(page)
                }
        }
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

    final class Coordinator: NSObject, InkSurfaceListener {
        let surface = PencilInkSurface()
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
        // On dark paper PencilKit shows dark ink as light; the stored colour stays.
        coordinator.surface.canvas.overrideUserInterfaceStyle = dark ? .dark : .light
        coordinator.surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
        coordinator.surface.showToolPicker()
        if pencilOnly { coordinator.surface.canvas.drawingPolicy = .pencilOnly }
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
    @State private var adding = false
    let save: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("Font", selection: $face) {
                    if face.isEmpty { Text("Original").tag("") }
                    ForEach(TextFace.system + TextFace.hand + TextFace.own, id: \.self) { Text($0).tag($0) }
                }
                Button("Add font") { adding = true }
                    .fileImporter(isPresented: $adding, allowedContentTypes: [.font]) { result in
                        if case .success(let url) = result, let name = TextFace.add(url) { face = name }
                    }
                TextEditor(text: $text).focused($focused).padding()
                ScrollView(.horizontal) {
                    HStack(spacing: 4) {
                        ForEach(ClinicalSymbols.shared.all, id: \.self) { symbol in
                            Button(symbol) { text += symbol }.frame(minWidth: 44, minHeight: 44)
                        }
                    }
                    .padding(.horizontal)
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
    }
}
