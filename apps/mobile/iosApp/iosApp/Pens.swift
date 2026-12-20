import PencilKit
import SwiftUI
import Shared

/// Folio's pens on PencilKit: Apple draws them, so writing is as quick as with its own picker. Each keeps the brush
/// name Android saves, its colour and its width.
enum Pen: String, CaseIterable, Identifiable {
    case pen = "Pen", fineliner = "Fineliner", fountain = "Fountain pen", pencil = "Pencil"
    case highlighter = "Highlighter", chalk = "Chalk", paint = "Paint brush"

    var id: String { rawValue }
    var title: LocalizedStringKey { LocalizedStringKey(rawValue) }

    var ink: PKInk.InkType {
        switch self {
        case .pen: .pen
        case .fineliner: .monoline
        case .fountain: .fountainPen
        case .pencil: .pencil
        case .highlighter: .marker
        case .chalk: .crayon
        case .paint: .watercolor
        }
    }

    var symbol: String {
        switch self {
        case .pen: "pencil.tip"
        case .fineliner: "pencil.line"
        case .fountain: "paintbrush.pointed"
        case .pencil: "pencil"
        case .highlighter: "highlighter"
        case .chalk: "scribble.variable"
        case .paint: "paintbrush"
        }
    }

    /// In the notebook's 600-unit page width.
    var widths: ClosedRange<Double> { self == .highlighter || self == .paint ? 6...40 : 0.8...14 }
    var startWidth: Double { self == .highlighter ? 16 : self == .paint ? 14 : self == .chalk ? 6 : 2.5 }
    var startColor: UInt32 { self == .highlighter ? 0xFFFF_D85A : self == .pencil ? 0xFF4B_4742 : 0xFF1E_2B28 }

    /// The pen that draws a stored stroke; Android's other brushes take the nearest one.
    static func named(_ brush: String) -> Pen {
        if let pen = Pen(rawValue: brush) { return pen }
        switch brush {
        case "Brush pen", "Calligraphy": return .fountain
        case "Spray": return .chalk
        default: return brush.contains("Highlighter") ? .highlighter : .pen
        }
    }

    static func of(_ ink: PKInk.InkType) -> Pen { allCases.first { $0.ink == ink } ?? .pen }
}

/// The tool in the hand, one for every page.
final class PenBox: ObservableObject {
    enum Choice: String { case ink, eraser, lasso }
    static let shared = PenBox()
    private let store = UserDefaults.standard

    @Published var choice = Choice.ink
    @Published var pen = Pen(rawValue: UserDefaults.standard.string(forKey: "pen") ?? "") ?? .pen { didSet { store.set(pen.rawValue, forKey: "pen") } }
    @Published var colors: [String: Int] = (UserDefaults.standard.dictionary(forKey: "pen-colors") as? [String: Int]) ?? [:] { didSet { store.set(colors, forKey: "pen-colors") } }
    @Published var widths: [String: Double] = (UserDefaults.standard.dictionary(forKey: "pen-widths") as? [String: Double]) ?? [:] { didSet { store.set(widths, forKey: "pen-widths") } }
    @Published var wholeStrokes = UserDefaults.standard.bool(forKey: "eraser-strokes") { didSet { store.set(wholeStrokes, forKey: "eraser-strokes") } }
    @Published var ruler = false
    /// The surface written on last, which Undo and Redo act on.
    weak var active: PencilInkSurface?

    func color(of pen: Pen) -> UInt32 { colors[pen.rawValue].map { UInt32(truncatingIfNeeded: $0) } ?? pen.startColor }
    func width(of pen: Pen) -> Double { widths[pen.rawValue] ?? pen.startWidth }

    func pick(_ pen: Pen) { self.pen = pen; choice = .ink }

    /// The PencilKit tool for a page [scale] times 600 points wide.
    func tool(scale: CGFloat) -> PKTool {
        switch choice {
        case .eraser: PKEraserTool(wholeStrokes ? .vector : .bitmap)
        case .lasso: PKLassoTool()
        case .ink: PKInkingTool(pen.ink, color: Color.argb(color(of: pen)), width: CGFloat(width(of: pen)) * scale)
        }
    }
}

extension Color {
    static func argb(_ value: UInt32) -> UIColor {
        UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                blue: CGFloat(value & 255) / 255, alpha: CGFloat((value >> 24) & 255) / 255)
    }
}

/// The pens, eraser, colours and undo across the top, as on Android. A tap on the pen in use opens its settings.
struct PenBar: View {
    @ObservedObject private var box = PenBox.shared
    @State private var settings = false
    private let swatches: [UInt32] = [0xFF1E_2B28, 0xFF00_50A0, 0xFFC6_3D2F, 0xFF2F_7A68, 0xFFFF_D85A]

    var body: some View {
        HStack(spacing: 4) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    ForEach(Pen.allCases) { pen in
                        tool(pen.title, pen.symbol, selected: box.choice == .ink && box.pen == pen, mark: Color(Color.argb(box.color(of: pen)))) {
                            if box.choice == .ink && box.pen == pen { settings = true } else { box.pick(pen) }
                        }
                    }
                    Divider().frame(height: 28)
                    tool("Eraser", "eraser", selected: box.choice == .eraser) {
                        if box.choice == .eraser { settings = true } else { box.choice = .eraser }
                    }
                    tool("Lasso", "lasso", selected: box.choice == .lasso) { box.choice = .lasso }
                    tool("Ruler", "ruler", selected: box.ruler) { box.ruler.toggle() }
                    Divider().frame(height: 28)
                    ForEach(swatches, id: \.self) { value in
                        Button { box.colors[box.pen.rawValue] = Int(value); box.choice = .ink } label: {
                            Circle().fill(Color(Color.argb(value))).frame(width: 24, height: 24)
                                .overlay(Circle().stroke(Color.accentColor, lineWidth: box.color(of: box.pen) == value ? 3 : 0).padding(-3))
                                .frame(width: 36, height: 44)
                        }
                        .accessibilityLabel("Colour")
                    }
                    ColorPicker("Colour", selection: Binding(get: { Color(Color.argb(box.color(of: box.pen))) }, set: { picked in
                        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
                        UIColor(picked).getRed(&r, green: &g, blue: &b, alpha: &a)
                        func byte(_ part: CGFloat) -> UInt32 { UInt32((min(max(part, 0), 1) * 255).rounded()) }
                        box.colors[box.pen.rawValue] = Int(0xFF00_0000 | byte(r) << 16 | byte(g) << 8 | byte(b))
                        box.choice = .ink
                    }), supportsOpacity: false)
                    .labelsHidden()
                }
                .padding(.horizontal, 12)
            }
            tool("Undo", "arrow.uturn.backward", selected: false) { box.active?.undo() }
            tool("Redo", "arrow.uturn.forward", selected: false) { box.active?.redo() }
                .padding(.trailing, 12)
        }
        .padding(.vertical, 4)
        .background(.bar)
        .popover(isPresented: $settings) { PenSettings() }
    }

    private func tool(_ title: LocalizedStringKey, _ symbol: String, selected: Bool, mark: Color? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(systemName: symbol).font(.system(size: 20))
                Capsule().fill(mark ?? .clear).frame(width: 18, height: 4)
            }
            .frame(width: 46, height: 44)
            .background(selected ? Color.accentColor.opacity(0.18) : .clear, in: RoundedRectangle(cornerRadius: 10))
        }
        .accessibilityLabel(title)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct PenSettings: View {
    @ObservedObject private var box = PenBox.shared

    var body: some View {
        Form {
            if box.choice == .eraser {
                Toggle("Erase whole strokes", isOn: $box.wholeStrokes)
            } else {
                Section(box.pen.title) {
                    LabeledContent("Width") {
                        Slider(value: Binding(get: { box.width(of: box.pen) }, set: { box.widths[box.pen.rawValue] = $0 }), in: box.pen.widths)
                    }
                }
            }
        }
        .frame(minWidth: 320, minHeight: 160)
    }
}

/// An icon over its name, as on Android's side rail.
struct RailLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(spacing: 3) {
            configuration.icon.font(.system(size: 20)).frame(height: 24)
            configuration.title.font(.system(size: 10)).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(width: 62, height: 50)
        .contentShape(Rectangle())
    }
}
