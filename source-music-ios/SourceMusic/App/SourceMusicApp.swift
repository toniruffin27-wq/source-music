import SwiftUI

@main
struct SourceMusicApp: App {
    @StateObject private var model: AppModel

    init() {
        let container = AppContainer.live()
        CrashReporting.start(dsn: container.config.sentryDSN)
        LicenseRenewalScheduler.register {
            await container.offline.renewAllLicenses() >= 0
        }
        _model = StateObject(wrappedValue: AppModel(container: container))
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(model.search)
                .environmentObject(model.player)
                .preferredColorScheme(.dark)
                .tint(Theme.peachSky)
        }
    }
}
