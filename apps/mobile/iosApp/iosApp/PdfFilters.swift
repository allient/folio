import UIKit
import PDFKit

/// The pixel adjustments of the PDF reader, the same as Android's `adjustReaderImage`: display and adjusted export only.
struct PageFilters: Equatable {
    /// 0 to 5.
    var embolden = 0
    /// 0 to 5.
    var sharpen = 0
    /// 0 to 100.
    var bleach = 0

    var active: Bool { embolden > 0 || sharpen > 0 || bleach > 0 }

    /// Changes RGBA pixels in place, row by row, keeping three source rows as Android does.
    func apply(_ pixels: UnsafeMutablePointer<UInt8>, width: Int, height: Int, rowBytes: Int) {
        guard active, width > 0, height > 0 else { return }
        let bold = Float(min(max(embolden, 0), 5)) / 5
        let sharp = Float(min(max(sharpen, 0), 5)) * 0.3
        let wash = Float(min(max(bleach, 0), 100)) / 100
        let span = width * 4
        var previous = [UInt8](repeating: 0, count: span)
        var current = [UInt8](repeating: 0, count: span)
        var next = [UInt8](repeating: 0, count: span)
        func row(_ y: Int, into buffer: inout [UInt8]) {
            buffer.withUnsafeMutableBufferPointer { $0.baseAddress!.update(from: pixels + y * rowBytes, count: span) }
        }
        row(0, into: &current)
        previous = current
        row(min(1, height - 1), into: &next)
        for y in 0..<height {
            let out = pixels + y * rowBytes
            for x in 0..<width {
                let i = x * 4, left = max(x - 1, 0) * 4, right = min(x + 1, width - 1) * 4
                let luminance = (Float(current[i]) * 0.2126 + Float(current[i + 1]) * 0.7152 + Float(current[i + 2]) * 0.0722) / 255
                let light = min(max((luminance - 0.4) / 0.6, 0), 1)
                for c in 0..<3 {
                    let center = Float(current[i + c])
                    let above = Float(previous[i + c]), below = Float(next[i + c])
                    let before = Float(current[left + c]), after = Float(current[right + c])
                    var value = center + bold * (min(center, above, below, before, after) - center)
                    value += sharp * (center - (above + below + before + after) / 4)
                    value += wash * light * light * 155
                    out[i + c] = UInt8(min(max(value.rounded(), 0), 255))
                }
            }
            swap(&previous, &current)
            swap(&current, &next)
            if y + 2 < height { row(y + 2, into: &next) } else { next = current }
        }
    }

    /// The image with the adjustments, or the image itself when there are none.
    func applied(to image: UIImage) -> UIImage {
        guard active, let cg = image.cgImage else { return image }
        let width = cg.width, height = cg.height
        guard let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue),
              let data = context.data else { return image }
        context.draw(cg, in: CGRect(x: 0, y: 0, width: width, height: height))
        apply(data.assumingMemoryBound(to: UInt8.self), width: width, height: height, rowBytes: context.bytesPerRow)
        return context.makeImage().map { UIImage(cgImage: $0, scale: image.scale, orientation: image.imageOrientation) } ?? image
    }
}

/// The page as a picture with the filters applied, under the page's ink. PDFKit's own drawing stays below it, so turning
/// the filters off shows the vector page again. The picture has Android's resolution cap (2560 pixels on the long side).
final class FilteredBackdrop: UIImageView {
    private weak var page: PDFPage?
    private var shown: (PageFilters, CGRect)?
    private var job = 0

    init(page: PDFPage) {
        self.page = page
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        contentMode = .scaleToFill
        isHidden = true
    }
    required init?(coder: NSCoder) { nil }

    func show(_ filters: PageFilters) {
        guard let page else { return }
        let box = page.bounds(for: .cropBox)
        if let shown, shown.0 == filters, shown.1 == box { return }
        shown = (filters, box)
        job += 1
        guard filters.active else { isHidden = true; image = nil; return }
        let turned = page.rotation % 180 != 0
        let size = turned ? CGSize(width: box.height, height: box.width) : box.size
        let pixels = 2560 / max(size.width, size.height, 1)
        let target = CGSize(width: size.width * pixels / UIScreen.main.scale, height: size.height * pixels / UIScreen.main.scale)
        let ticket = job
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            let picture = filters.applied(to: page.thumbnail(of: target, for: .cropBox))
            DispatchQueue.main.async {
                guard let self, self.job == ticket else { return }
                self.image = picture
                self.isHidden = false
            }
        }
    }
}
