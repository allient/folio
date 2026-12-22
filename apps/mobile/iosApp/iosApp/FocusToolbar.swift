import SwiftUI

/// The toolboxes of focus mode, as on Android: each keeps its own tools, their order, its pens and how those pens look.
/// Stored by English ids; the four built-in names are translated only where they show.
final class FocusToolboxes: ObservableObject {
    struct Look: Codable { var color: Int; var width: Double }
    struct Box: Codable {
        var tools: String?
        var hiddenTools: String?
        var pens = ""
        var hiddenPens = ""
        var looks: [String: Look] = [:]
    }
    struct Saved: Codable {
        var current = "Default"
        var names: [String] = []
        var boxes: [String: Box] = [:]
        var scale = 1.0
        var x = 12.0
        var y = 12.0
        var vertical = false
        var dock: String?
    }

    static let shared = FocusToolboxes()
    static let builtIn = ["Default", "Meeting", "Sketching", "Journaling"]
    private static let key = "focus-toolbox"

    @Published var saved: Saved = UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(Saved.self, from: $0) } ?? Saved() {
        didSet { if let data = try? JSONEncoder().encode(saved) { UserDefaults.standard.set(data, forKey: Self.key) } }
    }

    var names: [String] { Self.builtIn + saved.names }
    var box: Box {
        get { saved.boxes[saved.current] ?? Box() }
        set { saved.boxes[saved.current] = newValue }
    }

    static func starters(_ name: String) -> [String] {
        switch name {
        case "Meeting": ["undo", "redo", "lasso", "text", "pages"]
        case "Sketching": ["undo", "redo", "eraser", "layers", "shapes"]
        case "Journaling": ["undo", "eraser", "paper", "addPage"]
        default: ["undo", "redo", "eraser"]
        }
    }

    static func title(_ name: String) -> Text { builtIn.contains(name) ? Text(LocalizedStringKey(name)) : Text(verbatim: name) }

    /// Every tool in order: this toolbox's own first.
    func order(_ all: [String]) -> [String] {
        if let tools = box.tools, !tools.isEmpty { return ToolOrder.ordered(all, saved: tools) }
        let first = Self.starters(saved.current)
        return first + all.filter { !first.contains($0) }
    }
    func hidden(_ all: [String]) -> String {
        box.hiddenTools ?? all.filter { !Self.starters(saved.current).contains($0) }.joined(separator: ",")
    }

    func open(_ name: String) {
        guard name != saved.current else { return }
        keepLooks()
        saved.current = name
        let looks = box.looks
        PenBox.shared.presets = PenBox.shared.presets.map { preset in
            guard let look = looks[preset.id] else { return preset }
            var pen = preset
            pen.color = look.color
            pen.width = min(max(look.width, pen.pen.widths.lowerBound), pen.pen.widths.upperBound)
            return pen
        }
    }

    /// A new toolbox starts as a copy of the one in use.
    func add(_ name: String) {
        keepLooks()
        let copy = box
        let tools = copy.tools ?? Self.starters(saved.current).joined(separator: ",")
        let hidden = copy.hiddenTools
        let from = saved.current
        saved.names.append(name)
        saved.current = name
        var made = copy
        made.tools = tools
        made.hiddenTools = hidden ?? FocusTools.all.map(\.id).filter { !Self.starters(from).contains($0) }.joined(separator: ",")
        box = made
    }

    private func keepLooks() {
        box.looks = Dictionary(uniqueKeysWithValues: PenBox.shared.presets.map { ($0.id, Look(color: $0.color, width: $0.width)) })
    }
}

/// The edge the floating toolbar sticks to.
private enum ToolbarDock: String {
    case left, right, top, bottom
    var vertical: Bool { self == .left || self == .right }

    /// The edge within 56 points of the finger, or nil in the middle of the page.
    static func at(_ finger: CGPoint, in area: CGSize) -> ToolbarDock? {
        let edges: [(ToolbarDock, CGFloat)] = [(.left, finger.x), (.right, area.width - finger.x), (.top, finger.y), (.bottom, area.height - finger.y)]
        return edges.min { $0.1 < $1.1 }.flatMap { $0.1 < 56 ? $0.0 : nil }
    }
}

/// Focus mode's floating toolbar: a grip that moves it, the way out, the pens, the toolbox's tools, options and toolboxes.
/// Let go near an edge it sticks there, upright on the sides and flat at the top and bottom.
struct FocusToolbar<Tool: View, Stop: View>: View {
    /// The pen in the hand does not write now: another tool has the page.
    let away: Bool
    let back: () -> Void
    let leave: () -> Void
    let clear: (Bool) -> Void
    @ViewBuilder let tool: (String) -> Tool
    /// Stop and Pause of a recording in progress.
    @ViewBuilder let stop: () -> Stop

    @ObservedObject private var boxes = FocusToolboxes.shared
    @ObservedObject private var pens = PenBox.shared
    @State private var size = CGSize(width: 300, height: 52)
    /// The bar's length with all its tools, before the screen cuts it.
    @State private var natural = CGSize(width: 300, height: 52)
    @State private var moving = false
    @State private var grab = CGSize.zero
    @State private var target: ToolbarDock?
    @State private var settings = false
    @State private var customizing = false
    @State private var naming = false
    @State private var name = ""

    private var dock: ToolbarDock? { boxes.saved.dock.flatMap(ToolbarDock.init) }
    private var vertical: Bool { dock?.vertical ?? boxes.saved.vertical }
    private var side: CGFloat { max(44 * boxes.saved.scale, 40) }
    private var ids: [String] { FocusTools.all.map(\.id) }

    var body: some View {
        GeometryReader { area in
            let at = place(in: area.size)
            ZStack(alignment: .topLeading) {
                if let target { hint(target, in: area.size) }
                bar(max: vertical ? area.size.height : area.size.width)
                    .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
                    .offset(x: at.x, y: at.y)
                    .animation(moving ? nil : .spring(duration: 0.3), value: at)
            }
            .frame(width: area.size.width, height: area.size.height, alignment: .topLeading)
        }
        .onGeometryChange(for: CGSize.self) { $0.size } action: { room = $0 }
        .coordinateSpace(.named("focus"))
        .sensoryFeedback(trigger: target) { _, now in now == nil ? nil : .impact }
        .sheet(isPresented: $customizing) { customizer }
        .tint(Color.sage)
        .alert("Save toolbox", isPresented: $naming) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Save") {
                let made = name.trimmingCharacters(in: .whitespaces)
                if !made.isEmpty, !boxes.names.contains(made) { boxes.add(made) }
            }
        }
        // Alerts are glass over the page: sage on them could not be read in the dark theme.
        .tint(Color.primary)
    }

    private func place(in area: CGSize) -> CGPoint {
        let far = CGPoint(x: max(area.width - size.width, 0), y: max(area.height - size.height, 0))
        let x = min(max(boxes.saved.x, 0), far.x), y = min(max(boxes.saved.y, 0), far.y)
        switch dock {
        case .left: return CGPoint(x: 0, y: y)
        case .right: return CGPoint(x: far.x, y: y)
        case .top: return CGPoint(x: x, y: 0)
        case .bottom: return CGPoint(x: x, y: far.y)
        case nil: return CGPoint(x: x, y: y)
        }
    }

    /// Where the bar will stick if it is let go now.
    private func hint(_ target: ToolbarDock, in area: CGSize) -> some View {
        let long = max(size.width, size.height), thick = min(size.width, size.height)
        let width = target.vertical ? thick : min(long, area.width), height = target.vertical ? min(long, area.height) : thick
        let x = target == .left ? 0 : target == .right ? area.width - width : min(max(boxes.saved.x, 0), area.width - width)
        let y = target == .top ? 0 : target == .bottom ? area.height - height : min(max(boxes.saved.y, 0), area.height - height)
        return RoundedRectangle(cornerRadius: 24).fill(Color.sage.opacity(0.25))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(Color.sage, lineWidth: 2))
            .frame(width: width, height: height)
            .phaseAnimator([0.4, 1]) { shape, phase in shape.opacity(phase) } animation: { _ in .easeInOut(duration: 0.55) }
            .offset(x: x, y: y)
            .allowsHitTesting(false)
    }

    private func bar(max room: CGFloat) -> some View {
        let long = vertical ? natural.height : natural.width
        return ScrollView(vertical ? .vertical : .horizontal, showsIndicators: false) {
            items.fixedSize().onGeometryChange(for: CGSize.self) { $0.size } action: { natural = $0 }
        }
        .scrollDisabled(long <= room)
        .frame(width: vertical ? side + 8 : min(long, room), height: vertical ? min(long, room) : side + 8)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Color(.separator), lineWidth: 0.5))
        .shadow(color: .black.opacity(0.2), radius: 6, y: 2)
        .tint(Color.sage)
    }

    private var items: some View {
        let line = vertical ? AnyLayout(VStackLayout(spacing: 2)) : AnyLayout(HStackLayout(spacing: 2))
        return line {
            grip
            Button("Leave focus mode", systemImage: "arrow.down.right.and.arrow.up.left", action: leave)
            rule
            strip
            rule
            stop()
            if away { Button("Done", systemImage: "checkmark.circle.fill", action: back) }
            let hidden = ToolOrder.ids(boxes.hidden(ids))
            ForEach(boxes.order(ids).filter { !hidden.contains($0) }, id: \.self) { id in
                switch id {
                case "undo": Button("Undo", systemImage: "arrow.uturn.backward") { pens.active?.undo() }
                case "redo": Button("Redo", systemImage: "arrow.uturn.forward") { pens.active?.redo() }
                case "eraser":
                    held("Eraser", "eraser", on: !away && pens.choice == .eraser) {
                        if !away && pens.choice == .eraser { settings = true } else { back(); pens.choice = .eraser }
                    }
                case "lasso": held("Lasso", "lasso", on: !away && pens.choice == .lasso) { back(); pens.choice = .lasso }
                case "pan": held("Pan", "hand.raised", on: !away && pens.choice == .pan) { back(); pens.choice = pens.choice == .pan ? .ink : .pan }
                case "ruler": held("Ruler", "ruler", on: pens.ruler) { pens.ruler.toggle() }
                default: tool(id)
                }
            }
            options
            toolboxes
        }
        .labelStyle(FocusIconStyle(side: side))
        .padding(4)
    }

    private var grip: some View {
        Image(systemName: "circle.grid.2x2.fill").font(.system(size: 12)).foregroundStyle(.secondary)
            .frame(width: vertical ? side : 28, height: vertical ? 28 : side)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 2, coordinateSpace: .named("focus"))
                .onChanged { drag in
                    if !moving {
                        // It keeps its direction until it is let go at another edge.
                        let upright = vertical
                        moving = true
                        let from = lastPlace
                        grab = CGSize(width: drag.startLocation.x - from.x, height: drag.startLocation.y - from.y)
                        boxes.saved.vertical = upright
                        boxes.saved.dock = nil
                    }
                    boxes.saved.x = drag.location.x - grab.width
                    boxes.saved.y = drag.location.y - grab.height
                    target = ToolbarDock.at(drag.location, in: room)
                }
                .onEnded { _ in
                    boxes.saved.dock = target?.rawValue
                    target = nil
                    moving = false
                })
            .background(GeometryReader { box in
                Color.clear.onChange(of: box.frame(in: .named("focus")).origin, initial: true) { _, now in lastPlace = CGPoint(x: now.x - 4, y: now.y - 4) }
            })
            .accessibilityLabel("Drag floating toolbar")
    }
    @State private var lastPlace = CGPoint.zero
    @State private var room = CGSize.zero

    @ViewBuilder private var rule: some View {
        if vertical { Divider().frame(width: 28).padding(.vertical, 3) } else { Divider().frame(height: 28).padding(.horizontal, 3) }
    }

    /// The toolbox's pens, five at a time; the rest scroll. Holding one and dragging it changes their order here only.
    private var strip: some View {
        let hidden = ToolOrder.ids(boxes.box.hiddenPens)
        let shown = ToolOrder.ordered(pens.presets.map(\.id), saved: boxes.box.pens).filter { !hidden.contains($0) }
            .compactMap { id in pens.presets.first { $0.id == id } }
        let length = (side + 2) * CGFloat(min(max(shown.count, 1), 5)) - 2
        let line = vertical ? AnyLayout(VStackLayout(spacing: 2)) : AnyLayout(HStackLayout(spacing: 2))
        return ScrollViewReader { scroll in
            ScrollView(vertical ? .vertical : .horizontal, showsIndicators: false) {
                line {
                    ForEach(shown) { preset in
                        let on = !away && pens.choice == .ink && pens.current.id == preset.id
                        held(preset.pen.title, preset.pen.symbol, on: on, mark: Color(Color.argb(UInt32(truncatingIfNeeded: preset.color)))) {
                            if on { settings = true } else { back(); pens.pick(preset) }
                        }
                        .id(preset.id)
                        .draggable(preset.id)
                        .dropDestination(for: String.self) { ids, _ in
                            var order = shown.map(\.id)
                            guard let id = ids.first, let from = order.firstIndex(of: id), let to = order.firstIndex(of: preset.id) else { return false }
                            order.insert(order.remove(at: from), at: to)
                            withAnimation { boxes.box.pens = order.joined(separator: ",") }
                            return true
                        }
                    }
                }
            }
            .scrollDisabled(shown.count <= 5)
            .onAppear { scroll.scrollTo(pens.current.id) }
        }
        .frame(width: vertical ? side : length, height: vertical ? length : side)
        .popover(isPresented: $settings) { PenSettings(reader: false, colours: true, clear: clear).presentationBackground(Color(.systemGroupedBackground)) }
    }

    private func held(_ title: LocalizedStringKey, _ symbol: String, on: Bool, mark: Color? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(systemName: symbol).font(.system(size: 19))
                if let mark { Capsule().fill(mark).frame(width: 18, height: 4) }
            }
            .frame(width: side, height: side)
            .background(on ? Color.accentColor.opacity(0.18) : .clear, in: RoundedRectangle(cornerRadius: 12))
            .contentShape(Rectangle())
        }
        .accessibilityLabel(title)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private var options: some View {
        Menu("More toolbar options", systemImage: "ellipsis.circle") {
            Group {
            Button("Brush options", systemImage: "paintbrush.pointed") { settings = true }
            Button("Customize toolbar", systemImage: "slider.horizontal.3") { customizing = true }
            Button(vertical ? "Horizontal toolbar" : "Vertical toolbar", systemImage: vertical ? "rectangle" : "rectangle.portrait") {
                let upright = !vertical
                boxes.saved.x = lastPlace.x
                boxes.saved.y = lastPlace.y
                boxes.saved.dock = nil
                boxes.saved.vertical = upright
            }
            Button("Reset toolbar position", systemImage: "arrow.uturn.left") {
                boxes.saved.vertical = vertical
                boxes.saved.dock = nil
                boxes.saved.x = 12
                boxes.saved.y = 12
            }
            }
            // Green icons could not be read on the menu's glass over a page.
            .tint(Color.primary)
        }
    }

    private var toolboxes: some View {
        Menu {
            Picker(selection: Binding(get: { boxes.saved.current }, set: { boxes.open($0) })) {
                ForEach(boxes.names, id: \.self) { FocusToolboxes.title($0).tag($0) }
            } label: { EmptyView() }
            .pickerStyle(.inline)
            Button("Save as new toolbox…", systemImage: "plus") { name = ""; naming = true }.tint(Color.primary)
        } label: {
            Label { Text("ToolBox: \(FocusToolboxes.title(boxes.saved.current))") } icon: { Image(systemName: "case") }
        }
    }

    private var customizer: some View {
        ToolbarCustomizer(title: "Customize toolbar", tools: FocusTools.all,
                          order: Binding(get: { boxes.order(ids).joined(separator: ",") }, set: { boxes.box.tools = $0 }),
                          hidden: Binding(get: { boxes.hidden(ids) }, set: { boxes.box.hiddenTools = $0 }),
                          reset: {
                              boxes.box.tools = nil
                              boxes.box.hiddenTools = nil
                              boxes.box.pens = ""
                              boxes.box.hiddenPens = ""
                              boxes.saved.scale = 1
                          }) {
            Section("Size") {
                Slider(value: $boxes.saved.scale, in: 0.8...1.2).accessibilityLabel("Size")
            }
            Section("Brushes") {
                ForEach(pens.presets) { preset in
                    Toggle(isOn: Binding(get: { !ToolOrder.ids(boxes.box.hiddenPens).contains(preset.id) }, set: { on in
                        var off = ToolOrder.ids(boxes.box.hiddenPens)
                        if on { off.remove(preset.id) } else { off.insert(preset.id) }
                        boxes.box.hiddenPens = off.sorted().joined(separator: ",")
                    })) {
                        HStack(spacing: 14) {
                            ToolGlyph(symbol: preset.pen.symbol)
                            Text(preset.pen.title)
                            // On white like a page: dark ink would not show on the dark panel.
                            Capsule().fill(Color(Color.argb(UInt32(truncatingIfNeeded: preset.color)))).frame(width: 28, height: 5)
                                .padding(6).background(.white, in: RoundedRectangle(cornerRadius: 6)).accessibilityHidden(true)
                        }
                    }
                }
            }
        }
    }
}

enum FocusTools {
    /// Every tool the toolbar can hold; ids it does not draw itself are the notebook's own.
    static let all: [ToolChoice] = [
        ToolChoice(id: "undo", title: "Undo", symbol: "arrow.uturn.backward"),
        ToolChoice(id: "redo", title: "Redo", symbol: "arrow.uturn.forward"),
        ToolChoice(id: "eraser", title: "Eraser", symbol: "eraser"),
        ToolChoice(id: "shapes", title: "Shape", symbol: "triangle"),
        ToolChoice(id: "lasso", title: "Lasso", symbol: "lasso"),
        ToolChoice(id: "pan", title: "Pan", symbol: "hand.raised"),
        ToolChoice(id: "ruler", title: "Ruler", symbol: "ruler"),
        ToolChoice(id: "zoom", title: "Zoom", symbol: "plus.magnifyingglass"),
        ToolChoice(id: "addPage", title: "Add page", symbol: "plus"),
        ToolChoice(id: "pages", title: "Pages", symbol: "square.grid.2x2"),
        ToolChoice(id: "share", title: "Share", symbol: "square.and.arrow.up"),
        ToolChoice(id: "gestures", title: "Pen gestures", symbol: "scribble.variable"),
        ToolChoice(id: "table", title: "Table", symbol: "tablecells"),
    ] + NotebookScreen.railTools
}

/// A tool as its icon alone, in a square the size of the toolbar.
private struct FocusIconStyle: LabelStyle {
    let side: CGFloat
    func makeBody(configuration: Configuration) -> some View {
        // The name stays for VoiceOver.
        configuration.icon.font(.system(size: 19)).accessibilityHidden(true)
            .frame(width: side, height: side)
            .overlay { configuration.title.font(.system(size: 1)).foregroundStyle(.clear).lineLimit(1).frame(width: 2, height: 2).clipped() }
            .contentShape(Rectangle())
    }
}
