import SwiftUI
import Shared

@main
struct iOSApp: App {
    init() {
        NativeSurfaces.shared.factory = IosSurfaceFactory()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
