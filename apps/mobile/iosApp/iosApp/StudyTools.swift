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

/// A pointer for showing things to others: the trail fades and nothing is saved.
struct LaserLayer: View {
    @State private var points: [(CGPoint, Date, Int)] = []
    @State private var stroke = 0

    var body: some View {
        TimelineView(.animation) { timeline in
            Canvas { context, _ in
                for (previous, next) in zip(points, points.dropFirst()) where previous.2 == next.2 {
                    let left = 1 - timeline.date.timeIntervalSince(next.1)
                    guard left > 0 else { continue }
                    var path = Path()
                    path.move(to: previous.0); path.addLine(to: next.0)
                    context.stroke(path, with: .color(.red.opacity(left)), style: StrokeStyle(lineWidth: 6, lineCap: .round))
                }
            }
        }
        .contentShape(Rectangle())
        .gesture(DragGesture(minimumDistance: 0)
            .onChanged {
                points.removeAll { Date().timeIntervalSince($0.1) > 1.2 }
                points.append(($0.location, Date(), stroke))
            }
            .onEnded { _ in stroke += 1 })
    }
}

/// A focus timer in the toolbar.
struct FocusTimerButton: View {
    @State private var end: Date?

    var body: some View {
        if let end {
            TimelineView(.periodic(from: .now, by: 1)) { timeline in
                let left = max(Int(end.timeIntervalSince(timeline.date).rounded()), 0)
                Button(left == 0 ? "Time is up" : String(format: "%d:%02d", left / 60, left % 60)) { self.end = nil }.monospacedDigit()
            }
        } else {
            Menu("Timer", systemImage: "timer") {
                ForEach([5, 15, 25, 45], id: \.self) { minutes in
                    Button("\(minutes) minutes") { end = Date().addingTimeInterval(Double(minutes) * 60) }
                }
            }
        }
    }
}

/// Stamps (editable ink) and stickers (pictures): anatomy diagrams and emoji.
struct StampSheet: View {
    @Binding var group: String
    let stamp: (String) -> Void
    let sticker: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss
    /// Android's sticker sets.
    private static let emoji = [
        "😀😃😄😁😆😅😂🤣😊😇🙂😉😍🥰😘😋😎🤓🤔😴🥳😭😡🤯😱🤗🙄😬🤩",
        "🐶🐱🐭🐹🐰🦊🐻🐼🐨🐯🦁🐮🐷🐸🐵🐔🐧🐦🦉🦄🐝🦋🐢🐙🐬🐳🦒🐾",
        "🍎🍊🍋🍌🍉🍇🍓🍒🥑🍕🍔🍟🌮🍣🍦🍩🍪🎂☕🍵🥤🍷",
        "📚📖✏️🖊️📝📎📌✂️📏🧮💡🔬🔭🧪🎒🎓🏆🥇⏰📅💻📱🎧🎨🎸🎯",
        "⭐🌟✨💫🔥💥💯✅❌❗❓💬💭🚀🌈☀️🌙⚡❄️🌸🌻🍀❤️🧡💛💚💙💜🖤👍👏🙌",
        "🩺💊💉🩸🧬🦠🫀🫁🧠🦷🦴👁️👂👃🩻🩹🩼🧫🧪🔬🌡️⚕️🏥🚑😷🤒🤕🤧🥼🧴⏱️📋",
        "🎨🖌️🖍️✏️📐📏🧩🖼️🔍🏗️🏛️🏠🧱🪟🚪⚙️🔧🔩🛠️🔨🧰🔌🔋🔦🧲⚗️⚛️🌍🪐💼📈📉📊💰🏦🤝🎵🎶🎼🎹🎻🎺🎷🥁🎤",
    ].map { $0.map(String.init) }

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
            VStack {
                Picker("Group", selection: $group) {
                    Text("Emoji").tag("emoji")
                    Text("Anatomy").tag("anatomy")
                    ForEach(Stamps.shared.groups, id: \.self) { Text($0.capitalized).tag($0) }
                }
                .pickerStyle(.menu)
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 80))], spacing: 12) {
                        if group == "emoji" {
                            ForEach(Self.emoji.flatMap { $0 }, id: \.self) { value in
                                Button { sticker(Self.picture(value)); dismiss() } label: { Text(value).font(.system(size: 48)) }
                            }
                        } else if group == "anatomy" {
                            ForEach(AnatomyDiagrams.shared.ids, id: \.self) { id in
                                let drawn = Self.diagram(AnatomyDiagrams.shared.PREFIX + id)
                                Button { if let drawn { sticker(drawn) }; dismiss() } label: {
                                    if let drawn { Image(uiImage: drawn).resizable().scaledToFit().frame(height: 80).background(.white, in: RoundedRectangle(cornerRadius: 8)) }
                                }
                                .accessibilityLabel(id)
                            }
                        } else {
                            ForEach(Stamps.shared.inGroup(group: group), id: \.id) { item in
                                Button { stamp(item.id); dismiss() } label: { StampPreview(stamp: item) }
                                    .accessibilityLabel(item.id)
                            }
                        }
                    }
                    .padding()
                }
            }
            .navigationTitle("Stamps and stickers")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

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
