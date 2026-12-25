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

/// Links, files and dates are cards with the same geometry as Android's.
private func cardFrame(_ text: InkText, size: CGSize) -> CGRect {
    CGRect(x: CGFloat(text.x) * size.width, y: CGFloat(text.y) * size.height, width: CGFloat(min(max(text.boxWidth, 0.08), 1)) * size.width,
           height: size.height * min(max(0.055 * CGFloat(text.size) / 22, 0.035), 0.16))
}

private func drawCard(_ text: InkText, size: CGSize) {
    let card = cardFrame(text, size: size)
    let high = card.height
    let ink = uiColor(CardColours.shared.ink(card: text))
    let edge = UIBezierPath(roundedRect: card, cornerRadius: high * 0.18)
    uiColor(CardColours.shared.paper(card: text)).setFill(); edge.fill()
    ink.setStroke(); edge.lineWidth = max(size.width * 0.0017, 1); edge.stroke()
    func icon(_ name: String, x: CGFloat, side: CGFloat) {
        guard let image = UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: max(side, 1)))?.withTintColor(ink) else { return }
        image.draw(at: CGPoint(x: x - image.size.width / 2, y: card.midY - image.size.height / 2))
    }
    let dated = text.kind == "timestamp"
    icon(["audio": "play.fill", "timestamp": "calendar", "link-file": "doc"][text.kind] ?? "link", x: card.minX + high * 0.48, side: high * 0.36)
    if !dated { icon(text.kind == "audio" ? "play.circle" : "arrow.up.right", x: card.maxX - high * 0.45, side: high * 0.3) }
    let face = UIFont.systemFont(ofSize: max(high * 0.39, 1))
    let line = NSMutableParagraphStyle()
    line.lineBreakMode = .byTruncatingTail
    let left = card.minX + high * 0.83
    let width = card.maxX - high * (dated ? 0.2 : 0.83) - left
    guard width > 0 else { return }
    (text.text.replacingOccurrences(of: "\n", with: " ") as NSString)
        .draw(in: CGRect(x: left, y: card.midY - face.lineHeight / 2, width: width, height: face.lineHeight), withAttributes: [.font: face, .foregroundColor: ink, .paragraphStyle: line])
}

/// The box a text or picture takes on a page of [size]. A text's `y` is the baseline of its first line, as on Android.
private func textFrame(_ text: InkText, size: CGSize) -> CGRect {
    if text.kind != "plain" { return cardFrame(text, size: size) }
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

func uiColor(_ argb: Int32) -> UIColor {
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
        let color = uiColor(block.fill == 0 ? Int32(bitPattern: 0xFF6F9F92) : block.fill)
        let edge = UIBezierPath(roundedRect: frame, cornerRadius: min(frame.width, frame.height) * 0.12)
        color.withAlphaComponent(0.22).setFill(); edge.fill()
        edge.lineWidth = max(size.width * 0.003, 1)
        edge.setLineDash([size.width * 0.012, size.width * 0.008], count: 2, phase: 0)
        color.setStroke(); edge.stroke()
    } else if block.kind == "sticky" && block.code {
        drawCode(block, frame: frame, width: size.width, context: context)
    } else if block.kind == "sticky" {
        uiColor(block.fill == 0 ? Int32(bitPattern: 0xFFFDDC8C) : block.fill).setFill()
        context.saveGState()
        context.setShadow(offset: CGSize(width: 0, height: size.width * 0.003), blur: size.width * 0.006,
                          color: UIColor.black.withAlphaComponent(0.2).cgColor)
        UIBezierPath(rect: frame).fill()
        context.restoreGState()
        let points = CGFloat(block.textSize) * scale
        let face = UIFont.systemFont(ofSize: points)
        let inside = frame.insetBy(dx: size.width * 0.018, dy: size.width * 0.018)
        (block.text as NSString).draw(with: inside, options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], attributes: [
            .font: face, .foregroundColor: uiColor(block.textColor == 0 ? Int32(bitPattern: 0xFF3A3326) : block.textColor)], context: nil)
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

/// A code block: line numbers in a gutter, and keywords, strings, comments and numbers in Android's colours.
private func drawCode(_ block: InkBlock, frame: CGRect, width: CGFloat, context: CGContext) {
    let panel = UIBezierPath(roundedRect: frame, cornerRadius: width * 0.01)
    uiColor(block.fill == 0 ? Int32(bitPattern: 0xFFF3F4F1) : block.fill).setFill(); panel.fill()
    UIColor.black.withAlphaComponent(0.16).setStroke(); panel.lineWidth = max(width * 0.0015, 1); panel.stroke()
    let code = CodeHighlight.shared.expandTabs(code: block.text) as NSString
    let face = UIFont.monospacedSystemFont(ofSize: CGFloat(block.textSize) * width / 600, weight: .regular)
    let ink = uiColor(block.textColor == 0 ? Int32(bitPattern: 0xFF3A3326) : block.textColor)
    let muted = uiColor(Int32(bitPattern: 0xFF8A918E))
    let painted = NSMutableAttributedString(string: code as String, attributes: [.font: face, .foregroundColor: ink])
    for span in CodeHighlight.shared.spans(code: code as String) where Int(span.end) <= code.length {
        let color: UIColor = switch span.kind {
        case .keyword: uiColor(Int32(bitPattern: 0xFF2F7A68))
        case .text: uiColor(Int32(bitPattern: 0xFFAE6140))
        case .number: uiColor(Int32(bitPattern: 0xFF5A5A9C))
        default: muted
        }
        painted.addAttribute(.foregroundColor, value: color, range: NSRange(location: Int(span.start), length: Int(span.end - span.start)))
    }
    let lines = code.components(separatedBy: "\n")
    let digit = ("0" as NSString).size(withAttributes: [.font: face]).width
    let pad = width * 0.014
    let gutter = frame.minX + pad * 2 + digit * CGFloat(max(String(lines.count).count, 2))
    context.saveGState()
    context.clip(to: frame)
    UIColor.black.withAlphaComponent(0.12).setFill()
    context.fill(CGRect(x: gutter, y: frame.minY + pad / 2, width: max(width * 0.0015, 1), height: frame.height - pad))
    var start = 0
    for (index, line) in lines.enumerated() {
        let y = frame.minY + pad + face.lineHeight * CGFloat(index)
        if y > frame.maxY { break }
        let number = String(index + 1) as NSString
        number.draw(at: CGPoint(x: gutter - pad - digit * CGFloat(number.length), y: y), withAttributes: [.font: face, .foregroundColor: muted])
        let length = (line as NSString).length
        painted.attributedSubstring(from: NSRange(location: start, length: length)).draw(at: CGPoint(x: gutter + pad, y: y))
        start += length + 1
    }
    context.restoreGState()
}

/// A shape or fill from its points. Solids carry a code per point in the pressure: 0 lifts the pen, 0.25 is the
/// filled outline, 0.5 a hidden edge and 1 a visible one.
/// [pencil] is pen ink drawn here instead of on the canvas: on dark paper PencilKit shows black as white.
func drawShape(_ stroke: InkStroke, paperColor: String, size: CGSize, pencil: Bool = false) {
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
        if stroke.filled {
            // A solid's outline, an arrow's tips or every closed line of a stamp: all turn the same way, so none leaves a hole.
            let area = UIBezierPath()
            for outline in SolidPen.shared.fills(points: stroke.points) {
                area.move(to: at(outline[0]))
                outline.dropFirst().forEach { area.addLine(to: at($0)) }
                area.close()
            }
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

private func drawImage(_ image: InkImage, size: CGSize, context: CGContext) {
    let frame = imageFrame(image, size: size)
    context.saveGState()
    context.translateBy(x: frame.midX, y: frame.midY)
    context.rotate(by: CGFloat(image.rotation) * .pi / 180)
    context.scaleBy(x: image.flipX ? -1 : 1, y: image.flipY ? -1 : 1)
    mediaImage(image.path)?.draw(in: frame.offsetBy(dx: -frame.midX, dy: -frame.midY))
    context.restoreGState()
}

private func drawText(_ text: InkText, paperColor: String, size: CGSize, context: CGContext) {
    let scale = size.width / 600
    let face = font(text, scale: scale)
    let spacing = face.lineHeight * CGFloat(min(max(text.lineSpacing, 0.6), 2.5))
    let style = attributes(text, paperColor: paperColor, scale: scale)
    context.saveGState()
    context.translateBy(x: CGFloat(text.x) * size.width, y: CGFloat(text.y) * size.height)
    context.rotate(by: CGFloat(text.rotation) * .pi / 180)
    context.scaleBy(x: text.flipX ? -1 : 1, y: text.flipY ? -1 : 1)
    for (index, line) in text.text.components(separatedBy: "\n").enumerated() {
        let width = (line as NSString).size(withAttributes: style).width
        let x: CGFloat = text.alignment == "Center" ? -width / 2 : (text.alignment == "End" ? -width : 0)
        (line as NSString).draw(at: CGPoint(x: x, y: spacing * CGFloat(index) - face.ascender), withAttributes: style)
    }
    context.restoreGState()
}

/// Draws everything but the pen ink the canvas holds, in Android's order: layer by layer, each layer's objects by their
/// place in the stack with its shapes at the ink's level, then the study covers.
/// [locked] adds the pen ink of locked layers, which the canvas on screen does not show.
func drawPageObjects(_ page: NotebookPage, size: CGSize, locked: Bool = false) {
    guard let context = UIGraphicsGetCurrentContext() else { return }
    let order = PageOrder.shared
    func draw(_ item: Any) {
        if let image = item as? InkImage { drawImage(image, size: size, context: context) }
        else if let block = item as? InkBlock { if block.kind != "cover" { drawBlock(block, size: size, context: context) } }
        else if let text = item as? InkText {
            if text.kind == "plain" { drawText(text, paperColor: page.paperColor, size: size, context: context) } else { drawCard(text, size: size) }
        }
    }
    let shown = page.layers.filter(\.visible)
    for layer in shown {
        let objects = order.objects(page: page, layerId: layer.id)
        for item in objects where order.z(item: item) < order.INK { draw(item) }
        for stroke in page.strokes where stroke.layerId == layer.id {
            let shape = IosLibraryKt.isDrawnShape(stroke: stroke)
            if shape || (locked && layer.locked) { drawShape(stroke, paperColor: page.paperColor, size: size, pencil: !shape) }
        }
        for item in objects where order.z(item: item) >= order.INK { draw(item) }
    }
    let ids = Set(shown.map(\.id))
    for cover in page.blocks.filter({ $0.kind == "cover" && ids.contains($0.layerId) }).sorted(by: { $0.z < $1.z }) { drawBlock(cover, size: size, context: context) }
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

/// A text's box on a page 600 wide and [height] tall, for the shared code that finds the words on arrows and in shapes.
func measureText(_ text: InkText, height: Float) -> KotlinFloatArray {
    let frame = textFrame(text, size: CGSize(width: 600, height: CGFloat(height)))
    let box = KotlinFloatArray(size: 4)
    for (at, side) in [frame.minX, frame.minY, frame.maxX, frame.maxY].enumerated() { box.set(index: Int32(at), value: Float(side)) }
    return box
}

/// Every object that can be arranged with its box on a page of [size]: nothing of a hidden layer, nor of a locked one
/// unless [locked] asks for all that shows.
func objectFrames(_ page: NotebookPage, size: CGSize, locked: Bool = false) -> [(id: String, frame: CGRect)] {
    let fixed = locked ? page.hiddenLayers() : page.hiddenLayers().union(page.lockedLayers())
    return page.images.filter { !fixed.contains($0.layerId) }.map { ($0.id, imageFrame($0, size: size)) }
        + page.blocks.filter { !fixed.contains($0.layerId) }.map { ($0.id, blockFrame($0, size: size)) }
        + page.strokes.filter { IosLibraryKt.isDrawnShape(stroke: $0) && !fixed.contains($0.layerId) }.map { ($0.id, shapeFrame($0, size: size)) }
        + page.texts.filter { !fixed.contains($0.layerId) }.map { ($0.id, textFrame($0, size: size)) }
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
