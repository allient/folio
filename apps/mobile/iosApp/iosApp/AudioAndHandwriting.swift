import AVFoundation
import SwiftUI
import Vision
import Shared

/// Records and plays a notebook's audio. A recording is stored with the notebook when it stops.
final class NoteRecorder: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published private(set) var recording = false
    @Published private(set) var paused = false
    @Published private(set) var playing: String?
    @Published var problem: String?
    private var recorder: AVAudioRecorder?
    private var player: AVAudioPlayer?
    private var finish: ((URL) -> Void)?

    func start(started: @escaping () -> Void = {}, _ finish: @escaping (URL) -> Void) {
        AVAudioApplication.requestRecordPermission { granted in
            DispatchQueue.main.async {
                guard granted else { self.problem = String(localized: "Allow the microphone in Settings to record"); return }
                self.stopPlaying()
                let file = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(UUID().uuidString + ".m4a")
                do {
                    try AVAudioSession.sharedInstance().setCategory(.playAndRecord, options: .defaultToSpeaker)
                    try AVAudioSession.sharedInstance().setActive(true)
                    let recorder = try AVAudioRecorder(url: file, settings: [
                        AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44_100, AVNumberOfChannelsKey: 1,
                        AVEncoderBitRateKey: 96_000,
                    ])
                    guard recorder.record() else { self.problem = String(localized: "Could not start recording"); return }
                    self.recorder = recorder
                    self.finish = finish
                    self.recording = true
                    started()
                } catch { self.problem = String(localized: "Could not start recording") }
            }
        }
    }

    /// Pauses or goes on; whether it is paused now.
    func togglePause() -> Bool {
        guard let recorder, recording else { return false }
        if paused { paused = !recorder.record() } else { recorder.pause(); paused = true }
        return paused
    }

    func stop() {
        guard let recorder, recording else { return }
        paused = false
        recorder.stop()
        recording = false
        self.recorder = nil
        finish?(recorder.url)
        finish = nil
    }

    func toggle(_ id: String, path: String) {
        if playing == id { stopPlaying(); return }
        stopPlaying()
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback)
            let player = try AVAudioPlayer(contentsOf: URL(fileURLWithPath: path))
            player.delegate = self
            guard player.play() else { problem = String(localized: "Could not play that recording"); return }
            self.player = player
            playing = id
        } catch { problem = String(localized: "Could not play that recording") }
    }

    /// Where the playing recording is, in milliseconds.
    var position: Int64 { Int64((player?.currentTime ?? 0) * 1000) }

    func stopPlaying() { player?.stop(); player = nil; playing = nil }
    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) { playing = nil }
}

struct RecordingsSheet: View {
    @ObservedObject var library: LibraryModel
    let noteId: String
    @ObservedObject var recorder: NoteRecorder
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button("Start recording", systemImage: "record.circle") {
                        let core = library.core
                        let name = "Recording \(Date().formatted(date: .abbreviated, time: .shortened)).m4a"
                        recorder.start(started: { core.recordingStarted() }) { file in core.addRecording(noteId: noteId, source: file.path, name: name) }
                        dismiss()
                    }
                }
                ForEach(library.core.recordings(noteId: noteId), id: \.id) { item in
                    Button { recorder.toggle(item.id, path: item.path); if recorder.playing != nil && !item.inkTimes.isEmpty { dismiss() } } label: {
                        Label(item.name, systemImage: recorder.playing == item.id ? "stop.fill" : "play.fill")
                    }
                    .swipeActions {
                        Button("Delete", role: .destructive) { recorder.stopPlaying(); library.core.removeAttachment(noteId: noteId, id: item.id) }
                    }
                }
            }
            .navigationTitle("Recordings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
            .alert(recorder.problem ?? "", isPresented: Binding(get: { recorder.problem != nil }, set: { if !$0 { recorder.problem = nil } })) { Button("OK") {} }
        }
    }
}

struct ReadWriting: Identifiable {
    let id = UUID()
    let text: String
    var problem: String?
    /// The strokes that were read; empty for the whole page.
    var ids: [String] = []
}

/// The page's writing read on the device with Vision.
enum Handwriting {
    /// The languages Vision reads on this device.
    static let languages: [String] = (try? VNRecognizeTextRequest().supportedRecognitionLanguages()) ?? []
    static func name(_ language: String) -> String { Locale.current.localizedString(forIdentifier: language) ?? language }
    /// What the person chose, first language first; empty lets Vision decide.
    static var chosen: [String] {
        [UserDefaults.standard.string(forKey: "handwriting-language"), UserDefaults.standard.string(forKey: "second-language")]
            .compactMap { $0 }.filter { !$0.isEmpty }
    }

    static func read(_ strokes: [NativeStroke], aspect: CGFloat, done: @escaping (String, String?) -> Void) {
        let writing = strokes.filter { $0.brush != "Highlighter" }
        guard !writing.isEmpty else { done("", nil); return }
        // Only the written part, large and with a firm line: a few small words on a whole page are missed.
        let page = CGSize(width: 1200, height: 1200 / aspect)
        let lines = writing.map { stroke in stroke.points.map { CGPoint(x: CGFloat($0.x) * page.width, y: CGFloat($0.y) * page.height) } }
        let all = lines.flatMap { $0 }
        guard let left = all.map(\.x).min(), let right = all.map(\.x).max(), let top = all.map(\.y).min(), let bottom = all.map(\.y).max() else { done("", nil); return }
        let area = CGRect(x: left, y: top, width: right - left, height: bottom - top).insetBy(dx: -48, dy: -48)
        let scale = min(2, 2400 / max(area.width, area.height))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        // Black on white whatever the ink and paper are, which reads best.
        let image = UIGraphicsImageRenderer(size: CGSize(width: area.width * scale, height: area.height * scale), format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(x: 0, y: 0, width: area.width * scale, height: area.height * scale))
            context.cgContext.scaleBy(x: scale, y: scale)
            context.cgContext.translateBy(x: -area.minX, y: -area.minY)
            context.cgContext.setLineCap(.round)
            context.cgContext.setLineJoin(.round)
            context.cgContext.setLineWidth(5)
            for points in lines {
                guard let first = points.first else { continue }
                context.cgContext.move(to: first)
                for point in points { context.cgContext.addLine(to: point) }
                context.cgContext.strokePath()
            }
        }
        guard let picture = image.cgImage else { done("", nil); return }
        recognize(picture, done: done)
    }

    /// The text in a picture, read on the device.
    static func recognize(_ picture: CGImage, done: @escaping (String, String?) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            let languages = chosen
            request.automaticallyDetectsLanguage = languages.isEmpty
            if !languages.isEmpty { request.recognitionLanguages = languages }
            var text = "", problem: String?
            do {
                try VNImageRequestHandler(cgImage: picture).perform([request])
                text = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n")
            } catch { problem = error.localizedDescription }
            DispatchQueue.main.async { done(text, problem) }
        }
    }
}

struct ReadWritingSheet: View {
    @State var text: String
    var problem: String?
    var replace: ((String) -> Void)?
    var again: ((@escaping (String) -> Void) -> Void)?
    let add: (String) -> Void
    @AppStorage("handwriting-language") private var language = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                if let problem { ContentUnavailableView("Could not read the page", systemImage: "exclamationmark.triangle", description: Text(problem)) }
                else if text.isEmpty { ContentUnavailableView("No writing found", systemImage: "text.viewfinder") }
                else { TextEditor(text: $text).padding() }
            }
            .safeAreaInset(edge: .top) {
                LanguagePicker(title: "Language", none: "Automatic", selection: $language)
                    .onChange(of: language) { _, _ in again? { text = $0 } }
            }
            .navigationTitle("Handwriting to text")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Add to page") { add(text); dismiss() }.disabled(text.isEmpty) }
                // Below, or the title is cut.
                ToolbarItemGroup(placement: .bottomBar) {
                    Button("Copy") { UIPasteboard.general.string = text; dismiss() }.disabled(text.isEmpty)
                    Spacer()
                    if let replace { Button("Replace writing") { replace(text); dismiss() }.disabled(text.isEmpty) }
                }
            }
        }
    }
}

struct LanguagePicker: View {
    let title: LocalizedStringKey
    let none: LocalizedStringKey
    @Binding var selection: String

    var body: some View {
        Picker(title, selection: $selection) {
            Text(none).tag("")
            ForEach(Handwriting.languages, id: \.self) { Text(Handwriting.name($0)).tag($0) }
        }
        .pickerStyle(.menu)
        .padding(.horizontal)
    }
}
