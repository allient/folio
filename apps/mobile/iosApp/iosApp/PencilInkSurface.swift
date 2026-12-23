import UIKit
import Combine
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
    /// The lasso makes the canvas a place to type (iPadOS 27): the keyboard came up over the page with the next panel.
    private let noKeyboard = UIView()
    override var inputView: UIView? { noKeyboard }
    private var typing: AnyCancellable?
    /// The ink a loop holds counts as a text field too, and brought a bar of suggested words over the page.
    private func hideSuggestions() {
        func focused(in view: UIView) -> UIView? { view.isFirstResponder ? view : view.subviews.lazy.compactMap { focused(in: $0) }.first }
        guard let field = focused(in: self), !(field.inputAssistantItem.leadingBarButtonGroups.isEmpty && field.inputAssistantItem.trailingBarButtonGroups.isEmpty) else { return }
        field.inputAssistantItem.leadingBarButtonGroups = []
        field.inputAssistantItem.trailingBarButtonGroups = []
        field.reloadInputViews()
    }
    /// From iPadOS 26 a drag to the right anywhere goes back a screen, and took strokes and page turns with it. A drag
    /// from the edge still goes back.
    override func didMoveToWindow() {
        super.didMoveToWindow()
        typing = window == nil ? nil : NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)
            .sink { [weak self] _ in self?.hideSuggestions() }
        guard window != nil, #available(iOS 26.0, *) else { return }
        var next: UIResponder? = self
        while let responder = next {
            if let screen = responder as? UIViewController, let stack = screen.navigationController {
                stack.interactiveContentPopGestureRecognizer?.isEnabled = false
                return
            }
            next = responder.next
        }
    }
}

final class PencilInkSurface: NSObject, InkSurface, InkSteps, PKCanvasViewDelegate {
    let canvas = PageCanvasView()
    /// The pens are Folio's own bar; this keeps the canvas on the one in the hand.
    private var following: AnyCancellable?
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
    /// The layer new ink goes on.
    var activeLayer: () -> String = { "ink" }
    /// Fingers never write here, whatever the setting: they scroll the pages.
    var pencilOnly = false
    /// The size the strokes were placed for: a page that changes size places them again.
    private var placed = CGSize.zero
    /// The drawing as it was when the eraser touched down.
    private var beforeErasing: PKDrawing?

    var nativeView: Any { canvas }
    var listener: InkSurfaceListener?
    var tool: InkTool = InkTool(kind: .pen, color: Int32(bitPattern: 0xFF1E2B28), width: 2.5) {
        didSet { apply(tool) }
    }

    override init() {
        super.init()
        canvas.delegate = self
        canvas.addGestureRecognizer(hold)
        canvas.addInteraction(PencilButtons.interaction())
        canvas.drawingPolicy = .anyInput
        canvas.backgroundColor = .clear
        canvas.isOpaque = false
        // Paper is white in both appearances, so ink keeps its colour.
        canvas.overrideUserInterfaceStyle = .light
        canvas.onLayout = { [weak self] in self?.laidOut() }
        canvas.onLeave = {}
        // The change is published before it is made.
        following = PenBox.shared.objectWillChange.receive(on: DispatchQueue.main).sink { [weak self] in self?.follow() }
    }

    func showToolPicker() { wantsPicker = true; follow() }

    private func follow() {
        guard wantsPicker else { return }
        let tool = PenBox.shared.tool(scale: scale)
        // Setting the lasso again lets go of what it holds.
        if !(tool is PKLassoTool && canvas.tool is PKLassoTool) { canvas.tool = tool }
        canvas.isRulerActive = PenBox.shared.ruler
        // With the Pan tool nothing writes and every finger, or the Pencil, moves the page.
        let panning = PenBox.shared.choice == .pan
        // Only on a change: setting any of these while a stroke is being drawn calls it off.
        let policy: PKCanvasViewDrawingPolicy = pencilOnly || panning || !PenBox.shared.fingersWrite ? .pencilOnly : .anyInput
        if canvas.drawingPolicy != policy { canvas.drawingPolicy = policy }
        if canvas.drawingGestureRecognizer.isEnabled == panning {
            canvas.drawingGestureRecognizer.isEnabled = !panning
            let touches: [UITouch.TouchType] = panning ? [.direct, .indirectPointer, .pencil] : [.direct, .indirectPointer]
            canvas.panGestureRecognizer.allowedTouchTypes = touches.map { NSNumber(value: $0.rawValue) }
        }
    }

    private var resizing = false
    private var settling: DispatchWorkItem?
    /// The page has settled in another size. Drawing the ink again leaves parts blank about one time in twenty, so whoever
    /// can puts a new canvas here instead.
    var resized: (() -> Void)?

    private func laidOut() {
        guard canvas.bounds.width > 0 else { return }
        // A page is as large as its view at zoom 1; an infinite canvas sets its own content size.
        if world == nil, pending == nil, placed != .zero, placed != canvas.bounds.size {
            if !resizing {
                // After the layout: PencilKit has not resized its own tiles yet and would leave the old ones blank.
                // Nothing is saved until then, as the ink still has the old size.
                resizing = true
                silent = true
                DispatchQueue.main.async { [weak self] in self?.resize() }
            }
        }
        if world == nil, canvas.zoomScale == 1, canvas.contentSize != canvas.bounds.size { canvas.contentSize = canvas.bounds.size }
        if let strokes = pending { pending = nil; show(strokes: strokes) }
        follow()
        if wantsPicker, canvas.window != nil, PenBox.shared.active == nil { PenBox.shared.active = self }
    }

    private func resize() {
        resizing = false
        silent = false
        let now = canvas.bounds.size
        guard now.width > 0, placed != .zero, placed != now else { return }
        canvas.zoomScale = 1
        canvas.contentSize = now
        refit(CGAffineTransform(scaleX: now.width / placed.width, y: now.height / placed.height))
        // While a change of size is animated PencilKit can still leave parts of the page blank: once it has settled, again.
        let count = strokeCount
        settling?.cancel()
        let settle = DispatchWorkItem { [weak self] in
            guard let self, placed == canvas.bounds.size, strokeCount == count, canvas.zoomScale == 1, beforeErasing == nil,
                  ![.began, .changed].contains(canvas.drawingGestureRecognizer.state) else { return }
            if let resized { resized() } else { refit(.identity) }
        }
        settling = settle
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5, execute: settle)
    }

    /// New strokes, not the same ones transformed: PencilKit takes those for unchanged and leaves the old picture.
    private func refit(_ grow: CGAffineTransform) {
        replaceAll(PKDrawing(strokes: canvas.drawing.strokes.map {
            PKStroke(ink: $0.ink, path: $0.path, transform: $0.transform.concatenating(grow), mask: $0.mask, randomSeed: $0.randomSeed)
        }))
    }

    /// Drops what the lasso holds: only a change of tool does that.
    func letGo() {
        guard let lasso = canvas.tool as? PKLassoTool else { return }
        canvas.tool = PKInkingTool(.pen)
        canvas.tool = lasso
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
        func byte(_ part: CGFloat) -> UInt32 { UInt32((min(max(part, 0), 1) * 255).rounded()) }
        let value = (byte(a) << 24) | (byte(r) << 16) | (byte(g) << 8) | byte(b)
        return Int32(bitPattern: value)
    }

    func show(strokes: [NativeStroke]) {
        guard canvas.bounds.width > 0 else { pending = strokes; return }
        replaceAll(Self.drawing(strokes, size: size, origin: world?.origin ?? .zero))
        repaint()
    }

    private func replaceAll(_ drawing: PKDrawing) {
        placed = canvas.bounds.size
        silent = true
        canvas.drawing = drawing
        // PencilKit's undo steps describe the drawing that was just replaced; undoing one now would take away the
        // wrong strokes.
        canvas.undoManager?.removeAllActions(withTarget: canvas)
        canvas.undoManager?.removeAllActions(withTarget: self)
        strokeCount = canvas.drawing.strokes.count
        silent = false
    }

    /// Stored strokes as a PencilKit drawing of a page of [size].
    static func drawing(_ strokes: [NativeStroke], size: CGSize, origin: CGPoint = .zero) -> PKDrawing {
        let scale = max(size.width, 1) / 600
        return PKDrawing(strokes: strokes.compactMap { stroke -> PKStroke? in
            guard !stroke.points.isEmpty else { return nil }
            let width = CGFloat(stroke.width) * scale
            let points = InkLook.points(stroke.points.map { CGPoint(x: origin.x + CGFloat($0.x) * size.width, y: origin.y + CGFloat($0.y) * size.height) },
                                        times: stroke.points.map { TimeInterval($0.elapsedMillis) / 1000 }, pressures: stroke.points.map(\.pressure),
                                        width: width, pen: Pen.named(stroke.brush))
            let path = PKStrokePath(controlPoints: points, creationDate: Date())
            let seed = UInt32.random(in: 1...UInt32.max)
            StrokeBrushes.names[seed] = stroke.brush
            StrokeBrushes.layers[seed] = stroke.layerId
            return PKStroke(ink: PKInk(Pen.named(stroke.brush).ink, color: Self.color(Pen.shown(stroke.color, stroke.brush))), path: path,
                            transform: .identity, mask: nil, randomSeed: seed)
        })
    }

    func strokes() -> [NativeStroke] {
        let size = world?.page ?? (placed == .zero ? self.size : placed)
        let scale = size.width / pageUnits
        let origin = world?.origin ?? .zero
        // A stroke the lasso moved carries a transform, and one the eraser cut carries a mask.
        return canvas.drawing.strokes.flatMap { stroke -> [NativeStroke] in
            let brush = StrokeBrushes.names[stroke.randomSeed] ?? Pen.of(stroke.ink.inkType).rawValue
            let pieces: [[PKStrokePoint]] = stroke.mask == nil
                ? [Array(stroke.path)]
                : stroke.maskedPathRanges.map { Array(stroke.path.interpolatedPoints(in: $0, by: .parametricStep(1))) }
            return pieces.filter { !$0.isEmpty }.map { piece in
                let look = InkLook.stored(piece, transform: stroke.transform, pen: Pen.named(brush))
                let points: [InkPoint] = zip(piece, look.pressures).map { point, pressure in
                    let location = point.location.applying(stroke.transform)
                    return InkPoint(x: Float((location.x - origin.x) / size.width), y: Float((location.y - origin.y) / size.height),
                                    pressure: pressure, elapsedMillis: Int64(point.timeOffset * 1000))
                }
                let result = NativeStroke(brush: brush, color: Pen.stored(Self.argb(stroke.ink.color), brush), width: Float(look.width / scale), points: points)
                result.layerId = StrokeBrushes.layers[stroke.randomSeed] ?? ""
                return result
            }
        }
    }

    func undo() { step { canvas.undoManager?.undo() } }
    func redo() { step { canvas.undoManager?.redo() } }
    /// A step can also be a change to the page's objects; the canvas is saved only when its own ink changed, or it would
    /// write back ink the page no longer has.
    private func step(_ run: () -> Void) {
        let old = canvas.drawing
        run()
        if canvas.drawing != old { changed(); repaint() }
    }
    private var repainting = false
    private var repaintWork: DispatchWorkItem?
    /// PencilKit can leave parts of a page blank after a change, with the ink still there. A zoom too small to see makes
    /// it draw every part again. Only at rest: never under a pen, a pinch or a scroll.
    /// The save that follows a change is what upsets it (7 of 41 undo steps cut, none without saving). Soon after the change
    /// this cures it; 0.2 s later it does not.
    private func repaint() {
        guard world == nil else { return }
        repaintWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard let self, canvas.window != nil, canvas.zoomScale == 1, idle else { return }
            let offset = canvas.contentOffset, most = canvas.maximumZoomScale
            repainting = true
            canvas.maximumZoomScale = max(most, 1.01)
            canvas.zoomScale = 1.01
            DispatchQueue.main.async {
                self.canvas.zoomScale = 1
                self.canvas.maximumZoomScale = most
                self.canvas.contentOffset = offset
                self.repainting = false
            }
        }
        repaintWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.05, execute: work)
    }
    private var idle: Bool {
        beforeErasing == nil && !canvas.isTracking && !canvas.isZooming && !canvas.isDragging && !canvas.isDecelerating
            && ![.began, .changed].contains(canvas.drawingGestureRecognizer.state)
    }
    func canUndo() -> Bool { canvas.undoManager?.canUndo ?? false }
    func canRedo() -> Bool { canvas.undoManager?.canRedo ?? false }
    func close() { finishErasing(); listener = nil; canvas.delegate = nil; following = nil }

    func scrollViewDidScroll(_ scrollView: UIScrollView) { if !repainting { onViewportChange() } }
    func scrollViewDidZoom(_ scrollView: UIScrollView) { if !repainting { onViewportChange() } }
    func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) {
        guard !silent else { return }
        PenBox.shared.active = self
        // The eraser's changes are looked at once it lifts.
        if beforeErasing != nil { return }
        let written = canvas.drawing.strokes.count == strokeCount + 1
        strokeCount = canvas.drawing.strokes.count
        // Undo and redo also add strokes; a gesture only answers the pen.
        let replaying = canvas.undoManager?.isUndoing == true || canvas.undoManager?.isRedoing == true
        if written, !replaying, canvas.tool is PKInkingTool, let last = canvas.drawing.strokes.last {
            StrokeBrushes.names[last.randomSeed] = PenBox.shared.pen.rawValue
            StrokeBrushes.layers[last.randomSeed] = activeLayer()
        }
        if written, !replaying, !(canvas.tool is PKEraserTool),
           let result = PenGestures.apply(to: canvas.drawing, held: hold.held, zoom: canvas.zoomScale) {
            if result.strokes.count < canvas.drawing.strokes.count {
                // A scribble that erased is one step: the stroke itself is taken back first, once PencilKit has noted it.
                DispatchQueue.main.async { [self] in
                    silent = true
                    canvas.undoManager?.undo()
                    silent = false
                    replace(with: result)
                    changed()
                }
                return
            }
            replace(with: result)
        }
        changed()
        repaint()
    }

    func canvasViewDidBeginUsingTool(_ canvasView: PKCanvasView) {
        guard PenBox.shared.choice == .eraser, beforeErasing == nil else { return }
        beforeErasing = canvas.drawing
        // The step back is registered here once it is known what goes: PencilKit's own would bring back the lasso's
        // loop, or redo what was taken from a layer that is not being erased.
        canvas.undoManager?.disableUndoRegistration()
    }
    func canvasViewDidEndUsingTool(_ canvasView: PKCanvasView) {
        guard beforeErasing != nil else { return }
        // PencilKit can hand over the changed drawing just after the tool lifts.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) { [weak self] in self?.finishErasing() }
    }

    private func finishErasing() {
        guard let old = beforeErasing else { return }
        beforeErasing = nil
        canvas.undoManager?.enableUndoRegistration()
        let now = canvas.drawing
        guard now != old else { return }
        let looped = canvas.tool is PKInkingTool
        let result = looped ? loopErased(old, loop: now.strokes.last) : protected(old, now) ?? now
        if result != now {
            silent = true
            canvas.drawing = result
            silent = false
        }
        strokeCount = result.strokes.count
        guard result != old else { return }
        canvas.undoManager?.registerUndo(withTarget: self) { surface in
            surface.replace(with: old)
            surface.changed()
        }
        changed()
        if PenBox.shared.returnsToPen { PenBox.shared.choice = .ink }
    }

    /// [erased] with the strokes of the other layers as they were in [old]; nil when nothing has to come back.
    private func protected(_ old: PKDrawing, _ erased: PKDrawing) -> PKDrawing? {
        guard PenBox.shared.erasesActiveLayer else { return nil }
        let active = activeLayer()
        func erasable(_ stroke: PKStroke) -> Bool { (StrokeBrushes.layers[stroke.randomSeed] ?? active) == active }
        guard old.strokes.contains(where: { !erasable($0) }) else { return nil }
        let left = Dictionary(grouping: erased.strokes, by: \.randomSeed)
        var used = Set<UInt32>()
        let strokes = old.strokes.flatMap { stroke -> [PKStroke] in
            if !erasable(stroke) { return [stroke] }
            return used.insert(stroke.randomSeed).inserted ? left[stroke.randomSeed] ?? [] : []
        }
        return PKDrawing(strokes: strokes)
    }

    /// The lasso eraser: what [loop] touches or encloses goes.
    private func loopErased(_ old: PKDrawing, loop: PKStroke?) -> PKDrawing {
        guard let loop else { return old }
        let active = activeLayer()
        let edge = CGMutablePath()
        edge.addLines(between: loop.path.interpolatedPoints(by: .distance(4)).map { $0.location.applying(loop.transform) })
        edge.closeSubpath()
        let area = edge.boundingBox
        return PKDrawing(strokes: old.strokes.filter { stroke in
            if PenBox.shared.erasesActiveLayer, (StrokeBrushes.layers[stroke.randomSeed] ?? active) != active { return true }
            guard stroke.renderBounds.intersects(area) else { return true }
            return !stroke.path.interpolatedPoints(by: .distance(3)).contains { edge.contains($0.location.applying(stroke.transform), using: .evenOdd) }
        })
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
