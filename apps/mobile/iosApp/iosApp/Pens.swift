import PencilKit
import SwiftUI
import Shared

/// Folio's pens on PencilKit: Apple draws them, so writing is as quick as with its own picker. Each is one of
/// Android's brushes, saved under the same name, drawn with the closest PencilKit ink (PencilKit takes no custom brushes).
enum Pen: String, CaseIterable, Identifiable {
    case pen = "Pen", gel = "Gel pen", fineliner = "Fineliner", fountain = "Fountain pen", calligraphy = "Calligraphy"
    case brushPen = "Brush pen", pencil = "Pencil", marker = "Marker", highlighter = "Highlighter", chalk = "Chalk"
    case spray = "Spray", paint = "Paint brush"

    var id: String { rawValue }
    var title: LocalizedStringKey { LocalizedStringKey(rawValue) }

    var ink: PKInk.InkType {
        switch self {
        case .pen, .gel: .pen
        case .fineliner, .marker: .monoline
        case .fountain, .brushPen: .fountainPen
        case .calligraphy: if #available(iOS 26.0, *) { .reed } else { .fountainPen }
        case .pencil: .pencil
        case .highlighter: .marker
        case .chalk, .spray: .crayon
        case .paint: .watercolor
        }
    }

    var symbol: String {
        switch self {
        case .pen: "pencil.tip"
        case .gel: "pencil.and.scribble"
        case .fineliner: "pencil.line"
        case .fountain: "paintbrush.pointed"
        case .calligraphy: "signature"
        case .brushPen: "paintbrush.pointed.fill"
        case .pencil: "pencil"
        case .marker: "pencil.and.outline"
        case .highlighter: "highlighter"
        case .chalk: "scribble.variable"
        case .spray: "aqi.medium"
        case .paint: "paintbrush"
        }
    }

    /// In the notebook's 600-unit page width.
    var widths: ClosedRange<Double> { [.highlighter, .paint, .marker, .spray, .chalk].contains(self) ? 4...40 : self == .pencil || self == .calligraphy ? 0.8...24 : 0.8...16 }
    var startWidth: Double {
        switch self {
        case .highlighter: 16
        case .paint, .spray: 14
        case .marker: 8
        case .chalk, .brushPen, .calligraphy: 6
        default: 2.5
        }
    }
    var startColor: UInt32 {
        switch self {
        case .highlighter: 0xFFFF_D85A
        case .pencil: 0xFF4B_4742
        case .gel: 0xFF19_2A45
        default: 0xFF1E_2B28
        }
    }

    /// Android's ready-made sizes. Hardness and grain are left out: PencilKit's inks do not have them.
    var styles: [(name: String, width: Double, opacity: Double)] {
        switch self {
        case .pencil: [("2H · Technical", 2, 1), ("HB · Everyday", 3, 1), ("2B · Sketch", 5, 1), ("4B · Soft", 9, 1), ("6B · Shading", 16, 1)]
        case .pen: [("Ballpoint · Fine", 2, 1), ("Ballpoint · Medium", 3.5, 1), ("Ballpoint · Bold", 5, 1)]
        case .gel: [("Gel · Smooth", 3, 1), ("Gel · Bold", 4.5, 1)]
        case .fineliner: [("Fineliner · 1 px", 1, 1), ("Fineliner · 2 px", 2, 1)]
        case .fountain: [("Fountain · Fine", 3, 1), ("Fountain · Broad", 6, 1)]
        case .calligraphy: [("Italic · 35°", 8, 1), ("Broad edge · 45°", 14, 1)]
        case .brushPen: [("Brush · Lettering", 8, 1), ("Brush · Bold", 12, 1)]
        case .marker: [("Marker · Fine", 10, 0.8), ("Marker · Broad", 22, 0.67)]
        case .highlighter: [("Highlighter · Text", 20, 1), ("Highlighter · Wide", 32, 1)]
        case .chalk: [("Chalk · Soft", 14, 1), ("Chalk · Block", 28, 1)]
        case .paint: [("Round · Wet", 10, 1), ("Dry brush", 18, 1)]
        case .spray: [("Spray · Fine mist", 24, 0.67), ("Spray · Coarse", 36, 0.67)]
        }
    }

    /// PencilKit's marker is see-through by itself, while Android draws a highlighter with the colour's own alpha,
    /// 0x55 by default. Without this an iPad highlight would cover the words on Android.
    private static let highlight = 85.0
    static func stored(_ color: Int32, _ brush: String) -> Int32 {
        guard named(brush) == .highlighter else { return color }
        let value = UInt32(bitPattern: color)
        return Int32(bitPattern: UInt32((Double(value >> 24) / 255 * highlight).rounded()) << 24 | value & 0xFF_FFFF)
    }
    static func shown(_ color: Int32, _ brush: String) -> Int32 {
        guard named(brush) == .highlighter else { return color }
        let value = UInt32(bitPattern: color)
        return Int32(bitPattern: UInt32((min(Double(value >> 24) / highlight, 1) * 255).rounded()) << 24 | value & 0xFF_FFFF)
    }

    /// The pen that draws a stored stroke.
    static func named(_ brush: String) -> Pen {
        Pen(rawValue: brush) ?? (brush.contains("Highlighter") ? .highlighter : .pen)
    }

    static func of(_ ink: PKInk.InkType) -> Pen { allCases.first { $0.ink == ink } ?? .pen }
}

/// A pen on the bar: a brush with its own colour and width. Several can share a brush (two highlighters).
struct PenPreset: Codable, Identifiable, Equatable {
    var id = UUID().uuidString
    var brush: String
    var color: Int
    var width: Double

    var pen: Pen { Pen.named(brush) }

    /// The colour's own see-through part, as Android keeps it.
    var opacity: Double {
        get { Double((UInt32(truncatingIfNeeded: color) >> 24) & 255) / 255 }
        set { color = Int(UInt32((min(max(newValue, 0.1), 1) * 255).rounded()) << 24 | UInt32(truncatingIfNeeded: color) & 0xFF_FFFF) }
    }

    init(_ pen: Pen) { brush = pen.rawValue; color = Int(pen.startColor); width = pen.startWidth }

    /// The blacks and greys pens come with: the ink of a pen nobody gave a colour.
    private static let plain = Set(Pen.allCases.map { $0.startColor & 0xFF_FFFF }.filter { rgb in
        let parts = [rgb >> 16, rgb >> 8 & 255, rgb & 255]
        return parts.max()! - parts.min()! <= 0x10
    })

    /// Another kind of pen, keeping the colour in use. Only a pen's own black or grey gives way, to the next pen's or to
    /// a highlighter's colour (Android's `BrushCatalog.switchTo`).
    mutating func become(_ pen: Pen) {
        guard pen != self.pen else { return }
        let rgb = UInt32(truncatingIfNeeded: color) & 0xFF_FFFF, next = pen.startColor & 0xFF_FFFF
        let gives = Self.plain.contains(rgb) && (Self.plain.contains(next) || pen == .highlighter)
        brush = pen.rawValue
        color = Int(pen.startColor & 0xFF00_0000 | (gives ? next : rgb))
        width = pen.startWidth
    }

    /// A ready-made style; an opacity the person set stays.
    mutating func take(_ style: (name: String, width: Double, opacity: Double)) {
        let own = !(pen.styles.map(\.opacity) + [1]).contains { abs($0 - opacity) < 0.01 }
        width = style.width
        if !own { opacity = style.opacity }
    }

    mutating func reset() { color = Int(pen.startColor); width = pen.startWidth }
}

/// Which brush drew each stroke, by PencilKit's per-stroke seed, since several brushes share an ink.
enum StrokeBrushes {
    static var names: [UInt32: String] = [:]
    /// The layer each stroke is on, the same way.
    static var layers: [UInt32: String] = [:]
}

/// A page of ink whose last step can be taken back: a notebook's or a book's.
protocol InkSteps: AnyObject {
    func undo()
    func redo()
}

/// The tool in the hand, one for every page.
final class PenBox: ObservableObject {
    enum Choice: String { case ink, eraser, lasso, pan }
    static let shared = PenBox()
    private static let store = UserDefaults.standard

    @Published var choice = Choice.ink { didSet { if oldValue != choice { previous = (oldValue, selected) } } }
    @Published var presets: [PenPreset] = PenBox.load() { didSet { save() } }
    @Published var selected = UserDefaults.standard.string(forKey: "pen-selected") ?? "" {
        didSet {
            Self.store.set(selected, forKey: "pen-selected")
            if oldValue != selected { previous = (choice, oldValue) }
        }
    }
    /// The tool held before the one in the hand, for the Pencil's "previous tool".
    private var previous: (Choice, String)?
    enum Eraser: String, CaseIterable { case pixel, stroke, lasso }
    @Published var eraser = Eraser(rawValue: UserDefaults.standard.string(forKey: "eraser-mode") ?? "")
        ?? (UserDefaults.standard.bool(forKey: "eraser-strokes") ? .stroke : .pixel) { didSet { Self.store.set(eraser.rawValue, forKey: "eraser-mode") } }
    /// The pixel eraser's diameter, in the notebook's 600-unit page width.
    @Published var eraserWidth = UserDefaults.standard.object(forKey: "eraser-width") as? Double ?? 22 { didSet { Self.store.set(eraserWidth, forKey: "eraser-width") } }
    @Published var erasesActiveLayer = UserDefaults.standard.object(forKey: "eraser-active-layer") as? Bool ?? true { didSet { Self.store.set(erasesActiveLayer, forKey: "eraser-active-layer") } }
    @Published var returnsToPen = UserDefaults.standard.bool(forKey: "eraser-returns") { didSet { Self.store.set(returnsToPen, forKey: "eraser-returns") } }
    @Published var ruler = false
    /// With it off only the Pencil writes; fingers move the page and turn it.
    @Published var fingersWrite = UserDefaults.standard.object(forKey: "write-with-finger") as? Bool ?? true { didSet { Self.store.set(fingersWrite, forKey: "write-with-finger") } }
    /// Set for a moment when the first Pencil touch turned finger writing off.
    @Published var pencilNotice = false

    /// As on Android, the first touch of a pen on this device turns finger writing off, once.
    func pencilTouched() {
        guard !Self.store.bool(forKey: "pencil-seen") else { return }
        Self.store.set(true, forKey: "pencil-seen")
        guard fingersWrite else { return }
        fingersWrite = false
        pencilNotice = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 6) { self.pencilNotice = false }
    }
    /// The surface written on last, which Undo and Redo act on.
    weak var active: InkSteps?

    static let starters: [Pen] = [.pen, .fineliner, .fountain, .pencil, .highlighter, .chalk, .paint]

    private static func load() -> [PenPreset] {
        if let data = store.data(forKey: "pen-presets"), let saved = try? JSONDecoder().decode([PenPreset].self, from: data), !saved.isEmpty { return saved }
        return starters.map(PenPreset.init)
    }
    private func save() { if let data = try? JSONEncoder().encode(presets) { Self.store.set(data, forKey: "pen-presets") } }

    var current: PenPreset { presets.first { $0.id == selected } ?? presets[0] }
    var pen: Pen { current.pen }

    func pick(_ preset: PenPreset) { selected = preset.id; choice = .ink }

    /// A Pencil double tap or squeeze, as Android's pen button actions.
    func perform(_ action: PencilAction) {
        switch action {
        case .eraser: choice = choice == .eraser ? .ink : .eraser
        case .previous:
            guard let (lastChoice, lastPen) = previous else { return }
            let back = (choice, selected)
            selected = lastPen
            choice = lastChoice
            previous = back
        case .lasso: choice = choice == .lasso ? .ink : .lasso
        case .undo: active?.undo()
        case .redo: active?.redo()
        case .system, .nothing: break
        }
    }

    func update(_ change: (inout PenPreset) -> Void) {
        guard let index = presets.firstIndex(where: { $0.id == current.id }) else { return }
        change(&presets[index])
        choice = .ink
    }

    func add(_ pen: Pen) {
        let preset = PenPreset(pen)
        presets.insert(preset, at: (presets.firstIndex { $0.id == current.id } ?? presets.count - 1) + 1)
        pick(preset)
    }

    func duplicate() {
        var copy = current
        copy.id = UUID().uuidString
        presets.insert(copy, at: (presets.firstIndex { $0.id == current.id } ?? presets.count - 1) + 1)
        pick(copy)
    }

    func delete() {
        guard presets.count > 1, let index = presets.firstIndex(where: { $0.id == current.id }) else { return }
        presets.remove(at: index)
        selected = presets[min(index, presets.count - 1)].id
    }

    /// Puts the pen [id] where [target] is.
    func move(_ id: String, to target: String) {
        guard id != target, let from = presets.firstIndex(where: { $0.id == id }), let to = presets.firstIndex(where: { $0.id == target }) else { return }
        let preset = presets.remove(at: from)
        presets.insert(preset, at: to)
    }

    /// The tool on a book's page, which has no lasso eraser: that one takes whole strokes there.
    func readerTool(scale: CGFloat) -> PKTool {
        choice == .eraser && eraser == .lasso ? PKEraserTool(.vector) : tool(scale: scale)
    }

    /// The PencilKit tool for a page [scale] times 600 points wide.
    func tool(scale: CGFloat) -> PKTool {
        switch choice {
        case .eraser:
            switch eraser {
            case .stroke: PKEraserTool(.vector)
            case .pixel: PKEraserTool(.fixedWidthBitmap, width: CGFloat(eraserWidth) * scale)
            // The loop is drawn as ink, which the canvas takes away again with what it encloses.
            case .lasso: PKInkingTool(.monoline, color: UIColor.systemGray, width: 2)
            }
        case .lasso: PKLassoTool()
        case .ink, .pan: PKInkingTool(pen.ink, color: Color.argb(UInt32(truncatingIfNeeded: current.color)), width: CGFloat(current.width) * scale)
        }
    }
}

extension Color {
    static func argb(_ value: UInt32) -> UIColor {
        UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                blue: CGFloat(value & 255) / 255, alpha: CGFloat((value >> 24) & 255) / 255)
    }
}

/// The pens, eraser, colours and undo across the top, as on Android. A tap on the pen in use opens its settings;
/// holding one and dragging it moves it along the bar.
struct PenBar: View {
    /// On a book's page: no layers and no lasso eraser.
    var reader = false
    /// Another tool has the page (the laser, Arrange…): picking anything here goes back to writing first, as on Android.
    var away = false
    var back: () -> Void = {}
    let clear: (Bool) -> Void
    @ObservedObject private var box = PenBox.shared
    @State private var settings = false

    var body: some View {
        HStack(spacing: 4) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    ForEach(box.presets) { preset in
                        tool(preset.pen.title, preset.pen.symbol, selected: !away && box.choice == .ink && box.current.id == preset.id,
                             mark: Color(Color.argb(UInt32(truncatingIfNeeded: preset.color)))) {
                            if !away && box.choice == .ink && box.current.id == preset.id { settings = true } else { back(); box.pick(preset) }
                        }
                        .draggable(preset.id)
                        .dropDestination(for: String.self) { ids, _ in
                            guard let id = ids.first else { return false }
                            withAnimation { box.move(id, to: preset.id) }
                            return true
                        }
                    }
                    Menu {
                        ForEach(Pen.allCases) { pen in Button(pen.title, systemImage: pen.symbol) { box.add(pen) } }
                    } label: {
                        Image(systemName: "plus.circle").font(.system(size: 20)).frame(width: 40, height: 44)
                    }
                    .accessibilityLabel("Add pen")
                    Divider().frame(height: 28)
                    tool("Eraser", "eraser", selected: !away && box.choice == .eraser) {
                        if !away && box.choice == .eraser { settings = true } else { back(); box.choice = .eraser }
                    }
                    tool("Lasso", "lasso", selected: !away && box.choice == .lasso) { back(); box.choice = .lasso }
                    if !reader { tool("Pan", "hand.raised", selected: !away && box.choice == .pan) { back(); box.choice = box.choice == .pan ? .ink : .pan } }
                    tool("Ruler", "ruler", selected: box.ruler) { box.ruler.toggle() }
                    Divider().frame(height: 28)
                    PenColours()
                }
                .padding(.horizontal, 12)
            }
            tool("Undo", "arrow.uturn.backward", selected: false) { box.active?.undo() }
            tool("Redo", "arrow.uturn.forward", selected: false) { box.active?.redo() }
                .padding(.trailing, 12)
        }
        .padding(.vertical, 4)
        .background(.bar)
        .onAppear { if reader, box.choice == .pan { box.choice = .ink } }
        .popover(isPresented: $settings) { PenSettings(reader: reader, clear: clear).presentationBackground(Color(.systemGroupedBackground)) }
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

/// The ready colours and the colour picker of the pen in the hand; [mine] adds the person's own under them.
struct PenColours: View {
    var mine = false
    @ObservedObject private var box = PenBox.shared
    static let swatches: [Int32] = [0xFF1E_2B28, 0xFF00_50A0, 0xFFC6_3D2F, 0xFF2F_7A68, 0xFFFF_D85A].map { Int32(bitPattern: $0) }

    private var colour: Int32 { Int32(bitPattern: UInt32(truncatingIfNeeded: box.current.color) | 0xFF00_0000) }
    private func use(_ value: Int32) {
        box.update { $0.color = Int(UInt32(truncatingIfNeeded: $0.color) & 0xFF00_0000 | UInt32(bitPattern: value) & 0xFF_FFFF) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 4) {
                ForEach(Self.swatches, id: \.self) { value in
                    Button { use(value) } label: {
                        Circle().fill(Color(argb: value)).frame(width: 24, height: 24)
                            .overlay(Circle().stroke(Color.accentColor, lineWidth: colour == value ? 3 : 0).padding(-3))
                            .frame(width: 36, height: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Colour")
                    .accessibilityAddTraits(colour == value ? .isSelected : [])
                }
                CustomColour(selected: colour, palette: Self.swatches, pick: use)
            }
            if mine { MyColours(palette: Self.swatches, selected: colour, pick: use) }
        }
    }
}

/// A line of the pen in the hand, drawn by PencilKit on white like a page: dark ink would not show on the dark panel.
private struct PenSample: View {
    let preset: PenPreset

    var body: some View {
        Canvas { context, size in
            let points = (0...40).map { step -> InkPoint in
                let part = Float(step) / 40
                return InkPoint(x: 0.06 + part * 0.88, y: 0.5 + sin(part * 2 * .pi) * 0.22, pressure: 0.35 + 0.6 * sin(part * .pi), elapsedMillis: Int64(step * 12))
            }
            // Widths are for a page 600 wide, shown at half a tablet's size.
            let stroke = NativeStroke(brush: preset.brush, color: Pen.stored(Int32(truncatingIfNeeded: preset.color), preset.brush),
                                      width: Float(preset.width * 600 / size.width), points: points)
            // PencilKit turns dark ink light in the dark theme; this sample is on white paper.
            var image = UIImage()
            UITraitCollection(userInterfaceStyle: .light).performAsCurrent {
                image = PencilInkSurface.drawing([stroke], size: size).image(from: CGRect(origin: .zero, size: size), scale: 2)
            }
            context.draw(Image(uiImage: image), in: CGRect(origin: .zero, size: size))
        }
        .frame(height: 64)
        .background(.white, in: RoundedRectangle(cornerRadius: 10))
        .environment(\.colorScheme, .light)
        .accessibilityHidden(true)
    }
}

struct PenSettings: View {
    let reader: Bool
    /// Clears the page: its active layer only, or every layer.
    let clear: (Bool) -> Void
    @ObservedObject private var box = PenBox.shared
    @State private var more = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Form {
            if box.choice == .eraser {
                eraser
            } else {
                Section {
                    Picker("Pen", selection: Binding(get: { box.pen }, set: { pen in box.update { $0.become(pen) } })) {
                        ForEach(Pen.allCases) { Label($0.title, systemImage: $0.symbol).tag($0) }
                    }
                    styles
                    PenSample(preset: box.current)
                    HStack(spacing: 12) {
                        Text("Width").accessibilityHidden(true)
                        Slider(value: Binding(get: { box.current.width }, set: { value in box.update { $0.width = value } }), in: box.pen.widths)
                            .accessibilityLabel("Width")
                        Text(verbatim: box.current.width.formatted(.number.precision(.fractionLength(1)))).monospacedDigit().frame(width: 40, alignment: .trailing).foregroundStyle(.secondary).accessibilityHidden(true)
                    }
                    PenColours(mine: true)
                }
                Section {
                    DisclosureGroup(isExpanded: $more) {
                        HStack(spacing: 12) {
                            Text("Opacity").accessibilityHidden(true)
                            Slider(value: Binding(get: { box.current.opacity }, set: { value in box.update { $0.opacity = value } }), in: 0.1...1)
                                .accessibilityLabel("Opacity")
                            Text(box.current.opacity, format: .percent.precision(.fractionLength(0))).monospacedDigit().frame(width: 48, alignment: .trailing).foregroundStyle(.secondary).accessibilityHidden(true)
                        }
                        Button("Duplicate pen", systemImage: "plus.square.on.square") { box.duplicate(); dismiss() }
                        Button("Reset pen", systemImage: "arrow.counterclockwise") { box.update { $0.reset() } }
                        if box.presets.count > 1 {
                            Button("Delete pen", systemImage: "trash", role: .destructive) { box.delete(); dismiss() }
                        }
                    } label: {
                        LabeledContent("More settings") { if !more { Text("Opacity \(Int((box.current.opacity * 100).rounded())) %") } }
                    }
                }
            }
        }
        .frame(minWidth: 380, minHeight: 600)
    }

    /// The chosen pen's ready-made styles.
    private var styles: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(box.pen.styles, id: \.name) { style in
                    let on = abs(box.current.width - style.width) < 0.05
                    Button { box.update { $0.take(style) } } label: {
                        Text(LocalizedStringKey(style.name)).font(.footnote).foregroundStyle(Color.primary)
                            .padding(.horizontal, 12).frame(minHeight: 36)
                            .background(on ? Color.accentColor.opacity(0.18) : Color(.tertiarySystemFill), in: Capsule())
                            .overlay(Capsule().stroke(Color.accentColor, lineWidth: on ? 1.5 : 0))
                            .frame(minHeight: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(.horizontal, 2)
        }
        .accessibilityLabel("Ready-made")
    }

    @ViewBuilder
    private var eraser: some View {
        Section {
            Picker("Eraser", selection: Binding(get: { reader && box.eraser == .lasso ? .stroke : box.eraser }, set: { box.eraser = $0 })) {
                Text("Pixel").tag(PenBox.Eraser.pixel)
                Text("Stroke").tag(PenBox.Eraser.stroke)
                if !reader { Text("Lasso").tag(PenBox.Eraser.lasso) }
            }
            .pickerStyle(.segmented)
            if box.eraser == .pixel {
                LabeledContent("Eraser diameter") { Slider(value: $box.eraserWidth, in: 4...80).accessibilityLabel("Eraser diameter") }
                Circle().stroke(Color.secondary, lineWidth: 1.5)
                    .frame(width: box.eraserWidth, height: box.eraserWidth)
                    .frame(maxWidth: .infinity, minHeight: 84)
                    .accessibilityHidden(true)
            }
        } footer: {
            switch box.eraser {
            case .pixel: Text("Drag across the area you want to erase.")
            case .stroke: Text("Touch any part of a stroke to erase the whole stroke.")
            case .lasso: reader ? Text("Touch any part of a stroke to erase the whole stroke.") : Text("Draw a loop around ink to erase the selected strokes.")
            }
        }
        if !reader {
            Section {
                Toggle("Active layer only", isOn: $box.erasesActiveLayer)
            } footer: { Text("Off erases across visible, unlocked layers.") }
        }
        Section {
            Toggle("Back to the pen after erasing", isOn: $box.returnsToPen)
        }
        Section {
            if reader {
                Button("Erase all ink on this page", role: .destructive) { clear(false); dismiss() }
            } else {
                Button("Erase current layer", role: .destructive) { clear(true); dismiss() }
                Button("Erase all layers", role: .destructive) { clear(false); dismiss() }
            }
        } footer: { if !reader { Text("Templates are kept. Undo brings the page back.") } }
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

/// What a Pencil double tap or squeeze does; stored by these English ids.
enum PencilAction: String, CaseIterable, Identifiable {
    case system, eraser, previous, lasso, undo, redo, nothing
    var id: String { rawValue }

    var title: LocalizedStringKey {
        switch self {
        case .system: "As in Settings"
        case .eraser: "Switch pen and eraser"
        case .previous: "Previous tool"
        case .lasso: "Lasso"
        case .undo: "Undo"
        case .redo: "Redo"
        case .nothing: "Nothing"
        }
    }

    static let tapKey = "pencil-double-tap"
    static let squeezeKey = "pencil-squeeze"
}

/// Apple Pencil double tap (2nd generation, Pro) and squeeze (Pro) on the notebook canvas. "As in Settings" follows the
/// choice made in the iPad's Apple Pencil settings.
final class PencilButtons: NSObject, UIPencilInteractionDelegate {
    static let shared = PencilButtons()

    static func interaction() -> UIPencilInteraction {
        let interaction = UIPencilInteraction()
        interaction.delegate = shared
        return interaction
    }

    private func saved(_ key: String, default value: PencilAction) -> PencilAction {
        UserDefaults.standard.string(forKey: key).flatMap(PencilAction.init) ?? value
    }

    private func run(_ action: PencilAction, preferred: UIPencilPreferredAction) {
        guard action == .system else { return PenBox.shared.perform(action) }
        switch preferred {
        case .switchEraser: PenBox.shared.perform(.eraser)
        case .switchPrevious: PenBox.shared.perform(.previous)
        default: break
        }
    }

    func pencilInteraction(_ interaction: UIPencilInteraction, didReceiveTap tap: UIPencilInteraction.Tap) {
        run(saved(PencilAction.tapKey, default: .system), preferred: UIPencilInteraction.preferredTapAction)
    }

    func pencilInteraction(_ interaction: UIPencilInteraction, didReceiveSqueeze squeeze: UIPencilInteraction.Squeeze) {
        guard squeeze.phase == .ended else { return }
        run(saved(PencilAction.squeezeKey, default: .system), preferred: UIPencilInteraction.preferredSqueezeAction)
    }
}
