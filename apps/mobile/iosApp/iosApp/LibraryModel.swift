import SwiftUI
import Shared

/// The shared library as SwiftUI sees it. `revision` changes whenever the library does, which redraws the screens.
final class LibraryModel: ObservableObject {
    let core = IosLibrary(path: NSHomeDirectory() + "/Documents/knotes.db")
    @Published var revision = 0
    /// Changes when a page's pen ink was changed outside the canvas, which then has to read it again.
    @Published var inkVersion = 0

    init() {
        core.measureText = { text, height in measureText(text, height: height.floatValue) }
        core.onChange = { [weak self] in self?.revision += 1 }
        core.onPageEdited = { [weak self] noteId, before, after in self?.edited(noteId, before, after) }
        core.onStepsLost = { [weak self] in
            self?.forgetSteps()
            self?.inkVersion += 1
        }
        core.start()
    }

    /// One Undo step with the pen's own, so the bar's Undo takes back objects and ink in the order they were made.
    /// While undoing, the change it makes comes back here and becomes the Redo step.
    private func edited(_ noteId: String, _ before: NotebookPage, _ after: NotebookPage) {
        if core.inkChanged(before: before, after: after) { inkVersion += 1 }
        (PenBox.shared.active as? PencilInkSurface)?.canvas.undoManager?.registerUndo(withTarget: self) { model in
            model.core.undoPageEdit(noteId: noteId, before: before, after: after)
        }
    }

    func forgetSteps() { (PenBox.shared.active as? PencilInkSurface)?.canvas.undoManager?.removeAllActions(withTarget: self) }
}
