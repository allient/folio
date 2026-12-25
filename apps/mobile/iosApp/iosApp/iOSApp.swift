import SwiftUI
import Shared

@main
struct iOSApp: App {
    init() {
        NativeSurfaces.shared.factory = IosSurfaceFactory()
        AppAnalytics.shared.start()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
