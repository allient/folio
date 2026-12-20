import SwiftUI
import PDFKit

/// How a PDF looks while reading. Nothing here changes the file, its marks or an export.
struct PdfDisplay: Equatable {
    var theme = UserDefaults.standard.string(forKey: "pdfTheme") ?? "auto"
    var layout = UserDefaults.standard.string(forKey: "pdfLayout") ?? "scroll"
    var brightness = UserDefaults.standard.double(forKey: "pdfBrightness")
    var contrast = UserDefaults.standard.double(forKey: "pdfContrast")
    var trim = UserDefaults.standard.bool(forKey: "pdfTrim")

    func save() {
        UserDefaults.standard.set(theme, forKey: "pdfTheme")
        UserDefaults.standard.set(layout, forKey: "pdfLayout")
        UserDefaults.standard.set(brightness, forKey: "pdfBrightness")
        UserDefaults.standard.set(contrast, forKey: "pdfContrast")
        UserDefaults.standard.set(trim, forKey: "pdfTrim")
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
    private var trimmed = false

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
        let mode: PDFDisplayMode = display.layout == "single" ? .singlePage : display.layout == "two" ? .twoUpContinuous : .singlePageContinuous
        if view.displayMode != mode {
            let page = view.currentPage
            view.displayDirection = display.layout == "single" ? .horizontal : .vertical
            view.usePageViewController(display.layout == "single")
            view.displayMode = mode
            view.autoScales = true
            if let page { view.go(to: page) }
        }
        // Zooming past the blank margins keeps the pages, and so the marks on them, as they are.
        if display.trim, let page = view.currentPage {
            let target = view.scaleFactorForSizeToFit / Self.contentWidth(page)
            if target > 0, abs(view.scaleFactor - target) > 0.01 { view.scaleFactor = target; view.go(to: page) }
            trimmed = true
        } else if trimmed {
            view.autoScales = true
            trimmed = false
        }
    }
}

extension PdfContainer {
    /// The share of the page's width, around its middle, that holds anything but white.
    static func contentWidth(_ page: PDFPage) -> CGFloat {
        let size = CGSize(width: 120, height: 170)
        guard let image = page.thumbnail(of: size, for: .cropBox).cgImage else { return 1 }
        let width = image.width, height = image.height
        var pixels = [UInt8](repeating: 255, count: width * height)
        guard let context = CGContext(data: &pixels, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return 1 }
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        var reach = 0.0
        for y in 0..<height {
            for x in 0..<width where pixels[y * width + x] < 235 { reach = max(reach, abs(Double(x) + 0.5 - Double(width) / 2)) }
        }
        return reach == 0 ? 1 : CGFloat(min(1, max(0.5, reach * 2 / Double(width) + 0.04)))
    }
}

struct PdfDisplayView: UIViewRepresentable {
    let pdf: UIView
    let display: PdfDisplay
    @Environment(\.colorScheme) private var scheme

    func makeUIView(context: Context) -> PdfContainer { PdfContainer(pdf: pdf) }
    func updateUIView(_ view: PdfContainer, context: Context) { view.show(display, dark: scheme == .dark) }
}

struct PdfDisplayPanel: View {
    @Binding var display: PdfDisplay

    var body: some View {
        Form {
            Picker("Page theme", selection: $display.theme) {
                Text("Match device").tag("auto")
                Text("Light").tag("light")
                Text("Sepia").tag("sepia")
                Text("Dark").tag("dark")
            }
            Picker("Layout", selection: $display.layout) {
                Text("Continuous scroll").tag("scroll")
                Text("One page").tag("single")
                Text("Two pages").tag("two")
            }
            LabeledContent("Brightness") { Slider(value: $display.brightness, in: -0.5...0.5) }
            LabeledContent("Darker text") { Slider(value: $display.contrast, in: 0...0.5) }
            Toggle("Trim margins", isOn: $display.trim)
            Button("Reset") { display = PdfDisplay(theme: "auto", layout: "scroll", brightness: 0) }
        }
        .frame(minWidth: 360, minHeight: 300)
        .onChange(of: display) { _, value in value.save() }
    }
}
