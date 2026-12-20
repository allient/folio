import SwiftUI
import Shared

/// Turns handwriting into text: on request, or each time the pen rests while Beautify is on.
final class Beautify: ObservableObject {
    @Published private(set) var on = false
    /// Grows when ink was taken off or put back, so that the canvas reads it again.
    @Published private(set) var version = 0
    @Published private(set) var replaced = false
    private var kept: Set<String> = []
    private var pause: DispatchWorkItem?

    func toggle(_ library: IosLibrary, noteId: String, pageId: String) {
        on.toggle()
        pause?.cancel()
        kept = on ? Set(library.writingIds(noteId: noteId, pageId: pageId)) : []
        if on { pageKept = pageId }
    }
    private var pageKept = ""

    func wrote(_ library: IosLibrary, noteId: String, pageId: String, aspect: CGFloat) {
        guard on else { return }
        pause?.cancel()
        // Writing that was already on a page just turned to stays as ink; only its newest stroke counts.
        if pageKept != pageId {
            pageKept = pageId
            kept = Set(library.writingIds(noteId: noteId, pageId: pageId).dropLast())
        }
        let work = DispatchWorkItem { [weak self] in
            guard let self else { return }
            let ids = library.writingIds(noteId: noteId, pageId: pageId).filter { !self.kept.contains($0) }
            guard !ids.isEmpty else { return }
            Handwriting.read(library.strokesWithIds(noteId: noteId, pageId: pageId, ids: ids), aspect: aspect) { text, _ in
                // More ink since: the next pause reads it all.
                guard self.on, ids == library.writingIds(noteId: noteId, pageId: pageId).filter({ !self.kept.contains($0) }) else { return }
                if text.isEmpty { return }
                if UserDefaults.standard.bool(forKey: "beautify-ink") {
                    self.letters(library, noteId: noteId, pageId: pageId, ids: ids, text: text, aspect: aspect)
                    return
                }
                self.replace(library, noteId: noteId, pageId: pageId, ids: ids, text: text, font: UserDefaults.standard.string(forKey: "beautify-font") ?? "Caveat")
            }
        }
        pause = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2, execute: work)
    }

    func replace(_ library: IosLibrary, noteId: String, pageId: String, ids: [String], text: String, font: String = "") {
        let id = library.replaceWriting(noteId: noteId, pageId: pageId, ids: ids, text: text,
                                        fixedSize: UserDefaults.standard.float(forKey: "beautify-size"))
        guard !id.isEmpty else { return }
        if !font.isEmpty { library.setTextFont(noteId: noteId, pageId: pageId, id: id, font: font, source: TextFace.source(font)) }
        replaced = true
        version += 1
    }

    /// The words as letters of ink, about where and as big as the writing was.
    private func letters(_ library: IosLibrary, noteId: String, pageId: String, ids: [String], text: String, aspect: CGFloat) {
        let points = library.strokesWithIds(noteId: noteId, pageId: pageId, ids: ids).flatMap { $0.points }
        guard let left = points.map(\.x).min(), let top = points.map(\.y).min(), let bottom = points.map(\.y).max() else { return }
        let chosen = CGFloat(UserDefaults.standard.float(forKey: "beautify-size"))
        let lines = CGFloat(text.components(separatedBy: "\n").count)
        let size = chosen > 0 ? chosen : min(max(CGFloat(bottom - top) * 600 / aspect / lines / 1.25, 12), 96)
        let outlines = LetterOutlines.of(text, font: UserDefaults.standard.string(forKey: "beautify-font") ?? "Caveat",
                                         size: size, x: CGFloat(left), y: CGFloat(top), aspect: aspect)
        let letters = outlines.map { letter in letter.map { contour in contour.map { InkPoint(x: Float($0.x), y: Float($0.y), pressure: 1, elapsedMillis: 0) } } }
        guard library.replaceWithLetters(noteId: noteId, pageId: pageId, ids: ids, letters: letters) else { return }
        replaced = true
        version += 1
    }

    func undo(_ library: IosLibrary) {
        kept.formUnion(library.undoReplace())
        replaced = false
        version += 1
    }

    func dismiss() { replaced = false }
}

struct BeautifyToggle: View {
    @ObservedObject var beautify: Beautify
    let library: IosLibrary
    let noteId: String
    let pageId: String

    var body: some View {
        Button(beautify.on ? "Stop beautifying" : "Beautify while writing", systemImage: "character.cursor.ibeam") {
            beautify.toggle(library, noteId: noteId, pageId: pageId)
        }
    }
}

/// Undo for the last replaced writing, and Stop for a recording playing over the page.
struct ReplaceBar: View {
    @ObservedObject var beautify: Beautify
    let library: IosLibrary
    @ObservedObject var recorder: NoteRecorder

    var body: some View {
        HStack(spacing: 12) {
            if beautify.replaced {
                Button("Undo replace", systemImage: "arrow.uturn.backward") { beautify.undo(library) }
                Button("Keep", systemImage: "checkmark") { beautify.dismiss() }
            }
            if recorder.playing != nil { Button("Stop playback", systemImage: "stop.fill") { recorder.stopPlaying() } }
        }
        .buttonStyle(.borderedProminent)
        .padding(12)
    }
}

/// While a recording plays, the ink written later than the current moment is faded out.
struct PlaybackVeil: View {
    let library: IosLibrary
    let noteId: String
    let page: NotebookPage
    @ObservedObject var recorder: NoteRecorder

    var body: some View {
        if let playing = recorder.playing {
            TimelineView(.periodic(from: .now, by: 0.25)) { _ in
                let later = library.unwritten(noteId: noteId, pageId: page.id, recordingId: playing, millis: recorder.position)
                Canvas { context, size in
                    let paper: Color = IosPaperKt.paperIsDark(paperColor: page.paperColor) ? Color(white: 0.15) : .white
                    for stroke in later {
                        var path = Path()
                        path.addLines(stroke.points.map { CGPoint(x: CGFloat($0.x) * size.width, y: CGFloat($0.y) * size.height) })
                        let width = CGFloat(stroke.width) * size.width / 600 + 3
                        context.stroke(path, with: .color(paper.opacity(0.85)), style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
                    }
                }
            }
            .allowsHitTesting(false)
        }
    }
}

/// The face, size and languages Beautify writes with.
struct BeautifyOptions: View {
    @AppStorage("beautify-font") private var font = "Caveat"
    @AppStorage("beautify-size") private var size = 0.0
    @AppStorage("beautify-ink") private var ink = false
    @AppStorage("handwriting-language") private var language = ""
    @AppStorage("second-language") private var second = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Picker("Font", selection: $font) {
                    ForEach(TextFace.system + TextFace.hand + TextFace.own, id: \.self) { Text($0).tag($0) }
                }
                Picker("Text size", selection: $size) {
                    Text("Automatic").tag(0.0)
                    ForEach([14.0, 18, 24, 32, 44], id: \.self) { Text("\(Int($0))").tag($0) }
                }
                Toggle("Keep letters as ink", isOn: $ink)
                LanguagePicker(title: "Language", none: "Automatic", selection: $language)
                LanguagePicker(title: "Second language", none: "None", selection: $second)
            }
            .navigationTitle("Beautify options")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
    }
}
