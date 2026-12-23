import SwiftUI
import Shared

/// The colours a person made themselves, one list for every pen, shape and text; the rules are Android's (`InkColours`).
final class ColourBook: ObservableObject {
    static let shared = ColourBook()
    private static let key = "ink-colours"
    /// 0xRRGGBB, oldest first.
    @Published private(set) var colours: [KotlinInt] = InkColours.shared.decode(text: UserDefaults.standard.string(forKey: key) ?? "")

    func add(_ colour: Int32, palette: [Int32]) { keep(InkColours.shared.add(colours: colours, colour: colour, palette: palette.map { KotlinInt(int: $0) })) }
    func remove(_ colour: Int32) { keep(InkColours.shared.remove(colours: colours, colour: colour)) }

    /// Puts [colour] where [target] is.
    func move(_ colour: Int32, to target: Int32) {
        var order = colours.map(\.int32Value)
        guard colour != target, let from = order.firstIndex(of: colour), let to = order.firstIndex(of: target) else { return }
        order.remove(at: from)
        order.insert(colour, at: to)
        keep(InkColours.shared.reorder(colours: colours, shown: order.map { KotlinInt(int: $0) }))
    }

    private func keep(_ next: [KotlinInt]) {
        guard next != colours else { return }
        colours = next
        UserDefaults.standard.set(InkColours.shared.encode(colours: next), forKey: Self.key)
    }
}

private func opaque(_ rgb: Int32) -> Int32 { Int32(bitPattern: UInt32(bitPattern: rgb) | 0xFF00_0000) }

/// The person's own colours under a palette. Edit puts a cross on each: a tap then takes it off the list. Holding and
/// dragging one moves it. Pens and drawings keep a colour that was removed.
struct MyColours: View {
    let palette: [Int32]
    let selected: Int32?
    let pick: (Int32) -> Void
    @ObservedObject private var book = ColourBook.shared
    @State private var editing = false

    var body: some View {
        let mine = book.colours.map(\.int32Value).filter { colour in !palette.contains { $0 & 0xFF_FFFF == colour } }
        if !mine.isEmpty {
            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("My colors").font(.subheadline)
                        if editing { Text("Drag to reorder, tap to remove").font(.caption).foregroundStyle(.secondary) }
                    }
                    Spacer()
                    Button(editing ? "Done" : "Edit") { withAnimation { editing.toggle() } }.font(.subheadline).frame(minHeight: 36)
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 36), spacing: 4)], alignment: .leading, spacing: 2) {
                    ForEach(mine, id: \.self) { colour in swatch(colour) }
                }
            }
            .buttonStyle(.borderless)
            .onChange(of: mine.isEmpty) { if mine.isEmpty { editing = false } }
        }
    }

    private func swatch(_ colour: Int32) -> some View {
        let used = selected.map { $0 & 0xFF_FFFF == colour } ?? false
        let hex = String(format: "#%06X", colour)
        return Button { if editing { withAnimation { book.remove(colour) } } else { pick(opaque(colour)) } } label: {
            Circle().fill(Color(argb: colour)).overlay(Circle().stroke(.quaternary)).frame(width: 26, height: 26)
                .overlay(Circle().stroke(Color.accentColor, lineWidth: used ? 3 : 0).padding(-3))
                .overlay(alignment: .topTrailing) {
                    if editing { Image(systemName: "xmark.circle.fill").font(.system(size: 14)).foregroundStyle(.white, .black).offset(x: 5, y: -5) }
                }
                .frame(width: 36, height: 40).contentShape(Rectangle())
        }
        .draggable(hex)
        .dropDestination(for: String.self) { dropped, _ in
            guard let name = dropped.first, name.hasPrefix("#"), let moved = Int32(name.dropFirst(), radix: 16) else { return false }
            withAnimation { book.move(moved, to: colour) }
            return true
        }
        .accessibilityLabel(editing ? "Remove color \(hex)" : "Color \(hex)")
        .accessibilityAddTraits(used ? .isSelected : [])
    }
}

/// The system's colour picker, with its eyedropper for a colour on the page. Unlike `ColorPicker` it says when it closes,
/// so only the colour the person settled on joins their list.
struct CustomColour: View {
    let selected: Int32
    /// The colours beside it, which are not added again; nil keeps nothing.
    let palette: [Int32]?
    let pick: (Int32) -> Void
    @State private var open = false
    @State private var picked: Int32?

    var body: some View {
        Button { open = true } label: {
            Circle().fill(AngularGradient(colors: [.red, .yellow, .green, .cyan, .blue, .purple, .red], center: .center))
                .overlay(Circle().fill(Color(argb: selected)).padding(5)).frame(width: 26, height: 26)
                .frame(width: 36, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Custom colour")
        .popover(isPresented: $open) {
            SystemPicker(start: selected) { picked = $0; pick($0) }
                .frame(minWidth: 375, minHeight: 620)
                .ignoresSafeArea()
        }
        .onChange(of: open) {
            guard !open, let colour = picked else { return }
            if let palette { ColourBook.shared.add(colour, palette: palette) }
            picked = nil
        }
    }
}

private struct SystemPicker: UIViewControllerRepresentable {
    let start: Int32
    let pick: (Int32) -> Void

    final class Coordinator: NSObject, UIColorPickerViewControllerDelegate {
        var pick: (Int32) -> Void = { _ in }
        /// Only where a drag comes to rest: each pick is a change of the page.
        func colorPickerViewController(_ picker: UIColorPickerViewController, didSelect color: UIColor, continuously: Bool) {
            if !continuously { pick(Color(uiColor: color).argb) }
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UIColorPickerViewController {
        let picker = UIColorPickerViewController()
        picker.supportsAlpha = false
        picker.selectedColor = UIColor(Color(argb: start))
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ picker: UIColorPickerViewController, context: Context) { context.coordinator.pick = pick }
}
