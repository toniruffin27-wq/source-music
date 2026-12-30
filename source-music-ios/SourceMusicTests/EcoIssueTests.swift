import XCTest
@testable import SourceMusic

final class EcoIssueEventTests: XCTestCase {
    private func event(
        id: String = "evt-1",
        code: String = "SEARCH_FAILED",
        message: String = "Search failed"
    ) throws -> EcoIssueEvent {
        try EcoIssueEvent.create(
            appVersion: "0.3.0", severity: "error", category: "network",
            code: code, message: message, screen: "search", operation: "search",
            now: Date(timeIntervalSince1970: 1_765_000_000), id: id
        )
    }

    func testEventMatchesSchemaAndUsesIsoUtc() throws {
        let e = try event()
        let data = try JSONEncoder().encode(e)
        let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        XCTAssertEqual(obj["id"] as? String, "evt-1")
        XCTAssertEqual(obj["app"] as? String, "source_music")
        XCTAssertEqual(obj["app_version"] as? String, "0.3.0")
        XCTAssertEqual(obj["severity"] as? String, "error")
        XCTAssertEqual(obj["category"] as? String, "network")
        XCTAssertEqual(obj["code"] as? String, "SEARCH_FAILED")
        XCTAssertEqual((obj["context"] as? [String: Any])?["screen"] as? String, "search")
        XCTAssertEqual((obj["fingerprint"] as? String)?.count, 64)
        XCTAssertEqual(obj["reported_to_hub"] as? Bool, false)
        XCTAssertTrue(e.createdAt.hasSuffix("Z"))
        XCTAssertEqual(try JSONDecoder().decode(EcoIssueEvent.self, from: data), e)
    }

    func testInvalidSeverityAndCategoryAreRejected() {
        XCTAssertThrowsError(try EcoIssueEvent.create(appVersion: "0.3.0", severity: "fatal", category: "network", code: "X", message: "m"))
        XCTAssertThrowsError(try EcoIssueEvent.create(appVersion: "0.3.0", severity: "error", category: "database", code: "X", message: "m"))
    }

    func testFingerprintNormalizesWhitespaceAndCase() {
        let a = EcoIssueEvent.fingerprint(app: "source_music", code: "CODE", message: "  Search   FAILED ")
        let b = EcoIssueEvent.fingerprint(app: "source_music", code: "CODE", message: "search failed")
        let c = EcoIssueEvent.fingerprint(app: "source_music", code: "OTHER", message: "search failed")
        XCTAssertEqual(a, b)
        XCTAssertNotEqual(a, c)
    }

    func testRedactionRemovesSecretsAndEmails() {
        let raw = "Authorization: Bearer abc.def.ghi token=supersecret pat=github_pat_123 user@example.com failed"
        let safe = EcoRedaction.redact(raw)
        XCTAssertFalse(safe.contains("abc.def.ghi"))
        XCTAssertFalse(safe.contains("supersecret"))
        XCTAssertFalse(safe.contains("github_pat_123"))
        XCTAssertFalse(safe.contains("user@example.com"))
        XCTAssertTrue(safe.contains("[redacted]"))
        XCTAssertTrue(safe.contains("[email]"))
    }
}

final class EcoIssueOutboxTests: XCTestCase {
    private func event(id: String = "evt-1") throws -> EcoIssueEvent {
        try EcoIssueEvent.create(
            appVersion: "0.3.0", severity: "error", category: "network",
            code: "SEARCH_FAILED", message: "Search failed", screen: "search", operation: "search",
            now: Date(timeIntervalSince1970: 1_000_000), id: id
        )
    }

    func testOutboxDeduplicatesAndPersists() throws {
        let file = Fixtures.tempDir().appendingPathComponent("issues.json")
        let outbox = EcoIssueOutbox(fileURL: file)
        XCTAssertTrue(outbox.add(try event(id: "e1")))
        XCTAssertFalse(outbox.add(try event(id: "e2")), "same fingerprint + dedupe key is ignored")
        XCTAssertEqual(outbox.pendingCount, 1)
        XCTAssertEqual(EcoIssueOutbox(fileURL: file).pendingCount, 1)
    }

    func testRetryBackoffIsOneFiveFifteenSixtyMinutes() throws {
        let outbox = EcoIssueOutbox()
        XCTAssertTrue(outbox.add(try event()))
        var now = Date(timeIntervalSince1970: 100)
        let expected: [TimeInterval] = [60, 300, 900, 3600, 3600]
        for (i, delay) in expected.enumerated() {
            XCTAssertFalse(outbox.due(at: now).isEmpty)
            outbox.markFailed("evt-1", at: now)
            let entry = try XCTUnwrap(outbox.entry("evt-1"))
            XCTAssertEqual(entry.attempts, i + 1)
            XCTAssertEqual(entry.nextAttemptAt, now.timeIntervalSince1970 + delay, accuracy: 0.001)
            XCTAssertTrue(outbox.due(at: now.addingTimeInterval(delay - 1)).isEmpty)
            now = now.addingTimeInterval(delay)
        }
    }
}

final class EcoIssueReporterTests: XCTestCase {
    func testFlushesWithGitHubIssuesContractAndRemovesDelivered() async throws {
        let outbox = EcoIssueOutbox()
        var captured: URLRequest?
        let reporter = EcoIssueReporter(
            outbox: outbox, pat: { "TEST_PAT" },
            send: { req in captured = req; return 201 },
            appVersion: "0.3.0",
            clock: { Date(timeIntervalSince1970: 1_000_000) },
            idFactory: { "evt-1" }, autoFlush: false
        )
        let e = try XCTUnwrap(reporter.report(
            severity: "error", category: "network", code: "SEARCH_FAILED",
            message: "Authorization: Bearer leakme failed", screen: "search", operation: "search"
        ))
        XCTAssertFalse(e.message.contains("leakme"))
        await reporter.flush()
        XCTAssertEqual(outbox.pendingCount, 0)

        let req = try XCTUnwrap(captured)
        XCTAssertEqual(req.url?.absoluteString, "https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues")
        XCTAssertEqual(req.value(forHTTPHeaderField: "Authorization"), "Bearer TEST_PAT")
        let body = try XCTUnwrap(req.httpBody)
        let obj = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
        XCTAssertTrue((obj["title"] as? String)?.hasPrefix("[IssueEvent] source_music SEARCH_FAILED:") ?? false)
        XCTAssertEqual(obj["labels"] as? [String], ["issue-event", "app:source_music", "severity:error"])
        XCTAssertTrue((obj["body"] as? String)?.contains("```json") ?? false)
        XCTAssertTrue((obj["body"] as? String)?.contains("\"fingerprint\"") ?? false)
    }

    func testFailureKeepsEventWarnsOnceAndRetriesLater() async throws {
        let outbox = EcoIssueOutbox()
        var warnings: [String] = []
        var now = Date(timeIntervalSince1970: 1)
        let reporter = EcoIssueReporter(
            outbox: outbox, pat: { "TEST_PAT" }, send: { _ in 500 },
            onWarning: { warnings.append($0.fingerprint) }, appVersion: "0.3.0",
            clock: { now }, idFactory: { "evt-1" }, autoFlush: false
        )
        _ = reporter.report(severity: "warning", category: "runtime", code: "PLAYBACK_FAILED",
                            message: "Playback failed", screen: "now_playing", operation: "play")
        now = Date(timeIntervalSince1970: 10)
        await reporter.flush()
        XCTAssertEqual(outbox.pendingCount, 1)
        XCTAssertEqual(outbox.entry("evt-1")?.attempts, 1)
        XCTAssertEqual(outbox.entry("evt-1")?.nextAttemptAt ?? 0, 70, accuracy: 0.001)
        XCTAssertEqual(warnings.count, 1)
        await reporter.flush()
        XCTAssertEqual(warnings.count, 1, "still backing off and already warned")
        now = Date(timeIntervalSince1970: 70)
        await reporter.flush()
        XCTAssertEqual(outbox.entry("evt-1")?.attempts, 2)
        XCTAssertEqual(warnings.count, 1)
    }
}
