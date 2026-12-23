import SwiftUI
import Shared

/// Joined shapes, as on Android: the arrow buttons around a chosen shape, the handles of a chosen arrow and their panels.
/// The page is changed by the shared code (`IosConnect.kt`).

private let connectBlue = Color(red: 55 / 255, green: 108 / 255, blue: 177 / 255)

/// One shape stroke on a transparent ground: a tile's picture, or an arrow being drawn over the page.
private struct StrokePicture: View {
    let stroke: InkStroke
    var place: PagePlace?

    var body: some View {
        Canvas { context, size in
            context.withCGContext { graphics in
                UIGraphicsPushContext(graphics)
                if let place { graphics.translateBy(x: place.origin.x, y: place.origin.y) }
                drawShape(stroke, paperColor: "", size: place?.size ?? size)
                UIGraphicsPopContext()
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// An arrow in Arrange. It is held by its line: its box often lies over the shapes it joins.
struct ArrowHandle: View {
    let stroke: InkStroke
    let place: PagePlace
    let chosen: Bool
    let tapped: () -> Void
    let moved: (CGSize) -> Void
    @State private var drag = CGSize.zero

    private var line: Path {
        var path = Path()
        for point in stroke.points where point.pressure != 0.25 {
            let at = CGPoint(x: CGFloat(point.x) * place.size.width + place.origin.x, y: CGFloat(point.y) * place.size.height + place.origin.y)
            if point.pressure == 0 || path.isEmpty { path.move(to: at) } else { path.addLine(to: at) }
        }
        return path
    }

    var body: some View {
        let line = line
        line.stroke(Color.accentColor.opacity(chosen ? 0.35 : 0.08), style: StrokeStyle(lineWidth: 9, lineCap: .round, lineJoin: .round))
            .contentShape(line.strokedPath(StrokeStyle(lineWidth: 28, lineCap: .round, lineJoin: .round)))
            .onTapGesture(perform: tapped)
            .gesture(DragGesture(coordinateSpace: .global).onChanged { drag = $0.translation }.onEnded { drag = .zero; moved($0.translation) })
            .offset(drag)
            .accessibilityElement()
            .accessibilityLabel("Arrow")
            .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction(.default, tapped)
    }
}

/// What can be pulled out of the one chosen object: a new arrow from each side of a shape, or an arrow's ends and runs.
struct ConnectLayer: View {
    let core: IosLibrary
    let noteId: String
    let pageId: String
    let id: String
    let shape: InkStroke
    let place: PagePlace
    /// The object to choose next, with where it is.
    let choose: (String) -> Void

    private struct Pull { let handle: ConnectHandle; var by: CGSize }
    @State private var pull: Pull?
    @State private var next = ""
    @State private var full = false

    private var perPoint: Float { Float(600 / place.size.width) }
    private func onScreen(_ x: Float, _ y: Float) -> CGPoint {
        CGPoint(x: CGFloat(x) * place.size.width + place.origin.x, y: CGFloat(y) * place.size.height + place.origin.y)
    }
    /// Where a pulled handle is now, in page fractions.
    private func spot(_ pull: Pull) -> (x: Float, y: Float) {
        (pull.handle.x + Float(pull.by.width / place.size.width), pull.handle.y + Float(pull.by.height / place.size.height))
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            if let pull {
                let at = spot(pull)
                if let shown = core.previewConnector(noteId: noteId, pageId: pageId, id: id, part: pull.handle.part, run: pull.handle.run, x: at.x, y: at.y, perPoint: perPoint) {
                    if let target = shown.target { held(target) }
                    StrokePicture(stroke: shown.stroke, place: place)
                }
            }
            ForEach(core.connectHandles(noteId: noteId, pageId: pageId, id: id, perPoint: perPoint), id: \.key) { handle in
                knob(handle)
                    .position(onScreen(handle.x, handle.y))
                    .offset(pull?.handle.key == handle.key ? pull!.by : .zero)
                    .zIndex(handle.part == "run" ? 0 : 1) // On a short run the end is the one to hold.
            }
        }
        .alert("There is no room for another shape on that side. Try another side, or make this shape smaller.", isPresented: $full) { Button("OK", role: .cancel) {} }
        .tint(Color.primary) // The alert is glass over the page.
    }

    /// The shape an arrow would hold, with its connection points.
    private func held(_ target: ConnectTarget) -> some View {
        let from = onScreen(target.left, target.top), to = onScreen(target.right, target.bottom)
        let box = CGRect(x: from.x, y: from.y, width: to.x - from.x, height: to.y - from.y).insetBy(dx: -4, dy: -4)
        return ZStack(alignment: .topLeading) {
            RoundedRectangle(cornerRadius: 6).fill(connectBlue.opacity(0.11)).overlay(RoundedRectangle(cornerRadius: 6).stroke(connectBlue, lineWidth: 2))
                .frame(width: box.width, height: box.height).position(x: box.midX, y: box.midY)
            ForEach(target.points, id: \.key) { point in
                dot(point.part == target.nearest ? 18 : 10, solid: point.part == target.nearest).position(onScreen(point.x, point.y))
            }
        }
        .allowsHitTesting(false)
    }

    private func dot(_ size: CGFloat, solid: Bool) -> some View {
        Circle().fill(solid ? connectBlue : .white).overlay(Circle().stroke(solid ? Color.white : connectBlue, lineWidth: 2)).frame(width: size, height: size)
    }

    @ViewBuilder
    private func knob(_ handle: ConnectHandle) -> some View {
        let arrows = ["Up": "arrow.up", "Right": "arrow.right", "Down": "arrow.down", "Left": "arrow.left"]
        let pulled = DragGesture(minimumDistance: 8, coordinateSpace: .global)
            .onChanged { pull = Pull(handle: handle, by: $0.translation) }
            .onEnded { drag in
                let at = spot(Pull(handle: handle, by: drag.translation))
                pull = nil
                let placed = core.placeConnector(noteId: noteId, pageId: pageId, id: id, part: handle.part, run: handle.run, x: at.x, y: at.y, perPoint: perPoint)
                if !placed.isEmpty { choose(placed) }
            }
        if let arrow = arrows[handle.part] {
            Image(systemName: arrow).font(.system(size: 12, weight: .bold)).foregroundStyle(connectBlue)
                .frame(width: 26, height: 26).background(.white, in: Circle()).overlay(Circle().stroke(connectBlue, lineWidth: 1.5))
                .frame(width: 44, height: 44).contentShape(Rectangle())
                .onTapGesture { next = handle.part }
                .gesture(pulled)
                .popover(isPresented: Binding(get: { next == handle.part }, set: { if !$0 { next = "" } })) {
                    NextShape(source: shape) { kind in
                        next = ""
                        let added = core.addNextShape(noteId: noteId, pageId: pageId, id: id, side: handle.part, kind: kind)
                        if added.isEmpty { full = true } else { choose(added) }
                    }
                    .tint(Color.sage)
                    .presentationBackground(Color(.systemGroupedBackground))
                }
                .accessibilityElement()
                .accessibilityLabel(side(handle.part))
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { next = handle.part }
        } else {
            dot(handle.part == "run" ? 11 : 15, solid: handle.part == "run")
                .frame(width: 44, height: 44).contentShape(Circle())
                .gesture(pulled)
                .accessibilityElement()
                .accessibilityLabel(handle.part == "run" ? "Move this part of the arrow" : handle.part == "start" ? "Start of the arrow" : "End of the arrow")
        }
    }

    private func side(_ part: String) -> LocalizedStringKey {
        switch part { case "Up": "Add a shape above"; case "Down": "Add a shape below"; case "Left": "Add a shape on the left"; default: "Add a shape on the right" }
    }
}

private extension ConnectHandle { var key: String { "\(part)\(run)" } }

/// A picture over a short name.
private struct Tile<Picture: View>: View {
    let title: LocalizedStringKey
    let action: () -> Void
    @ViewBuilder let picture: Picture

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                picture.frame(width: 48, height: 30)
                Text(title).font(.caption2).foregroundStyle(Color.primary).lineLimit(2).multilineTextAlignment(.center).frame(height: 28, alignment: .top)
            }
            .frame(maxWidth: .infinity).padding(.top, 12).padding(.bottom, 4).padding(.horizontal, 4)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
    }
}

/// What comes next: a tap on a shape adds it joined. The search knows every shape's name, in the app's language and in English.
private struct NextShape: View {
    let source: InkStroke
    /// A `ShapeKind` name, or "" for the same shape.
    let pick: (String) -> Void
    @State private var query = ""
    @State private var more = false
    @State private var section = 0
    @Environment(\.colorScheme) private var scheme

    private static let roles: [(kind: ShapeKind, title: String)] = [(.rectangle, "Step"), (.diamond, "Decision"), (.capsule, "End"), (.document, "Document")]
    private static let sections = IosConnectKt.holdableShapes()
    private let columns = [GridItem(.adaptive(minimum: 92), spacing: 8)]
    private var ink: Int32 { Int32(bitPattern: scheme == .dark ? 0xFFFF_FFFF : 0xFF1E_2B28) }

    private var found: [ShapeKind] {
        let words = query.split(separator: " ")
        var seen = Set<String>()
        return Self.sections.flatMap(\.kinds).filter { kind in
            let names = ([kind.label] + Self.roles.filter { $0.kind == kind }.map(\.title)).flatMap { [$0, String(localized: String.LocalizationValue($0))] }.joined(separator: " ")
            return words.allSatisfy { names.localizedStandardContains($0) } && seen.insert(kind.name).inserted
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("What comes next").font(.headline)
                TextField("Search shapes", text: $query).textFieldStyle(.roundedBorder).autocorrectionDisabled()
                if !query.trimmingCharacters(in: .whitespaces).isEmpty {
                    if found.isEmpty { ContentUnavailableView.search(text: query) } else { grid(found) }
                } else {
                    LazyVGrid(columns: columns, spacing: 8) {
                        Tile(title: "Same shape", action: { pick("") }) { StrokePicture(stroke: IosConnectKt.sampleOf(shape: source, color: ink)) }
                        ForEach(Self.roles, id: \.title) { role in tile(role.kind, LocalizedStringKey(role.title)) }
                        Tile(title: more ? "Fewer shapes" : "More shapes", action: { withAnimation { more.toggle() } }) {
                            Image(systemName: "ellipsis").font(.title3).foregroundStyle(Color.primary)
                        }
                    }
                    if more {
                        Picker("More shapes", selection: $section) {
                            ForEach(Self.sections.indices, id: \.self) { Text(LocalizedStringKey(Self.sections[$0].title)).tag($0) }
                        }
                        .pickerStyle(.segmented)
                        grid(Self.sections[section].kinds)
                    }
                }
            }
            .padding(16)
        }
        .frame(width: 400, height: more || !query.isEmpty ? 520 : 290)
    }

    private func grid(_ kinds: [ShapeKind]) -> some View {
        LazyVGrid(columns: columns, spacing: 8) { ForEach(kinds, id: \.name) { tile($0, LocalizedStringKey($0.label)) } }
    }

    private func tile(_ kind: ShapeKind, _ title: LocalizedStringKey) -> some View {
        Tile(title: title, action: { pick(kind.name) }) { StrokePicture(stroke: IosConnectKt.shapeSample(kind: kind, width: 48, height: 30, color: ink)) }
    }
}

/// How the chosen arrow is drawn. Every choice shows on the page at once and is one step to undo.
struct ArrowStyle: View {
    let library: IosLibrary
    let noteId: String
    let pageId: String
    let arrow: InkStroke
    @Environment(\.colorScheme) private var scheme
    @State private var usual: ConnectorStyle?

    private static let tips: [(end: ConnectorEnd, title: LocalizedStringKey)] = [
        (.none, "No tip"), (.arrow, "Open arrow"), (.triangle, "Filled triangle"), (.triangleopen, "Hollow triangle"), (.circle, "Filled circle"),
        (.circleopen, "Hollow circle"), (.diamond, "Filled diamond"), (.diamondopen, "Hollow diamond"), (.bar, "Bar")]
    private var style: ConnectorStyle { ShapeConnections.shared.style(stroke: arrow) ?? ConnectorStyle(path: .elbow, start: .none, end: .triangle, rounded: true) }
    private var ink: Int32 { Int32(bitPattern: scheme == .dark ? 0xFFFF_FFFF : 0xFF1E_2B28) }
    private var alpha: UInt32 { UInt32(bitPattern: arrow.color) & 0xFF00_0000 }

    private func change(_ next: ConnectorStyle? = nil, color: Int32? = nil, width: Float? = nil, line: String? = nil) {
        library.styleConnector(noteId: noteId, pageId: pageId, id: arrow.id, style: next ?? style, color: color ?? arrow.color, width: width ?? arrow.width, lineStyle: line ?? arrow.lineStyle)
    }

    var body: some View {
        let style = style
        Section("Path") {
            HStack(spacing: 6) {
                path("Straight", .straight, style.rounded)
                path("Sharp corners", .elbow, false)
                path("Rounded corners", .elbow, true)
                path("Curved", .curved, style.rounded)
            }
            if style.path == .elbow, library.connectorIsBent(noteId: noteId, pageId: pageId, id: arrow.id) {
                Button("Route automatically", systemImage: "arrow.triangle.swap") { library.straightenConnector(noteId: noteId, pageId: pageId, id: arrow.id) }
            }
        }
        Section("Start tip") { tips(style.start, first: true) { change(ConnectorStyle(path: style.path, start: $0, end: style.end, rounded: style.rounded)) } }
        Section("End tip") { tips(style.end, first: false) { change(ConnectorStyle(path: style.path, start: style.start, end: $0, rounded: style.rounded)) } }
        Section {
            LineStylePicker(style: arrow.lineStyle) { change(line: $0) }
            SettledSlider(title: "Width", value: arrow.width, range: 0.5...16, format: "%.1f") { change(width: $0) }
            SettledSlider(title: "Opacity", value: Float(alpha >> 24) / 2.55, range: 10...100, format: "%.0f %%") {
                change(color: Int32(bitPattern: UInt32(($0 * 2.55).rounded()) << 24 | UInt32(bitPattern: arrow.color) & 0xFF_FFFF))
            }
            ColorRow(title: "Colour", colors: ShapeStyle.colors, selected: Int32(bitPattern: UInt32(bitPattern: arrow.color) | 0xFF00_0000), mine: true) {
                change(color: Int32(bitPattern: UInt32(bitPattern: $0) & 0xFF_FFFF | alpha))
            }
        }
        Section {
            let same = (usual ?? library.connectorDefault) == style
            Button(same ? "New arrows look like this one" : "Use this arrow for new ones") { library.connectorDefault = style; usual = style }.disabled(same)
        }
    }

    private func path(_ title: LocalizedStringKey, _ path: ConnectorPath, _ rounded: Bool) -> some View {
        let on = style.path == path && (path != .elbow || style.rounded == rounded)
        let sample = ConnectorStyle(path: path, start: .none, end: .none, rounded: rounded)
        return choice(title, on, IosConnectKt.arrowSample(style: sample, x0: 0.05, y0: 0.1, x1: 0.95, y1: 0.9, width: 40, height: 26, color: ink)) {
            change(ConnectorStyle(path: path, start: style.start, end: style.end, rounded: rounded))
        }
    }

    private func tips(_ chosen: ConnectorEnd, first: Bool, _ pick: @escaping (ConnectorEnd) -> Void) -> some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 5), spacing: 6) {
            ForEach(Self.tips, id: \.end.name) { tip in
                let sample = ConnectorStyle(path: .straight, start: first ? tip.end : .none, end: first ? .none : tip.end, rounded: true)
                choice(tip.title, tip.end == chosen, IosConnectKt.arrowSample(style: sample, x0: 0.05, y0: 0.5, x1: 0.95, y1: 0.5, width: 40, height: 26, color: ink)) { pick(tip.end) }
            }
        }
    }

    private func choice(_ title: LocalizedStringKey, _ on: Bool, _ sample: InkStroke, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            StrokePicture(stroke: sample).frame(width: 40, height: 26).frame(maxWidth: .infinity, minHeight: 46)
                .background(on ? Color.accentColor.opacity(0.18) : Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 10))
                .overlay(RoundedRectangle(cornerRadius: 10).stroke(Color.accentColor, lineWidth: on ? 2 : 0))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Words on an arrow or in the middle of a shape.
struct WordsPanel: View {
    let core: IosLibrary
    let noteId: String
    let pageId: String
    let id: String
    let arrow: Bool
    @State private var words = ""
    @State private var size: Float = IosConnectKt.usualWordsSize
    @State private var had = false
    @FocusState private var focused: Bool
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(arrow ? "Text on the arrow" : "Text in the shape").font(.headline)
            TextField("Text", text: $words, axis: .vertical).lineLimit(1...5).textFieldStyle(.roundedBorder).focused($focused)
            Picker("Text size", selection: $size) {
                ForEach([10, 14, 18, 24, 32] as [Float], id: \.self) { Text(verbatim: "\(Int($0))").tag($0) }
                if ![10, 14, 18, 24, 32].contains(size) { Text(verbatim: "\(Int(size))").tag(size) }
            }
            .pickerStyle(.segmented)
            Button { core.writeOn(noteId: noteId, pageId: pageId, id: id, words: words, size: size); dismiss() } label: { Text("Save").frame(maxWidth: .infinity) }
                .buttonStyle(.borderedProminent).controlSize(.large)
                .disabled(!had && words.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .padding(16)
        .frame(width: 340)
        .onAppear {
            if let old = core.wordsOn(noteId: noteId, pageId: pageId, id: id) { words = old.text; size = old.size; had = true }
            focused = true
        }
    }
}
