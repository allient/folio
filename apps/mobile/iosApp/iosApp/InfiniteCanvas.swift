import PencilKit
import SwiftUI
import Shared

/// The part of the canvas on screen, as pins store it: its middle in reference pages and the zoom, 1 being one page wide.
final class CanvasViewport {
    weak var canvas: PKCanvasView?
    var size = CGSize(width: 1000, height: 1600)
    var origin = CGPoint.zero
    /// The box around the ink and the objects, in reference pages; null when there is nothing.
    var content: () -> CGRect = { .null }

    var current: (x: Float, y: Float, zoom: Float)? {
        guard let canvas, canvas.bounds.width > 0 else { return nil }
        let scale = canvas.zoomScale
        return (Float(((canvas.contentOffset.x + canvas.bounds.width / 2) / scale - origin.x) / size.width),
                Float(((canvas.contentOffset.y + canvas.bounds.height / 2) / scale - origin.y) / size.height),
                Float(scale * size.width / canvas.bounds.width))
    }

    func jump(to pin: CanvasPin) { go(x: CGFloat(pin.x), y: CGFloat(pin.y), zoom: CGFloat(pin.zoom)) }

    func go(x: CGFloat, y: CGFloat, zoom: CGFloat) {
        guard let canvas, canvas.bounds.width > 0 else { return }
        canvas.zoomScale = min(max(zoom * canvas.bounds.width / size.width, canvas.minimumZoomScale), canvas.maximumZoomScale)
        let scale = canvas.zoomScale
        canvas.contentOffset = CGPoint(x: (origin.x + x * size.width) * scale - canvas.bounds.width / 2,
                                       y: (origin.y + y * size.height) * scale - canvas.bounds.height / 2)
    }
}

extension CanvasViewport {
    /// Shows everything on the canvas, or the first page when it is empty.
    func locate() {
        guard let canvas, canvas.bounds.width > 0 else { return }
        let box = content()
        guard !box.isNull else { return go(x: 0.5, y: 0.5, zoom: 1) }
        let page = CGSize(width: box.width * size.width, height: box.height * size.height)
        let fit = min(canvas.bounds.width / max(page.width, 1), canvas.bounds.height / max(page.height, 1)) * 0.9
        go(x: box.midX, y: box.midY, zoom: min(fit * size.width / canvas.bounds.width, 1))
    }
}

/// Pins of the canvas: keep the current view under a name and go back to it.
struct PinsMenu: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    let viewport: CanvasViewport
    @State private var naming = false
    @State private var name = ""
    @State private var editing: CanvasPin?

    var body: some View {
        let pins = library.core.notebook(id: noteId)?.pins ?? []
        Menu("Pins", systemImage: "pin") { MenuInk {
            Button("Pin current view", systemImage: "plus") {
                editing = nil
                name = String(localized: "Pin \(pins.count + 1)")
                naming = true
            }
            ForEach(pins, id: \.id) { pin in
                Menu(pin.name) {
                    Button("Go there", systemImage: "arrow.up.forward") { viewport.jump(to: pin) }
                    Button("Rename", systemImage: "pencil") { editing = pin; name = pin.name; naming = true }
                    Button("Delete", systemImage: "trash", role: .destructive) { library.core.deletePin(noteId: noteId, id: pin.id) }
                }
            }
        } }
        .tint(Color.sage)
        .alert("Pin name", isPresented: $naming) {
            TextField("Pin name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Save") { save() }
        }
        .tint(Color.primary) // The alert is glass over the page.
    }

    private func save() {
        if let editing {
            library.core.savePin(noteId: noteId, id: editing.id, name: name, x: editing.x, y: editing.y, zoom: editing.zoom)
        } else if let view = viewport.current {
            library.core.savePin(noteId: noteId, id: "", name: name, x: view.x, y: view.y, zoom: view.zoom)
        }
    }
}

/// A map of everything written, with the part on screen framed; a tap goes there. The menu sets the zoom.
struct CanvasNavigator: View {
    let library: IosLibrary
    let noteId: String
    let pageId: String
    let viewport: CanvasViewport
    @AppStorage("canvas-map-shown") private var shown = true
    @State private var zooming = false

    private static let side: CGFloat = 160

    var body: some View {
        let map = shown ? drawn() : CanvasMap()
        TimelineView(.periodic(from: .now, by: 0.4)) { _ in
            let view = viewport.current
            VStack(alignment: .trailing, spacing: 6) {
                if shown, let view, let canvas = viewport.canvas { picture(map, view: view, canvas: canvas) }
                HStack(spacing: 8) {
                    Button("Map", systemImage: "map") { shown.toggle() }.labelStyle(.iconOnly)
                    Button("Back to content", systemImage: "scope") { viewport.locate() }.labelStyle(.iconOnly)
                    Button { zooming = true } label: { Text(verbatim: "\(Int(((view?.zoom ?? 1) * 100).rounded())) %").monospacedDigit() }
                        .accessibilityLabel("Zoom")
                        .popover(isPresented: $zooming) { CanvasZoomPanel(viewport: viewport) }
                }
                .padding(8).background(.bar, in: Capsule())
            }
        }
        .padding()
    }

    /// A few points of up to 500 strokes, the pictures, notes and texts, and the pins, in reference pages.
    private func drawn() -> CanvasMap {
        var map = CanvasMap()
        let note = library.notebook(id: noteId)
        map.pins = (note?.pins ?? []).map { CGPoint(x: CGFloat($0.x), y: CGFloat($0.y)) }
        guard let page = note?.pages.first(where: { $0.id == pageId }) else { return map }
        let strokes = library.visibleStrokes(noteId: noteId, pageId: pageId)
        let every = max(strokes.count / 500, 1)
        var lines: [Int32: Path] = [:]
        for index in stride(from: 0, to: strokes.count, by: every) {
            let stroke = strokes[index]
            let points = stroke.points
            lines[stroke.color, default: Path()].addLines(Swift.stride(from: 0, to: points.count, by: max(points.count / 16, 1)).map {
                CGPoint(x: CGFloat(points[$0].x), y: CGFloat(points[$0].y))
            })
        }
        map.lines = lines.map { (Color(argb: $0.key), $0.value) }
        map.objects = objectFrames(page, size: CGSize(width: 1, height: 1), locked: true).map(\.frame)
        return map
    }

    private func picture(_ map: CanvasMap, view: (x: Float, y: Float, zoom: Float), canvas: PKCanvasView) -> some View {
        // In page widths, so that both directions share one scale.
        let tall = viewport.size.height / viewport.size.width
        let width = 1 / CGFloat(view.zoom)
        let height = width * canvas.bounds.height / max(canvas.bounds.width, 1)
        let screen = CGRect(x: CGFloat(view.x) - width / 2, y: CGFloat(view.y) * tall - height / 2, width: width, height: height)
        let stretch = CGAffineTransform(scaleX: 1, y: tall)
        var all = screen
        for (_, line) in map.lines where !line.isEmpty { all = all.union(line.boundingRect.applying(stretch)) }
        for box in map.objects { all = all.union(box.applying(stretch)) }
        for pin in map.pins { all = all.union(CGRect(origin: pin.applying(stretch), size: CGSize(width: 0.01, height: 0.01))) }
        let scale = Self.side / max(all.width, all.height)
        let place = stretch.concatenating(CGAffineTransform(translationX: -all.minX, y: -all.minY)).concatenating(CGAffineTransform(scaleX: scale, y: scale))
        return Canvas { context, _ in
            for box in map.objects { context.fill(Path(box.applying(place)), with: .color(.gray.opacity(0.4))) }
            for (color, line) in map.lines { context.stroke(line.applying(place), with: .color(color), lineWidth: 1) }
            for pin in map.pins {
                let at = pin.applying(place)
                context.fill(Path(ellipseIn: CGRect(x: at.x - 3, y: at.y - 3, width: 6, height: 6)), with: .color(.sage))
            }
            let frame = Path(CGRect(x: (screen.minX - all.minX) * scale, y: (screen.minY - all.minY) * scale, width: screen.width * scale, height: screen.height * scale))
            context.fill(frame, with: .color(.accentColor.opacity(0.12)))
            context.stroke(frame, with: .color(.accentColor), lineWidth: 2)
        }
        .frame(width: all.width * scale, height: all.height * scale)
        .contentShape(Rectangle())
        .onTapGesture { at in
            viewport.go(x: at.x / scale + all.minX, y: (at.y / scale + all.minY) / tall, zoom: CGFloat(view.zoom))
        }
        // The canvas's own paper, or dark ink could not be seen in the dark theme.
        .padding(6).background(Color(argb: InfinitePaper.companion.parse(template: library.notebook(id: noteId)?.pages.first?.template_ ?? "")?.background ?? -1),
                               in: RoundedRectangle(cornerRadius: 10))
        .overlay(RoundedRectangle(cornerRadius: 10).stroke(Color(.separator)))
    }
}

private struct CanvasMap {
    var lines: [(Color, Path)] = []
    var objects: [CGRect] = []
    var pins: [CGPoint] = []
}

/// Zoom of the canvas, with Android's steps and levels, and the zoom every canvas opens at.
private struct CanvasZoomPanel: View {
    let viewport: CanvasViewport
    @State private var zoom: Double
    @AppStorage("canvas-opening-zoom") private var opening = 1.0
    private static let levels = [0.01, 0.12, 0.5, 1, 2, 5]
    private static let range = 0.01...5.0

    init(viewport: CanvasViewport) {
        self.viewport = viewport
        _zoom = State(initialValue: Double(viewport.current?.zoom ?? 1))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack {
                // Below 50 % a step halves or doubles the zoom; above it moves 25 points.
                Button("Zoom out", systemImage: "minus") { set(zoom > 0.5 ? zoom - 0.25 : zoom / 2) }.disabled(zoom <= Self.range.lowerBound * 1.01)
                Spacer()
                Text(verbatim: percent(zoom)).font(.title.weight(.semibold)).monospacedDigit()
                Spacer()
                Button("Zoom in", systemImage: "plus") { set(zoom < 0.5 ? zoom * 2 : zoom + 0.25) }.disabled(zoom >= Self.range.upperBound * 0.99)
            }
            .labelStyle(.iconOnly).buttonStyle(.bordered).buttonBorderShape(.circle).controlSize(.large)
            // Logarithmic: 1 % to 10 % takes as much travel as 10 % to 100 %.
            Slider(value: Binding(get: { log(zoom) }, set: { set(exp($0)) }), in: log(Self.range.lowerBound)...log(Self.range.upperBound))
                .accessibilityLabel("Zoom").accessibilityValue(percent(zoom))
            levels(zoom, set)
            Divider()
            Text("Zoom when a canvas opens").font(.subheadline)
            levels(opening) { opening = $0 }
        }
        .padding(20)
        .frame(width: 400)
        .presentationBackground(Color(.systemGroupedBackground))
    }

    private func percent(_ value: Double) -> String { "\(Int((value * 100).rounded())) %" }

    private func levels(_ current: Double, _ pick: @escaping (Double) -> Void) -> some View {
        HStack(spacing: 6) {
            ForEach(Self.levels, id: \.self) { level in
                let chosen = abs(current - level) <= level * 0.02
                Button { pick(level) } label: {
                    Text(verbatim: percent(level)).font(.footnote).lineLimit(1).frame(maxWidth: .infinity, minHeight: 36)
                        .foregroundStyle(chosen ? Color.white : .primary)
                        .background(chosen ? Color.paperSage : Color(.tertiarySystemFill), in: Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(chosen ? .isSelected : [])
            }
        }
    }

    private func set(_ value: Double) {
        zoom = min(max(value, Self.range.lowerBound), Self.range.upperBound)
        guard let view = viewport.current else { return }
        viewport.go(x: CGFloat(view.x), y: CGFloat(view.y), zoom: zoom)
    }
}

/// A surface without edges. Points are stored as on Android: fractions of a reference page (its height 1.6 times its
/// width), free to be negative or beyond 1.
struct InfiniteCanvas: UIViewRepresentable {
    let library: LibraryModel
    let noteId: String
    let page: NotebookPage
    let revision: Int
    let viewport: CanvasViewport

    final class Coordinator: NSObject, InkSurfaceListener {
        let surface = PencilInkSurface()
        var inkVersion = 0
        let paper = CanvasPaperView()
        var save: ([NativeStroke]) -> Void = { _ in }
        func strokesChanged(strokes: [NativeStroke]) { save(strokes) }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Self.Context) -> UIView {
        let coordinator = context.coordinator
        let surface = coordinator.surface
        let canvas = surface.canvas
        let paper = coordinator.paper
        coordinator.inkVersion = library.inkVersion
        coordinator.save = { library.core.saveStrokes(noteId: noteId, pageId: page.id, strokes: $0) }
        surface.listener = coordinator
        surface.activeLayer = { library.core.activeLayer(noteId: noteId, pageId: page.id) }

        let strokes = library.core.strokes(noteId: noteId, pageId: page.id)
        // Room for what is there already, and four reference pages more on every side.
        let points = strokes.flatMap { $0.points }
        let objects = objectFrames(page, size: CGSize(width: 1, height: 1)).map(\.frame)
        let pins = library.core.notebook(id: noteId)?.pins ?? []
        let left = floor(Double((points.map(\.x) + pins.map(\.x) + objects.map { Float($0.minX) }).min() ?? 0).clamped) - 4
        let top = floor(Double((points.map(\.y) + pins.map(\.y) + objects.map { Float($0.minY) }).min() ?? 0).clamped) - 4
        let right = ceil(Double((points.map(\.x) + pins.map(\.x) + objects.map { Float($0.maxX) }).max() ?? 1).clamped) + 4
        let bottom = ceil(Double((points.map(\.y) + pins.map(\.y) + objects.map { Float($0.maxY) }).max() ?? 1).clamped) + 4
        let size = CGSize(width: 1000, height: 1600)
        let origin = CGPoint(x: -left * size.width, y: -top * size.height)
        surface.world = (size, origin)
        viewport.canvas = canvas
        viewport.origin = origin
        viewport.size = size
        viewport.content = {
            var box = CGRect.null
            for stroke in library.core.visibleStrokes(noteId: noteId, pageId: page.id) {
                for point in stroke.points { box = box.union(CGRect(x: CGFloat(point.x), y: CGFloat(point.y), width: 0, height: 0)) }
            }
            guard let now = library.core.notebook(id: noteId)?.pages.first else { return box }
            return objectFrames(now, size: CGSize(width: 1, height: 1), locked: true).reduce(box) { $0.union($1.frame) }
        }
        canvas.contentSize = CGSize(width: (right - left) * size.width, height: (bottom - top) * size.height)
        canvas.minimumZoomScale = 0.01
        canvas.maximumZoomScale = 5
        canvas.contentInsetAdjustmentBehavior = .never

        paper.pageSize = size
        paper.origin = origin
        paper.canvas = canvas
        paper.paper = InfinitePaper.companion.parse(template: page.template_)
        paper.page = page
        canvas.insertSubview(paper, at: 0)
        canvas.overrideUserInterfaceStyle = paper.paper?.dark == true ? .dark : .light
        surface.onViewportChange = { [weak paper] in paper?.follow() }
        surface.show(strokes: strokes)
        surface.showToolPicker()

        // Once it has a size: the reference page across the screen, or all the ink when there is some.
        let laidOut = canvas.onLayout
        var placed = false
        canvas.onLayout = { [weak canvas, weak paper] in
            laidOut()
            guard let canvas, let paper, canvas.bounds.width > 0 else { return }
            if !placed {
                placed = true
                let opening = UserDefaults.standard.float(forKey: "canvas-opening-zoom")
                canvas.zoomScale = canvas.bounds.width / size.width * CGFloat(opening > 0 ? opening : 1)
                let start = points.isEmpty ? CGPoint.zero
                    : CGPoint(x: CGFloat(points.map(\.x).min()!) * size.width - 40, y: CGFloat(points.map(\.y).min()!) * size.height - 40)
                canvas.contentOffset = CGPoint(x: (origin.x + min(start.x, 0)) * canvas.zoomScale, y: (origin.y + min(start.y, 0)) * canvas.zoomScale)
            }
            paper.follow()
        }
        return canvas
    }

    func updateUIView(_ uiView: UIView, context: Self.Context) {
        let now = library.core.notebook(id: noteId)?.pages.first
        let paper = InfinitePaper.companion.parse(template: now?.template_ ?? "")
        context.coordinator.paper.page = now
        // The paper changes in place: a new canvas would lose the view the person was on.
        context.coordinator.paper.paper = paper
        context.coordinator.surface.canvas.overrideUserInterfaceStyle = paper?.dark == true ? .dark : .light
        context.coordinator.paper.setNeedsDisplay()
        guard context.coordinator.inkVersion != library.inkVersion else { return }
        context.coordinator.inkVersion = library.inkVersion
        context.coordinator.surface.show(strokes: library.core.strokes(noteId: noteId, pageId: page.id))
    }

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) { coordinator.surface.close() }
}

private extension Double {
    /// A damaged point far away must not make a surface nothing can scroll.
    var clamped: Double { min(max(self, -40), 40) }
}

/// The paper pattern and the page's objects under the ink, drawn for the part on screen.
final class CanvasPaperView: UIView {
    var pageSize = CGSize(width: 1000, height: 1600)
    var origin = CGPoint.zero
    var paper: InfinitePaper?
    var page: NotebookPage?
    weak var canvas: PKCanvasView?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        contentMode = .redraw
    }

    required init?(coder: NSCoder) { fatalError() }

    func follow() {
        guard let canvas else { return }
        frame = CGRect(origin: canvas.contentOffset, size: canvas.bounds.size)
        canvas.sendSubviewToBack(self)
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        guard let canvas, let context = UIGraphicsGetCurrentContext() else { return }
        let zoom = canvas.zoomScale
        let background = UInt32(bitPattern: paper?.background ?? -1)
        UIColor(red: CGFloat((background >> 16) & 255) / 255, green: CGFloat((background >> 8) & 255) / 255,
                blue: CGFloat(background & 255) / 255, alpha: 1).setFill()
        context.fill(bounds)
        // Where the reference page's corner is in this view.
        let corner = CGPoint(x: origin.x * zoom - frame.minX, y: origin.y * zoom - frame.minY)
        let pattern = paper?.pattern ?? "dots"
        var gap = CGFloat(paper?.gapFraction ?? 0.03) * pageSize.width * zoom
        while gap > 0 && gap < 8 { gap *= 2 }
        // Android's greys, and its major lines on every fifth of a sheet.
        let marks = PagePaper.shared.canvasMarks(color: paper?.color ?? "white", preview: false)
        let dot = UIColor(Color(argb: marks.dot)), rule = UIColor(Color(argb: marks.rule)), major = UIColor(Color(argb: marks.major))
        let firstX = corner.x - ceil(corner.x / gap) * gap, firstY = corner.y - ceil(corner.y / gap) * gap
        func line(_ at: CGFloat, from start: CGFloat) -> UIColor { pattern == "sheet" && Int(((at - start) / gap).rounded()) % 5 == 0 ? major : rule }
        if pattern == "dots" {
            dot.setFill()
            for x in stride(from: firstX, through: bounds.width, by: gap) {
                for y in stride(from: firstY, through: bounds.height, by: gap) {
                    context.fillEllipse(in: CGRect(x: x - 1.5, y: y - 1.5, width: 3, height: 3))
                }
            }
        } else if pattern != "blank" {
            for y in stride(from: firstY, through: bounds.height, by: gap) {
                line(y, from: corner.y).setFill()
                context.fill(CGRect(x: 0, y: y, width: bounds.width, height: 1))
            }
            if pattern != "lines" {
                for x in stride(from: firstX, through: bounds.width, by: gap) {
                    line(x, from: corner.x).setFill()
                    context.fill(CGRect(x: x, y: 0, width: 1, height: bounds.height))
                }
            }
        }
        if let page {
            context.saveGState()
            context.translateBy(x: corner.x, y: corner.y)
            drawPageObjects(page, size: CGSize(width: pageSize.width * zoom, height: pageSize.height * zoom), locked: true)
            context.restoreGState()
        }
    }
}

/// The canvas's paper: pattern, colour (its own or any other) and spacing.
struct CanvasPaperPanel: View {
    @State var paper: InfinitePaper
    let apply: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    init(template: String, apply: @escaping (String) -> Void) {
        _paper = State(initialValue: InfinitePaper.companion.parse(template: template) ?? InfinitePaper(pattern: "blank", color: "white", spacing: 3))
        self.apply = apply
    }

    var body: some View {
        NavigationStack {
            Form {
                Picker("Pattern", selection: Binding(get: { paper.pattern }, set: { set(pattern: $0) })) {
                    ForEach([("blank", "Blank"), ("dots", "Dots"), ("lines", "Lines"), ("grid", "Wide grid"), ("graph", "Graph"), ("sheet", "Sheet")], id: \.0) {
                        Text(LocalizedStringKey($0.1)).tag($0.0)
                    }
                }
                Section("Colour") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 44))]) {
                        ForEach(IosPaperKt.paperPresets(), id: \.id) { preset in
                            Button { set(color: preset.id) } label: {
                                Circle().fill(Color(argb: InfinitePaper.companion.colorArgb(id: preset.id))).frame(width: 34, height: 34)
                                    .overlay(Circle().stroke(paper.color == preset.id ? Color.accentColor : Color(.separator), lineWidth: paper.color == preset.id ? 3 : 1))
                                    .frame(width: 44, height: 44)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(paperName(preset.id))
                            .accessibilityAddTraits(paper.color == preset.id ? .isSelected : [])
                        }
                    }
                    ColorPicker("Custom colour", selection: Binding(get: { Color(argb: paper.background) }, set: { set(color: PaperSheet.stored($0)) }), supportsOpacity: false)
                }
                if paper.pattern != "blank" {
                    Stepper("Spacing \(Int(paper.spacing))", value: Binding(get: { Int(paper.spacing) }, set: { set(spacing: Int32($0)) }), in: 1...8)
                }
            }
            .navigationTitle("Paper")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Color(.systemGroupedBackground))
    }

    private func set(pattern: String? = nil, color: String? = nil, spacing: Int32? = nil) {
        paper = InfinitePaper(pattern: pattern ?? paper.pattern, color: color ?? paper.color, spacing: spacing ?? paper.spacing)
        apply(paper.template_)
    }
}
