import SwiftUI
import PencilKit
import Shared

/// What a pen stroke can mean besides ink. All off until turned on, like Android, so writing never changes on its own.
enum PenGestures {
    static let holdForShapes = "holdForShapes"
    static let straightHighlighter = "straightHighlighter"
    static let scribbleErases = "scribbleErases"
    private static func isOn(_ key: String) -> Bool { UserDefaults.standard.bool(forKey: key) }

    /// The drawing after the gesture of its newest stroke, or nil when that stroke is plain ink. [held] is whether the
    /// pen stayed still before lifting; [zoom] turns screen sizes into drawing units.
    static func apply(to drawing: PKDrawing, held: Bool, zoom: CGFloat) -> PKDrawing? {
        guard let last = drawing.strokes.last else { return nil }
        let points = outline(last)
        let unit = 1 / max(zoom, 0.01)
        var strokes = drawing.strokes
        if isOn(scribbleErases), last.ink.inkType != .marker,
           InkGesturesKt.isScribble(points: array(points), minSize: Float(24 * unit)) {
            let scribble = array(points)
            let others = strokes.dropLast().filter { !InkGesturesKt.crossesOut(scribble: scribble, stroke: array(outline($0)), tolerance: Float(6 * unit)) }
            // Over bare paper a scribble is just ink.
            if others.count < strokes.count - 1 { return PKDrawing(strokes: Array(others)) }
        }
        let marker = last.ink.inkType == .marker
        let wantsLine = marker && isOn(straightHighlighter)
        guard wantsLine || (held && isOn(holdForShapes)),
              let shape = InkGesturesKt.recognizeShape(points: array(points), minSize: Float((wantsLine ? 24 : 48) * unit)) else { return nil }
        // A highlighter is only made straight.
        if marker && shape.size != 4 { return nil }
        strokes[strokes.count - 1] = neat(shape, like: last)
        return PKDrawing(strokes: strokes)
    }

    private static func outline(_ stroke: PKStroke) -> [CGPoint] {
        stroke.path.interpolatedPoints(by: .distance(4)).map { $0.location.applying(stroke.transform) }
    }

    private static func array(_ points: [CGPoint]) -> KotlinFloatArray {
        let result = KotlinFloatArray(size: Int32(points.count * 2))
        for (index, point) in points.enumerated() {
            result.set(index: Int32(index * 2), value: Float(point.x))
            result.set(index: Int32(index * 2 + 1), value: Float(point.y))
        }
        return result
    }

    /// PencilKit smooths through its control points, so corners are repeated to stay sharp.
    private static func neat(_ shape: KotlinFloatArray, like stroke: PKStroke) -> PKStroke {
        let corners = (0..<Int(shape.size) / 2).map {
            CGPoint(x: CGFloat(shape.get(index: Int32($0 * 2))), y: CGFloat(shape.get(index: Int32($0 * 2 + 1))))
        }
        let drawn = Array(stroke.path)
        let pen = Pen.named(StrokeBrushes.names[stroke.randomSeed] ?? Pen.of(stroke.ink.inkType).rawValue)
        let look = InkLook.stored(drawn, transform: .identity, pen: pen)
        let pressure = look.pressures.reduce(0, +) / Float(max(drawn.count, 1))
        var locations: [CGPoint] = []
        for (from, to) in zip(corners, corners.dropFirst()) {
            let steps = max(Int(hypot(to.x - from.x, to.y - from.y) / 8), 1)
            locations += [from, from, from]
            locations += (1..<steps).map { step in
                let part = CGFloat(step) / CGFloat(steps)
                return CGPoint(x: from.x + (to.x - from.x) * part, y: from.y + (to.y - from.y) * part)
            }
        }
        if let end = corners.last { locations += [end, end, end] }
        let points = InkLook.points(locations, times: locations.indices.map { TimeInterval($0) * 0.004 },
                                    pressures: locations.map { _ in pressure }, width: look.width, pen: pen)
        // The same seed: it says which brush and layer the stroke is on.
        return PKStroke(ink: stroke.ink, path: PKStrokePath(controlPoints: points, creationDate: Date()), transform: .identity, mask: nil, randomSeed: stroke.randomSeed)
    }
}

/// Watches the pen without taking its touches, to know whether it stayed still before lifting.
final class HoldWatcher: UIGestureRecognizer, UIGestureRecognizerDelegate {
    private(set) var held = false
    private var anchor = CGPoint.zero
    private var since: TimeInterval = 0

    init() {
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesEnded = false
        delegate = self
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        held = false
        guard let touch = touches.first else { return }
        if touch.type == .pencil { PenBox.shared.pencilTouched() }
        anchor = touch.location(in: nil)
        since = touch.timestamp
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let touch = touches.first else { return }
        let place = touch.location(in: nil)
        if hypot(place.x - anchor.x, place.y - anchor.y) > 8 { anchor = place; since = touch.timestamp }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        if let touch = touches.first { held = touch.timestamp - since >= 0.6 }
        state = .failed
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { state = .failed }
    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}

/// The gesture switches, for a menu.
struct PenGesturesMenu: View {
    @AppStorage(PenGestures.holdForShapes) private var shapes = false
    @AppStorage(PenGestures.straightHighlighter) private var straight = false
    @AppStorage(PenGestures.scribbleErases) private var scribble = false
    @AppStorage(PencilAction.tapKey) private var tap = PencilAction.system.rawValue
    @AppStorage(PencilAction.squeezeKey) private var squeeze = PencilAction.system.rawValue

    @ObservedObject private var box = PenBox.shared

    var body: some View {
        Menu {
            Toggle("Write with finger", isOn: $box.fingersWrite)
            Toggle("Hold to perfect shapes", isOn: $shapes)
            Toggle("Straight highlighter", isOn: $straight)
            Toggle("Scribble to erase", isOn: $scribble)
            Picker("Pencil double tap", selection: $tap) { ForEach(PencilAction.allCases) { Text($0.title).tag($0.rawValue) } }
                .pickerStyle(.menu)
            Picker("Pencil squeeze", selection: $squeeze) { ForEach(PencilAction.allCases) { Text($0.title).tag($0.rawValue) } }
                .pickerStyle(.menu)
        } label: {
            // The whole row opens it, not only its words.
            Label("Pen gestures", systemImage: "scribble.variable").frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
        }
    }
}
