import Foundation

func urlSessionIssueSend(_ request: URLRequest) async throws -> Int {
    let (_, response) = try await URLSession.shared.data(for: request)
    return (response as? HTTPURLResponse)?.statusCode ?? -1
}

/// Emits validated IssueEvents to the local outbox, then flushes them to GitHub Issues on
/// toniruffin27-wq/Source-Hub. PAT auth only. No secret or token is ever logged or sent in a body.
final class EcoIssueReporter {
    static let issuesURL = URL(string: "https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues")!

    private let outbox: EcoIssueOutbox
    private let pat: () -> String
    private let send: (URLRequest) async throws -> Int
    private let onWarning: (EcoIssueEvent) -> Void
    private let appVersion: String
    private let clock: () -> Date
    private let idFactory: () -> String
    private let autoFlush: Bool

    init(
        outbox: EcoIssueOutbox,
        pat: @escaping () -> String,
        send: @escaping (URLRequest) async throws -> Int = urlSessionIssueSend,
        onWarning: @escaping (EcoIssueEvent) -> Void = { _ in },
        appVersion: String,
        clock: @escaping () -> Date = { Date() },
        idFactory: @escaping () -> String = { UUID().uuidString },
        autoFlush: Bool = true
    ) {
        self.outbox = outbox
        self.pat = pat
        self.send = send
        self.onWarning = onWarning
        self.appVersion = appVersion
        self.clock = clock
        self.idFactory = idFactory
        self.autoFlush = autoFlush
    }

    @discardableResult
    func report(
        severity: String,
        category: String,
        code: String,
        message: String,
        screen: String = "",
        operation: String = "",
        stack: String = "",
        durationMs: Int = 0
    ) -> EcoIssueEvent? {
        guard let event = try? EcoIssueEvent.create(
            appVersion: appVersion,
            severity: severity,
            category: category,
            code: code,
            message: message,
            screen: screen,
            operation: operation,
            stack: stack,
            durationMs: durationMs,
            now: clock(),
            id: idFactory()
        ) else { return nil }
        if outbox.add(event) && autoFlush {
            Task { await self.flush() }
        }
        return event
    }

    /// Safe to call from any task. Failures stay queued and warn once per fingerprint.
    func flush() async {
        let now = clock()
        let token = pat().trimmingCharacters(in: .whitespacesAndNewlines)
        if token.isEmpty {
            for e in outbox.due(at: now) { notifyOnce(e.event) }
            return
        }
        for entry in outbox.due(at: now) {
            let event = entry.event
            let status: Int
            do {
                status = try await send(request(for: event, token: token))
            } catch {
                status = -1
            }
            if (200..<300).contains(status) {
                outbox.markDelivered(event.id)
            } else {
                outbox.markFailed(event.id, at: now)
                notifyOnce(event)
            }
        }
    }

    private func notifyOnce(_ event: EcoIssueEvent) {
        guard let entry = outbox.entry(event.id), !entry.warned else { return }
        outbox.markWarned(event.id)
        onWarning(event)
    }

    private func request(for event: EcoIssueEvent, token: String) -> URLRequest {
        var req = URLRequest(url: Self.issuesURL)
        req.httpMethod = "POST"
        req.timeoutInterval = 30
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")
        req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        let body: [String: Any] = [
            "title": Self.title(event),
            "body": Self.payload(event),
            "labels": ["issue-event", "app:source_music", "severity:\(event.severity)"],
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        return req
    }

    static func title(_ event: EcoIssueEvent) -> String {
        let short = String(event.message.replacingOccurrences(of: "`", with: "'").prefix(80))
        return "[IssueEvent] source_music " + event.code + ": " + short
    }

    static func payload(_ event: EcoIssueEvent) -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        let json = (try? encoder.encode(event)).flatMap { String(data: $0, encoding: .utf8) } ?? "{}"
        return "Automated IssueEvent from Source Music.\n\n```json\n\(json)\n```\n"
    }
}
