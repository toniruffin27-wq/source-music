import Foundation

struct OutboxEntry: Codable, Equatable {
    var event: EcoIssueEvent
    var attempts: Int = 0
    var nextAttemptAt: TimeInterval = 0
    var warned: Bool = false
}

/// Local issue queue with dedupe by fingerprint + dedupe_key and retry delays of
/// 1 minute, 5 minutes, 15 minutes and 1 hour.
final class EcoIssueOutbox {
    static let backoff: [TimeInterval] = [60, 300, 900, 3600]

    private var entries: [OutboxEntry]
    private let fileURL: URL?

    init(fileURL: URL? = nil) {
        self.fileURL = fileURL
        if let url = fileURL, let data = try? Data(contentsOf: url),
           let loaded = try? JSONDecoder().decode([OutboxEntry].self, from: data) {
            entries = loaded
        } else {
            entries = []
        }
    }

    var all: [OutboxEntry] { entries }
    var pendingCount: Int { entries.count }

    @discardableResult
    func add(_ event: EcoIssueEvent) -> Bool {
        if entries.contains(where: { $0.event.fingerprint == event.fingerprint && $0.event.dedupeKey == event.dedupeKey }) {
            return false
        }
        entries.append(OutboxEntry(event: event))
        save()
        return true
    }

    func due(at now: Date) -> [OutboxEntry] {
        let t = now.timeIntervalSince1970
        return entries.filter { $0.nextAttemptAt <= t }
    }

    func markDelivered(_ eventId: String) {
        entries.removeAll { $0.event.id == eventId }
        save()
    }

    func markFailed(_ eventId: String, at now: Date) {
        guard let i = entries.firstIndex(where: { $0.event.id == eventId }) else { return }
        entries[i].attempts += 1
        let index = min(max(entries[i].attempts - 1, 0), Self.backoff.count - 1)
        entries[i].nextAttemptAt = now.timeIntervalSince1970 + Self.backoff[index]
        save()
    }

    func markWarned(_ eventId: String) {
        guard let i = entries.firstIndex(where: { $0.event.id == eventId }) else { return }
        entries[i].warned = true
        save()
    }

    func entry(_ eventId: String) -> OutboxEntry? {
        entries.first { $0.event.id == eventId }
    }

    private func save() {
        guard let url = fileURL else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        if let data = try? JSONEncoder().encode(entries) {
            try? data.write(to: url, options: .atomic)
        }
    }
}
