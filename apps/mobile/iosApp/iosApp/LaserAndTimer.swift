import AudioToolbox
import SwiftUI
import Shared

/// How the laser looks: Android's colours, a line or a dot, and how long a line stays.
final class LaserLook: ObservableObject {
    static let shared = LaserLook()
    static let colors: [UInt32] = [0xFFFF2D2D, 0xFFFF7A00, 0xFF1EE61E, 0xFF1E5BFF, 0xFFB01EFF, 0xFFFF1E9E]
    static let fades: [Double] = [0.5, 1, 2, 4]
    private static let store = UserDefaults.standard

    @Published var color = UInt32(exactly: store.integer(forKey: "laserColor")).flatMap { colors.contains($0) ? $0 : nil } ?? colors[0] {
        didSet { Self.store.set(Int(color), forKey: "laserColor") }
    }
    @Published var dot = store.bool(forKey: "laserDot") { didSet { Self.store.set(dot, forKey: "laserDot") } }
    @Published var fade = store.object(forKey: "laserFade") as? Double ?? 1 { didSet { Self.store.set(fade, forKey: "laserFade") } }
}

/// A pointer for showing things to others: its marks fade and nothing is saved.
struct LaserLayer: View {
    @ObservedObject var look = LaserLook.shared
    private struct Mark {
        let color: Color
        let dot: Bool
        var points: [CGPoint]
        var lifted: Date?
    }
    @State private var marks: [Mark] = []
    @State private var drawing = false
    private static let fadeOut = 0.35

    var body: some View {
        TimelineView(.animation(paused: marks.isEmpty)) { timeline in
            Canvas { context, _ in
                for mark in marks {
                    // A dot goes as soon as the pen lifts; a line stays for the chosen time.
                    let hold = mark.dot ? 0 : look.fade
                    let gone = mark.lifted.map { (timeline.date.timeIntervalSince($0) - hold) / Self.fadeOut } ?? 0
                    let alpha = 1 - min(max(gone, 0), 1)
                    if alpha > 0 { draw(mark, alpha, context) }
                }
            }
        }
        .contentShape(Rectangle())
        .gesture(DragGesture(minimumDistance: 0)
            .onChanged { touch in
                if !drawing {
                    drawing = true
                    marks.removeAll { $0.lifted.map { Date().timeIntervalSince($0) > look.fade + Self.fadeOut } ?? true }
                    marks.append(Mark(color: Color(Color.argb(look.color)), dot: look.dot, points: [touch.location]))
                } else if look.dot { marks[marks.count - 1].points = [touch.location] }
                else { marks[marks.count - 1].points.append(touch.location) }
            }
            .onEnded { _ in
                drawing = false
                if !marks.isEmpty { marks[marks.count - 1].lifted = Date() }
            })
    }

    /// A wide faint halo, then the colour, then a white-hot core.
    private func draw(_ mark: Mark, _ alpha: Double, _ context: GraphicsContext) {
        for (width, color, strength) in [(14.0, mark.color, 0.22), (7, mark.color, 0.9), (2.5, .white, 0.95)] {
            let shade = GraphicsContext.Shading.color(color.opacity(strength * alpha))
            if mark.dot || mark.points.count == 1, let at = mark.points.last {
                let r = width * 0.8
                context.fill(Path(ellipseIn: CGRect(x: at.x - r, y: at.y - r, width: r * 2, height: r * 2)), with: shade)
            } else {
                var path = Path()
                path.addLines(mark.points)
                context.stroke(path, with: shade, style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
            }
        }
    }
}

/// One tap turns the laser on, another opens its colours, shape and fade time.
struct LaserButton: View {
    @ObservedObject var look = LaserLook.shared
    let on: Bool
    let start: () -> Void
    let stop: () -> Void
    @State private var options = false

    var body: some View {
        Button("Laser", systemImage: "dot.radiowaves.left.and.right") { if on { options = true } else { start() } }
            .foregroundStyle(on ? AnyShapeStyle(Color.accentColor) : AnyShapeStyle(.tint))
            .popover(isPresented: $options, arrowEdge: .leading) { form.presentationBackground(Color(.systemGroupedBackground)) }
    }

    private var form: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 4) {
                ForEach(LaserLook.colors, id: \.self) { value in
                    Button { look.color = value } label: {
                        Circle().fill(Color(Color.argb(value))).padding(8)
                            .overlay { if look.color == value { Circle().stroke(Color.primary, lineWidth: 2).padding(2) } }
                            .frame(width: 44, height: 44)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Laser colour \((LaserLook.colors.firstIndex(of: value) ?? 0) + 1)")
                    .accessibilityAddTraits(look.color == value ? .isSelected : [])
                }
            }
            Picker("Laser", selection: $look.dot) { Text("Line").tag(false); Text("Dot").tag(true) }.pickerStyle(.segmented)
            if !look.dot {
                Text("Fades after").font(.subheadline).foregroundStyle(.secondary)
                Picker("Fades after", selection: $look.fade) {
                    ForEach(LaserLook.fades, id: \.self) { seconds in
                        Text(Measurement(value: seconds, unit: UnitDuration.seconds).formatted(.measurement(width: .narrow, usage: .asProvided))).tag(seconds)
                    }
                }
                .pickerStyle(.segmented)
            }
            Button("Turn off laser") { options = false; stop() }.frame(minHeight: 44)
        }
        .labelStyle(.titleOnly)
        .padding(20)
        .frame(width: 320)
    }
}

/// The notebook's timer: one of the shared plans, running or paused.
final class NoteTimer: ObservableObject {
    @Published private(set) var plan: FocusTimer.Plan?
    @Published private(set) var paused = false
    private var started = Date()
    private var held: TimeInterval = 0
    /// The round last announced; -1 once time is up.
    private var announced: Int32 = 1

    func start(_ plan: FocusTimer.Plan) { self.plan = plan; paused = false; started = Date(); announced = 1 }
    func stop() { plan = nil }
    func togglePause() {
        if paused { started = Date().addingTimeInterval(-held) } else { held = Date().timeIntervalSince(started) }
        paused.toggle()
    }

    func state(_ now: Date) -> FocusTimer.State? {
        guard let plan else { return nil }
        return FocusTimer.shared.state(plan: plan, elapsedMillis: Int64((paused ? held : now.timeIntervalSince(started)) * 1000))
    }

    /// Two beeps when a round starts, three when time is up: iPads have no vibration motor.
    func announce(_ state: FocusTimer.State) {
        let mark = state.finished ? -1 : state.round
        guard mark != announced else { return }
        announced = mark
        for beep in 0..<(state.finished ? 3 : 2) {
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(beep) * 0.55) { AudioServicesPlayAlertSound(1057) }
        }
    }

    static func name(_ plan: FocusTimer.Plan) -> LocalizedStringKey {
        switch plan.id {
        case "crazy-8s": "Crazy 8s"
        case "focus-25": "Focus, 25 minutes"
        default: "\(Int(plan.secondsPerRound) / 60) minutes"
        }
    }
}

struct FocusTimerButton: View {
    @ObservedObject var timer: NoteTimer

    var body: some View {
        Menu("Timer", systemImage: "timer") {
            ForEach(FocusTimer.shared.plans, id: \.id) { plan in
                Button { timer.start(plan) } label: {
                    Text(NoteTimer.name(plan))
                    if plan.rounds > 1 { Text("Eight one-minute rounds, a sound at each") }
                }
            }
            if timer.plan != nil { Button("Stop", systemImage: "xmark", role: .destructive) { timer.stop() } }
        }
    }
}

/// The running timer over the page: drag it anywhere, pause it or stop it.
struct TimerChip: View {
    @ObservedObject var timer: NoteTimer
    @AppStorage("timer-x") private var x = 0.0
    @AppStorage("timer-y") private var y = 0.0
    @State private var drag = CGSize.zero

    var body: some View {
        if timer.plan != nil {
            GeometryReader { space in
                TimelineView(.periodic(from: .now, by: 0.25)) { timeline in
                    if let state = timer.state(timeline.date) {
                        chip(state)
                            .onChange(of: state.round) { timer.announce(state) }
                            .onChange(of: state.finished) { timer.announce(state) }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                .offset(x: -place(x - drag.width, space.size.width - 240), y: place(y + drag.height, space.size.height - 60))
                .gesture(DragGesture()
                    .onChanged { drag = $0.translation }
                    .onEnded {
                        x = place(x - $0.translation.width, space.size.width - 240)
                        y = place(y + $0.translation.height, space.size.height - 60)
                        drag = .zero
                    })
            }
            .padding(12)
        }
    }

    /// Measured from the top right corner, and never further than the page reaches.
    private func place(_ value: Double, _ reach: Double) -> Double { min(max(value, 0), max(reach, 0)) }

    private func chip(_ state: FocusTimer.State) -> some View {
        HStack(spacing: 14) {
            Label {
                let clock = FocusTimer.shared.clock(seconds: state.secondsLeft)
                if state.finished { Text("Time is up") }
                else if let plan = timer.plan, plan.rounds > 1 { Text("Round \(Int(state.round)) of \(Int(plan.rounds)) · \(clock)") }
                else { Text(verbatim: clock) }
            } icon: { Image(systemName: "timer") }
            .monospacedDigit().bold()
            .accessibilityHint("Move timer")
            if !state.finished { Button(timer.paused ? "Resume" : "Pause") { timer.togglePause() } }
            Button(state.finished ? "Done" : "Stop") { timer.stop() }
        }
        .padding(.horizontal, 18).frame(minHeight: 48)
        .background(state.finished ? AnyShapeStyle(Color.sage.opacity(0.35)) : AnyShapeStyle(.regularMaterial), in: Capsule())
        .background(.regularMaterial, in: Capsule())
        .shadow(color: .black.opacity(0.15), radius: 6)
    }
}
