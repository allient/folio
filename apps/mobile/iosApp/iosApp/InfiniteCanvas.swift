import PencilKit
import SwiftUI
import Shared

/// The part of the canvas on screen, as pins store it: its middle in reference pages and the zoom, 1 being one page wide.
final class CanvasViewport {
    weak var canvas: PKCanvasView?
    var size = CGSize(width: 1000, height: 1600)
    var origin = CGPoint.zero

    var current: (x: Float, y: Float, zoom: Float)? {
        guard let canvas, canvas.bounds.width > 0 else { return nil }
        let scale = canvas.zoomScale
        return (Float(((canvas.contentOffset.x + canvas.bounds.width / 2) / scale - origin.x) / size.width),
                Float(((canvas.contentOffset.y + canvas.bounds.height / 2) / scale - origin.y) / size.height),
                Float(scale * size.width / canvas.bounds.width))
    }

    func jump(to pin: CanvasPin) {
        guard let canvas, canvas.bounds.width > 0 else { return }
        canvas.zoomScale = min(max(CGFloat(pin.zoom) * canvas.bounds.width / size.width, canvas.minimumZoomScale), canvas.maximumZoomScale)
        let scale = canvas.zoomScale
        canvas.contentOffset = CGPoint(x: (origin.x + CGFloat(pin.x) * size.width) * scale - canvas.bounds.width / 2,
                                       y: (origin.y + CGFloat(pin.y) * size.height) * scale - canvas.bounds.height / 2)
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
        Menu("Pins", systemImage: "pin") {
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
        }
        .alert("Pin name", isPresented: $naming) {
            TextField("Pin name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Save") { save() }
        }
    }

    private func save() {
        if let editing {
            library.core.savePin(noteId: noteId, id: editing.id, name: name, x: editing.x, y: editing.y, zoom: editing.zoom)
        } else if let view = viewport.current {
            library.core.savePin(noteId: noteId, id: "", name: name, x: view.x, y: view.y, zoom: view.zoom)
        }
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
        coordinator.save = { library.core.saveStrokes(noteId: noteId, pageId: page.id, strokes: $0) }
        surface.listener = coordinator

        let strokes = library.core.strokes(noteId: noteId, pageId: page.id)
        // Room for what is there already, and four reference pages more on every side.
        let points = strokes.flatMap { $0.points }
        let pins = library.core.notebook(id: noteId)?.pins ?? []
        let left = floor(Double((points.map(\.x) + pins.map(\.x)).min() ?? 0).clamped) - 4
        let top = floor(Double((points.map(\.y) + pins.map(\.y)).min() ?? 0).clamped) - 4
        let right = ceil(Double((points.map(\.x) + pins.map(\.x)).max() ?? 1).clamped) + 4
        let bottom = ceil(Double((points.map(\.y) + pins.map(\.y)).max() ?? 1).clamped) + 4
        let size = CGSize(width: 1000, height: 1600)
        let origin = CGPoint(x: -left * size.width, y: -top * size.height)
        surface.world = (size, origin)
        viewport.canvas = canvas
        viewport.origin = origin
        viewport.size = size
        canvas.contentSize = CGSize(width: (right - left) * size.width, height: (bottom - top) * size.height)
        canvas.minimumZoomScale = 0.05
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
        context.coordinator.paper.page = library.core.notebook(id: noteId)?.pages.first
        context.coordinator.paper.setNeedsDisplay()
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
        let ink = (paper?.dark == true ? UIColor.white : UIColor.black).withAlphaComponent(0.18)
        ink.setFill()
        let firstX = corner.x - ceil(corner.x / gap) * gap, firstY = corner.y - ceil(corner.y / gap) * gap
        if pattern == "dots" {
            for x in stride(from: firstX, through: bounds.width, by: gap) {
                for y in stride(from: firstY, through: bounds.height, by: gap) {
                    context.fillEllipse(in: CGRect(x: x - 1.5, y: y - 1.5, width: 3, height: 3))
                }
            }
        } else if pattern == "lines" || pattern == "grid" || pattern == "graph" {
            for y in stride(from: firstY, through: bounds.height, by: gap) { context.fill(CGRect(x: 0, y: y, width: bounds.width, height: 1)) }
            if pattern != "lines" {
                for x in stride(from: firstX, through: bounds.width, by: gap) { context.fill(CGRect(x: x, y: 0, width: 1, height: bounds.height)) }
            }
        } else if pattern == "sheet" {
            context.stroke(CGRect(x: corner.x, y: corner.y, width: pageSize.width * zoom, height: pageSize.height * zoom))
        }
        if let page {
            context.saveGState()
            context.translateBy(x: corner.x, y: corner.y)
            drawPageObjects(page, size: CGSize(width: pageSize.width * zoom, height: pageSize.height * zoom), locked: true)
            context.restoreGState()
        }
    }
}

struct CanvasPaperMenu: View {
    let template: String
    let apply: (String) -> Void

    var body: some View {
        let paper = InfinitePaper.companion.parse(template: template) ?? InfinitePaper(pattern: "dots", color: "white", spacing: 3)
        Menu("Paper", systemImage: "doc.text") {
            Picker("Pattern", selection: Binding(get: { paper.pattern }, set: { apply(InfinitePaper(pattern: $0, color: paper.color, spacing: paper.spacing).template_) })) {
                ForEach([("blank", "Blank"), ("dots", "Dots"), ("lines", "Lines"), ("grid", "Wide grid"), ("graph", "Graph"), ("sheet", "Sheet")], id: \.0) { Text($0.1).tag($0.0) }
            }
            Picker("Colour", selection: Binding(get: { paper.color }, set: { apply(InfinitePaper(pattern: paper.pattern, color: $0, spacing: paper.spacing).template_) })) {
                ForEach([("white", "White"), ("beige", "Beige"), ("dark", "Dark gray")], id: \.0) { Text($0.1).tag($0.0) }
            }
        }
    }
}
