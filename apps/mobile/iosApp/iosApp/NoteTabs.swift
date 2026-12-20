import SwiftUI
import Shared

/// Recently opened notebooks and canvases as tabs. A tab keeps its place when picked, new ones go to the end,
/// and closing one never deletes the note.
struct NoteTabs: View {
    static let limit = 12

    @ObservedObject var library: LibraryModel
    let current: String
    let open: (String) -> Void
    @AppStorage("note-tabs-shown") private var shown = true
    @AppStorage("note-tab-order") private var stored = ""

    var body: some View {
        if shown {
            // Notebooks, canvases and books share the strip, as on Android.
            let books = library.core.books.documents.filter { $0.deletedAt == 0 }.map { ($0.id, $0.title) }
            let notes = Dictionary(library.core.allNotes().map { ($0.id, $0.title) } + books, uniquingKeysWith: { first, _ in first })
            let tabs = stored.split(separator: ",").map(String.init).filter { notes[$0] != nil }
            ScrollViewReader { strip in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(tabs, id: \.self) { id in
                            HStack(spacing: 4) {
                                Button(notes[id] ?? "") { if id != current { open(id) } }
                                    .lineLimit(1).frame(maxWidth: 180).foregroundStyle(.primary)
                                if id != current {
                                    Button("Close tab", systemImage: "xmark") { close([id], tabs) }
                                        .labelStyle(.iconOnly).font(.caption).foregroundStyle(.secondary)
                                }
                            }
                            .padding(.horizontal, 12).frame(minHeight: 36)
                            .background(id == current ? Color.accentColor.opacity(0.18) : Color(.tertiarySystemFill), in: Capsule())
                            .contextMenu {
                                Button("Close other tabs") { close(tabs.filter { $0 != current }, tabs) }
                                Button("Hide tab bar") { shown = false }
                            }
                            .id(id)
                        }
                    }
                    .padding(.horizontal, 12).padding(.vertical, 6)
                }
                .onAppear { add(tabs); strip.scrollTo(current) }
                .onChange(of: current) { _, id in add(tabs); strip.scrollTo(id) }
            }
            .background(.bar)
        }
    }

    private func add(_ tabs: [String]) {
        guard !tabs.contains(current) else { return }
        stored = (tabs + [current]).suffix(Self.limit).joined(separator: ",")
    }

    private func close(_ ids: [String], _ tabs: [String]) {
        stored = tabs.filter { !ids.contains($0) }.joined(separator: ",")
    }
}
