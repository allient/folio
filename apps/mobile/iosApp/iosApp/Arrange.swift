import SwiftUI
import Shared

/// Where the page lies on screen: a page fills its view, an infinite canvas shows a part of a much larger surface.
struct PagePlace {
    var size: CGSize
    var origin = CGPoint.zero

    init(_ space: CGSize, _ viewport: CanvasViewport?) {
        guard let viewport, let canvas = viewport.canvas else { size = space; return }
        let zoom = canvas.zoomScale
        size = CGSize(width: viewport.size.width * zoom, height: viewport.size.height * zoom)
        origin = CGPoint(x: viewport.origin.x * zoom - canvas.contentOffset.x, y: viewport.origin.y * zoom - canvas.contentOffset.y)
    }

    /// A point of the screen as page fractions.
    func fraction(_ point: CGPoint) -> CGPoint { CGPoint(x: (point.x - origin.x) / size.width, y: (point.y - origin.y) / size.height) }
}

/// Arrange mode: tap an object to choose it, drag it to move it, drag a box around several. The bar at the bottom holds
/// what Android's selection bar and panels do.
struct ArrangeLayer: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    let page: NotebookPage
    /// Can hold objects an undo took away; [chosen] leaves those out.
    @Binding var picked: Set<String>
    /// Only on an infinite canvas.
    var viewport: CanvasViewport?
    let edit: (_ id: String, _ text: String) -> Void
    let editDate: (_ card: InkText) -> Void
    let open: (_ card: InkText) -> Void
    /// Reads the pen strokes with these ids as text.
    let read: (_ ids: [String]) -> Void

    /// The loop being drawn, in screen points.
    @State private var loop: [CGPoint] = []
    @AppStorage("lasso-shape") private var lasso = "freehand"
    @State private var tagging: [String] = []
    @State private var tag = ""
    @State private var styling = false
    @State private var writing = false

    private var core: IosLibrary { library.core }

    private var chosen: Set<String> {
        get { picked.intersection(objectFrames(page, size: CGSize(width: 1, height: 1)).map(\.id)).union(ink) }
        nonmutating set { picked = newValue }
    }

    /// The chosen pen strokes, moved and turned together.
    private var ink: [String] { picked.isEmpty ? [] : core.penInk(noteId: noteId, pageId: page.id, ids: Array(picked)) }

    /// The box around the chosen pen strokes, on screen.
    private func inkFrame(_ place: PagePlace) -> CGRect? {
        guard !picked.isEmpty else { return nil }
        let box = core.penInkBox(noteId: noteId, pageId: page.id, ids: Array(picked)).map { CGFloat($0.floatValue) }
        guard box.count == 4 else { return nil }
        return CGRect(x: box[0] * place.size.width + place.origin.x, y: box[1] * place.size.height + place.origin.y,
                      width: (box[2] - box[0]) * place.size.width, height: (box[3] - box[1]) * place.size.height)
    }

    /// Chooses the ink the loop touches and the objects whose middle it holds.
    private func choose(_ frames: [(String, CGRect)], _ place: PagePlace) {
        let points = loop.map(place.fraction)
        let flat = KotlinFloatArray(size: Int32(points.count * 2))
        for (index, point) in points.enumerated() {
            flat.set(index: Int32(index * 2), value: Float(point.x))
            flat.set(index: Int32(index * 2 + 1), value: Float(point.y))
        }
        let objects = frames.filter { _, frame in
            let middle = place.fraction(CGPoint(x: frame.midX, y: frame.midY))
            return IosInkSelectionKt.loopHolds(loop: flat, x: Float(middle.x), y: Float(middle.y))
        }
        picked = Set(objects.map(\.0)).union(core.penInkInside(noteId: noteId, pageId: page.id, loop: flat))
    }

    var body: some View {
        GeometryReader { space in
            let place = PagePlace(space.size, viewport)
            let chosen = chosen
            let frames = objectFrames(page, size: place.size).map { ($0.id, $0.frame.offsetBy(dx: place.origin.x, dy: place.origin.y)) }
            ZStack(alignment: .topLeading) {
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture { picked = [] }
                    .gesture(DragGesture().onChanged { drag in
                        let from = drag.startLocation, to = drag.location
                        if lasso == "rectangle" { loop = [from, CGPoint(x: to.x, y: from.y), to, CGPoint(x: from.x, y: to.y)] }
                        else if loop.isEmpty { loop = [from, to] }
                        else { loop.append(to) }
                    }.onEnded { _ in
                        choose(frames, place)
                        loop = []
                    })
                if !loop.isEmpty {
                    Path { path in path.addLines(loop); path.closeSubpath() }
                        .stroke(Color.accentColor, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                        .allowsHitTesting(false)
                }
                if let frame = inkFrame(place) {
                    ObjectHandle(frame: frame, chosen: true, resizes: false, tapped: { picked = [] }, moved: { move in
                        core.moveObjects(noteId: noteId, pageId: page.id, ids: Array(chosen), dx: Float(move.width / place.size.width), dy: Float(move.height / place.size.height))
                    }, resized: { _ in })
                    .contextMenu { actions(Array(chosen), frame: frame, place: place) }
                    .accessibilityLabel("Ink")
                    .accessibilityAddTraits([.isButton, .isSelected])
                    .position(x: frame.midX, y: frame.midY)
                }
                let arrows = page.strokes.filter { IosConnectKt.isArrow(stroke: $0) }
                let lines = Set(arrows.map(\.id))
                ForEach(frames.filter { !lines.contains($0.0) }, id: \.0) { id, frame in
                    ObjectHandle(frame: frame, chosen: chosen.contains(id), resizes: chosen == [id], tapped: {
                        picked = chosen == [id] ? [] : [id]
                    }, moved: { move in
                        let ids = chosen.contains(id) ? Array(chosen) : [id]
                        if !chosen.contains(id) { picked = [id] }
                        core.moveObjects(noteId: noteId, pageId: page.id, ids: ids, dx: Float(move.width / place.size.width), dy: Float(move.height / place.size.height))
                    }, resized: { by in
                        core.stretch(noteId: noteId, pageId: page.id, id: id, dx: Float(by.width / place.size.width), dy: Float(by.height / place.size.height))
                    })
                    .contextMenu { actions([id], frame: frame, place: place) }
                    .accessibilityLabel(name(id))
                    .accessibilityAddTraits(chosen.contains(id) ? [.isButton, .isSelected] : .isButton)
                    .position(x: frame.midX, y: frame.midY)
                }
                // Over the shapes, which their ends touch.
                ForEach(arrows.filter { arrow in frames.contains { $0.0 == arrow.id } }, id: \.id) { arrow in
                    ArrowHandle(stroke: arrow, place: place, chosen: chosen.contains(arrow.id), tapped: { picked = chosen == [arrow.id] ? [] : [arrow.id] }, moved: { move in
                        let ids = chosen.contains(arrow.id) ? Array(chosen) : [arrow.id]
                        if !chosen.contains(arrow.id) { picked = [arrow.id] }
                        core.moveObjects(noteId: noteId, pageId: page.id, ids: ids, dx: Float(move.width / place.size.width), dy: Float(move.height / place.size.height))
                    })
                }
                if chosen.count == 1, let one = chosen.first, let shape = page.strokes.first(where: { $0.id == one }), IosLibraryKt.isDrawnShape(stroke: shape) {
                    ConnectLayer(core: core, noteId: noteId, pageId: page.id, id: one, shape: shape, place: place) { id in
                        picked = [id]
                        show(id)
                    }
                    .id(one)
                }
            }
            .overlay(alignment: .bottom) { bar(frames.filter { chosen.contains($0.0) }.map(\.1).reduce(inkFrame(place) ?? .null) { $0.union($1) }, place) }
        }
        .onChange(of: page.id) { picked = [] }
        .tint(Color.sage)
        .alert("Tag selection", isPresented: Binding(get: { !tagging.isEmpty }, set: { if !$0 { tagging = [] } })) {
            TextField("Tag", text: $tag)
            Button("Cancel", role: .cancel) {}
            Button("Save") { core.tagInk(noteId: noteId, pageId: page.id, ids: tagging, tag: tag) }
        } message: { Text("Search in the page manager finds the page by its tags.") }
        .tint(Color.primary) // The alert is glass over the page.
    }

    // MARK: What is chosen

    private func text(_ id: String) -> InkText? { page.texts.first { $0.id == id } }
    private func block(_ id: String) -> InkBlock? { page.blocks.first { $0.id == id } }

    private func name(_ id: String) -> Text {
        if let text = text(id) { return Text(verbatim: text.text) }
        if let block = block(id) {
            return switch block.kind { case "table": Text("Table"); case "cover": Text("Cover"); default: Text(block.code ? "Code block" : "Note") }
        }
        return page.images.contains { $0.id == id } ? Text("Picture") : Text("Shape")
    }

    private func isArrow(_ id: String) -> Bool { page.strokes.contains { $0.id == id && IosConnectKt.isArrow(stroke: $0) } }

    /// Brings an object added out of view on an infinite canvas onto the screen.
    private func show(_ id: String) {
        guard let viewport, let canvas = viewport.canvas, let now = core.notebook(id: noteId)?.pages.first(where: { $0.id == page.id }),
              let frame = objectFrames(now, size: viewport.size).first(where: { $0.id == id })?.frame else { return }
        let zoom = canvas.zoomScale
        let box = CGRect(x: (frame.minX + viewport.origin.x) * zoom, y: (frame.minY + viewport.origin.y) * zoom, width: frame.width * zoom, height: frame.height * zoom)
        canvas.scrollRectToVisible(box.insetBy(dx: -72, dy: -72), animated: true)
    }

    private func styled(_ id: String) -> Bool {
        if let text = text(id) { return text.kind == "plain" }
        if let block = block(id) { return block.kind != "cover" }
        return page.strokes.contains { $0.id == id && IosLibraryKt.isDrawnShape(stroke: $0) }
    }

    @ViewBuilder
    private func bar(_ frame: CGRect, _ place: PagePlace) -> some View {
        let one = chosen.count == 1 ? chosen.first : nil
        HStack(spacing: 4) {
            if chosen.isEmpty {
                Text("Tap an object to change it, or draw around ink and objects").font(.footnote).foregroundStyle(.secondary).padding(.horizontal, 8)
                Button("Freehand", systemImage: "lasso") { lasso = "freehand" }
                    .foregroundStyle(lasso == "rectangle" ? Color.primary : .accentColor).accessibilityAddTraits(lasso == "rectangle" ? [] : .isSelected)
                Button("Rectangle", systemImage: "rectangle.dashed") { lasso = "rectangle" }
                    .foregroundStyle(lasso == "rectangle" ? Color.accentColor : .primary).accessibilityAddTraits(lasso == "rectangle" ? .isSelected : [])
                Button("Select all", systemImage: "checkmark.circle") {
                    picked = Set(objectFrames(page, size: CGSize(width: 1, height: 1)).map(\.id)).union(core.allPenInk(noteId: noteId, pageId: page.id))
                }
            } else {
                if let one { editButtons(one) }
                if let one, core.takesWords(noteId: noteId, pageId: page.id, id: one) {
                    Button("Text", systemImage: "character.cursor.ibeam") { writing = true }
                        .popover(isPresented: $writing) {
                            WordsPanel(core: core, noteId: noteId, pageId: page.id, id: one, arrow: isArrow(one)).presentationBackground(Color(.systemGroupedBackground))
                        }
                }
                if let one, styled(one) {
                    Button("Style", systemImage: "paintpalette") { styling = true }
                        .popover(isPresented: $styling) {
                            ObjectInspector(library: library, noteId: noteId, pageId: page.id, id: one).frame(width: 380, height: 540)
                                .presentationBackground(Color(.systemGroupedBackground))
                        }
                }
                Button("Duplicate", systemImage: "plus.square.on.square") { duplicate(Array(chosen)) }
                Menu("More", systemImage: "ellipsis.circle") { MenuInk { actions(Array(chosen), frame: frame, place: place) } }
                Button("Delete", systemImage: "trash", role: .destructive) { remove(Array(chosen)) }.tint(.red)
            }
            if core.canPaste { Button("Paste", systemImage: "doc.on.clipboard") { chosen = Set(core.pasteObjects(noteId: noteId, pageId: page.id)) } }
        }
        .labelStyle(BarLabelStyle())
        .padding(.horizontal, 8)
        .frame(minHeight: 52)
        // Opaque: green on glass over a white page could not be read in the dark theme.
        .background(Color(.secondarySystemGroupedBackground), in: Capsule())
        .shadow(color: .black.opacity(0.15), radius: 6, y: 2)
        .padding(12)
    }

    @ViewBuilder
    private func editButtons(_ id: String) -> some View {
        if let text = text(id) {
            if text.kind == "plain" { Button("Edit text", systemImage: "pencil") { edit(id, text.text) } }
            else if text.kind == "timestamp" { Button("Edit date", systemImage: "calendar") { editDate(text) } }
            else { Button("Open", systemImage: "arrow.up.right.square") { open(text) } }
        } else if let block = block(id), block.kind == "sticky" {
            Button("Edit text", systemImage: "pencil") { edit(id, block.text) }
        }
    }

    /// Everything that can be done to [ids], for the bar's More and for a long press.
    @ViewBuilder
    private func actions(_ ids: [String], frame: CGRect, place: PagePlace) -> some View {
        if ids.count == 1 { editButtons(ids[0]) }
        ControlGroup {
            Button("Cut", systemImage: "scissors") { core.clipObjects(noteId: noteId, pageId: page.id, ids: ids); remove(ids) }
            Button("Copy", systemImage: "doc.on.doc") { core.clipObjects(noteId: noteId, pageId: page.id, ids: ids) }
            Button("Duplicate", systemImage: "plus.square.on.square") { duplicate(ids) }
        }
        if let id = ids.first, ids.count == 1 {
            Menu("Order", systemImage: "square.2.layers.3d") {
                Button("Bring to front", systemImage: "square.3.layers.3d.top.filled") { core.reorder(noteId: noteId, pageId: page.id, id: id, move: "Front") }
                Button("Bring forward", systemImage: "arrow.up") { core.reorder(noteId: noteId, pageId: page.id, id: id, move: "Forward") }
                Button("Send backward", systemImage: "arrow.down") { core.reorder(noteId: noteId, pageId: page.id, id: id, move: "Backward") }
                Button("Send to back", systemImage: "square.3.layers.3d.bottom.filled") { core.reorder(noteId: noteId, pageId: page.id, id: id, move: "Back") }
            }
            Button("Larger", systemImage: "plus.magnifyingglass") { core.scaleObject(noteId: noteId, pageId: page.id, id: id, factor: 1.1) }
            Button("Smaller", systemImage: "minus.magnifyingglass") { core.scaleObject(noteId: noteId, pageId: page.id, id: id, factor: 1 / 1.1) }
        }
        if ids.count > 1, !frame.isNull {
            Button("Larger", systemImage: "plus.magnifyingglass") { grow(ids, 1.1, frame, place) }
            Button("Smaller", systemImage: "minus.magnifyingglass") { grow(ids, 1 / 1.1, frame, place) }
        }
        let written = core.penInk(noteId: noteId, pageId: page.id, ids: ids)
        if !written.isEmpty {
            Button("Handwriting to text", systemImage: "text.viewfinder") { read(written) }
            Button("Tag selection", systemImage: "tag") { tag = ""; tagging = written }
        }
        let layers = page.layers.filter { $0.visible && !$0.locked }
        if layers.count > 1 {
            Menu("Move to layer", systemImage: "square.3.layers.3d") {
                ForEach(layers, id: \.id) { layer in Button(layer.name) { core.moveToLayer(noteId: noteId, pageId: page.id, ids: ids, layerId: layer.id) } }
            }
        }
        if ids.contains(where: turns) {
            Menu("Rotate and mirror", systemImage: "rotate.right") {
                Button("Turn left 90°", systemImage: "rotate.left") { core.turn(noteId: noteId, pageId: page.id, ids: ids, degrees: -90) }
                Button("Turn right 90°", systemImage: "rotate.right") { core.turn(noteId: noteId, pageId: page.id, ids: ids, degrees: 90) }
                Button("Turn right 15°", systemImage: "angle") { core.turn(noteId: noteId, pageId: page.id, ids: ids, degrees: 15) }
                Button("Mirror sideways", systemImage: "arrow.left.and.right.righttriangle.left.righttriangle.right") { core.mirror(noteId: noteId, pageId: page.id, ids: ids, vertical: false) }
                Button("Mirror up and down", systemImage: "arrow.up.and.down.righttriangle.up.righttriangle.down") { core.mirror(noteId: noteId, pageId: page.id, ids: ids, vertical: true) }
            }
        }
        Button("Make a flashcard", systemImage: "rectangle.on.rectangle.angled") {
            guard !frame.isNull else { return }
            let hidden = frame.offsetBy(dx: -place.origin.x, dy: -place.origin.y).insetBy(dx: -4, dy: -4)
            core.coverBox(noteId: noteId, pageId: page.id, x: Float(hidden.minX / place.size.width), y: Float(hidden.minY / place.size.height),
                          width: Float(hidden.width / place.size.width), height: Float(hidden.height / place.size.height))
            chosen = []
        }
        if viewport == nil {
            let pages = core.notebook(id: noteId)?.pages ?? []
            Button("Move to previous page", systemImage: "arrow.up.doc") { _ = core.moveToPage(noteId: noteId, pageId: page.id, ids: ids, direction: -1); chosen = [] }
                .disabled(pages.first?.id == page.id)
            Button("Move to next page", systemImage: "arrow.down.doc") { _ = core.moveToPage(noteId: noteId, pageId: page.id, ids: ids, direction: 1); chosen = [] }
                .disabled(pages.last?.id == page.id)
        }
        Button("Delete", systemImage: "trash", role: .destructive) { remove(ids) }
    }

    /// Notes, tables and cards stay upright, as on Android.
    private func turns(_ id: String) -> Bool { block(id) == nil && (text(id)?.kind ?? "plain") == "plain" }

    private func grow(_ ids: [String], _ factor: Float, _ frame: CGRect, _ place: PagePlace) {
        let middle = place.fraction(CGPoint(x: frame.midX, y: frame.midY))
        core.scaleGroup(noteId: noteId, pageId: page.id, ids: ids, factor: factor, x: Float(middle.x), y: Float(middle.y))
    }

    private func remove(_ ids: [String]) { core.removeObjects(noteId: noteId, pageId: page.id, ids: ids); chosen = [] }
    private func duplicate(_ ids: [String]) { chosen = Set(core.duplicateObjects(noteId: noteId, pageId: page.id, ids: ids)) }
}

/// An icon over a short name, for bars that float over the page.
struct BarLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(spacing: 2) {
            configuration.icon.font(.system(size: 18)).frame(height: 22)
            configuration.title.font(.caption2).lineLimit(1)
        }
        .frame(minWidth: 58, minHeight: 48)
        .contentShape(Rectangle())
    }
}

private struct ObjectHandle: View {
    let frame: CGRect
    let chosen: Bool
    let resizes: Bool
    let tapped: () -> Void
    let moved: (CGSize) -> Void
    let resized: (CGSize) -> Void
    @State private var drag = CGSize.zero
    @State private var pull = CGSize.zero

    var body: some View {
        let width = max(frame.width + 12, 44), height = max(frame.height + 12, 44)
        Rectangle()
            .fill(Color.accentColor.opacity(chosen ? 0.12 : 0.04))
            .overlay(Rectangle().stroke(Color.accentColor, style: chosen ? StrokeStyle(lineWidth: 2) : StrokeStyle(lineWidth: 1, dash: [6, 4])))
            .frame(width: max(width + pull.width, 44), height: max(height + pull.height, 44))
            .contentShape(Rectangle())
            .onTapGesture(perform: tapped)
            // Measured on the screen: this view moves with the finger, which halved the distance.
            .gesture(DragGesture(coordinateSpace: .global).onChanged { drag = $0.translation }.onEnded { drag = .zero; moved($0.translation) })
            .overlay(alignment: .bottomTrailing) {
                if resizes {
                    Circle().fill(.white).overlay(Circle().stroke(Color.accentColor, lineWidth: 2)).frame(width: 18, height: 18)
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                        // In screen coordinates: the handle itself moves while it is dragged.
                        .gesture(DragGesture(coordinateSpace: .global).onChanged { pull = $0.translation }.onEnded { pull = .zero; resized($0.translation) })
                        .offset(x: 22, y: 22)
                        .accessibilityLabel("Resize")
                }
            }
            .offset(x: drag.width + pull.width / 2, y: drag.height + pull.height / 2)
    }
}
