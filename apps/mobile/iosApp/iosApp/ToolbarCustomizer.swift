import SwiftUI

extension Color {
    /// Folio's sage, the app's tint.
    /// Folio's green for controls: lifted in the dark theme so icons read on dark bars, as `FolioColors.Sage` does.
    static let sage = Color(uiColor: UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0x4F / 255, green: 0x9A / 255, blue: 0x86 / 255, alpha: 1)
        : UIColor(red: 0x2F / 255, green: 0x7A / 255, blue: 0x68 / 255, alpha: 1) })
    /// The same green on a page, which keeps its colours in every theme.
    static let paperSage = Color(red: 0x2F / 255, green: 0x7A / 255, blue: 0x68 / 255)
}

/// A tool that can sit on a bar: its stored English id, the name people see and its SF Symbol.
struct ToolChoice: Identifiable {
    let id: String
    let title: LocalizedStringKey
    let symbol: String
}

/// The order and the hidden set of a bar, stored as comma-separated ids like Android's `railOrder`.
enum ToolOrder {
    /// The saved order; a tool added since it was saved slots in after its default neighbour, as on Android.
    static func ordered(_ defaults: [String], saved: String) -> [String] {
        var order = saved.split(separator: ",").map(String.init).filter(defaults.contains)
        var seen = Set<String>()
        order = order.filter { seen.insert($0).inserted }
        for (index, id) in defaults.enumerated() where !order.contains(id) {
            let before = defaults[..<index].last(where: order.contains)
            order.insert(id, at: before.flatMap { order.firstIndex(of: $0) }.map { $0 + 1 } ?? 0)
        }
        return order
    }

    static func ids(_ stored: String) -> Set<String> { Set(stored.split(separator: ",").map(String.init)) }
}

/// Shows or hides a bar's tools and puts them in order, with the system's edit list: drag the handles, − takes a tool off
/// the bar (it stays in More), + puts it back.
struct ToolbarCustomizer<Lead: View>: View {
    let title: LocalizedStringKey
    let tools: [ToolChoice]
    @Binding var order: String
    @Binding var hidden: String
    /// Back to the start, for a bar that does not start with every tool on it.
    var reset: (() -> Void)?
    /// Settings of the bar itself, above its tools.
    @ViewBuilder var lead: () -> Lead
    @Environment(\.dismiss) private var dismiss

    private var ordered: [ToolChoice] {
        ToolOrder.ordered(tools.map(\.id), saved: order).compactMap { id in tools.first { $0.id == id } }
    }

    var body: some View {
        let off = ToolOrder.ids(hidden)
        let shown = ordered.filter { !off.contains($0.id) }
        let spare = ordered.filter { off.contains($0.id) }
        NavigationStack {
            List {
                lead()
                Section {
                    ForEach(shown) { tool in
                        row(tool, adding: false) { hidden = (off.union([tool.id])).sorted().joined(separator: ",") }
                    }
                    .onMove { from, to in
                        var ids = shown.map(\.id)
                        ids.move(fromOffsets: from, toOffset: to)
                        order = (ids + spare.map(\.id)).joined(separator: ",")
                    }
                } header: {
                    Text("On the toolbar")
                } footer: {
                    Text("Drag to change the order. Tools taken off the toolbar stay in More.")
                }
                if !spare.isEmpty {
                    Section("More tools") {
                        ForEach(spare) { tool in
                            row(tool, adding: true) {
                                hidden = off.subtracting([tool.id]).sorted().joined(separator: ",")
                                // A tool put back goes to the end of the bar.
                                order = (shown.map(\.id) + [tool.id] + spare.map(\.id).filter { $0 != tool.id }).joined(separator: ",")
                            }
                        }
                    }
                }
            }
            .environment(\.editMode, .constant(.active))
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Reset") { if let reset { reset() } else { order = ""; hidden = "" } }
                        .disabled(reset == nil && order.isEmpty && hidden.isEmpty)
                }
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
        }
        .frame(minWidth: 380, minHeight: 520)
    }

    private func row(_ tool: ToolChoice, adding: Bool, change: @escaping () -> Void) -> some View {
        HStack(spacing: 14) {
            Button(action: { withAnimation { change() } }) {
                Image(systemName: adding ? "plus.circle.fill" : "minus.circle.fill")
                    .symbolRenderingMode(.palette)
                    .foregroundStyle(.white, adding ? Color.green : Color.red)
                    .font(.title3)
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(adding ? Text("Add \(Text(tool.title)) to the toolbar") : Text("Take \(Text(tool.title)) off the toolbar"))
            ToolGlyph(symbol: tool.symbol)
            Text(tool.title)
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(Text(tool.title))
        .accessibilityIdentifier("customize-\(tool.id)")
    }
}

extension ToolbarCustomizer where Lead == EmptyView {
    init(title: LocalizedStringKey, tools: [ToolChoice], order: Binding<String>, hidden: Binding<String>) {
        self.init(title: title, tools: tools, order: order, hidden: hidden, reset: nil) { EmptyView() }
    }
}

/// A menu's items with their icons in the colour of the text: green ones could not be read on its glass over a page.
struct MenuInk<Items: View>: View {
    @ViewBuilder let items: () -> Items
    var body: some View { Group { items() }.tint(Color.primary) }
}

/// A tool's symbol in Folio's sage square, as Settings shows its rows.
struct ToolGlyph: View {
    let symbol: String

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 15, weight: .medium))
            .foregroundStyle(.white)
            .frame(width: 30, height: 30)
            .background(Color.sage, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
    }
}

/// A tool in More's grid: the symbol in a soft square over its name, the size of a rail button.
struct ToolTileStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(spacing: 6) {
            configuration.icon
                .font(.system(size: 20))
                .foregroundStyle(Color.sage)
                .frame(width: 48, height: 40)
                .background(Color.sage.opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            configuration.title
                .font(.caption2)
                .foregroundStyle(.primary)
                .lineLimit(2)
                .multilineTextAlignment(.center)
                .minimumScaleFactor(0.8)
        }
        .frame(width: 72, height: 76, alignment: .top)
        .contentShape(Rectangle())
    }
}
