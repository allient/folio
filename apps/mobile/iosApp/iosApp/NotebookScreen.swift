import SwiftUI
import Shared

/// A notebook's pages on PencilKit, with the system tool picker. Ink only for now.
struct NotebookScreen: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @State private var index = 0

    var body: some View {
        if let note = library.core.notebook(id: noteId) {
            let page = note.pages[min(index, note.pages.count - 1)]
            PageCanvas(library: library, noteId: noteId, pageId: page.id)
                .id(page.id)
                .aspectRatio(0.625, contentMode: .fit)
                .background(.white)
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
                    }
                }
        }
    }
}

private struct PageCanvas: UIViewRepresentable {
    let library: LibraryModel
    let noteId: String
    let pageId: String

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
        coordinator.surface.show(strokes: library.core.strokes(noteId: noteId, pageId: pageId))
        coordinator.surface.showToolPicker()
        return coordinator.surface.canvas
    }

    func updateUIView(_ uiView: UIView, context: Self.Context) {}

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) { coordinator.surface.close() }
}
