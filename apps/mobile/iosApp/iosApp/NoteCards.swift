import QuickLook
import SwiftUI
import Shared

/// What Insert and More open on a sheet.
enum NoteSheet: Identifiable {
    case linkNote, pageFromNotebook, attachments
    case date(InkText?)
    /// The object to edit, or nil for a new one.
    case text(String?, code: Bool)

    var id: String {
        switch self {
        case .linkNote: "link-note"
        case .pageFromNotebook: "page-from-notebook"
        case .attachments: "attachments"
        case .text(let id, let code): "text-\(id ?? "")-\(code)"
        case .date(let card): "date-\(card?.id ?? "")"
        }
    }
}

/// Another notebook to link to or take a page from.
struct NotebookPicker: View {
    let title: LocalizedStringKey
    let notes: [Notebook]
    let pick: (Notebook) -> Void
    @State private var query = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List(notes.filter { query.isEmpty || $0.title.localizedCaseInsensitiveContains(query) }, id: \.id) { note in
                Button { pick(note); dismiss() } label: { Label(note.title, systemImage: note.infiniteCanvas ? "square.on.square.dashed" : "book.closed") }
                    .foregroundStyle(.primary)
            }
            .overlay { if notes.isEmpty { ContentUnavailableView("Create another notebook first", systemImage: "book.closed") } }
            .searchable(text: $query)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
    }
}

/// A date, a time or both, in one of Android's formats.
struct DateCardSheet: View {
    let card: InkText?
    let save: (_ text: String, _ target: String) -> Void
    @State private var moment = Date()
    @State private var format = Self.formats[0]
    @Environment(\.dismiss) private var dismiss

    static let formats = ["MMMM d, yyyy", "yyyy-MM-dd", "EEE, MMM d, yyyy", "MMM d, yyyy · h:mm a", "yyyy-MM-dd HH:mm", "h:mm a", "HH:mm"]

    private static func text(_ date: Date, _ format: String) -> String {
        let formatter = DateFormatter()
        formatter.locale = .autoupdatingCurrent
        formatter.dateFormat = format
        return formatter.string(from: date)
    }

    var body: some View {
        NavigationStack {
            Form {
                DatePicker("Date and time", selection: $moment)
                Picker("Format", selection: $format) {
                    ForEach(Self.formats, id: \.self) { Text(verbatim: Self.text(moment, $0)).tag($0) }
                }
                .pickerStyle(.inline)
            }
            .navigationTitle("Date and time")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { save(Self.text(moment, format), String(Int64(moment.timeIntervalSince1970 * 1000))); dismiss() }
                }
            }
        }
        .onAppear {
            guard let card, let millis = Double(card.target) else { return }
            moment = Date(timeIntervalSince1970: millis / 1000)
            format = Self.formats.first { Self.text(moment, $0) == card.text } ?? Self.formats[0]
        }
    }
}

/// The notebook's files, recordings aside: open or remove one.
struct AttachmentsSheet: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @State private var preview: URL?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let files = (library.core.notebook(id: noteId)?.attachments ?? []).filter { !$0.mimeType.hasPrefix("audio/") }
        NavigationStack {
            List {
                ForEach(files, id: \.id) { file in
                    Button { preview = attachmentCopy(file) } label: { Label(file.name, systemImage: "doc") }.foregroundStyle(.primary)
                        .swipeActions { Button("Delete", role: .destructive) { library.core.removeAttachment(noteId: noteId, id: file.id) } }
                }
            }
            .overlay { if files.isEmpty { ContentUnavailableView("No attachments yet", systemImage: "paperclip", description: Text("Add a file from Insert.")) } }
            .navigationTitle("Attachments")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .quickLookPreview($preview)
        }
    }
}

/// The attachment under its own name, for previews and sharing: it is kept under one of ours.
func attachmentCopy(_ file: NoteAttachment) -> URL? {
    let stored = URL(fileURLWithPath: file.path)
    let moved = URL(fileURLWithPath: NSHomeDirectory() + "/Documents/media/" + stored.lastPathComponent)
    guard let source = [stored, moved].first(where: { FileManager.default.fileExists(atPath: $0.path) }) else { return nil }
    let folder = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("attachment-\(file.id)")
    let copy = folder.appendingPathComponent(file.name.components(separatedBy: CharacterSet(charactersIn: "/:\\")).joined(separator: "-"))
    if FileManager.default.fileExists(atPath: copy.path) { return copy }
    do {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try FileManager.default.copyItem(at: source, to: copy)
        return copy
    } catch {
        return nil
    }
}
