import SwiftUI
import Shared

/// How the chosen text, note, table or shape looks. Changes show on the page at once.
struct ObjectInspector: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    let pageId: String
    let id: String

    var body: some View {
        let page = library.core.notebook(id: noteId)?.pages.first { $0.id == pageId }
        Form {
            if let text = page?.texts.first(where: { $0.id == id }) {
                TextStyle(library: library.core, noteId: noteId, pageId: pageId, text: text)
            } else if let block = page?.blocks.first(where: { $0.id == id }) {
                if block.kind == "table" { TableStyle(library: library.core, noteId: noteId, pageId: pageId, table: block) }
                else { NoteStyle(library: library.core, noteId: noteId, pageId: pageId, note: block) }
            } else if let shape = page?.strokes.first(where: { $0.id == id }) {
                if IosConnectKt.isArrow(stroke: shape) { ArrowStyle(library: library.core, noteId: noteId, pageId: pageId, arrow: shape) }
                else { ShapeStyle(library: library.core, noteId: noteId, pageId: pageId, shape: shape) }
            }
        }
        .formStyle(.grouped)
    }
}

private func argb(_ value: UInt32) -> Int32 { Int32(bitPattern: value) }

/// Android's text inks; the first is the default.
private let textInks: [Int32] = [0xFF25_2525, 0xFF00_0000, 0xFF6B_6B6B, 0xFF1F_4E8C, 0xFF28_7463, 0xFFA6_392B, 0xFF6A_3E8E, 0xFFFF_FFFF].map(argb)

/// A row of colours with any other one at the end. [none] offers "no colour" (0).
struct ColorRow: View {
    let title: LocalizedStringKey
    let colors: [Int32]
    let selected: Int32
    var none = false
    /// Shows the person's own colours too, and keeps the ones made here.
    var mine = false
    let pick: (Int32) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
            HStack(spacing: 6) {
                if none {
                    dot(selected: selected == 0) { Image(systemName: "circle.slash").font(.system(size: 26)).foregroundStyle(.secondary) } action: { pick(0) }
                        .accessibilityLabel("None")
                }
                ForEach(colors, id: \.self) { color in
                    dot(selected: selected == color) { Circle().fill(Color(uiColor(color))).overlay(Circle().stroke(.quaternary)) } action: { pick(color) }
                        .accessibilityLabel("Colour")
                }
                CustomColour(selected: selected, palette: mine ? colors : nil, pick: pick)
            }
            if mine { MyColours(palette: colors, selected: selected == 0 ? nil : selected, pick: pick) }
        }
    }

    private func dot(selected: Bool, @ViewBuilder _ content: () -> some View, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            content().frame(width: 26, height: 26)
                .overlay(Circle().stroke(Color.accentColor, lineWidth: selected ? 3 : 0).padding(-3))
                .frame(width: 32, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

extension Color {
    /// Opaque, as Folio stores colours.
    var argb: Int32 {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        func byte(_ part: CGFloat) -> UInt32 { UInt32((min(max(part, 0), 1) * 255).rounded()) }
        return Int32(bitPattern: 0xFF00_0000 | byte(r) << 16 | byte(g) << 8 | byte(b))
    }
}

/// A slider that changes the page when it is let go: one step to undo, not one per point it passes.
struct SettledSlider: View {
    let title: LocalizedStringKey
    let value: Float
    let range: ClosedRange<Float>
    var format = "%.0f"
    let settle: (Float) -> Void
    @State private var moving: Float?

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            LabeledContent(title) { Text(verbatim: String(format: format, locale: .current, moving ?? value)).monospacedDigit() }
            Slider(value: Binding(get: { min(max(moving ?? value, range.lowerBound), range.upperBound) }, set: { moving = $0 }), in: range) { editing in
                guard !editing, let last = moving else { return }
                settle(last)
                moving = nil
            }
            .accessibilityLabel(title)
        }
    }
}

private struct TextStyle: View {
    let library: IosLibrary
    let noteId: String
    let pageId: String
    let text: InkText

    private func change(size: Float? = nil, color: Int32? = nil, bold: Bool? = nil, italic: Bool? = nil, underline: Bool? = nil, alignment: String? = nil, spacing: Float? = nil) {
        library.styleText(noteId: noteId, pageId: pageId, id: text.id, size: size ?? text.size, color: color ?? text.color, bold: bold ?? text.bold,
                          italic: italic ?? text.italic, underline: underline ?? text.underline, alignment: alignment ?? text.alignment, lineSpacing: spacing ?? text.lineSpacing)
    }

    var body: some View {
        Section {
            Toggle("Bold", systemImage: "bold", isOn: Binding(get: { text.bold }, set: { change(bold: $0) }))
            Toggle("Italic", systemImage: "italic", isOn: Binding(get: { text.italic }, set: { change(italic: $0) }))
            Toggle("Underline", systemImage: "underline", isOn: Binding(get: { text.underline }, set: { change(underline: $0) }))
            Picker("Alignment", selection: Binding(get: { text.alignment }, set: { change(alignment: $0) })) {
                Image(systemName: "text.alignleft").accessibilityLabel("Left").tag("Start")
                Image(systemName: "text.aligncenter").accessibilityLabel("Centre").tag("Center")
                Image(systemName: "text.alignright").accessibilityLabel("Right").tag("End")
            }
            .pickerStyle(.segmented)
        }
        Section { ColorRow(title: "Text colour", colors: textInks, selected: text.color, mine: true) { change(color: $0) } }
        Section {
            SettledSlider(title: "Text size", value: text.size, range: 8...max(96, text.size)) { change(size: $0.rounded()) }
            SettledSlider(title: "Line spacing", value: text.lineSpacing, range: 0.7...2, format: "%.1f") { change(spacing: $0) }
        }
    }
}

private struct NoteStyle: View {
    let library: IosLibrary
    let noteId: String
    let pageId: String
    let note: InkBlock

    private static let papers: [Int32] = [0xFFFD_DC8C, 0xFFA8_D8FF, 0xFFFF_A6D2, 0xFFB6_EBB0, 0xFFD9_C7FF, 0xFFFF_C9A0, 0xFF9F_E3D9, 0xFFE6_E6E1].map(argb)
    private static let ink = argb(0xFF3A_3326)

    private func change(fill: Int32? = nil, size: Float? = nil, ink: Int32? = nil, code: Bool? = nil) {
        library.styleNote(noteId: noteId, pageId: pageId, id: note.id, fill: fill ?? note.fill, textSize: size ?? note.textSize, textColor: ink ?? note.textColor, code: code ?? note.code)
    }

    var body: some View {
        Section {
            ColorRow(title: "Note colour", colors: Self.papers, selected: note.fill == 0 && !note.code ? Self.papers[0] : note.fill) { change(fill: $0) }
            ColorRow(title: "Text colour", colors: [Self.ink] + textInks.dropFirst().dropLast(), selected: note.textColor == 0 ? Self.ink : note.textColor) { change(ink: $0 == Self.ink ? 0 : $0) }
        }
        Section {
            Stepper(value: Binding(get: { note.textSize.rounded() }, set: { change(size: $0) }), in: 6...96, step: 1) {
                LabeledContent("Text size") { Text(verbatim: String(Int(note.textSize.rounded()))).monospacedDigit() }
            }
            Picker("Text size", selection: Binding(get: { note.textSize.rounded() }, set: { change(size: $0) })) {
                ForEach([10, 12, 16, 22, 30] as [Float], id: \.self) { Text(verbatim: String(Int($0))).tag($0) }
            }
            .pickerStyle(.segmented).labelsHidden()
        }
        if note.code {
            Section {
                Button("Copy code", systemImage: "doc.on.doc") { UIPasteboard.general.string = note.text }
                Button("Change to a sticky note", systemImage: "note.text") { change(fill: 0, code: false) }
            }
        }
    }
}

private struct TableStyle: View {
    let library: IosLibrary
    let noteId: String
    let pageId: String
    let table: InkBlock
    /// First row, first column, last row, last column of the chosen cells.
    @State private var cells: [Int]?

    private static let borders: [Int32] = [0xFF1C_1C1E, 0xFF8E_8E93, 0xFFD3_2F2F, 0xFF19_76D2, 0xFF2E_7D32, 0xFF7B_1FA2].map(argb)
    private static let fills: [Int32] = [0xFFFF_FFFF, 0xFFFF_F4C2, 0xFFDD_EBFF, 0xFFDF_F5E1, 0xFFFF_E1E1].map(argb)

    private var merges: [[Int]] { table.merges.map { $0.map(\.intValue) }.filter { $0.count == 4 } }

    private func change(rows: Int? = nil, columns: Int? = nil, headerRow: Bool? = nil, headerColumn: Bool? = nil, width: Float? = nil, border: Int32? = nil, fill: Int32? = nil) {
        if rows != nil || columns != nil { cells = nil }
        library.styleTable(noteId: noteId, pageId: pageId, id: table.id, rows: Int32(rows ?? table.rows.count), columns: Int32(columns ?? table.columns.count),
                           headerRow: headerRow ?? table.headerRow, headerColumn: headerColumn ?? table.headerColumn, borderWidth: width ?? table.borderWidth,
                           borderColor: border ?? table.borderColor, fill: fill ?? table.fill)
    }

    private func act(_ action: String) {
        let at = cells ?? [0, 0, 0, 0]
        library.changeCells(noteId: noteId, pageId: pageId, id: table.id, action: action, row: Int32(at[0]), column: Int32(at[1]), lastRow: Int32(at[2]), lastColumn: Int32(at[3]))
        cells = nil
    }

    var body: some View {
        Section {
            grid
            if let cells {
                pair(("Row above", "row-above", true), ("Row below", "row-below", true))
                pair(("Column left", "column-left", true), ("Column right", "column-right", true))
                pair(("Merge cells", "merge", cells[0] != cells[2] || cells[1] != cells[3]), ("Split cells", "unmerge", merge(cells[0], cells[1]) != nil))
                pair(("Delete row", "delete-row", cells[2] - cells[0] + 1 < table.rows.count), ("Delete column", "delete-column", cells[3] - cells[1] + 1 < table.columns.count), .destructive)
            }
        } header: { Text("Cells") } footer: { if cells == nil { Text("Tap a cell, then another to choose the cells between them.") } }
        Section {
            Stepper(value: Binding(get: { table.rows.count }, set: { change(rows: $0) }), in: 1...40) { LabeledContent("Rows", value: "\(table.rows.count)") }
            Stepper(value: Binding(get: { table.columns.count }, set: { change(columns: $0) }), in: 1...40) { LabeledContent("Columns", value: "\(table.columns.count)") }
            Button("Make rows and columns equal", systemImage: "squareshape.split.3x3") { act("equalize") }
            Toggle("Header row", isOn: Binding(get: { table.headerRow }, set: { change(headerRow: $0) }))
            Toggle("Header column", isOn: Binding(get: { table.headerColumn }, set: { change(headerColumn: $0) }))
        }
        Section {
            Stepper(value: Binding(get: { Int(table.borderWidth) }, set: { change(width: Float($0)) }), in: 0...8) { LabeledContent("Border width", value: "\(Int(table.borderWidth))") }
            ColorRow(title: "Border colour", colors: Self.borders, selected: table.borderColor) { change(border: $0) }
            ColorRow(title: "Fill colour", colors: Self.fills, selected: table.fill, none: true) { change(fill: $0) }
        }
    }

    private func merge(_ row: Int, _ column: Int) -> [Int]? { merges.first { (($0[0])...($0[2])).contains(row) && (($0[1])...($0[3])).contains(column) } }

    /// The table in small. A first tap chooses a cell, a second one the cells up to it.
    private var grid: some View {
        VStack(spacing: 2) {
            ForEach(0..<max(table.rows.count, 1), id: \.self) { row in
                HStack(spacing: 2) {
                    ForEach(0..<max(table.columns.count, 1), id: \.self) { column in
                        let on = cells.map { row >= $0[0] && row <= $0[2] && column >= $0[1] && column <= $0[3] } ?? false
                        Rectangle().fill(on ? Color.accentColor : merge(row, column) != nil ? Color(.systemGray3) : Color(.systemGray5))
                            .frame(maxWidth: .infinity, minHeight: table.rows.count > 8 ? 16 : 28)
                            .contentShape(Rectangle())
                            .onTapGesture { tap(row, column) }
                            .accessibilityLabel("Row \(row + 1), column \(column + 1)")
                            .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
                    }
                }
            }
        }
    }

    private func tap(_ row: Int, _ column: Int) {
        guard let now = cells, now[0] == now[2], now[1] == now[3] else { cells = [row, column, row, column]; return }
        cells = now == [row, column, row, column] ? nil : [min(now[0], row), min(now[1], column), max(now[0], row), max(now[1], column)]
    }

    private func pair(_ first: (LocalizedStringKey, String, Bool), _ second: (LocalizedStringKey, String, Bool), _ role: ButtonRole? = nil) -> some View {
        HStack {
            ForEach([first, second], id: \.1) { title, action, enabled in
                Button(role: role) { act(action) } label: { Text(title).frame(maxWidth: .infinity) }.buttonStyle(.bordered).disabled(!enabled)
            }
        }
    }
}

struct ShapeStyle: View {
    let library: IosLibrary
    let noteId: String
    let pageId: String
    let shape: InkStroke

    static let colors: [Int32] = [0xFF23_2927, 0xFF00_50A0, 0xFFC6_3D2F, 0xFF2F_7A68, 0xFFFF_D85A, 0xFF6A_3E8E, 0xFFFF_FFFF].map(argb)
    private var border: Bool { UInt32(bitPattern: shape.color) >> 24 != 0 }
    private var opaque: Int32 { Int32(bitPattern: UInt32(bitPattern: shape.color) | 0xFF00_0000) }
    private var fill: Int32 { shape.fillColor?.int32Value ?? opaque }

    private func change(color: Int32? = nil, width: Float? = nil, line: String? = nil, border: Bool? = nil, filled: Bool? = nil, fill: Int32? = nil) {
        library.styleShape(noteId: noteId, pageId: pageId, id: shape.id, color: color ?? shape.color, width: width ?? shape.width, lineStyle: line ?? shape.lineStyle,
                           border: border ?? self.border, filled: filled ?? shape.filled, fillColor: fill ?? self.fill)
    }

    var body: some View {
        Section {
            LineStylePicker(style: shape.lineStyle) { change(line: $0) }
            SettledSlider(title: "Width", value: shape.width, range: 0.5...20, format: "%.1f") { change(width: $0) }
            ColorRow(title: "Border colour", colors: Self.colors, selected: border ? shape.color : 0, none: true, mine: true) { change(color: $0 == 0 ? nil : $0, border: $0 != 0) }
        }
        if IosConnectKt.canFill(stroke: shape) { Section { ColorRow(title: "Fill colour", colors: Self.colors, selected: shape.filled ? fill : 0, none: true, mine: true) { change(border: $0 == 0 ? true : nil, filled: $0 != 0, fill: $0 == 0 ? nil : $0) } } }
    }
}

/// Solid, dotted, dashed or dash dot, for shapes and arrows.
struct LineStylePicker: View {
    let style: String
    let pick: (String) -> Void

    var body: some View {
        Picker("Line", selection: Binding(get: { style }, set: pick)) {
            Text("Solid").tag("solid")
            Text("Dotted").tag("dotted")
            Text("Dashed").tag("dashed")
            Text("Dash dot").tag("dashdot")
        }
    }
}
