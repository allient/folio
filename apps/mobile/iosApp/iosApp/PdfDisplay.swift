import SwiftUI
import PDFKit

/// How a PDF looks while reading. Nothing here changes the file, its marks or an export.
struct PdfDisplay: Equatable {
    var theme = UserDefaults.standard.string(forKey: "pdfTheme") ?? "auto"
    var layout = UserDefaults.standard.string(forKey: "pdfLayout") ?? "scroll"
    var brightness = UserDefaults.standard.double(forKey: "pdfBrightness")
    var contrast = UserDefaults.standard.double(forKey: "pdfContrast")
    /// "normal", "screen" or "width"; the fitted views leave the blank margins out.
    var fit = UserDefaults.standard.string(forKey: "pdfFit") ?? "normal"
    /// The part of each page chosen by hand as "x,y,width,height" shares of the page; empty shows it all.
    var crop = ""
    /// Embolden and sharpen 0 to 5, watermark bleaching 0 to 100, as on Android.
    var embolden = UserDefaults.standard.integer(forKey: "pdfEmbolden")
    var sharpen = UserDefaults.standard.integer(forKey: "pdfSharpen")
    var bleach = UserDefaults.standard.integer(forKey: "pdfBleach")
    /// Smooths the pages when they are scaled; off shows the pixels as they are.
    var smooth = UserDefaults.standard.object(forKey: "pdfSmooth") as? Bool ?? true

    /// On a dark page the pictures keep their colours, as on Android.
    var keepsPictures = UserDefaults.standard.object(forKey: "pdfNightImages") as? Bool ?? true
    /// Two pages side by side read from right to left.
    var rightToLeft = UserDefaults.standard.bool(forKey: "pdfRtl")

    var filters: PageFilters { PageFilters(embolden: embolden, sharpen: sharpen, bleach: bleach) }
    var adjusted: Bool { brightness != 0 || contrast > 0 || theme == "sepia" || theme == "dark" || filters.active }

    func save() {
        UserDefaults.standard.set(theme, forKey: "pdfTheme")
        UserDefaults.standard.set(layout, forKey: "pdfLayout")
        UserDefaults.standard.set(brightness, forKey: "pdfBrightness")
        UserDefaults.standard.set(contrast, forKey: "pdfContrast")
        UserDefaults.standard.set(fit, forKey: "pdfFit")
        UserDefaults.standard.set(embolden, forKey: "pdfEmbolden")
        UserDefaults.standard.set(sharpen, forKey: "pdfSharpen")
        UserDefaults.standard.set(bleach, forKey: "pdfBleach")
        UserDefaults.standard.set(smooth, forKey: "pdfSmooth")
        UserDefaults.standard.set(keepsPictures, forKey: "pdfNightImages")
        UserDefaults.standard.set(rightToLeft, forKey: "pdfRtl")
    }
}

/// Lies over the pages and blends with them; touches go through.
private final class Tint: UIView {
    init(filter: String?) {
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        autoresizingMask = [.flexibleWidth, .flexibleHeight]
        layer.compositingFilter = filter
    }
    required init?(coder: NSCoder) { nil }
}

final class PdfContainer: UIView {
    private let pdf: UIView
    private let invert = Tint(filter: "differenceBlendMode")
    private let warm = Tint(filter: "multiplyBlendMode")
    private let light = Tint(filter: nil)
    // Burning with a grey darkens ink and leaves white paper white.
    private let burn = Tint(filter: "colorBurnBlendMode")
    private var applied = ""
    private var appliedTo: ObjectIdentifier?

    init(pdf: UIView) {
        self.pdf = pdf
        super.init(frame: .zero)
        for view in [pdf, burn, warm, invert, light] {
            view.frame = bounds
            view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            addSubview(view)
        }
        invert.backgroundColor = .white
        warm.backgroundColor = UIColor(red: 0.96, green: 0.90, blue: 0.78, alpha: 1)
    }
    required init?(coder: NSCoder) { nil }

    func show(_ display: PdfDisplay, dark: Bool) {
        burn.isHidden = display.contrast <= 0
        burn.backgroundColor = UIColor(white: 1 - display.contrast, alpha: 1)
        warm.isHidden = display.theme != "sepia"
        invert.isHidden = !(display.theme == "dark" || (display.theme == "auto" && dark))
        light.backgroundColor = (display.brightness < 0 ? UIColor.black : UIColor.white).withAlphaComponent(min(abs(display.brightness), 0.6))
        guard let view = pdf as? PDFView else { return }
        // Under the inversion a light desk is what comes out dark.
        view.backgroundColor = invert.isHidden ? .secondarySystemBackground : UIColor(white: 0.9, alpha: 1)
        view.interpolationQuality = display.smooth ? .high : .none
        (view.pageOverlayViewProvider as? PdfInkOverlay)?.filters = display.filters
        (view.pageOverlayViewProvider as? PdfInkOverlay)?.darkPages = !invert.isHidden && display.keepsPictures
        (view.pageOverlayViewProvider as? PdfInkOverlay)?.inverted = !invert.isHidden
        if view.displaysRTL != display.rightToLeft { view.displaysRTL = display.rightToLeft }
        let mode: PDFDisplayMode = display.layout == "single" ? .singlePage : display.layout == "two" ? .twoUpContinuous : .singlePageContinuous
        if view.displayMode != mode {
            let page = view.currentPage
            view.displayDirection = display.layout == "single" ? .horizontal : .vertical
            view.usePageViewController(display.layout == "single")
            view.displayMode = mode
            view.autoScales = true
            if let page { view.go(to: page) }
        }
        frame(view, display)
    }

    /// Crops the pages as read; the file, its marks and its ink keep the whole page's coordinates.
    private func frame(_ view: PDFView, _ display: PdfDisplay) {
        guard let document = view.document else { return }
        let key = "\(display.fit)|\(display.crop)"
        let same = appliedTo == ObjectIdentifier(document)
        if same && key == applied { return }
        let first = !same
        applied = key
        appliedTo = ObjectIdentifier(document)
        if first && display.fit == "normal" && display.crop.isEmpty { return }
        let originals = (0..<document.pageCount).map { document.page(at: $0).map(PageBoxes.original) ?? .zero }
        let parts = display.crop.split(separator: ",").compactMap { Double($0) }.map { CGFloat($0) }
        let trim = display.fit != "normal"
        let url = document.documentURL
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            // A second copy of the file is read here, so the one on screen is left to the main thread.
            let copy = trim ? url.flatMap(PDFDocument.init) : nil
            let boxes = originals.enumerated().map { index, original -> CGRect in
                var box = original
                if parts.count == 4 {
                    box = CGRect(x: original.minX + parts[0] * original.width, y: original.minY + parts[1] * original.height,
                                 width: parts[2] * original.width, height: parts[3] * original.height)
                }
                if let page = copy?.page(at: index), page.rotation == 0, let content = Self.content(page) {
                    let found = box.intersection(content)
                    if !found.isNull && found.width > original.width * 0.2 && found.height > 8 { box = found }
                }
                return box
            }
            DispatchQueue.main.async {
                guard let self, self.applied == key, view.document === document else { return }
                let page = view.currentPage
                for (index, box) in boxes.enumerated() { document.page(at: index)?.setBounds(box, for: .cropBox) }
                // Put back, so that every page and the ink over it is laid out for its new box.
                view.document = nil
                view.document = document
                view.autoScales = true
                if let page { view.go(to: page) }
                if display.fit == "screen", let page {
                    let size = page.bounds(for: .cropBox).size
                    view.scaleFactor = min(view.bounds.width / max(size.width, 1), view.bounds.height / max(size.height, 1))
                }
            }
        }
    }

    /// The box around everything on the page that is not white, with a little room, in page points.
    static func content(_ page: PDFPage) -> CGRect? {
        let bounds = page.bounds(for: .cropBox)
        let scale = 200 / max(bounds.width, bounds.height, 1)
        let size = CGSize(width: (bounds.width * scale).rounded(), height: (bounds.height * scale).rounded())
        guard let image = page.thumbnail(of: size, for: .cropBox).cgImage else { return nil }
        let width = image.width, height = image.height
        var pixels = [UInt8](repeating: 255, count: width * height)
        guard let context = CGContext(data: &pixels, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return nil }
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        var left = width, right = -1, top = height, bottom = -1
        for y in 0..<height {
            for x in 0..<width where pixels[y * width + x] < 235 {
                left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
            }
        }
        if right < 0 { return nil }
        // The pixel rows run from the top, page points from the bottom.
        let x = bounds.width / CGFloat(width), y = bounds.height / CGFloat(height)
        return CGRect(x: bounds.minX + CGFloat(left) * x, y: bounds.minY + CGFloat(height - 1 - bottom) * y,
                      width: CGFloat(right - left + 1) * x, height: CGFloat(bottom - top + 1) * y).insetBy(dx: -8, dy: -8)
    }
}

/// Each page's crop box as the file has it, remembered before the reader changes what is shown.
enum PageBoxes {
    private static let boxes = NSMapTable<PDFPage, NSValue>.weakToStrongObjects()

    static func original(_ page: PDFPage) -> CGRect {
        if let box = boxes.object(forKey: page) { return box.cgRectValue }
        let box = page.bounds(for: .cropBox)
        boxes.setObject(NSValue(cgRect: box), forKey: page)
        return box
    }
}

/// A copy of the PDF as it looks with the display adjustments: its pages become pictures, one at a time.
func adjustedPdf(_ source: URL, display: PdfDisplay, dark: Bool) -> URL? {
    guard let document = PDFDocument(url: source) else { return nil }
    let name = source.deletingPathExtension().lastPathComponent + " (adjusted).pdf"
    let url = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(name)
    let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 595, height: 842))
    do {
        try renderer.writePDF(to: url) { context in
            for index in 0..<document.pageCount {
                autoreleasepool {
                    guard let page = document.page(at: index) else { return }
                    let size = page.bounds(for: .cropBox).size
                    let turned = page.rotation % 180 != 0
                    let shown = turned ? CGSize(width: size.height, height: size.width) : size
                    let scale = 2000 / max(shown.width, shown.height, 1)
                    let picture = display.filters.applied(to: page.thumbnail(of: CGSize(width: shown.width * scale, height: shown.height * scale), for: .cropBox))
                    let area = CGRect(origin: .zero, size: shown)
                    context.beginPage(withBounds: area, pageInfo: [:])
                    let jpeg = picture.jpegData(compressionQuality: 0.8).flatMap(UIImage.init)
                    (jpeg ?? picture).draw(in: area)
                    let target = context.cgContext
                    func wash(_ color: UIColor, _ mode: CGBlendMode) {
                        target.setBlendMode(mode)
                        target.setFillColor(color.cgColor)
                        target.fill(area)
                    }
                    if display.contrast > 0 { wash(UIColor(white: 1 - display.contrast, alpha: 1), .colorBurn) }
                    if display.theme == "sepia" { wash(UIColor(red: 0.96, green: 0.90, blue: 0.78, alpha: 1), .multiply) }
                    if display.theme == "dark" || display.theme == "auto" && dark {
                        wash(.white, .difference)
                        // Pictures keep their colours: inverting them twice gives them back.
                        let pictures = !display.keepsPictures ? [] : page.pageRef.map { PdfImageRegions.fractions(PdfImageRegions.boxes($0), crop: page.bounds(for: .cropBox), rotation: page.rotation) } ?? []
                        target.setBlendMode(.difference)
                        target.setFillColor(UIColor.white.cgColor)
                        for rect in pictures {
                            target.fill(CGRect(x: rect.minX * area.width, y: rect.minY * area.height, width: rect.width * area.width, height: rect.height * area.height))
                        }
                    }
                    if display.brightness != 0 {
                        wash((display.brightness < 0 ? UIColor.black : UIColor.white).withAlphaComponent(min(abs(display.brightness), 0.6)), .normal)
                    }
                }
            }
        }
    } catch { return nil }
    return url
}

struct PdfDisplayView: UIViewRepresentable {
    let pdf: UIView
    let display: PdfDisplay
    /// Changes when the book opens, so a saved fit or crop is applied to it.
    let pageCount: Int32
    @Environment(\.colorScheme) private var scheme

    func makeUIView(context: Context) -> PdfContainer { PdfContainer(pdf: pdf) }
    func updateUIView(_ view: PdfContainer, context: Context) { view.show(display, dark: scheme == .dark) }
}

struct PdfDisplayPanel: View {
    @Binding var display: PdfDisplay
    let crop: () -> Void
    let export: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Form {
            Picker("Page theme", selection: $display.theme) {
                Text("Match device").tag("auto")
                Text("Light").tag("light")
                Text("Sepia").tag("sepia")
                Text("Dark").tag("dark")
            }
            if display.theme == "auto" || display.theme == "dark" { Toggle("Keep picture colours", isOn: $display.keepsPictures) }
            Picker("Layout", selection: $display.layout) {
                Text("Continuous scroll").tag("scroll")
                Text("One page").tag("single")
                Text("Two pages").tag("two")
            }
            if display.layout != "scroll" { Toggle("Right to left", isOn: $display.rightToLeft) }
            LabeledContent("Brightness") { Slider(value: $display.brightness, in: -0.5...0.5) }
            LabeledContent("Darker text") { Slider(value: $display.contrast, in: 0...0.5) }
            Stepper("Embolden: \(display.embolden)", value: $display.embolden, in: 0...5)
            Stepper("Sharpen: \(display.sharpen)", value: $display.sharpen, in: 0...5)
            LabeledContent("Watermark bleaching") {
                Slider(value: Binding(get: { Double(display.bleach) }, set: { display.bleach = Int($0.rounded()) }), in: 0...100)
            }
            Toggle("Smoothing", isOn: $display.smooth)
            if display.crop.isEmpty {
                Picker("Fit", selection: $display.fit) {
                    Text("Normal").tag("normal")
                    Text("Fit screen").tag("screen")
                    Text("Fit width").tag("width")
                }
            }
            Button("Crop margins") { dismiss(); crop() }
            if display.adjusted {
                Button("Export adjusted PDF (as pictures)") { dismiss(); export() }
            }
            Button("Reset") {
                display = PdfDisplay(theme: "auto", layout: "scroll", brightness: 0, contrast: 0, fit: "normal", crop: "",
                                     embolden: 0, sharpen: 0, bleach: 0, smooth: true, keepsPictures: true, rightToLeft: false)
            }
        }
        .frame(minWidth: 360, minHeight: 600)
        .onChange(of: display) { _, value in value.save() }
    }
}

/// A box dragged over the page, kept once confirmed.
struct CropLayer: View {
    let done: (CGRect?) -> Void
    @State private var box: CGRect?

    var body: some View {
        ZStack(alignment: .bottom) {
            Color.black.opacity(0.001)
                .gesture(DragGesture(minimumDistance: 2).onChanged { drag in
                    box = CGRect(x: min(drag.startLocation.x, drag.location.x), y: min(drag.startLocation.y, drag.location.y),
                                 width: abs(drag.translation.width), height: abs(drag.translation.height))
                })
            if let box {
                Rectangle().stroke(Color.accentColor, style: StrokeStyle(lineWidth: 2, dash: [6, 4]))
                    .frame(width: box.width, height: box.height).position(x: box.midX, y: box.midY)
                    .allowsHitTesting(false)
            }
            HStack {
                Button("Cancel", role: .cancel) { done(nil) }.buttonStyle(.bordered)
                Button("Crop") { done(box) }.buttonStyle(.borderedProminent).disabled((box?.width ?? 0) < 40 || (box?.height ?? 0) < 40)
            }
            .padding(8).background(.bar, in: Capsule()).padding()
        }
    }
}
