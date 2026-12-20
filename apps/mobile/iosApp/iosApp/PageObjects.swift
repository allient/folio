import SwiftUI
import PhotosUI
import Shared

/// Where the page's typed text and pictures are kept: the notebook's own fields, in page fractions.
private func font(_ text: InkText, scale: CGFloat) -> UIFont {
    let size = CGFloat(text.size) * scale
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
private func mediaImage(_ path: String) -> UIImage? {
    if let image = UIImage(contentsOfFile: path) { return image }
    let name = (path as NSString).lastPathComponent
    return UIImage(contentsOfFile: NSHomeDirectory() + "/Documents/media/" + name)
}

/// Draws the page's pictures and text into the current UIKit context, under the ink as on Android.
func drawPageObjects(_ page: NotebookPage, size: CGSize) {
    guard let context = UIGraphicsGetCurrentContext() else { return }
    let scale = size.width / 600
    for image in page.images.sorted(by: { $0.z < $1.z }) {
        let frame = imageFrame(image, size: size)
        context.saveGState()
        context.translateBy(x: frame.midX, y: frame.midY)
        context.rotate(by: CGFloat(image.rotation) * .pi / 180)
        context.scaleBy(x: image.flipX ? -1 : 1, y: image.flipY ? -1 : 1)
        mediaImage(image.path)?.draw(in: frame.offsetBy(dx: -frame.midX, dy: -frame.midY))
        context.restoreGState()
    }
    for text in page.texts {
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
}

struct PageObjectsLayer: View {
    let page: NotebookPage

    var body: some View {
        Canvas { context, size in
            context.withCGContext { graphics in
                UIGraphicsPushContext(graphics)
                drawPageObjects(page, size: size)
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
    let edit: (InkText) -> Void

    var body: some View {
        GeometryReader { space in
            ZStack(alignment: .topLeading) {
                Color.clear
                ForEach(page.images, id: \.id) { image in
                    handle(image.id, frame: imageFrame(image, size: space.size), size: space.size, text: nil)
                }
                ForEach(page.texts, id: \.id) { text in
                    handle(text.id, frame: textFrame(text, size: space.size), size: space.size, text: text)
                }
            }
        }
    }

    private func handle(_ id: String, frame: CGRect, size: CGSize, text: InkText?) -> some View {
        ObjectHandle(frame: frame) { move in
            library.moveObject(noteId: noteId, pageId: page.id, id: id, dx: Float(move.width / size.width), dy: Float(move.height / size.height))
        }
        .contextMenu {
            if let text { Button("Edit text", systemImage: "pencil") { edit(text) } }
            Button("Larger", systemImage: "plus.magnifyingglass") { library.scaleObject(noteId: noteId, pageId: page.id, id: id, factor: 1.25) }
            Button("Smaller", systemImage: "minus.magnifyingglass") { library.scaleObject(noteId: noteId, pageId: page.id, id: id, factor: 0.8) }
            Button("Delete", systemImage: "trash", role: .destructive) { library.removeObject(noteId: noteId, pageId: page.id, id: id) }
        }
        .accessibilityLabel(text?.text ?? "Picture")
        .position(x: frame.midX, y: frame.midY)
    }
}

private struct ObjectHandle: View {
    let frame: CGRect
    let moved: (CGSize) -> Void
    @State private var drag = CGSize.zero

    var body: some View {
        Rectangle()
            .fill(Color.accentColor.opacity(0.08))
            .overlay(Rectangle().stroke(Color.accentColor, style: StrokeStyle(lineWidth: 1.5, dash: [6, 4])))
            .frame(width: max(frame.width + 12, 44), height: max(frame.height + 12, 44))
            .contentShape(Rectangle())
            .offset(drag)
            .gesture(DragGesture().onChanged { drag = $0.translation }.onEnded { drag = .zero; moved($0.translation) })
    }
}

/// Writes a picked photo to a temporary JPEG, no larger than 2560 px, and returns its path and shape.
func temporaryPhoto(_ item: PhotosPickerItem) async -> (path: String, aspect: Float)? {
    guard let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data),
          image.size.width > 0, image.size.height > 0 else { return nil }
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
