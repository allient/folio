import PencilKit
import SwiftUI
import Shared

/// Writing small by writing large, as on Android: a panel at the bottom shows the part of the page inside a box.
/// Touching the page moves the box, its corner resizes it, and the arrows step it along the line.
struct ZoomWindow: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    let page: NotebookPage
    let aspect: CGFloat
    /// Changes when the page's ink was changed outside the panel.
    let version: Int
    let close: () -> Void

    /// The box in page fractions; its height follows the panel's shape.
    @State private var corner = CGPoint(x: 0.05, y: 0.05)
    @State private var width: CGFloat = 0.4
    /// Where the box was grabbed, from its corner; nil when its size is being changed.
    @State private var grab: CGPoint?
    @State private var dragging = false

    private static let bar: CGFloat = 48

    var body: some View {
        GeometryReader { space in
            let panel = CGSize(width: space.size.width, height: space.size.height * 0.4)
            let writing = CGSize(width: panel.width, height: max(panel.height - Self.bar, 1))
            let box = CGSize(width: width, height: width * writing.height / writing.width * space.size.width / space.size.height)
            let at = held(corner, box)
            ZStack(alignment: .bottom) {
                Color.clear.contentShape(Rectangle()).gesture(drag(space.size, box))
                    .accessibilityLabel("Move zoom box to view")
                    .overlay(alignment: .topLeading) {
                        Rectangle().fill(Color.accentColor.opacity(0.1)).overlay(Rectangle().stroke(Color.accentColor, lineWidth: 2))
                            .overlay(alignment: .bottomTrailing) { Circle().fill(Color.accentColor).frame(width: 14, height: 14).offset(x: 7, y: 7) }
                            .frame(width: box.width * space.size.width, height: box.height * space.size.height)
                            .offset(x: at.x * space.size.width, y: at.y * space.size.height)
                            .allowsHitTesting(false)
                    }
                VStack(spacing: 0) {
                    HStack(spacing: 4) {
                        Button("Zoom box left", systemImage: "chevron.left") { step(-0.9, box) }.disabled(at.x <= 0)
                        Button("Zoom box right", systemImage: "chevron.right") { step(0.9, box) }.disabled(at.x + box.width >= 1)
                        // Down one box and back to the left edge, for the next line.
                        Button("Next line", systemImage: "arrow.turn.down.left") { corner = held(CGPoint(x: 0.05, y: at.y + box.height * 0.6), box) }
                        Spacer()
                        Text(1 / width, format: .percent.precision(.fractionLength(0))).font(.footnote).monospacedDigit().foregroundStyle(.secondary)
                        Spacer()
                        Button("Undo", systemImage: "arrow.uturn.backward") { PenBox.shared.active?.undo() }
                        Button("Redo", systemImage: "arrow.uturn.forward") { PenBox.shared.active?.redo() }
                        Button("Close zoom window", systemImage: "xmark") { close() }
                    }
                    .labelStyle(.iconOnly).buttonStyle(ZoomBarStyle())
                    .frame(height: Self.bar)
                    .background(.bar)
                    ZStack(alignment: .topLeading) {
                        PaperBackground(template: page.template_, paperColor: page.paperColor)
                            .background(PaperBackground(template: page.template_, paperColor: page.paperColor))
                            .overlay(PageObjectsLayer(page: page).id(library.revision))
                            .frame(width: space.size.width, height: space.size.height)
                            .scaleEffect(1 / width, anchor: .topLeading)
                            .offset(x: -at.x * space.size.width / width, y: -at.y * space.size.height / width)
                            .allowsHitTesting(false)
                        ZoomStrip(library: library, noteId: noteId, pageId: page.id, dark: IosPaperKt.paperIsDark(paperColor: page.paperColor),
                                  size: space.size, zoom: 1 / width, corner: at, version: version)
                            .id(page.id + page.paperColor + "\(space.size)")
                    }
                    .frame(width: writing.width, height: writing.height, alignment: .topLeading)
                    .clipped()
                }
                .frame(width: panel.width, height: panel.height)
                .background(Color(.systemBackground))
                .overlay(Rectangle().stroke(Color(.separator)))
            }
        }
    }

    private func held(_ corner: CGPoint, _ box: CGSize) -> CGPoint {
        CGPoint(x: min(max(corner.x, 0), max(1 - box.width, 0)), y: min(max(corner.y, 0), max(1 - box.height, 0)))
    }

    private func step(_ by: CGFloat, _ box: CGSize) { corner = held(CGPoint(x: held(corner, box).x + box.width * by, y: corner.y), box) }

    private func drag(_ space: CGSize, _ box: CGSize) -> some Gesture {
        DragGesture(minimumDistance: 0).onChanged { drag in
            let point = CGPoint(x: drag.location.x / space.width, y: drag.location.y / space.height)
            let at = held(corner, box)
            if !dragging {
                dragging = true
                if hypot((point.x - at.x - box.width) * space.width, (point.y - at.y - box.height) * space.height) < 28 { grab = nil }
                else if CGRect(origin: at, size: box).contains(point) { grab = CGPoint(x: point.x - at.x, y: point.y - at.y) }
                else { grab = CGPoint(x: box.width / 2, y: box.height / 2) }
            }
            if let grab { corner = held(CGPoint(x: point.x - grab.x, y: point.y - grab.y), box) }
            else { width = min(max(point.x - at.x, 0.12), 1); corner = at }
        }.onEnded { _ in dragging = false }
    }
}

private struct ZoomBarStyle: ButtonStyle {
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.system(size: 18)).frame(width: 48, height: 48).contentShape(Rectangle())
            .foregroundStyle(Color.sage).opacity(!enabled ? 0.35 : configuration.isPressed ? 0.6 : 1)
    }
}

/// The magnified ink. It is the same page: what is written here is saved and the page behind reads it again.
private struct ZoomStrip: UIViewRepresentable {
    let library: LibraryModel
    let noteId: String
    let pageId: String
    let dark: Bool
    let size: CGSize
    let zoom: CGFloat
    let corner: CGPoint
    let version: Int

    final class Coordinator: NSObject, InkSurfaceListener {
        let surface = PencilInkSurface()
        var version = 0
        var save: ([NativeStroke]) -> Void = { _ in }
        func strokesChanged(strokes: [NativeStroke]) { save(strokes) }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Self.Context) -> UIView {
        let coordinator = context.coordinator
        let surface = coordinator.surface
        coordinator.version = version
        coordinator.save = { [weak coordinator] in
            library.core.saveStrokes(noteId: noteId, pageId: pageId, strokes: $0)
            // The page behind reads the ink again; this canvas already has it.
            coordinator?.version += 1
            library.inkVersion += 1
        }
        surface.listener = coordinator
        surface.activeLayer = { library.core.activeLayer(noteId: noteId, pageId: pageId) }
        surface.world = (size, .zero)
        let canvas = surface.canvas
        canvas.overrideUserInterfaceStyle = dark ? .dark : .light
        canvas.contentSize = size
        canvas.contentInsetAdjustmentBehavior = .never
        canvas.isScrollEnabled = false
        canvas.pinchGestureRecognizer?.isEnabled = false
        surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
        surface.showToolPicker()
        PenBox.shared.active = surface
        return canvas
    }

    func updateUIView(_ uiView: UIView, context: Self.Context) {
        let surface = context.coordinator.surface
        let canvas = surface.canvas
        if canvas.zoomScale != zoom {
            canvas.minimumZoomScale = min(zoom, 1)
            canvas.maximumZoomScale = max(zoom, 1)
            canvas.zoomScale = zoom
        }
        let place = CGPoint(x: corner.x * size.width * zoom, y: corner.y * size.height * zoom)
        if canvas.contentOffset != place { canvas.contentOffset = place }
        guard context.coordinator.version != version else { return }
        context.coordinator.version = version
        surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
    }

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) { coordinator.surface.close() }
}
