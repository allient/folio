import SwiftUI
import PhotosUI
import Shared

/// A notebook's pages on PencilKit, with the system tool picker. Ink only for now.
struct NotebookScreen: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @State private var index = 0
    @State private var choosingPaper = false
    @State private var showingPages = false
    @State private var arranging = false
    @State private var photo: PhotosPickerItem?
    @State private var typing = false
    @State private var draft = ""
    @State private var editedText: String?

    var body: some View {
        if let note = library.core.notebook(id: noteId) {
            let page = note.pages[min(index, note.pages.count - 1)]
            let aspect = note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625
            // Arranging replaces the canvas's touches and its tool picker with the object frames.
            PageCanvas(library: library, noteId: noteId, pageId: page.id, dark: IosPaperKt.paperIsDark(paperColor: page.paperColor))
                .allowsHitTesting(!arranging)
                .id(page.id + page.paperColor)
                .background(PageObjectsLayer(page: page).id(library.revision))
                .background(PaperBackground(template: page.template_, paperColor: page.paperColor))
                .overlay {
                    if arranging {
                        ArrangeLayer(library: library.core, noteId: noteId, page: page) { text in
                            editedText = text.id; draft = text.text; typing = true
                        }
                    }
                }
                .aspectRatio(aspect, contentMode: .fit)
                .shadow(color: .black.opacity(0.15), radius: 6)
                .padding()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color(.secondarySystemBackground))
                .navigationTitle(note.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        Button("Previous page", systemImage: "chevron.left") { index -= 1 }.disabled(index == 0)
                        Text("\(index + 1) of \(note.pages.count)").monospacedDigit()
                        Button("Next page", systemImage: "chevron.right") { index += 1 }.disabled(index >= note.pages.count - 1)
                        Button("Add page", systemImage: "plus") { library.core.addPage(noteId: noteId); index = note.pages.count }
                        Button("Add text", systemImage: "textformat") { editedText = nil; draft = ""; typing = true }
                        PhotosPicker(selection: $photo, matching: .images) { Label("Add picture", systemImage: "photo") }
                        Toggle("Arrange", systemImage: "hand.draw", isOn: $arranging)
                        Button("Paper", systemImage: "doc.text") { choosingPaper = true }
                        Button("Pages", systemImage: "square.grid.2x2") { showingPages = true }
                    }
                }
                .alert(editedText == nil ? "New text" : "Edit text", isPresented: $typing) {
                    TextField("Text", text: $draft, axis: .vertical)
                    Button("Cancel", role: .cancel) {}
                    Button("Save") {
                        if let id = editedText { library.core.setText(noteId: noteId, pageId: page.id, id: id, text: draft) }
                        else { library.core.addText(noteId: noteId, pageId: page.id, text: draft); arranging = true }
                    }
                }
                .onChange(of: photo) { _, item in
                    guard let item else { return }
                    let pageId = page.id
                    Task { @MainActor in
                        if let file = await temporaryPhoto(item) {
                            _ = library.core.addImage(noteId: noteId, pageId: pageId, source: file.path, imageAspect: file.aspect)
                            try? FileManager.default.removeItem(atPath: file.path)
                            arranging = true
                        }
                        photo = nil
                    }
                }
                .sheet(isPresented: $showingPages) { PagesSheet(library: library, noteId: noteId, index: $index) }
                .sheet(isPresented: $choosingPaper) {
                    PaperSheet(template: page.template_, paperColor: page.paperColor) { template, color in
                        library.core.setPaper(noteId: noteId, pageId: page.id, template: template, paperColor: color)
                    }
                }
        }
    }
}

private struct PageCanvas: UIViewRepresentable {
    let library: LibraryModel
    let noteId: String
    let pageId: String
    let dark: Bool

    final class Coordinator: NSObject, InkSurfaceListener {
        let surface = PencilInkSurface()
        var save: ([NativeStroke]) -> Void = { _ in }
        func strokesChanged(strokes: [NativeStroke]) { save(strokes) }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Self.Context) -> UIView {
        let coordinator = context.coordinator
        coordinator.save = { library.core.saveStrokes(noteId: noteId, pageId: pageId, strokes: $0) }
        coordinator.surface.listener = coordinator
        // On dark paper PencilKit shows dark ink as light; the stored colour stays.
        coordinator.surface.canvas.overrideUserInterfaceStyle = dark ? .dark : .light
        coordinator.surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
        coordinator.surface.showToolPicker()
        return coordinator.surface.canvas
    }

    func updateUIView(_ uiView: UIView, context: Self.Context) {}

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) { coordinator.surface.close() }
}
