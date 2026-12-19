import SwiftUI
import Shared

/// Native navigation around the shared library and the PencilKit notebook screen.
struct ContentView: View {
    @StateObject private var library = LibraryModel()
    @State private var open: [String] = []

    var body: some View {
        NavigationStack(path: $open) {
            SharedLibrary(core: library.core) { open = [$0] }
                .ignoresSafeArea()
                .toolbar(.hidden, for: .navigationBar)
                .navigationDestination(for: String.self) { NotebookScreen(library: library, noteId: $0) }
        }
        .tint(Color(red: 0x2F / 255, green: 0x7A / 255, blue: 0x68 / 255))
        .alert(library.core.error ?? "", isPresented: Binding(get: { library.core.error != nil }, set: { if !$0 { library.core.clearError() } })) {
            Button("OK") {}
        }
    }
}

private struct SharedLibrary: UIViewControllerRepresentable {
    let core: IosLibrary
    let onOpen: (String) -> Void

    func makeUIViewController(context: Self.Context) -> UIViewController {
        IosLibraryScreenKt.LibraryViewController(library: core, onOpen: onOpen)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}
