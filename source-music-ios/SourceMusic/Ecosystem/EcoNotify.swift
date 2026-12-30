import Foundation
import UserNotifications

/// Single helper for local notifications on iOS. No data is placed in notification text except
/// the caller's short title/body; secrets, emails and song titles should stay out.
enum EcoNotify {
    private(set) static var enabled = false

    static func requestAuthorization() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { granted, _ in
            DispatchQueue.main.async { enabled = granted }
        }
    }

    static func status(title: String, body: String) {
        guard enabled else { return }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let request = UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }
}
