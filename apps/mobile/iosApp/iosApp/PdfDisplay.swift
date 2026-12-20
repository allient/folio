import SwiftUI
import PDFKit

/// How a PDF looks while reading. Nothing here changes the file, its marks or an export.
struct PdfDisplay: Equatable {
    var theme = UserDefaults.standard.string(forKey: "pdfTheme") ?? "auto"
    var layout = UserDefaults.standard.string(forKey: "pdfLayout") ?? "scroll"
    var brightness = UserDefaults.standard.double(forKey: "pdfBrightness")

    func save() {
        UserDefaults.standard.set(theme, forKey: "pdfTheme")
        UserDefaults.standard.set(layout, forKey: "pdfLayout")
        UserDefaults.standard.set(brightness, forKey: "pdfBrightness")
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

    init(pdf: UIView) {
        self.pdf = pdf
        super.init(frame: .zero)
        for view in [pdf, warm, invert, light] {
            view.frame = bounds
            view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            addSubview(view)
        }
        invert.backgroundColor = .white
        warm.backgroundColor = UIColor(red: 0.96, green: 0.90, blue: 0.78, alpha: 1)
    }
    required init?(coder: NSCoder) { nil }

    func show(_ display: PdfDisplay, dark: Bool) {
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
            Button("Reset") { display = PdfDisplay(theme: "auto", layout: "scroll", brightness: 0) }
        }
        .frame(minWidth: 360, minHeight: 300)
        .onChange(of: display) { _, value in value.save() }
    }
}
