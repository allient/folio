import SwiftUI
import Shared

/// The shared library as SwiftUI sees it. `revision` changes whenever the library does, which redraws the screens.
final class LibraryModel: ObservableObject {
    let core = IosLibrary(path: NSHomeDirectory() + "/Documents/knotes.db")
    @Published var revision = 0

    init() {
        core.onChange = { [weak self] in self?.revision += 1 }
        core.start()
    }
}
