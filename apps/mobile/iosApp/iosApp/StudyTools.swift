import SwiftUI
import Shared

private func covers(_ page: NotebookPage) -> [InkBlock] { page.blocks.filter { $0.kind == "cover" } }

private func coverFrame(_ block: InkBlock, _ size: CGSize) -> CGRect {
    CGRect(x: CGFloat(block.x) * size.width, y: CGFloat(block.y) * size.height,
           width: CGFloat(block.width) * size.width, height: CGFloat(block.height) * size.height)
}

/// Drag on the page to lay a study cover over it.
struct CoverDrawingLayer: View {
    var viewport: CanvasViewport?
    let add: (CGPoint, CGPoint) -> Void
    @State private var box: (CGPoint, CGPoint)?

    var body: some View {
        GeometryReader { space in
            ZStack(alignment: .topLeading) {
                Color.clear.contentShape(Rectangle())
                if let box {
                    Rectangle().fill(Color.accentColor.opacity(0.25))
                        .frame(width: abs(box.1.x - box.0.x), height: abs(box.1.y - box.0.y))
                        .offset(x: min(box.0.x, box.1.x), y: min(box.0.y, box.1.y))
                }
            }
            .gesture(DragGesture(minimumDistance: 4)
                .onChanged { box = ($0.startLocation, $0.location) }
                .onEnded {
                    box = nil
                    let place = PagePlace(space.size, viewport)
                    add(place.fraction($0.startLocation), place.fraction($0.location))
                })
        }
    }
}

/// Hide and reveal: every cover hides its part until tapped, and can be rated as a flashcard.
struct StudyLayer: View {
    let page: NotebookPage
    var viewport: CanvasViewport?
    let grade: (String, Int32) -> Void
    let done: () -> Void
    /// The cover being asked in a review, the cards left, and how to start one.
    var asked: String? = nil
    var left = 0
    var due = 0
    var review: () -> Void = {}
    @State private var revealed: Set<String> = []
    @State private var current: String?

    var body: some View {
        GeometryReader { space in
            ZStack(alignment: .topLeading) {
                Color.clear.contentShape(Rectangle())
                ForEach(covers(page), id: \.id) { cover in
                    let place = PagePlace(space.size, viewport)
                    let area = coverFrame(cover, place.size).offsetBy(dx: place.origin.x, dy: place.origin.y)
                    let open = revealed.contains(cover.id)
                    RoundedRectangle(cornerRadius: min(area.width, area.height) * 0.12)
                        .fill(open ? Color.clear : Color.paperSage)
                        .overlay { if !open { Text("?").font(.title.bold()).foregroundStyle(.white.opacity(0.7)) } }
                        .overlay {
                            RoundedRectangle(cornerRadius: min(area.width, area.height) * 0.12)
                                .stroke(cover.id == asked ? Color.orange : Color.accentColor, lineWidth: current == cover.id || cover.id == asked ? 3 : 1)
                        }
                        .frame(width: area.width, height: area.height)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            if open { revealed.remove(cover.id); current = nil }
                            else { revealed.insert(cover.id); current = cover.id }
                        }
                        .accessibilityLabel(open ? "Revealed cover" : "Hidden cover")
                        .offset(x: area.minX, y: area.minY)
                }
            }
        }
        .overlay(alignment: .bottom) { bar }
        // A card is asked covered, even if it was looked at before.
        .onChange(of: asked) { _, card in if let card { revealed.remove(card); current = nil } }
    }

    private var bar: some View {
        HStack(spacing: 16) {
            if let id = current {
                ForEach(Array(["Again", "Hard", "Good", "Easy"].enumerated()), id: \.offset) { index, title in
                    Button(LocalizedStringKey(title)) { current = nil; revealed.remove(id); grade(id, Int32(index)) }
                }
            } else {
                Text("\(covers(page).filter { revealed.contains($0.id) }.count) / \(covers(page).count)").monospacedDigit()
                Button("Reveal all") { revealed = Set(covers(page).map(\.id)) }
                Button("Hide all") { revealed = [] }
                if asked != nil { Text("\(left) left").monospacedDigit() }
                else if due > 0 { Button("Review \(due)", action: review).accessibilityIdentifier("review-cards") }
            }
            Button("Done", action: done).bold()
        }
        .padding(.horizontal, 20).padding(.vertical, 12)
        .background(.regularMaterial, in: Capsule())
        .padding(.bottom, 12)
    }
}

/// Stamps (editable ink) and stickers (pictures): anatomy diagrams and emoji. Those of the person's field come first.
struct StampSheet: View {
    /// "emoji:N", "anatomy" or a stamp group; empty opens the stamps, "emoji" the stickers.
    @Binding var group: String
    let stamp: (String) -> Void
    let sticker: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss
    @AppStorage("recentStamps") private var recentSaved = ""
    @AppStorage("profession") private var profession = ""
    @State private var query = ""
    @State private var search = StickerWords()

    private var sets: [StickerSets.Set] { StickerSets.shared.general + StickerSets.shared.fieldsFor(profession: profession) }
    private var stampGroups: [String] { (recentSaved.isEmpty ? [] : ["recent"]) + Professions.shared.stampGroups(profession: profession) }
    private var showsStamps: Bool { !group.hasPrefix("emoji") && group != "anatomy" }
    private var stampGroup: String { stampGroups.contains(group) ? group : stampGroups[0] }
    private var recent: [Stamps.Stamp] { recentSaved.split(separator: ",").compactMap { Stamps.shared.byId(id: String($0)) } }

    /// An outline diagram drawn in the editor's ink, on nothing.
    static func diagram(_ id: String) -> UIImage? {
        guard let diagram = AnatomyDiagrams.shared.byId(id: id) else { return nil }
        let size: CGFloat = 800, scale = size / 100
        return UIGraphicsImageRenderer(size: CGSize(width: size, height: size)).image { context in
            let pen = context.cgContext
            UIColor(red: 0.12, green: 0.17, blue: 0.16, alpha: 1).set()
            pen.setLineWidth(size * 0.016)
            pen.setLineCap(.round)
            pen.setLineJoin(.round)
            for stroke in diagram.strokes {
                for c in AnatomyDiagrams.shared.smoothed(stroke: stroke) {
                    func at(_ i: Int32) -> CGPoint { CGPoint(x: CGFloat(c.get(index: i)) * scale, y: CGFloat(c.get(index: i + 1)) * scale) }
                    switch c.get(index: 0) {
                    case AnatomyDiagrams.shared.MOVE: pen.move(to: at(1))
                    case AnatomyDiagrams.shared.LINE: pen.addLine(to: at(1))
                    case AnatomyDiagrams.shared.QUAD: pen.addQuadCurve(to: at(3), control: at(1))
                    default: pen.closePath()
                    }
                }
                pen.setLineDash(phase: 0, lengths: stroke.dashed ? [size * 0.025, size * 0.025] : [])
                pen.strokePath()
            }
            pen.setLineDash(phase: 0, lengths: [])
            for dot in diagram.dots {
                let x = CGFloat(dot.first!.floatValue) * scale, y = CGFloat(dot.second!.floatValue) * scale, r = CGFloat(dot.third!.floatValue) * scale
                let circle = CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)
                if r < 2 * scale { pen.fillEllipse(in: circle) } else { pen.strokeEllipse(in: circle) }
            }
        }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 8) {
                Picker("Group", selection: Binding(get: { showsStamps }, set: { group = $0 ? "" : "emoji" })) {
                    Text("Stamps").tag(true)
                    Text("Stickers").tag(false)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal)
                if query.isEmpty { groups }
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 80))], spacing: 12) {
                        if showsStamps { stamps } else { stickers }
                    }
                    .padding()
                }
            }
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: showsStamps ? Text("Search stamps") : Text("Search stickers"))
            .navigationTitle(showsStamps ? "Stamps" : "Stickers")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .task { search = await StickerWords.load() }
    }

    private var groups: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                if showsStamps {
                    ForEach(stampGroups, id: \.self) { id in
                        Chip(selected: stampGroup == id) { group = id } label: { Text(StickerWords.name("group." + id)).font(.subheadline) }
                    }
                } else {
                    ForEach(Array(sets.enumerated()), id: \.offset) { index, set in
                        Chip(selected: group == "emoji:\(index)" || (group == "emoji" && index == 0)) { group = "emoji:\(index)" } label: { Text(set.icon).font(.title3) }
                        if set.field == "medical" {
                            Chip(selected: group == "anatomy") { group = "anatomy" } label: { Text("Anatomy").font(.subheadline) }
                        }
                    }
                }
            }
            .padding(.horizontal)
        }
    }

    @ViewBuilder
    private var stamps: some View {
        let shown = !query.isEmpty ? search.stamps(query) : stampGroup == "recent" ? recent : Stamps.shared.inGroup(group: stampGroup)
        if shown.isEmpty { nothing }
        ForEach(shown, id: \.id) { item in
            Button {
                recentSaved = Stamps.shared.withRecent(recent: recent.map(\.id), id: item.id, limit: 8).joined(separator: ",")
                stamp(item.id)
                dismiss()
            } label: { StampPreview(stamp: item) }
            .accessibilityLabel(StickerWords.name("stamp." + item.id))
        }
    }

    @ViewBuilder
    private var stickers: some View {
        let all = sets.map { $0.emoji.map(String.init) }
        let chosen = Int(group.dropFirst("emoji:".count)) ?? 0
        let emoji = !query.isEmpty ? search.emoji(query, in: all.flatMap { $0 }) : group == "anatomy" ? [] : all[min(chosen, all.count - 1)]
        let drawings = !query.isEmpty ? search.diagrams(query) : group == "anatomy" ? AnatomyDiagrams.shared.ids : []
        if emoji.isEmpty && drawings.isEmpty { nothing }
        ForEach(emoji, id: \.self) { value in
            Button { sticker(Self.picture(value)); dismiss() } label: { Text(value).font(.system(size: 48)) }
        }
        ForEach(drawings, id: \.self) { id in
            let drawn = Self.diagram(AnatomyDiagrams.shared.PREFIX + id)
            Button { if let drawn { sticker(drawn) }; dismiss() } label: {
                if let drawn { Image(uiImage: drawn).resizable().scaledToFit().frame(height: 80).background(.white, in: RoundedRectangle(cornerRadius: 8)) }
            }
            .accessibilityLabel(StickerWords.name("diagram." + id))
        }
    }

    private var nothing: some View { Text("No results for “\(query)”").foregroundStyle(.secondary).gridCellColumns(3) }

    private static func picture(_ emoji: String) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 256, height: 256), format: format).image { _ in
            (emoji as NSString).draw(at: CGPoint(x: 18, y: 4), withAttributes: [.font: UIFont.systemFont(ofSize: 220)])
        }
    }
}

private struct StampPreview: View {
    let stamp: Stamps.Stamp

    var body: some View {
        Canvas { context, size in
            let line = Stamps.shared.outline(stamp: stamp, steps: 4)
            let scale = size.width / 100
            var solid = Path(), dashed = Path()
            var previous = CGPoint.zero
            for i in 0..<Int(line.size / 3) {
                let point = CGPoint(x: CGFloat(line.get(index: Int32(i * 3))) * scale, y: CGFloat(line.get(index: Int32(i * 3 + 1))) * scale)
                let code = line.get(index: Int32(i * 3 + 2))
                if code == 0.5 { dashed.move(to: previous); dashed.addLine(to: point) }
                else if code != 0 { solid.move(to: previous); solid.addLine(to: point) }
                previous = point
            }
            context.stroke(solid, with: .color(.primary), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
            context.stroke(dashed, with: .color(.primary), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
        }
        .frame(width: 72, height: 72)
    }
}

/// One choice in a row that scrolls sideways.
struct Chip<Label: View>: View {
    let selected: Bool
    let action: () -> Void
    @ViewBuilder let label: () -> Label

    var body: some View {
        Button(action: action) {
            label().padding(.horizontal, 14).frame(minHeight: 40)
                .background(selected ? Color.accentColor.opacity(0.2) : Color(.secondarySystemFill), in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
