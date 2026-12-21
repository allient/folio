import PDFKit
import UIKit

/// Where a PDF page draws its pictures, so dark pages leave them in colour (Android's `PdfImageRegions`, issue #31).
///
/// Left out, so they still turn dark with the page: a picture covering most of the page (a scanned page), 1-bit pictures
/// (scanned text and line art) and stencil masks (drawn in the text colour, like glyphs).
enum PdfImageRegions {
    /// A picture covering this much of the page is the page itself (a scan): it turns dark with the page.
    static let pageCover: CGFloat = 0.7
    private static let minArea: CGFloat = 0.0001
    private static let maxRegions = 200

    /// The pictures' boxes in the page's user space; empty when the page cannot be read. Call off the main thread.
    static func boxes(_ page: CGPDFPage) -> [CGRect] {
        let walker = Walker()
        let stream = CGPDFContentStreamCreateWithPage(page)
        walker.scan(stream)
        return walker.boxes
    }

    /// User-space boxes as top-down 0..1 fractions of the page as shown ([crop] box, [rotation]), filtered.
    static func fractions(_ boxes: [CGRect], crop: CGRect, rotation: Int) -> [CGRect] {
        guard crop.width > 0, crop.height > 0 else { return [] }
        let turn = ((rotation % 360) + 360) % 360
        func clamp(_ value: CGFloat) -> CGFloat { min(max(value, 0), 1) }
        return boxes.compactMap { box -> CGRect? in
            let u0 = clamp((box.minX - crop.minX) / crop.width), u1 = clamp((box.maxX - crop.minX) / crop.width)
            let v0 = clamp(1 - (box.maxY - crop.minY) / crop.height), v1 = clamp(1 - (box.minY - crop.minY) / crop.height)
            let rect: CGRect
            switch turn {
            case 90: rect = CGRect(x: 1 - v1, y: u0, width: v1 - v0, height: u1 - u0)
            case 180: rect = CGRect(x: 1 - u1, y: 1 - v1, width: u1 - u0, height: v1 - v0)
            case 270: rect = CGRect(x: v0, y: 1 - u1, width: v1 - v0, height: u1 - u0)
            default: rect = CGRect(x: u0, y: v0, width: u1 - u0, height: v1 - v0)
            }
            let area = rect.width * rect.height
            return area >= minArea && area < pageCover ? rect : nil
        }.prefix(maxRegions).map { $0 }
    }

    /// Walks a content stream and the forms it draws, keeping the transformation (q, Q, cm) to place each picture.
    private final class Walker {
        var boxes: [CGRect] = []
        private var matrix = CGAffineTransform.identity
        private var saved: [CGAffineTransform] = []
        private var streams: [CGPDFContentStreamRef] = []
        private var depth = 0

        private static let table: CGPDFOperatorTableRef = {
            let table = CGPDFOperatorTableCreate()!
            CGPDFOperatorTableSetCallback(table, "q") { _, info in walker(info).saved.append(walker(info).matrix) }
            CGPDFOperatorTableSetCallback(table, "Q") { _, info in
                let walker = walker(info)
                if let last = walker.saved.popLast() { walker.matrix = last }
            }
            CGPDFOperatorTableSetCallback(table, "cm") { scanner, info in
                var values = [CGPDFReal](repeating: 0, count: 6)
                for index in (0..<6).reversed() { guard CGPDFScannerPopNumber(scanner, &values[index]) else { return } }
                let walker = walker(info)
                walker.matrix = CGAffineTransform(a: values[0], b: values[1], c: values[2], d: values[3], tx: values[4], ty: values[5])
                    .concatenating(walker.matrix)
            }
            CGPDFOperatorTableSetCallback(table, "Do") { scanner, info in
                var name: UnsafePointer<CChar>?
                guard CGPDFScannerPopName(scanner, &name), let name else { return }
                walker(info).draw(name)
            }
            CGPDFOperatorTableSetCallback(table, "EI") { scanner, info in
                var stream: CGPDFStreamRef?
                guard CGPDFScannerPopStream(scanner, &stream), let stream, let dictionary = CGPDFStreamGetDictionary(stream) else { return }
                if flag(dictionary, "IM") || flag(dictionary, "ImageMask") { return }
                let bits = integer(dictionary, "BPC") ?? integer(dictionary, "BitsPerComponent") ?? 8
                if bits > 1 { walker(info).record() }
            }
            return table
        }()

        private static func walker(_ info: UnsafeMutableRawPointer?) -> Walker {
            Unmanaged<Walker>.fromOpaque(info!).takeUnretainedValue()
        }

        private static func flag(_ dictionary: CGPDFDictionaryRef, _ key: String) -> Bool {
            var value: CGPDFBoolean = 0
            return CGPDFDictionaryGetBoolean(dictionary, key, &value) && value != 0
        }

        private static func integer(_ dictionary: CGPDFDictionaryRef, _ key: String) -> Int? {
            var value: CGPDFInteger = 0
            return CGPDFDictionaryGetInteger(dictionary, key, &value) ? Int(value) : nil
        }

        func scan(_ stream: CGPDFContentStreamRef) {
            guard depth < 12 else { return }
            depth += 1
            streams.append(stream)
            let scanner = CGPDFScannerCreate(stream, Self.table, Unmanaged.passUnretained(self).toOpaque())
            CGPDFScannerScan(scanner)
            CGPDFScannerRelease(scanner)
            streams.removeLast()
            depth -= 1
        }

        private func draw(_ name: UnsafePointer<CChar>) {
            guard let stream = streams.last,
                  let object = CGPDFContentStreamGetResource(stream, "XObject", name) else { return }
            var xobject: CGPDFStreamRef?
            guard CGPDFObjectGetValue(object, .stream, &xobject), let xobject,
                  let dictionary = CGPDFStreamGetDictionary(xobject) else { return }
            var subtype: UnsafePointer<CChar>?
            guard CGPDFDictionaryGetName(dictionary, "Subtype", &subtype), let subtype else { return }
            switch String(cString: subtype) {
            case "Image":
                if Self.flag(dictionary, "ImageMask") { return }
                if (Self.integer(dictionary, "BitsPerComponent") ?? 8) > 1 { record() }
            case "Form":
                var resources: CGPDFDictionaryRef?
                CGPDFDictionaryGetDictionary(dictionary, "Resources", &resources)
                let form = CGPDFContentStreamCreateWithStream(xobject, resources ?? dictionary, stream)
                let outer = matrix, outerSaved = saved
                var array: CGPDFArrayRef?
                if CGPDFDictionaryGetArray(dictionary, "Matrix", &array), let array, CGPDFArrayGetCount(array) == 6 {
                    var values = [CGPDFReal](repeating: 0, count: 6)
                    for index in 0..<6 { CGPDFArrayGetNumber(array, index, &values[index]) }
                    matrix = CGAffineTransform(a: values[0], b: values[1], c: values[2], d: values[3], tx: values[4], ty: values[5])
                        .concatenating(matrix)
                }
                scan(form)
                CGPDFContentStreamRelease(form)
                matrix = outer
                saved = outerSaved
            default: return
            }
        }

        /// The current transformation maps the unit square onto the picture.
        func record() {
            guard boxes.count < PdfImageRegions.maxRegions * 4 else { return }
            boxes.append(CGRect(x: 0, y: 0, width: 1, height: 1).applying(matrix))
        }
    }
}

/// Over a page and under its ink: the page's pictures drawn already inverted, so the reader's dark-page inversion, which
/// lies over everything, shows them in their own colours. Only the pictures show (a mask of their boxes).
final class PictureColours: UIImageView {
    private weak var page: PDFPage?
    /// The pictures in the page's user space; placed against the crop box when laid out, since cropping changes it.
    private var boxes: [CGRect]?
    private var reading = false
    private var drawnFor: CGRect?
    private var job = 0
    private let cut = CAShapeLayer()
    var on = false { didSet { if on != oldValue { update() } } }

    init(page: PDFPage) {
        self.page = page
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        contentMode = .scaleToFill
        isHidden = true
        layer.mask = cut
    }
    required init?(coder: NSCoder) { nil }

    override func layoutSubviews() {
        super.layoutSubviews()
        update()
    }

    private func update() {
        guard on, let page else { isHidden = true; return }
        guard let boxes else { read(page); return }
        let crop = page.bounds(for: .cropBox)
        let rects = PdfImageRegions.fractions(boxes, crop: crop, rotation: page.rotation)
        guard !rects.isEmpty, bounds.width > 0 else { isHidden = true; return }
        let path = UIBezierPath()
        for rect in rects {
            path.append(UIBezierPath(rect: CGRect(x: rect.minX * bounds.width, y: rect.minY * bounds.height,
                                                  width: rect.width * bounds.width, height: rect.height * bounds.height)))
        }
        cut.frame = bounds
        cut.path = path.cgPath
        if drawnFor != crop { draw(page, crop: crop) } else { isHidden = image == nil }
    }

    private func read(_ page: PDFPage) {
        guard !reading, let url = page.document?.documentURL, let index = page.document?.index(for: page) else { return }
        reading = true
        // Its own copy of the file, so the one PDFKit draws from stays with the main thread.
        DispatchQueue.global(qos: .utility).async { [weak self] in
            let found = CGPDFDocument(url as CFURL)?.page(at: index + 1).map(PdfImageRegions.boxes) ?? []
            DispatchQueue.main.async {
                guard let self else { return }
                self.reading = false
                self.boxes = found
                self.update()
            }
        }
    }

    /// The page as a negative, as large as the filtered page picture (2560 px long side).
    private func draw(_ page: PDFPage, crop: CGRect) {
        drawnFor = crop
        job += 1
        let ticket = job
        let size = page.rotation % 180 != 0 ? CGSize(width: crop.height, height: crop.width) : crop.size
        let pixels = 2560 / max(size.width, size.height, 1)
        let target = CGSize(width: size.width * pixels / UIScreen.main.scale, height: size.height * pixels / UIScreen.main.scale)
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let picture = page.thumbnail(of: target, for: .cropBox)
            let negative = UIGraphicsImageRenderer(size: picture.size, format: picture.imageRendererFormat).image { context in
                picture.draw(at: .zero)
                context.cgContext.setBlendMode(.difference)
                context.cgContext.setFillColor(UIColor.white.cgColor)
                context.cgContext.fill(CGRect(origin: .zero, size: picture.size))
            }
            DispatchQueue.main.async {
                guard let self, self.job == ticket else { return }
                self.image = negative
                self.isHidden = !self.on
            }
        }
    }
}
