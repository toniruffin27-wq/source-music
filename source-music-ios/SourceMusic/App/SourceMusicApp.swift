import SwiftUI

@main
struct SourceMusicApp: App {
    private let container: AppContainer
    @StateObject private var controller: MusicController
    @StateObject private var offline: OfflineLibrary

    init() {
        let c = AppContainer.live()
        container = c
        _controller = StateObject(wrappedValue: c.controller)
        _offline = StateObject(wrappedValue: c.controller.offline)
    }

    var body: some Scene {
        WindowGroup {
            RootView(container: container)
                .environmentObject(controller)
                .environmentObject(offline)
                .preferredColorScheme(.light)
                .tint(Sm.gold)
        }
    }
}
