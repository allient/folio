import SwiftUI
import Shared

/// What changes when the canvas must be rebuilt for a page's layers.
func layerKey(_ page: NotebookPage) -> String {
    page.layers.map { "\($0.id)\($0.visible)\($0.locked)" }.joined()
}

/// The page's layers, the top one first: choose where to write, show, lock, rename, reorder and delete.
struct LayersSheet: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    let pageId: String
    @Environment(\.dismiss) private var dismiss
    @State private var renaming: InkLayer?
    @State private var deleting: InkLayer?
    @State private var name = ""

    var body: some View {
        NavigationStack {
            if let page = library.core.notebook(id: noteId)?.pages.first(where: { $0.id == pageId }) {
                let layers = Array(page.layers.reversed())
                let active = library.core.activeLayerId(pageId: pageId, page: page)
                List {
                    ForEach(layers, id: \.id) { layer in row(layer, active: active) }
                        .onMove { from, to in
                            guard let source = from.first else { return }
                            let target = to > source ? to - 1 : to
                            library.core.moveLayer(noteId: noteId, pageId: pageId, layerId: layers[source].id, to: Int32(layers.count - 1 - target))
                        }
                }
                .navigationTitle("Layers")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { EditButton() }
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        Button("Add layer", systemImage: "plus") { library.core.addLayer(noteId: noteId, pageId: pageId) }
                            .disabled(layers.count >= 10)
                        Button("Done") { dismiss() }
                    }
                }
                .alert("Layer name", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
                    TextField("Layer name", text: $name)
                    Button("Cancel", role: .cancel) {}
                    Button("Save") { if let renaming { set(renaming, name: name) } }
                }
                .confirmationDialog("Delete this layer and everything on it?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
                    Button("Delete", role: .destructive) { if let deleting { library.core.deleteLayer(noteId: noteId, pageId: pageId, layerId: deleting.id) } }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Color(.systemGroupedBackground))
    }

    private func row(_ layer: InkLayer, active: String) -> some View {
        HStack(spacing: 16) {
            Button {
                library.core.chooseLayer(pageId: pageId, layerId: layer.id)
                library.objectWillChange.send()
            } label: {
                HStack {
                    Image(systemName: layer.id == active ? "checkmark.circle.fill" : "circle")
                    Text(layer.name).foregroundStyle(.primary)
                    Spacer()
                }
            }
            .disabled(!layer.visible || layer.locked)
            Button(layer.visible ? "Hide" : "Show", systemImage: layer.visible ? "eye" : "eye.slash") { set(layer, visible: !layer.visible) }
                .labelStyle(.iconOnly)
            Button(layer.locked ? "Unlock" : "Lock", systemImage: layer.locked ? "lock.fill" : "lock.open") { set(layer, locked: !layer.locked) }
                .labelStyle(.iconOnly)
        }
        .buttonStyle(.borderless)
        .swipeActions {
            Button("Delete", role: .destructive) { deleting = layer }
            Button("Rename") { name = layer.name; renaming = layer }
        }
    }

    private func set(_ layer: InkLayer, name: String? = nil, visible: Bool? = nil, locked: Bool? = nil) {
        library.core.setLayer(noteId: noteId, pageId: pageId, layerId: layer.id, name: name ?? layer.name,
                              visible: visible ?? layer.visible, locked: locked ?? layer.locked)
    }
}
