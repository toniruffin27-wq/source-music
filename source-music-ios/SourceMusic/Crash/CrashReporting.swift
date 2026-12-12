import Foundation
#if canImport(Sentry)
import Sentry
#endif

/// Crash reporting only - no analytics, no ads. Inert unless SENTRY_DSN is configured.
enum CrashReporting {
    private(set) static var enabled = false

    static func start(dsn: String) {
        guard !dsn.isEmpty else { return }
        #if canImport(Sentry)
        SentrySDK.start { options in
            options.dsn = dsn
            options.sendDefaultPii = false
        }
        enabled = true
        #endif
    }
}
