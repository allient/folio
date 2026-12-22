import UIKit
import PDFKit
import PencilKit
import Combine
import Shared

/// Dark pages are the light ones under an inversion that covers marks and ink too, so those are drawn in the colour that
/// comes out right: yellow stays yellow. The default dark inks are left to turn light, or they could not be read.
/// Its own inverse, so what is saved is always the real colour.
enum NightColour {
    private static let inks: Set<UInt32> = [0x000000, 0x1E2B28, 0x232927, 0x252525]

    static func swap(_ argb: Int32) -> Int32 {
        let value = UInt32(bitPattern: argb)
        let colour = value & 0xFF_FFFF, opposite = colour ^ 0xFF_FFFF
        if inks.contains(colour) { return argb }
        // The opposite of a dark ink takes the colour next to it, since that ink keeps its own.
        let shown = inks.contains(opposite) || inks.contains(colour ^ 1) ? opposite ^ 1 : inks.contains(opposite ^ 1) ? colour : opposite
        return Int32(bitPattern: value & 0xFF00_0000 | shown)
    }
}

/// A PencilKit canvas over each PDF page. Strokes are kept as the ink annotations Android's reader writes,
/// in PDF page space, so they survive backups in both directions.
final class PdfInkOverlay: NSObject, PDFPageOverlayViewProvider {
    private let books: IosBooks
    private let id: String
    /// Keeps the pages on the pen in the hand, the same one as in notebooks.
    private var following: AnyCancellable?
    private var canvases: [Int: PageInkCanvas] = [:]

    /// The reader's pixel filters, drawn on each page under its ink.
    var filters = PageFilters() {
        didSet { if filters != oldValue { canvases.values.forEach { $0.backdrop.show(filters) } } }
    }

    /// The page theme inverts the pages; their pictures keep their colours.
    var darkPages = false {
        didSet { if darkPages != oldValue { canvases.values.forEach { $0.pictures.on = darkPages } } }
    }

    /// The page theme inverts the pages: marks and ink are drawn in the colours that come out right.
    var inverted = false {
        didSet {
            guard inverted != oldValue else { return }
            canvases.values.forEach { $0.dark = inverted }
            onInvert()
        }
    }
    var onInvert: () -> Void = {}

    var writing = false {
        didSet {
            canvases.values.forEach { $0.writing = writing }
            if writing { PenBox.shared.active = canvases.values.first { $0.window != nil } }
        }
    }

    init(books: IosBooks, id: String) {
        self.books = books
        self.id = id
        super.init()
        // The change is published before it is made.
        following = PenBox.shared.objectWillChange.receive(on: DispatchQueue.main).sink { [weak self] in
            self?.canvases.values.forEach { $0.follow() }
        }
    }

    func clear(page: Int) { canvases[page]?.clear() }

    func pdfView(_ view: PDFView, overlayViewFor page: PDFPage) -> UIView? {
        guard let index = view.document?.index(for: page) else { return nil }
        if let canvas = canvases[index] { return canvas }
        let canvas = PageInkCanvas(page: page)
        canvas.dark = inverted
        canvas.load = { [unowned self, unowned canvas] size in
            PKDrawing(strokes: Self.strokes(books.ink(documentId: id, page: Int32(index)),
                                            colors: books.inkColors(documentId: id, page: Int32(index)).map { $0.int32Value },
                                            page: page, size: size, dark: canvas.dark))
        }
        canvas.save = { [unowned self, unowned canvas] drawing, size in
            let saved = Self.saved(drawing, page: page, size: size, dark: canvas.dark)
            books.saveInk(documentId: id, page: Int32(index), strokes: saved.strokes, colors: saved.colors.map { KotlinInt(int: $0) })
        }
        canvas.writing = writing
        canvas.backdrop.show(filters)
        canvas.pictures.on = darkPages
        canvases[index] = canvas
        return canvas
    }

    func pdfView(_ pdfView: PDFView, willDisplayOverlayView overlayView: UIView, for page: PDFPage) {
        if let canvas = overlayView as? PageInkCanvas { canvas.backdrop.show(filters) }
    }

    /// Writes every page's ink into [document] as PDF ink annotations.
    func draw(into document: PDFDocument, inverted: Bool = false) {
        for index in 0..<document.pageCount {
            let strokes = books.ink(documentId: id, page: Int32(index))
            let colors = books.inkColors(documentId: id, page: Int32(index))
            guard let page = document.page(at: index) else { continue }
            for (stroke, color) in zip(strokes, colors) where !stroke.points.isEmpty {
                let points = stroke.points.map { CGPoint(x: CGFloat($0.x), y: CGFloat($0.y)) }
                let width = CGFloat(stroke.width)
                let path = UIBezierPath()
                path.move(to: points[0])
                if points.count == 1 { path.addLine(to: points[0]) } else { points.dropFirst().forEach { path.addLine(to: $0) } }
                let bounds = path.bounds.insetBy(dx: -width, dy: -width)
                // The path of an ink annotation is relative to its bounds.
                path.apply(CGAffineTransform(translationX: -bounds.minX, y: -bounds.minY))
                let annotation = PDFAnnotation(bounds: bounds, forType: .ink, withProperties: nil)
                let border = PDFBorder()
                border.lineWidth = width
                annotation.border = border
                annotation.color = Self.color(inverted ? NightColour.swap(color.int32Value) : color.int32Value).withAlphaComponent(stroke.brush.contains("Highlighter") ? 0.4 : 1)
                annotation.add(path)
                page.addAnnotation(annotation)
            }
        }
    }

    static func color(_ argb: Int32) -> UIColor {
        let value = UInt32(bitPattern: argb)
        return UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                       blue: CGFloat(value & 255) / 255, alpha: CGFloat((value >> 24) & 255) / 255)
    }

    static func argb(_ color: UIColor) -> Int32 {
        var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0, alpha: CGFloat = 0
        color.getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        func byte(_ part: CGFloat) -> UInt32 { UInt32((min(max(part, 0), 1) * 255).rounded()) }
        return Int32(bitPattern: byte(alpha) << 24 | byte(red) << 16 | byte(green) << 8 | byte(blue))
    }

    /// Canvas points of a [size] that shows the page: PDF space has its origin at the bottom and may be rotated.
    private static func toCanvas(_ page: PDFPage, size: CGSize) -> CGAffineTransform {
        let box = page.bounds(for: .cropBox)
        let turned = page.rotation % 180 != 0
        let width = turned ? box.height : box.width
        let height = turned ? box.width : box.height
        let scale = size.width / max(width, 1)
        return page.transform(for: .cropBox)
            .concatenating(CGAffineTransform(scaleX: scale, y: -scale))
            .concatenating(CGAffineTransform(translationX: 0, y: height * scale))
    }

    private static func strokes(_ saved: [PdfInkStroke], colors: [Int32], page: PDFPage, size: CGSize, dark: Bool) -> [PKStroke] {
        let transform = toCanvas(page, size: size)
        let scale = sqrt(abs(transform.a * transform.d - transform.b * transform.c))
        return zip(saved, colors).compactMap { stroke, color in
            guard !stroke.points.isEmpty else { return nil }
            let width = CGFloat(stroke.width) * scale
            let points = InkLook.points(stroke.points.map { CGPoint(x: CGFloat($0.x), y: CGFloat($0.y)).applying(transform) },
                                        times: stroke.points.map { TimeInterval($0.elapsedMillis) / 1000 }, pressures: stroke.points.map(\.pressure),
                                        width: width, pen: Pen.named(stroke.brush))
            let seed = UInt32.random(in: 1...UInt32.max)
            StrokeBrushes.names[seed] = stroke.brush
            return PKStroke(ink: PKInk(Pen.named(stroke.brush).ink, color: Self.color(Pen.shown(dark ? NightColour.swap(color) : color, stroke.brush))), path: PKStrokePath(controlPoints: points, creationDate: Date()),
                            transform: .identity, mask: nil, randomSeed: seed)
        }
    }

    private static func saved(_ drawing: PKDrawing, page: PDFPage, size: CGSize, dark: Bool) -> (strokes: [PdfInkStroke], colors: [Int32]) {
        let transform = toCanvas(page, size: size)
        let scale = sqrt(abs(transform.a * transform.d - transform.b * transform.c))
        let back = transform.inverted()
        // Shares of the whole page, also while the reader shows only part of it.
        let box = PageBoxes.original(page)
        let pageWidth = page.rotation % 180 == 0 ? box.width : box.height
        var strokes: [PdfInkStroke] = []
        var colors: [Int32] = []
        for stroke in drawing.strokes {
            // The lasso leaves a transform on a moved stroke, and the eraser a mask on a cut one.
            let pieces: [[PKStrokePoint]] = stroke.mask == nil ? [Array(stroke.path)]
                : stroke.maskedPathRanges.map { Array(stroke.path.interpolatedPoints(in: $0, by: .parametricStep(1))) }
            for piece in pieces where !piece.isEmpty {
                let brush = StrokeBrushes.names[stroke.randomSeed] ?? Pen.of(stroke.ink.inkType).rawValue
                let look = InkLook.stored(piece, transform: stroke.transform, pen: Pen.named(brush))
                let points = zip(piece, look.pressures).map { point, pressure -> InkPoint in
                    let location = point.location.applying(stroke.transform).applying(back)
                    return InkPoint(x: Float(location.x), y: Float(location.y), pressure: pressure,
                                    elapsedMillis: Int64(point.timeOffset * 1000))
                }
                let width = look.width / max(scale, 0.01)
                strokes.append(PdfInkStroke(points: points, width: Float(width), normalizedWidth: Float(width / max(pageWidth, 1)),
                                            brush: brush))
                let color = argb(stroke.ink.color)
                colors.append(Pen.stored(dark ? NightColour.swap(color) : color, brush))
            }
        }
        return (strokes, colors)
    }
}

/// One page's canvas. PDFKit sizes it to the page; the drawing is loaded once the size is known.
final class PageInkCanvas: PKCanvasView, InkSteps {
    /// A canvas must not be its own delegate: PencilKit forwards each call back to itself until the stack runs out.
    private final class Changes: NSObject, PKCanvasViewDelegate {
        var changed: () -> Void = {}
        var lifted: () -> Void = {}
        func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) { changed() }
        func canvasViewDidEndUsingTool(_ canvasView: PKCanvasView) { lifted() }
    }
    private let changes = Changes()

    var load: ((CGSize) -> PKDrawing)?
    var save: ((PKDrawing, CGSize) -> Void)?
    var writing = false { didSet { isUserInteractionEnabled = writing; follow() } }
    /// The page is shown inverted (see [NightColour]).
    var dark = false {
        didSet {
            guard dark != oldValue else { return }
            reload()
            follow()
        }
    }
    private var strokeCount = 0
    private var loadedSize = CGSize.zero
    private var loading = false
    let backdrop: FilteredBackdrop
    let pictures: PictureColours

    init(page: PDFPage) {
        backdrop = FilteredBackdrop(page: page)
        pictures = PictureColours(page: page)
        super.init(frame: .zero)
        insertSubview(pictures, at: 0)
        insertSubview(backdrop, at: 0)
        backgroundColor = .clear
        isOpaque = false
        isScrollEnabled = false
        drawingPolicy = .anyInput
        // PDF pages are paper: dark mode must not turn black ink white.
        overrideUserInterfaceStyle = .light
        addInteraction(PencilButtons.interaction())
        changes.changed = { [unowned self] in
            guard !loading, loadedSize.width > 0 else { return }
            PenBox.shared.active = self
            let replaying = undoManager?.isUndoing == true || undoManager?.isRedoing == true
            if drawing.strokes.count == strokeCount + 1, !replaying, tool is PKInkingTool, let last = drawing.strokes.last {
                StrokeBrushes.names[last.randomSeed] = PenBox.shared.pen.rawValue
            }
            strokeCount = drawing.strokes.count
            save?(drawing, loadedSize)
        }
        changes.lifted = { if PenBox.shared.choice == .eraser && PenBox.shared.returnsToPen { PenBox.shared.choice = .ink } }
        delegate = changes
    }

    required init?(coder: NSCoder) { nil }

    override func layoutSubviews() {
        super.layoutSubviews()
        backdrop.frame = CGRect(origin: .zero, size: bounds.size)
        pictures.frame = backdrop.frame
        sendSubviewToBack(pictures)
        sendSubviewToBack(backdrop)
        guard bounds.width > 0, bounds.size != loadedSize, load != nil else { return }
        loadedSize = bounds.size
        reload()
        follow()
    }

    private func reload() {
        guard loadedSize.width > 0, let load else { return }
        loading = true
        drawing = load(loadedSize)
        // The steps hold strokes in the colours they had.
        undoManager?.removeAllActions(withTarget: self)
        strokeCount = drawing.strokes.count
        loading = false
    }

    /// Pen widths are in the notebook's 600-unit page width, as Android's reader uses them.
    func follow() {
        guard writing, bounds.width > 0 else { return }
        let chosen = PenBox.shared.readerTool(scale: bounds.width / 600)
        if dark, let pen = chosen as? PKInkingTool {
            tool = PKInkingTool(pen.inkType, color: PdfInkOverlay.color(NightColour.swap(PdfInkOverlay.argb(pen.color))), width: pen.width)
        } else {
            tool = chosen
        }
        isRulerActive = PenBox.shared.ruler
        let policy: PKCanvasViewDrawingPolicy = PenBox.shared.fingersWrite ? .anyInput : .pencilOnly
        if drawingPolicy != policy { drawingPolicy = policy }
    }

    func undo() { undoManager?.undo() }
    func redo() { undoManager?.redo() }

    func clear() { replace(with: PKDrawing()) }

    private func replace(with new: PKDrawing) {
        let old = drawing
        undoManager?.registerUndo(withTarget: self) { $0.replace(with: old) }
        drawing = new
    }
}
