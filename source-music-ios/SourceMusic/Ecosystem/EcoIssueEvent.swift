import CryptoKit
import Foundation

enum EcoIssueError: Error, Equatable {
    case invalid(String)
}

struct EcoIssueContext: Codable, Equatable {
    var screen: String
    var operation: String
}

/// Section 1 IssueEvent schema. All timestamps are ISO-8601 UTC; durations are integer milliseconds.
struct EcoIssueEvent: Codable, Equatable {
    static let app = "source_music"
    static let severities: Set<String> = ["error", "warning", "info"]
    static let categories: Set<String> = ["runtime", "build", "sync", "network", "logic"]

    let id: String
    let createdAt: String
    let app: String
    let appVersion: String
    let severity: String
    let category: String
    let code: String
    let message: String
    let context: EcoIssueContext
    let stack: String
    let fingerprint: String
    let dedupeKey: String
    let durationMs: Int
    var reportedToHub: Bool

    enum CodingKeys: String, CodingKey {
        case id, app, severity, category, code, message, context, stack, fingerprint
        case createdAt = "created_at"
        case appVersion = "app_version"
        case dedupeKey = "dedupe_key"
        case durationMs = "duration_ms"
        case reportedToHub = "reported_to_hub"
    }

    static func isoUTC(_ date: Date) -> String {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        f.timeZone = TimeZone(identifier: "UTC")
        return f.string(from: date)
    }

    static func normalizeMessage(_ text: String) -> String {
        text.lowercased()
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func fingerprint(app: String, code: String, message: String) -> String {
        let text = app + "|" + code + "|" + normalizeMessage(message)
        return SHA256.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func create(
        appVersion: String,
        severity: String,
        category: String,
        code: String,
        message: String,
        screen: String = "",
        operation: String = "",
        stack: String = "",
        durationMs: Int = 0,
        dedupeKey: String? = nil,
        now: Date = Date(),
        id: String = UUID().uuidString
    ) throws -> EcoIssueEvent {
        guard severities.contains(severity) else { throw EcoIssueError.invalid("severity") }
        guard categories.contains(category) else { throw EcoIssueError.invalid("category") }
        let trimmedCode = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCode.isEmpty, !message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw EcoIssueError.invalid("code/message")
        }
        let safeMessage = EcoRedaction.redact(message)
        let safeCode = String(trimmedCode.prefix(64))
        return EcoIssueEvent(
            id: id,
            createdAt: isoUTC(now),
            app: app,
            appVersion: appVersion,
            severity: severity,
            category: category,
            code: safeCode,
            message: safeMessage,
            context: EcoIssueContext(
                screen: String(EcoRedaction.redact(screen).prefix(80)),
                operation: String(EcoRedaction.redact(operation).prefix(80))
            ),
            stack: String(EcoRedaction.redact(stack).prefix(2000)),
            fingerprint: fingerprint(app: app, code: safeCode, message: safeMessage),
            dedupeKey: String((dedupeKey ?? (trimmedCode + "|" + screen + "|" + operation)).prefix(160)),
            durationMs: max(0, durationMs),
            reportedToHub: false
        )
    }
}

/// Removes secrets, tokens and email addresses before an issue leaves the app.
enum EcoRedaction {
    private static let rules: [(NSRegularExpression, String)] = [
        (try! NSRegularExpression(pattern: "(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+"), "$1[redacted]"),
        (try! NSRegularExpression(pattern: "(?i)((?:pat|token|password|secret|authorization|api[_-]?key)\\s*[:=]\\s*)[^\\s,;]+"), "$1[redacted]"),
        (try! NSRegularExpression(pattern: "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[email]"),
    ]

    static func redact(_ text: String) -> String {
        var s = text
        for (regex, template) in rules {
            s = regex.stringByReplacingMatches(
                in: s, options: [], range: NSRange(s.startIndex..., in: s), withTemplate: template
            )
        }
        s = s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if s.count > 500 { s = String(s.prefix(500)) + "…" }
        return s
    }
}
