import UIKit
import PencilKit
import Shared

/// The iPad ink canvas: PencilKit behind the shared `InkSurface` interface. Strokes cross the boundary as page
/// fractions (0..1 across and down) so a notebook written here opens on any screen and on Android.
/// A canvas that says when it has a size: strokes are page fractions, so they can only be placed then.
final class PageCanvasView: PKCanvasView {
    var onLayout: () -> Void = {}
    var onLeave: () -> Void = {}
    override func layoutSubviews() { super.layoutSubviews(); onLayout() }
    override func willMove(toWindow newWindow: UIWindow?) {
        super.willMove(toWindow: newWindow)
        if newWindow == nil { onLeave() }
    }
}

final class PencilInkSurface: NSObject, InkSurface, PKCanvasViewDelegate {
    let canvas = PageCanvasView()
    /// One picker for every page, so the pen chosen on one is the pen on the next.
    private static let sharedPicker = PKToolPicker()
    private var picker: PKToolPicker { Self.sharedPicker }
    private var pending: [NativeStroke]?
    private var wantsPicker = false
    private var silent = false
    private let hold = HoldWatcher()
    /// How many strokes the canvas had, to tell a newly written one from an erase or an undo.
    private var strokeCount = 0
    /// Stroke widths are in the notebook's 600-unit page width.
    private let pageUnits: CGFloat = 600

    /// Set on an infinite canvas, where a page is a region of a much larger surface: its size and where its corner is.
    var world: (page: CGSize, origin: CGPoint)?
    var onViewportChange: () -> Void = {}

    var nativeView: Any { canvas }
    var listener: InkSurfaceListener?
    var tool: InkTool = InkTool(kind: .pen, color: Int32(bitPattern: 0xFF1E2B28), width: 2.5) {
        didSet { apply(tool) }
    }

    override init() {
        super.init()
        canvas.delegate = self
        canvas.addGestureRecognizer(hold)
        canvas.drawingPolicy = .anyInput
        canvas.backgroundColor = .clear
        canvas.isOpaque = false
        // Paper is white in both appearances, so ink keeps its colour.
        canvas.overrideUserInterfaceStyle = .light
        canvas.onLayout = { [weak self] in self?.laidOut() }
        // The tool picker follows the first responder, so it must be given up when the page leaves the screen.
        canvas.onLeave = { [weak self] in
            guard let self else { return }
            picker.setVisible(false, forFirstResponder: canvas)
            canvas.resignFirstResponder()
        }
        apply(tool)
    }

    func showToolPicker() { wantsPicker = true }

    private func laidOut() {
        guard canvas.bounds.width > 0 else { return }
        // A page is as large as its view at zoom 1; an infinite canvas sets its own content size.
        if world == nil, canvas.zoomScale == 1, canvas.contentSize != canvas.bounds.size { canvas.contentSize = canvas.bounds.size }
        if let strokes = pending { pending = nil; show(strokes: strokes) }
        if wantsPicker, canvas.window != nil {
            wantsPicker = false
            picker.addObserver(canvas)
            picker.setVisible(true, forFirstResponder: canvas)
            canvas.becomeFirstResponder()
        }
    }

    private var scale: CGFloat { size.width / pageUnits }
    private var size: CGSize { world?.page ?? CGSize(width: max(canvas.bounds.width, 1), height: max(canvas.bounds.height, 1)) }

    private func apply(_ tool: InkTool) {
        switch tool.kind {
        case .eraser: canvas.tool = PKEraserTool(.bitmap)
        case .highlighter: canvas.tool = PKInkingTool(.marker, color: Self.color(tool.color), width: CGFloat(tool.width) * scale)
        default: canvas.tool = PKInkingTool(.pen, color: Self.color(tool.color), width: CGFloat(tool.width) * scale)
        }
    }

    private static func color(_ argb: Int32) -> UIColor {
        let value = UInt32(bitPattern: argb)
        return UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                       blue: CGFloat(value & 255) / 255, alpha: CGFloat((value >> 24) & 255) / 255)
    }

    private static func argb(_ color: UIColor) -> Int32 {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.getRed(&r, green: &g, blue: &b, alpha: &a)
        let value = (UInt32(a * 255) << 24) | (UInt32(r * 255) << 16) | (UInt32(g * 255) << 8) | UInt32(b * 255)
        return Int32(bitPattern: value)
    }

    func show(strokes: [NativeStroke]) {
        guard canvas.bounds.width > 0 else { pending = strokes; return }
        silent = true
        canvas.drawing = Self.drawing(strokes, size: size, origin: world?.origin ?? .zero)
        strokeCount = canvas.drawing.strokes.count
        silent = false
    }

    /// Stored strokes as a PencilKit drawing of a page of [size].
    static func drawing(_ strokes: [NativeStroke], size: CGSize, origin: CGPoint = .zero) -> PKDrawing {
        let scale = max(size.width, 1) / 600
        return PKDrawing(strokes: strokes.compactMap { stroke -> PKStroke? in
            guard !stroke.points.isEmpty else { return nil }
            let width = CGFloat(stroke.width) * scale
            let points = stroke.points.map { point in
                PKStrokePoint(location: CGPoint(x: origin.x + CGFloat(point.x) * size.width, y: origin.y + CGFloat(point.y) * size.height),
                              timeOffset: TimeInterval(point.elapsedMillis) / 1000, size: CGSize(width: width, height: width),
                              opacity: 1, force: CGFloat(point.pressure), azimuth: 0, altitude: .pi / 2)
            }
            let path = PKStrokePath(controlPoints: points, creationDate: Date())
            let kind: PKInk.InkType = stroke.brush == "Highlighter" ? .marker : .pen
            return PKStroke(ink: PKInk(kind, color: Self.color(stroke.color)), path: path)
        })
    }

    func strokes() -> [NativeStroke] {
        let size = self.size
        let origin = world?.origin ?? .zero
        // A stroke the lasso moved carries a transform, and one the eraser cut carries a mask.
        return canvas.drawing.strokes.flatMap { stroke -> [NativeStroke] in
            let pieces: [[PKStrokePoint]] = stroke.mask == nil
                ? [Array(stroke.path)]
                : stroke.maskedPathRanges.map { Array(stroke.path.interpolatedPoints(in: $0, by: .parametricStep(1))) }
            return pieces.filter { !$0.isEmpty }.map { piece in
                let points: [InkPoint] = piece.map { point in
                    let location = point.location.applying(stroke.transform)
                    return InkPoint(x: Float((location.x - origin.x) / size.width), y: Float((location.y - origin.y) / size.height),
                                    pressure: Float(min(max(point.force, 0), 1)), elapsedMillis: Int64(point.timeOffset * 1000))
                }
                let width = piece.first.map { Float($0.size.width / scale) } ?? 2.5
                return NativeStroke(brush: stroke.ink.inkType == .marker ? "Highlighter" : "Pen",
                                    color: Self.argb(stroke.ink.color), width: width, points: points)
            }
        }
    }

    func undo() { canvas.undoManager?.undo(); changed() }
    func redo() { canvas.undoManager?.redo(); changed() }
    func canUndo() -> Bool { canvas.undoManager?.canUndo ?? false }
    func canRedo() -> Bool { canvas.undoManager?.canRedo ?? false }
    func close() { listener = nil; canvas.delegate = nil; picker.removeObserver(canvas); picker.setVisible(false, forFirstResponder: canvas) }

    func scrollViewDidScroll(_ scrollView: UIScrollView) { onViewportChange() }
    func scrollViewDidZoom(_ scrollView: UIScrollView) { onViewportChange() }
    func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) {
        guard !silent else { return }
        let written = canvas.drawing.strokes.count == strokeCount + 1
        strokeCount = canvas.drawing.strokes.count
        // Undo and redo also add strokes; a gesture only answers the pen.
        let replaying = canvas.undoManager?.isUndoing == true || canvas.undoManager?.isRedoing == true
        if written, !replaying, !(canvas.tool is PKEraserTool),
           let result = PenGestures.apply(to: canvas.drawing, held: hold.held, zoom: canvas.zoomScale) {
            replace(with: result)
        }
        changed()
    }

    /// Puts [drawing] on the canvas as one undoable step.
    private func replace(with drawing: PKDrawing) {
        let old = canvas.drawing
        canvas.undoManager?.registerUndo(withTarget: self) { surface in
            surface.replace(with: old)
            surface.changed()
        }
        silent = true
        canvas.drawing = drawing
        silent = false
        strokeCount = drawing.strokes.count
    }
    private func changed() { listener?.strokesChanged(strokes: strokes()) }
}
