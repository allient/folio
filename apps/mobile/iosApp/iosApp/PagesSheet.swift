import SwiftUI
import PhotosUI
import Shared

/// The notebook's pages as a grid or a list, their outline and the tags: open a page, reorder, colour, duplicate, delete
/// one or several, and add pages from pictures or a PDF.
struct PagesSheet: View {
    private enum Tab: String { case pages, outline, tags }

    @ObservedObject var library: LibraryModel
    let noteId: String
    @Binding var index: Int
    @Environment(\.dismiss) private var dismiss
    @AppStorage("page-manager-grid") private var grid = true
    @State private var tab = Tab.pages
    @State private var editing = EditMode.inactive
    @State private var selected: Set<String> = []
    @State private var confirming = false
    @State private var query = ""
    @State private var tag = ""
    @State private var outlining: String?
    @State private var outline = ""
    @State private var colouring: Colouring?
    @State private var pictures: [PhotosPickerItem] = []
    @State private var choosingPictures = false
    @State private var choosingPdf = false
    @State private var working = false
    @State private var failed = false

    private struct Colouring: Identifiable { let id = UUID(); let pages: [String]; let colour: String }

    private var core: IosLibrary { library.core }
    private var selecting: Bool { editing.isEditing }

    var body: some View {
        NavigationStack {
            if let note = core.notebook(id: noteId) {
                VStack(spacing: 0) {
                    Picker("View", selection: $tab) {
                        Text("Pages").tag(Tab.pages)
                        Text("Outline").tag(Tab.outline)
                        Text("Tags").tag(Tab.tags)
                    }
                    .pickerStyle(.segmented)
                    .padding([.horizontal, .bottom])
                    .disabled(selecting)
                    switch tab {
                    case .pages: pages(note)
                    case .outline: outlineList(note)
                    case .tags: tagList(note)
                    }
                }
                // On every tab, or the tabs would jump under the finger; searching shows the pages found.
                .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Find in notebook")
                .onChange(of: query) { if !query.isEmpty { tab = .pages } }
                .background(Color(.systemGroupedBackground))
                .overlay { if working { ProgressView().controlSize(.large).padding(32).background(.regularMaterial, in: .rect(cornerRadius: 16)) } }
                .disabled(working)
                .navigationTitle(selecting ? Text("\(selected.count) selected") : Text("Pages"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { bar(note) }
                .environment(\.editMode, $editing)
                .alert("Page outline", isPresented: Binding(get: { outlining != nil }, set: { if !$0 { outlining = nil } })) {
                    TextField("Page outline", text: $outline)
                    Button("Cancel", role: .cancel) {}
                    Button("Save") { if let outlining { core.setOutline(noteId: noteId, pageId: outlining, outline: outline) } }
                }
                .alert("Delete the selected pages?", isPresented: $confirming) {
                    Button("Cancel", role: .cancel) {}
                    Button("Delete", role: .destructive) { delete(Array(selected)); stopSelecting() }
                }
                .alert("Could not add those pages", isPresented: $failed) { Button("OK") {} }
                .sheet(item: $colouring) { chosen in
                    PaperColourSheet(colour: chosen.colour) { core.colourPages(noteId: noteId, pageIds: chosen.pages, paperColor: $0) }
                }
                .photosPicker(isPresented: $choosingPictures, selection: $pictures, maxSelectionCount: 50, matching: .images)
                .onChange(of: pictures) { _, items in
                    guard !items.isEmpty else { return }
                    pictures = []
                    addPictures(items)
                }
                .fileImporter(isPresented: $choosingPdf, allowedContentTypes: [.pdf]) { result in
                    if case .success(let url) = result { addPdf(url) }
                }
            }
        }
    }

    @ToolbarContentBuilder
    private func bar(_ note: Notebook) -> some ToolbarContent {
        if selecting {
            ToolbarItem(placement: .topBarLeading) {
                Button(selected.count == note.pages.count ? "Clear" : "Select all") {
                    selected = selected.count == note.pages.count ? [] : Set(note.pages.map(\.id))
                }
            }
            ToolbarItem(placement: .topBarTrailing) { Button("Done") { stopSelecting() } }
            ToolbarItemGroup(placement: .bottomBar) {
                Button("Page colour", systemImage: "paintpalette") { colour(note.pages.filter { selected.contains($0.id) }) }
                    .disabled(selected.isEmpty)
                Spacer()
                // A notebook always keeps one page.
                Button("Delete", systemImage: "trash", role: .destructive) { confirming = true }
                    .disabled(selected.isEmpty || selected.count >= note.pages.count)
            }
        } else {
            ToolbarItemGroup(placement: .topBarLeading) {
                if tab == .pages {
                    if note.pages.count > 1 { Button("Select") { editing = .active } }
                    Button(grid ? "List" : "Grid", systemImage: grid ? "list.bullet" : "square.grid.2x2") { grid.toggle() }
                }
            }
            ToolbarItemGroup(placement: .topBarTrailing) {
                Menu("Add page", systemImage: "plus") {
                    Button("Blank page", systemImage: "doc") { core.addPage(noteId: noteId); index = note.pages.count }
                    Button("From images", systemImage: "photo.on.rectangle") { choosingPictures = true }
                    Button("From files (PDF)", systemImage: "doc.richtext") { choosingPdf = true }
                }
                Button("Done") { dismiss() }
            }
        }
    }

    // MARK: Pages

    @ViewBuilder
    private func pages(_ note: Notebook) -> some View {
        let found = Set(core.findPages(noteId: noteId, query: query))
        let shown = Array(note.pages.enumerated()).filter { found.contains($0.element.id) }
        Group {
            if grid {
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 130), spacing: 16)], spacing: 20) {
                        ForEach(shown, id: \.element.id) { number, page in card(note, page, number) }
                    }
                    .padding()
                }
            } else {
                List {
                    ForEach(shown, id: \.element.id) { number, page in row(note, page, number) }
                        .onMove { from, to in
                            guard query.isEmpty, let source = from.first else { return }
                            move(note, note.pages[source].id, to > source ? to - 1 : to)
                        }
                }
            }
        }
        .overlay { if shown.isEmpty { ContentUnavailableView.search(text: query) } }
    }

    private func card(_ note: Notebook, _ page: NotebookPage, _ number: Int) -> some View {
        let chosen = selecting ? selected.contains(page.id) : number == index
        return Button { tap(page, number) } label: {
            VStack(spacing: 6) {
                PageThumbnail(library: core, note: note, page: page, width: 180)
                    .clipShape(.rect(cornerRadius: 6))
                    .overlay(RoundedRectangle(cornerRadius: 6).stroke(chosen ? Color.sage : Color(.separator), lineWidth: chosen ? 3 : 1))
                    .overlay(alignment: .topTrailing) { if selecting { check(page).padding(6) } }
                Text("Page \(number + 1)").font(.footnote).fontWeight(number == index ? .semibold : .regular)
                    .foregroundStyle(number == index ? Color.sage : .primary)
                if !page.outline.isEmpty { Text(page.outline).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
            }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(chosen ? .isSelected : [])
        .contextMenu { actions(note, page, number) }
        .draggable(page.id)
        // A page let go on another takes its place.
        .dropDestination(for: String.self) { ids, _ in
            guard query.isEmpty, let id = ids.first, id != page.id, note.pages.contains(where: { $0.id == id }) else { return false }
            withAnimation { move(note, id, number) }
            return true
        }
    }

    private func row(_ note: Notebook, _ page: NotebookPage, _ number: Int) -> some View {
        Button { tap(page, number) } label: {
            HStack(spacing: 16) {
                if selecting { check(page) }
                PageThumbnail(library: core, note: note, page: page, width: 72).frame(width: 72).border(Color(.separator))
                VStack(alignment: .leading) {
                    Text("Page \(number + 1)").foregroundStyle(.primary)
                    if !page.outline.isEmpty { Text(page.outline).font(.footnote).foregroundStyle(.secondary) }
                }
                Spacer()
                if number == index && !selecting { Image(systemName: "checkmark") }
            }
            .contentShape(.rect)
        }
        .swipeActions {
            if note.pages.count > 1 { Button("Delete", role: .destructive) { delete([page.id]) } }
            Button("Duplicate") { core.duplicatePage(noteId: noteId, pageId: page.id) }
        }
        .contextMenu { actions(note, page, number) }
    }

    private func check(_ page: NotebookPage) -> some View {
        let on = selected.contains(page.id)
        return Image(systemName: on ? "checkmark.circle.fill" : "circle").font(.title2)
            .foregroundStyle(on ? Color.white : Color.gray, Color.paperSage)
            .background(Circle().fill(on ? Color.clear : Color.white))
    }

    @ViewBuilder
    private func actions(_ note: Notebook, _ page: NotebookPage, _ number: Int) -> some View {
        if !selecting {
            Button("Select", systemImage: "checkmark.circle") { editing = .active; selected = [page.id] }
            Button("Page outline", systemImage: "text.badge.plus") { outline = page.outline; outlining = page.id }
            Button("Page colour", systemImage: "paintpalette") { colour([page]) }
            Button("Insert page before", systemImage: "arrow.up.doc") { core.insertPage(noteId: noteId, pageId: page.id, after: false); index = number }
            Button("Insert page after", systemImage: "arrow.down.doc") { core.insertPage(noteId: noteId, pageId: page.id, after: true); index = number + 1 }
            Button("Duplicate", systemImage: "plus.square.on.square") { core.duplicatePage(noteId: noteId, pageId: page.id) }
            if number > 0 { Button("Move earlier", systemImage: "arrow.left") { move(note, page.id, number - 1) } }
            if number < note.pages.count - 1 { Button("Move later", systemImage: "arrow.right") { move(note, page.id, number + 1) } }
            if note.pages.count > 1 { Button("Delete", systemImage: "trash", role: .destructive) { delete([page.id]) } }
        }
    }

    // MARK: Outline and tags

    @ViewBuilder
    private func outlineList(_ note: Notebook) -> some View {
        let outlined = Array(note.pages.enumerated()).filter { !$0.element.outline.isEmpty }
        List(outlined, id: \.element.id) { number, page in
            Button { index = number; dismiss() } label: {
                VStack(alignment: .leading) {
                    Text(page.outline).foregroundStyle(.primary)
                    Text("Page \(number + 1)").font(.footnote).foregroundStyle(.secondary)
                }
            }
        }
        .overlay { if outlined.isEmpty { ContentUnavailableView("Add an outline from a page’s menu.", systemImage: "list.bullet.indent") } }
    }

    private func tagList(_ note: Notebook) -> some View {
        List {
            Section("Notebook tags") {
                ForEach(note.tags, id: \.self) { name in
                    Label(name, systemImage: "tag")
                        .swipeActions { Button("Delete", role: .destructive) { core.removeTag(noteId: noteId, tag: name) } }
                }
                TextField("Add tag", text: $tag)
                    .onSubmit { core.addTag(noteId: noteId, tag: tag); tag = "" }
            }
            let inked = core.inkTags(noteId: noteId)
            if !inked.isEmpty {
                Section("Tags on handwriting") {
                    ForEach(inked, id: \.self) { name in
                        Button { query = name; tab = .pages } label: { Label(name, systemImage: "number") }
                    }
                }
            }
        }
    }

    // MARK: Changes

    private func tap(_ page: NotebookPage, _ number: Int) {
        guard selecting else { index = number; dismiss(); return }
        if selected.remove(page.id) == nil { selected.insert(page.id) }
    }

    private func stopSelecting() { editing = .inactive; selected = [] }

    private func colour(_ pages: [NotebookPage]) {
        let colours = Set(pages.map(\.paperColor))
        colouring = Colouring(pages: pages.map(\.id), colour: colours.count == 1 ? colours.first! : "none")
    }

    /// The open page stays open wherever the change leaves it.
    private func keepingOpen(_ note: Notebook, _ change: () -> Void) {
        let open = note.pages.indices.contains(index) ? note.pages[index].id : nil
        change()
        let pages = core.notebook(id: noteId)?.pages ?? []
        index = pages.firstIndex { $0.id == open } ?? max(min(index, pages.count - 1), 0)
    }

    private func move(_ note: Notebook, _ pageId: String, _ to: Int) {
        keepingOpen(note) { core.movePage(noteId: noteId, pageId: pageId, to: Int32(to)) }
    }

    private func delete(_ pageIds: [String]) {
        guard let note = core.notebook(id: noteId) else { return }
        keepingOpen(note) { core.deletePages(noteId: noteId, pageIds: pageIds) }
    }

    private func added(_ first: String?) {
        working = false
        guard let first, let at = core.notebook(id: noteId)?.pages.firstIndex(where: { $0.id == first }) else { failed = true; return }
        index = at
        dismiss()
    }

    private func addPictures(_ items: [PhotosPickerItem]) {
        working = true
        Task { @MainActor in
            var files: [URL] = []
            for item in items { if let file = await temporaryPhoto(item) { files.append(URL(fileURLWithPath: file.path)) } }
            let first = NotebookImport.picturePages(core, files: files, noteId: noteId)
            files.forEach { try? FileManager.default.removeItem(at: $0) }
            added(first)
        }
    }

    private func addPdf(_ url: URL) {
        working = true
        Task { @MainActor in
            await Task.yield()
            let reachable = url.startAccessingSecurityScopedResource()
            defer { if reachable { url.stopAccessingSecurityScopedResource() } }
            added(NotebookImport.pdfPages(core, url: url, noteId: noteId))
        }
    }
}

/// A page's picture, drawn once it is on screen and kept while the notebook does not change.
private struct PageThumbnail: View {
    let library: IosLibrary
    let note: Notebook
    let page: NotebookPage
    let width: CGFloat
    @State private var image: UIImage?

    var body: some View {
        Color(.secondarySystemGroupedBackground)
            .aspectRatio(note.pageAspect > 0 ? CGFloat(note.pageAspect) : 0.625, contentMode: .fit)
            .overlay { if let image { Image(uiImage: image).resizable() } }
            .task(id: "\(page.id) \(note.updatedAt) \(width)") {
                // Lets a fast scroll pass without drawing the pages it skips.
                try? await Task.sleep(for: .milliseconds(image == nil ? 60 : 200))
                guard !Task.isCancelled else { return }
                image = pageImage(library, note, page, width: width, scale: 2)
            }
    }
}

/// The paper presets and a colour of one's own for the chosen pages.
private struct PaperColourSheet: View {
    @State var colour: String
    let apply: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                ForEach(IosPaperKt.paperPresets(), id: \.id) { preset in
                    let stored = preset.id == "white" ? "" : preset.id
                    Button { apply(stored); dismiss() } label: {
                        HStack(spacing: 14) {
                            Circle().fill(Color(argb: preset.argb)).stroke(Color(.separator)).frame(width: 28, height: 28)
                            paperName(preset.id).foregroundStyle(Color.primary)
                            Spacer()
                            if colour == stored { Image(systemName: "checkmark") }
                        }
                    }
                }
                ColorPicker("Custom colour", selection: Binding(get: { PaperSheet.color(of: colour) }, set: {
                    colour = PaperSheet.stored($0)
                    apply(colour)
                }), supportsOpacity: false)
            }
            .navigationTitle("Page colour")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Done") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Color(.systemGroupedBackground))
    }
}
