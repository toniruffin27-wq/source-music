import BackgroundTasks
import Foundation

/// Renews offline FairPlay licences every 30 days with BGAppRefreshTask.
final class LicenseRenewalScheduler: RenewalScheduling {
    static let taskIdentifier = "com.sourcemusic.app.license-renewal"
    static let interval: TimeInterval = 30 * 24 * 3600

    static func makeRequest(now: Date = Date()) -> BGAppRefreshTaskRequest {
        let request = BGAppRefreshTaskRequest(identifier: taskIdentifier)
        request.earliestBeginDate = now.addingTimeInterval(interval)
        return request
    }

    /// Must be called before the app finishes launching (done in SourceMusicApp.init).
    static func register(renew: @escaping () async -> Bool) {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: taskIdentifier, using: nil) { task in
            guard let refresh = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            _ = try? BGTaskScheduler.shared.submit(makeRequest())
            let work = Task {
                let ok = await renew()
                refresh.setTaskCompleted(success: ok)
            }
            refresh.expirationHandler = { work.cancel() }
        }
    }

    func ensureScheduled() {
        // Fails harmlessly on Simulator (background tasks unavailable).
        _ = try? BGTaskScheduler.shared.submit(Self.makeRequest())
    }
}

final class RecordingRenewalScheduler: RenewalScheduling {
    private(set) var calls = 0
    func ensureScheduled() { calls += 1 }
}
