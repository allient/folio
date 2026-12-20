import SwiftUI
import PhotosUI
import Shared

/// Where the page's typed text and pictures are kept: the notebook's own fields, in page fractions.
private func font(_ text: InkText, scale: CGFloat) -> UIFont {
    let size = CGFloat(text.size) * scale
    if let file = text.fontFiles.first, let face = TextFace.font(file: file, size: size) { return face }
    var descriptor = UIFont.systemFont(ofSize: size).fontDescriptor
    if text.font == "Serif", let serif = descriptor.withDesign(.serif) { descriptor = serif }
    if text.font == "Mono", let mono = descriptor.withDesign(.monospaced) { descriptor = mono }
    var traits = descriptor.symbolicTraits
    if text.bold { traits.insert(.traitBold) }
    if text.italic { traits.insert(.traitItalic) }
    return UIFont(descriptor: descriptor.withSymbolicTraits(traits) ?? descriptor, size: size)
}

private func attributes(_ text: InkText, paperColor: String, scale: CGFloat) -> [NSAttributedString.Key: Any] {
    let value = UInt32(bitPattern: IosPaperKt.inkOnPaper(paperColor: paperColor, color: text.color))
    let color = UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                        blue: CGFloat(value & 255) / 255, alpha: CGFloat((value >> 24) & 255) / 255)
    var result: [NSAttributedString.Key: Any] = [.font: font(text, scale: scale), .foregroundColor: color]
    if text.underline { result[.underlineStyle] = NSUnderlineStyle.single.rawValue }
    return result
}

/// The box a text or picture takes on a page of [size]. A text's `y` is the baseline of its first line, as on Android.
private func textFrame(_ text: InkText, size: CGSize) -> CGRect {
    let scale = size.width / 600
    let face = font(text, scale: scale)
    let lines = text.text.components(separatedBy: "\n")
    let width = lines.map { ($0 as NSString).size(withAttributes: [.font: face]).width }.max() ?? 0
    let spacing = face.lineHeight * CGFloat(min(max(text.lineSpacing, 0.6), 2.5))
    var x = CGFloat(text.x) * size.width
    if text.alignment == "Center" { x -= width / 2 }
    if text.alignment == "End" { x -= width }
    return CGRect(x: x, y: CGFloat(text.y) * size.height - face.ascender, width: width,
                  height: face.lineHeight + spacing * CGFloat(lines.count - 1))
}

private func imageFrame(_ image: InkImage, size: CGSize) -> CGRect {
    CGRect(x: CGFloat(image.x) * size.width, y: CGFloat(image.y) * size.height,
           width: CGFloat(image.width) * size.width, height: CGFloat(image.height) * size.height)
}

/// Stored paths are absolute, and the app's folder moves between installs.
/// Pictures are drawn again on every redraw, so they are read once. Stored paths never change their contents.
private let mediaImages: NSCache<NSString, UIImage> = {
    let cache = NSCache<NSString, UIImage>()
    cache.totalCostLimit = 96 * 1024 * 1024
    return cache
}()

private func mediaImage(_ path: String) -> UIImage? {
    if let cached = mediaImages.object(forKey: path as NSString) { return cached }
    let name = (path as NSString).lastPathComponent
    guard let image = UIImage(contentsOfFile: path) ?? UIImage(contentsOfFile: NSHomeDirectory() + "/Documents/media/" + name) else { return nil }
    mediaImages.setObject(image, forKey: path as NSString, cost: Int(image.size.width * image.size.height * image.scale * image.scale * 4))
    return image
}

private func uiColor(_ argb: Int32) -> UIColor {
    let value = UInt32(bitPattern: argb)
    return UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                   blue: CGFloat(value & 255) / 255, alpha: CGFloat((value >> 24) & 255) / 255)
}

private func blockFrame(_ block: InkBlock, size: CGSize) -> CGRect {
    CGRect(x: CGFloat(block.x) * size.width, y: CGFloat(block.y) * size.height,
           width: CGFloat(block.width) * size.width, height: CGFloat(block.height) * size.height)
}

private func shapeFrame(_ stroke: InkStroke, size: CGSize) -> CGRect {
    let xs = stroke.points.map { CGFloat($0.x) * size.width }
    let ys = stroke.points.map { CGFloat($0.y) * size.height }
    guard let left = xs.min(), let top = ys.min() else { return .zero }
    return CGRect(x: left, y: top, width: (xs.max() ?? left) - left, height: (ys.max() ?? top) - top)
}

/// Sticky notes, code notes, tables and study covers, as Android lays them out.
private func drawBlock(_ block: InkBlock, size: CGSize, context: CGContext) {
    let frame = blockFrame(block, size: size)
    let scale = size.width / 600
    if block.kind == "cover" {
        uiColor(block.fill == 0 ? Int32(bitPattern: 0xFF2F7A68) : block.fill).withAlphaComponent(0.22).setFill()
        UIBezierPath(roundedRect: frame, cornerRadius: min(frame.width, frame.height) * 0.12).fill()
    } else if block.kind == "sticky" {
        uiColor(block.fill == 0 ? Int32(bitPattern: 0xFFFDDC8C) : block.fill).setFill()
        context.saveGState()
        context.setShadow(offset: CGSize(width: 0, height: size.width * 0.003), blur: size.width * 0.006,
                          color: UIColor.black.withAlphaComponent(0.2).cgColor)
        UIBezierPath(rect: frame).fill()
        context.restoreGState()
        let points = CGFloat(block.textSize) * scale
        let face = block.code ? UIFont.monospacedSystemFont(ofSize: points, weight: .regular) : UIFont.systemFont(ofSize: points)
        let inside = frame.insetBy(dx: size.width * 0.018, dy: size.width * 0.018)
        (block.text as NSString).draw(with: inside, options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], attributes: [
            .font: face, .foregroundColor: uiColor(block.textColor == 0 ? Int32(bitPattern: 0xFF232927) : block.textColor)], context: nil)
    } else if block.kind == "table" {
        func shares(_ values: [KotlinFloat]) -> [CGFloat] {
            let all = values.isEmpty ? [1] : values.map { CGFloat($0.floatValue) }
            let sum = max(all.reduce(0, +), 0.001)
            return all.map { $0 / sum }
        }
        var xs = [frame.minX], ys = [frame.minY]
        shares(block.columns).forEach { xs.append(xs.last! + $0 * frame.width) }
        shares(block.rows).forEach { ys.append(ys.last! + $0 * frame.height) }
        if block.fill != 0 { uiColor(block.fill).setFill(); context.fill(frame) }
        uiColor(block.headerFill).setFill()
        if block.headerRow { context.fill(CGRect(x: frame.minX, y: frame.minY, width: frame.width, height: ys[1] - frame.minY)) }
        if block.headerColumn { context.fill(CGRect(x: frame.minX, y: frame.minY, width: xs[1] - frame.minX, height: frame.height)) }
        guard block.borderWidth > 0 else { return }
        let merges = block.merges.map { $0.map { $0.intValue } }.filter { $0.count == 4 }
        let lines = UIBezierPath()
        for (k, y) in ys.enumerated() {
            for c in 0..<(xs.count - 1) where !merges.contains(where: { k > $0[0] && k <= $0[2] && c >= $0[1] && c <= $0[3] }) {
                lines.move(to: CGPoint(x: xs[c], y: y)); lines.addLine(to: CGPoint(x: xs[c + 1], y: y))
            }
        }
        for (k, x) in xs.enumerated() {
            for r in 0..<(ys.count - 1) where !merges.contains(where: { k > $0[1] && k <= $0[3] && r >= $0[0] && r <= $0[2] }) {
                lines.move(to: CGPoint(x: x, y: ys[r])); lines.addLine(to: CGPoint(x: x, y: ys[r + 1]))
            }
        }
        uiColor(block.borderColor).setStroke()
        lines.lineWidth = max(CGFloat(block.borderWidth) * size.width / 1200, 1)
        lines.stroke()
    }
}

/// A shape or fill from its points. Solids carry a code per point in the pressure: 0 lifts the pen, 0.25 is the
/// filled outline, 0.5 a hidden edge and 1 a visible one.
/// [pencil] is pen ink drawn here instead of on the canvas: on dark paper PencilKit shows black as white.
private func drawShape(_ stroke: InkStroke, paperColor: String, size: CGSize, pencil: Bool = false) {
    guard let first = stroke.points.first else { return }
    func at(_ point: InkPoint) -> CGPoint { CGPoint(x: CGFloat(point.x) * size.width, y: CGFloat(point.y) * size.height) }
    let inverted = pencil && stroke.color == Int32(bitPattern: 0xFF00_0000) && IosPaperKt.paperIsDark(paperColor: paperColor)
    let color = inverted ? UIColor.white : uiColor(IosPaperKt.inkOnPaper(paperColor: paperColor, color: stroke.color))
    let fill = stroke.fillColor.map { uiColor($0.int32Value) } ?? color
    let width = max(CGFloat(stroke.width) * size.width / 600, 0.5)
    let dashes: [String: [CGFloat]] = ["dotted": [1, 2.4], "dashed": [6, 4], "dashdot": [6, 3, 1, 3]]
    let pattern = (dashes[stroke.lineStyle] ?? []).map { $0 * max(width, 1) }
    func paint(_ path: UIBezierPath, dash: [CGFloat]) {
        path.lineWidth = width
        path.lineCapStyle = .round
        path.lineJoinStyle = .round
        if !dash.isEmpty { path.setLineDash(dash, count: dash.count, phase: 0) }
        color.setStroke()
        path.stroke()
    }
    let coded = stroke.engine == "shape-v1" && stroke.points.contains { $0.pressure < 1 }
    if coded {
        let outline = stroke.points.filter { $0.pressure == 0.25 }
        if stroke.filled, outline.count >= 3 {
            let area = UIBezierPath()
            area.move(to: at(outline[0]))
            outline.dropFirst().forEach { area.addLine(to: at($0)) }
            fill.setFill(); area.fill()
        }
        let edges = UIBezierPath(), hidden = UIBezierPath()
        var previous: InkPoint?
        var run: Float = -1
        for point in stroke.points {
            if point.pressure == 0.25 { previous = nil; continue }
            if let from = previous, point.pressure != 0 {
                let path = point.pressure == 0.5 ? hidden : edges
                if run != point.pressure { path.move(to: at(from)) }
                path.addLine(to: at(point))
            }
            run = point.pressure
            previous = point
        }
        paint(edges, dash: pattern)
        paint(hidden, dash: [3 * max(width, 1), 3 * max(width, 1)])
    } else {
        let path = UIBezierPath()
        path.move(to: at(first))
        stroke.points.dropFirst().forEach { path.addLine(to: at($0)) }
        if stroke.filled { path.close(); fill.setFill(); path.fill() }
        paint(path, dash: pattern)
    }
}

/// Draws the page's pictures and text into the current UIKit context, under the ink as on Android.
/// [locked] adds the pen ink of locked layers, which the canvas on screen does not show.
func drawPageObjects(_ page: NotebookPage, size: CGSize, locked: Bool = false) {
    guard let context = UIGraphicsGetCurrentContext() else { return }
    let scale = size.width / 600
    let hidden = page.hiddenLayers()
    let fixed = locked ? page.lockedLayers() : []
    for image in page.images.filter { !hidden.contains($0.layerId) }.sorted(by: { $0.z < $1.z }) {
        let frame = imageFrame(image, size: size)
        context.saveGState()
        context.translateBy(x: frame.midX, y: frame.midY)
        context.rotate(by: CGFloat(image.rotation) * .pi / 180)
        context.scaleBy(x: image.flipX ? -1 : 1, y: image.flipY ? -1 : 1)
        mediaImage(image.path)?.draw(in: frame.offsetBy(dx: -frame.midX, dy: -frame.midY))
        context.restoreGState()
    }
    for block in page.blocks.filter { !hidden.contains($0.layerId) }.sorted(by: { $0.z < $1.z }) { drawBlock(block, size: size, context: context) }
    for text in page.texts where !hidden.contains(text.layerId) {
        let face = font(text, scale: scale)
        let spacing = face.lineHeight * CGFloat(min(max(text.lineSpacing, 0.6), 2.5))
        let style = attributes(text, paperColor: page.paperColor, scale: scale)
        let anchor = CGPoint(x: CGFloat(text.x) * size.width, y: CGFloat(text.y) * size.height)
        context.saveGState()
        context.translateBy(x: anchor.x, y: anchor.y)
        context.rotate(by: CGFloat(text.rotation) * .pi / 180)
        context.scaleBy(x: text.flipX ? -1 : 1, y: text.flipY ? -1 : 1)
        for (index, line) in text.text.components(separatedBy: "\n").enumerated() {
            let width = (line as NSString).size(withAttributes: style).width
            let x: CGFloat = text.alignment == "Center" ? -width / 2 : (text.alignment == "End" ? -width : 0)
            (line as NSString).draw(at: CGPoint(x: x, y: spacing * CGFloat(index) - face.ascender), withAttributes: style)
        }
        context.restoreGState()
    }
    for stroke in page.strokes where !hidden.contains(stroke.layerId) && (IosLibraryKt.isDrawnShape(stroke: stroke) || fixed.contains(stroke.layerId)) { drawShape(stroke, paperColor: page.paperColor, size: size, pencil: !IosLibraryKt.isDrawnShape(stroke: stroke)) }
}

struct PageObjectsLayer: View {
    let page: NotebookPage

    var body: some View {
        Canvas { context, size in
            context.withCGContext { graphics in
                UIGraphicsPushContext(graphics)
                drawPageObjects(page, size: size, locked: true)
                UIGraphicsPopContext()
            }
        }
    }
}

/// While arranging, every text and picture has a frame: drag to move, long press for more.
struct ArrangeLayer: View {
    let library: IosLibrary
    let noteId: String
    let page: NotebookPage
    let edit: (_ id: String, _ text: String) -> Void

    /// Objects chosen by dragging a box around them: they move and are deleted together.
    @State private var chosen: Set<String> = []
    @State private var box: CGRect?

    /// The page as it can be arranged: nothing of a hidden or locked layer.
    private var open: (images: [InkImage], blocks: [InkBlock], strokes: [InkStroke], texts: [InkText]) {
        let fixed = page.hiddenLayers().union(page.lockedLayers())
        return (page.images.filter { !fixed.contains($0.layerId) }, page.blocks.filter { !fixed.contains($0.layerId) },
                page.strokes.filter { IosLibraryKt.isDrawnShape(stroke: $0) && !fixed.contains($0.layerId) }, page.texts.filter { !fixed.contains($0.layerId) })
    }

    private func frames(_ size: CGSize) -> [(String, CGRect)] {
        open.images.map { ($0.id, imageFrame($0, size: size)) } + open.blocks.map { ($0.id, blockFrame($0, size: size)) }
            + open.strokes.map { ($0.id, shapeFrame($0, size: size)) } + open.texts.map { ($0.id, textFrame($0, size: size)) }
    }

    var body: some View {
        GeometryReader { space in
            ZStack(alignment: .topLeading) {
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture { chosen = [] }
                    .gesture(DragGesture().onChanged { drag in
                        box = CGRect(x: min(drag.startLocation.x, drag.location.x), y: min(drag.startLocation.y, drag.location.y),
                                     width: abs(drag.translation.width), height: abs(drag.translation.height))
                    }.onEnded { _ in
                        if let box { chosen = Set(frames(space.size).filter { box.contains(CGPoint(x: $0.1.midX, y: $0.1.midY)) }.map(\.0)) }
                        box = nil
                    })
                if let box {
                    Rectangle().stroke(Color.accentColor, style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
                        .frame(width: box.width, height: box.height).position(x: box.midX, y: box.midY)
                }
                ForEach(open.images, id: \.id) { image in
                    handle(image.id, frame: imageFrame(image, size: space.size), size: space.size, text: nil)
                }
                ForEach(open.blocks, id: \.id) { block in
                    handle(block.id, frame: blockFrame(block, size: space.size), size: space.size, text: nil,
                           note: block.kind == "sticky" ? block.text : nil, label: block.kind == "table" ? "Table" : "Note")
                }
                ForEach(open.strokes, id: \.id) { stroke in
                    handle(stroke.id, frame: shapeFrame(stroke, size: space.size), size: space.size, text: nil, label: "Shape")
                }
                ForEach(open.texts, id: \.id) { text in
                    handle(text.id, frame: textFrame(text, size: space.size), size: space.size, text: text)
                }
                if !chosen.isEmpty {
                    Button("Delete selection", systemImage: "trash", role: .destructive) {
                        library.removeObjects(noteId: noteId, pageId: page.id, ids: Array(chosen)); chosen = []
                    }
                    .buttonStyle(.borderedProminent)
                    .padding(8)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                }
            }
        }
    }

    private func handle(_ id: String, frame: CGRect, size: CGSize, text: InkText?, note: String? = nil, label: String = "Picture") -> some View {
        ObjectHandle(frame: frame, chosen: chosen.contains(id)) { move in
            library.moveObjects(noteId: noteId, pageId: page.id, ids: chosen.contains(id) ? Array(chosen) : [id],
                                dx: Float(move.width / size.width), dy: Float(move.height / size.height))
        }
        .contextMenu {
            if let words = text?.text ?? note { Button("Edit text", systemImage: "pencil") { edit(id, words) } }
            Button("Larger", systemImage: "plus.magnifyingglass") { library.scaleObject(noteId: noteId, pageId: page.id, id: id, factor: 1.25) }
            Button("Smaller", systemImage: "minus.magnifyingglass") { library.scaleObject(noteId: noteId, pageId: page.id, id: id, factor: 0.8) }
            Button("Move to previous page", systemImage: "arrow.up.doc") { _ = library.moveToPage(noteId: noteId, pageId: page.id, ids: [id], direction: -1) }
            Button("Move to next page", systemImage: "arrow.down.doc") { _ = library.moveToPage(noteId: noteId, pageId: page.id, ids: [id], direction: 1) }
            Button("Delete", systemImage: "trash", role: .destructive) { library.removeObject(noteId: noteId, pageId: page.id, id: id) }
        }
        .accessibilityLabel(text?.text ?? label)
        .position(x: frame.midX, y: frame.midY)
    }
}

private struct ObjectHandle: View {
    let frame: CGRect
    var chosen = false
    let moved: (CGSize) -> Void
    @State private var drag = CGSize.zero

    var body: some View {
        Rectangle()
            .fill(Color.accentColor.opacity(chosen ? 0.3 : 0.08))
            .overlay(Rectangle().stroke(Color.accentColor, style: StrokeStyle(lineWidth: 1.5, dash: [6, 4])))
            .frame(width: max(frame.width + 12, 44), height: max(frame.height + 12, 44))
            .contentShape(Rectangle())
            .offset(drag)
            .gesture(DragGesture().onChanged { drag = $0.translation }.onEnded { drag = .zero; moved($0.translation) })
    }
}

/// Writes a picked photo to a temporary JPEG, no larger than 2560 px, and returns its path and shape.
func temporaryPhoto(_ item: PhotosPickerItem) async -> (path: String, aspect: Float)? {
    guard let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) else { return nil }
    return temporaryJPEG(image)
}

func temporaryJPEG(_ image: UIImage) -> (path: String, aspect: Float)? {
    guard image.size.width > 0, image.size.height > 0 else { return nil }
    let scale = min(1, 2560 / max(image.size.width, image.size.height))
    let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    let jpeg = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.7) { _ in
        image.draw(in: CGRect(origin: .zero, size: size))
    }
    let url = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(UUID().uuidString + ".jpg")
    guard (try? jpeg.write(to: url)) != nil else { return nil }
    return (url.path, Float(size.width / size.height))
}

/// The system camera. The photo is only handed to the app: it is not added to the photo library.
struct CameraPicker: UIViewControllerRepresentable {
    let taken: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        var done: (UIImage?) -> Void = { _ in }
        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            done(info[.originalImage] as? UIImage)
        }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { done(nil) }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.delegate = context.coordinator
        context.coordinator.done = { image in
            if let image { taken(image) }
            dismiss()
        }
        return picker
    }

    func updateUIViewController(_ controller: UIImagePickerController, context: Context) {}
}
