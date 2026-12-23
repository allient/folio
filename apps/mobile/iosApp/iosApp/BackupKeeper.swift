import SwiftUI
import UniformTypeIdentifiers
import Shared

/// Smart backups: while on, a changed library is written to the chosen folder when Folio leaves the screen, and the
/// newest few are kept. Only files this iPad wrote are ever pruned or deleted.
final class BackupKeeper: NSObject, IosBackups, UIDocumentPickerDelegate {
    private let library: LibraryModel
    private let defaults = UserDefaults.standard
    private var listener: () -> Void = {}
    private var running = false
    private var problem: String?
    private var savedRevision = 0
    var restoreFile: (URL) -> Void = { _ in }
    var chooseArchive: () -> Void = {}
    var exportLibrary: () -> Void = {}

    init(library: LibraryModel) { self.library = library }

    private var enabled: Bool { defaults.bool(forKey: "backupEnabled") }
    private var kept: Int { max(defaults.integer(forKey: "backupKeep"), 0) == 0 ? 3 : defaults.integer(forKey: "backupKeep") }
    private var written: [String] {
        get { defaults.stringArray(forKey: "backupFiles") ?? [] }
        set { defaults.set(newValue, forKey: "backupFiles") }
    }

    private var folder: URL? {
        guard let bookmark = defaults.data(forKey: "backupFolder") else { return nil }
        var stale = false
        return try? URL(resolvingBookmarkData: bookmark, bookmarkDataIsStale: &stale)
    }

    private func inFolder<T>(_ work: (URL) throws -> T) rethrows -> T? {
        guard let folder else { return nil }
        let scoped = folder.startAccessingSecurityScopedResource()
        defer { if scoped { folder.stopAccessingSecurityScopedResource() } }
        return try work(folder)
    }

    private var versions: [BackupVersionUi] {
        inFolder { folder in
            written.reversed().compactMap { name in
                let file = folder.appendingPathComponent(name)
                guard let values = try? file.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey]),
                      let size = values.fileSize, let date = values.contentModificationDate else { return nil }
                return BackupVersionUi(id: name, date: date.formatted(date: .abbreviated, time: .shortened),
                                       size: ByteCountFormatter.string(fromByteCount: Int64(size), countStyle: .file))
            }
        } ?? []
    }

    func state() -> BackupSettingsUi {
        let versions = versions
        return BackupSettingsUi(
            enabled: enabled, folder: folder?.lastPathComponent,
            status: versions.first.map { String(localized: "Last backup \($0.date) · \(versions.count) kept") } ?? String(localized: "No backup yet"),
            lastFile: versions.first?.id, running: running, choosingFolder: false, error: problem, savingNotes: false,
            versions: versions, keep: Int32(kept), keepOptions: [3, 5, 10].map { KotlinInt(int: $0) },
            schedule: String(localized: "Folio backs up when you leave the app after making changes. Your first backup starts after folder selection."))
    }

    func observe(listener: @escaping () -> Void) { self.listener = listener }

    func enable(on: Bool) {
        defaults.set(on, forKey: "backupEnabled")
        if on && folder == nil { chooseFolder() } else if on { backUpNow() }
        listener()
    }

    func chooseFolder() {
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.folder])
        picker.delegate = self
        topController()?.present(picker, animated: true)
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard let url = urls.first else { return }
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let bookmark = try? url.bookmarkData() else { problem = String(localized: "Folio can't keep access to that folder"); listener(); return }
        defaults.set(bookmark, forKey: "backupFolder")
        written = []
        problem = nil
        if enabled { backUpNow() }
        listener()
    }

    /// Called as the app leaves the screen.
    func backUpIfChanged() {
        if enabled && folder != nil && library.revision != savedRevision { backUpNow() }
    }

    func backUpNow() {
        guard !running, folder != nil, !library.core.loading else { if folder == nil { chooseFolder() }; return }
        running = true
        problem = nil
        listener()
        let copy = library.core.backup()
        let archives = library.core.archives
        let revision = library.revision
        let background = UIApplication.shared.beginBackgroundTask(expirationHandler: nil)
        Task.detached {
            let result = Result { try copy.write(archives: archives) }
            await MainActor.run {
                self.finish(result, revision: revision)
                UIApplication.shared.endBackgroundTask(background)
            }
        }
    }

    private func finish(_ result: Result<String, Error>, revision: Int) {
        running = false
        do {
            let source = URL(fileURLWithPath: try result.get())
            defer { try? FileManager.default.removeItem(at: source) }
            let stamp = DateFormatter()
            stamp.locale = Locale(identifier: "en_US_POSIX")
            stamp.dateFormat = "yyyy-MM-dd-HHmmss"
            let name = "Folio-Backup-iPad-\(stamp.string(from: Date())).folio"
            try inFolder { folder in
                try FileManager.default.copyItem(at: source, to: folder.appendingPathComponent(name))
                var files = written + [name]
                while files.count > kept { try? FileManager.default.removeItem(at: folder.appendingPathComponent(files.removeFirst())) }
                written = files
            }
            savedRevision = revision
        } catch { problem = error.localizedDescription }
        listener()
    }

    func restore() { chooseArchive() }

    func restoreVersion(id: String) {
        inFolder { folder in
            let copy = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(id)
            try? FileManager.default.removeItem(at: copy)
            do {
                try FileManager.default.copyItem(at: folder.appendingPathComponent(id), to: copy)
                restoreFile(copy)
            } catch { problem = error.localizedDescription; listener() }
        }
    }

    func deleteVersion(id: String) {
        guard written.contains(id) else { return }
        inFolder { try? FileManager.default.removeItem(at: $0.appendingPathComponent(id)) }
        written.removeAll { $0 == id }
        listener()
    }

    func keep(count: Int32) { defaults.set(Int(count), forKey: "backupKeep"); listener() }
    func export() { exportLibrary() }
}
