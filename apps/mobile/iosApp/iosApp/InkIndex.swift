import SwiftUI
import Shared

/// Handwriting search: what Vision reads on each page, on this device only. The text is a cache that can be rebuilt,
/// so it lives in Caches and is never backed up.
final class InkIndex: NSObject, IosInkIndex {
    private struct Page: Codable { let signature: Int; let text: String }

    private let library: LibraryModel
    private var pages: [String: [String: Page]]
    private var listener: () -> Void = {}
    private var reading = false
    private var enabled = false
    private let file = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("ink-index.json")

    init(library: LibraryModel) {
        self.library = library
        pages = (try? JSONDecoder().decode([String: [String: Page]].self, from: Data(contentsOf: file))) ?? [:]
    }

    func text(noteId: String) -> String { pages[noteId]?.values.map(\.text).joined(separator: "\n") ?? "" }
    func observe(listener: @escaping () -> Void) { self.listener = listener }

    func update(enabled: Bool) {
        self.enabled = enabled
        if !enabled {
            if !pages.isEmpty { pages = [:]; try? FileManager.default.removeItem(at: file); listener() }
        } else if !reading {
            next()
        }
    }

    /// Reads one changed page, then the following one.
    private func next() {
        reading = false
        guard enabled else { return }
        for note in library.core.allNotes() {
            for page in note.pages {
                let strokes = library.core.visibleStrokes(noteId: note.id, pageId: page.id)
                // Changes when a stroke is added, erased or moved; stable between launches.
                let signature = strokes.reduce(strokes.count) { total, stroke in
                    total &* 31 &+ stroke.points.count &+ Int((stroke.points.first?.x ?? 0) * 100_000) &+ Int((stroke.points.last?.y ?? 0) * 100_000)
                }
                guard pages[note.id]?[page.id]?.signature != signature, !(strokes.isEmpty && pages[note.id]?[page.id] == nil) else { continue }
                reading = true
                Handwriting.read(strokes, aspect: CGFloat(library.core.pageAspect(noteId: note.id))) { [weak self] text, problem in
                    guard let self, enabled else { self?.reading = false; return }
                    // A page that cannot be read is remembered too, so it is not tried over and over.
                    pages[note.id, default: [:]][page.id] = Page(signature: signature, text: problem == nil ? text : "")
                    try? JSONEncoder().encode(pages).write(to: file, options: .atomic)
                    listener()
                    DispatchQueue.main.async { self.next() }
                }
                return
            }
        }
    }
}
