import SwiftUI
import PencilKit
import Shared

/// A page as a picture: its paper and template with the ink on top, [width] points wide.
func pageImage(_ library: IosLibrary, _ note: Notebook, _ page: NotebookPage, width: CGFloat, scale: CGFloat) -> UIImage {
    let aspect = note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625
    let size = CGSize(width: width, height: width / aspect)
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.opaque = true
    let paper = UIImage(data: IosPaperKt.paperPng(template: page.template_, paperColor: page.paperColor,
                                                  width: Int32(size.width * scale), height: Int32(size.height * scale)))
    // Ink is laid out on the 600-wide page and scaled with the picture: PencilKit drops hairlines on tiny pages.
    let sheet = CGSize(width: 600, height: 600 / aspect)
    let drawing = PencilInkSurface.drawing(library.visibleStrokes(noteId: note.id, pageId: page.id), size: sheet)
    var ink = UIImage()
    // PencilKit shows dark ink as light on dark paper, as the editor does.
    UITraitCollection(userInterfaceStyle: IosPaperKt.paperIsDark(paperColor: page.paperColor) ? .dark : .light).performAsCurrent {
        ink = drawing.image(from: CGRect(origin: .zero, size: sheet), scale: scale * max(width / 600, 0.25))
    }
    return UIGraphicsImageRenderer(size: size, format: format).image { _ in
        paper?.draw(in: CGRect(origin: .zero, size: size))
        drawPageObjects(page, size: size)
        ink.draw(in: CGRect(origin: .zero, size: size))
    }
}

/// The notebook's pages: open one, reorder, duplicate or delete.
struct PagesSheet: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @Binding var index: Int
    @Environment(\.dismiss) private var dismiss
    @State private var selected: Set<String> = []
    @State private var confirming = false
    @State private var query = ""
    @State private var tag = ""
    @State private var outlining: String?
    @State private var outline = ""

    var body: some View {
        NavigationStack {
            if let note = library.core.notebook(id: noteId) {
                let found = Set(library.core.findPages(noteId: noteId, query: query))
                List(selection: $selected) {
                    Section("Tags") {
                        ForEach(note.tags, id: \.self) { name in
                            Label(name, systemImage: "tag")
                                .swipeActions { Button("Delete", role: .destructive) { library.core.removeTag(noteId: noteId, tag: name) } }
                        }
                        TextField("Add tag", text: $tag)
                            .onSubmit { library.core.addTag(noteId: noteId, tag: tag); tag = "" }
                    }
                    ForEach(Array(note.pages.enumerated()).filter { found.contains($0.element.id) }, id: \.element.id) { number, page in
                        Button { index = number; dismiss() } label: {
                            HStack(spacing: 16) {
                                Image(uiImage: pageImage(library.core, note, page, width: 72, scale: 2))
                                    .border(Color(.separator))
                                VStack(alignment: .leading) {
                                    Text("Page \(number + 1)").foregroundStyle(.primary)
                                    if !page.outline.isEmpty { Text(page.outline).font(.footnote).foregroundStyle(.secondary) }
                                }
                                Spacer()
                                if number == index { Image(systemName: "checkmark") }
                            }
                        }
                        .swipeActions {
                            if note.pages.count > 1 {
                                Button("Delete", role: .destructive) { delete(page.id) }
                            }
                            Button("Duplicate") { library.core.duplicatePage(noteId: noteId, pageId: page.id) }
                        }
                        .contextMenu {
                            Button("Page outline", systemImage: "text.badge.plus") { outline = page.outline; outlining = page.id }
                            Button("Insert page before", systemImage: "arrow.up.doc") { library.core.insertPage(noteId: noteId, pageId: page.id, after: false); index = number }
                            Button("Insert page after", systemImage: "arrow.down.doc") { library.core.insertPage(noteId: noteId, pageId: page.id, after: true); index = number + 1 }
                            Button("Duplicate", systemImage: "plus.square.on.square") { library.core.duplicatePage(noteId: noteId, pageId: page.id) }
                            if note.pages.count > 1 {
                                Button("Delete", systemImage: "trash", role: .destructive) { delete(page.id) }
                            }
                        }
                    }
                    .onMove { from, to in
                        guard query.isEmpty, let source = from.first else { return }
                        library.core.movePage(noteId: noteId, pageId: note.pages[source].id, to: Int32(to > source ? to - 1 : to))
                    }
                }
                .navigationTitle("Pages")
                .searchable(text: $query, prompt: "Find in notebook")
                .alert("Page outline", isPresented: Binding(get: { outlining != nil }, set: { if !$0 { outlining = nil } })) {
                    TextField("Page outline", text: $outline)
                    Button("Cancel", role: .cancel) {}
                    Button("Save") { if let outlining { library.core.setOutline(noteId: noteId, pageId: outlining, outline: outline) } }
                }
                .confirmationDialog("Delete the selected pages?", isPresented: $confirming) {
                    Button("Delete", role: .destructive) { selected.forEach(delete); selected = [] }
                }
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { EditButton() }
                    ToolbarItem(placement: .topBarTrailing) { Button("Done") { dismiss() } }
                    if !selected.isEmpty {
                        ToolbarItemGroup(placement: .bottomBar) {
                            Menu("Page colour", systemImage: "paintpalette") {
                                ForEach(IosPaperKt.paperPresets(), id: \.id) { preset in
                                    Button("Paper \(preset.id)") { colour(preset.id == "white" ? "" : preset.id, note) }
                                }
                            }
                            Spacer()
                            // A notebook always keeps one page.
                            Button("Delete", systemImage: "trash", role: .destructive) { confirming = true }
                                .disabled(selected.count >= note.pages.count)
                        }
                    }
                }
            }
        }
    }

    private func colour(_ colour: String, _ note: Notebook) {
        for page in note.pages where selected.contains(page.id) {
            library.core.setPaper(noteId: noteId, pageId: page.id, template: page.template_, paperColor: colour, allPages: false)
        }
    }

    private func delete(_ pageId: String) {
        library.core.deletePage(noteId: noteId, pageId: pageId)
        index = min(index, Int(library.core.notebook(id: noteId)?.pages.count ?? 1) - 1)
    }
}

/// A notebook as a PDF, or its first page as a PNG, in the temporary folder, ready to share.
/// A PDF of every page, or a picture of the page at [page].
func exportNotebook(_ library: IosLibrary, _ id: String, format: String, page: Int = 0) -> [URL] {
    guard let note = library.notebook(id: id) else { return [] }
    let name = note.title.components(separatedBy: CharacterSet(charactersIn: "/:\\")).joined(separator: "-")
    let folder = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("export-\(UUID().uuidString)")
    do {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        if format == "png" {
            let at = min(max(page, 0), note.pages.count - 1)
            let url = folder.appendingPathComponent(at == 0 ? "\(name).png" : "\(name) \(at + 1).png")
            try pageImage(library, note, note.pages[at], width: 800, scale: 2).pngData()?.write(to: url)
            return [url]
        }
        let url = folder.appendingPathComponent("\(name).pdf")
        let aspect = note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625
        let bounds = CGRect(x: 0, y: 0, width: 600, height: 600 / aspect)
        try UIGraphicsPDFRenderer(bounds: bounds).writePDF(to: url) { pdf in
            for page in note.pages {
                autoreleasepool {
                    pdf.beginPage()
                    pageImage(library, note, page, width: 600, scale: 3).draw(in: bounds)
                }
            }
        }
        return [url]
    } catch {
        return []
    }
}
