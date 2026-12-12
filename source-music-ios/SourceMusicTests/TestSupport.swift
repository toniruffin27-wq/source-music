import Foundation
@testable import SourceMusic

@MainActor
final class FakePlaybackEngine: PlaybackEngine {
    private(set) var state = EngineState() { didSet { onStateChange?(state) } }
    var onStateChange: ((EngineState) -> Void)?
    var played: [URL] = []
    var lastHeaders: [String: String] = [:]
    var stopCount = 0
    var pauseCount = 0

    func play(url: URL, headers: [String: String]) {
        played.append(url); lastHeaders = headers
        state = EngineState(isPlaying: true, position: 0, duration: 10, endedCount: state.endedCount)
    }
    func pause() { pauseCount += 1; state.isPlaying = false }
    func resume() { state.isPlaying = true }
    func seek(to seconds: TimeInterval) { state.position = seconds }
    func stop() { stopCount += 1; state.isPlaying = false }
    func finishItem() { var s = state; s.isPlaying = false; s.endedCount += 1; state = s }
}

struct NoNetwork: HTTPGetter {
    func get(_ url: URL, headers: [String: String]) async throws -> Data { throw CatalogError.api("network disabled in tests") }
}

final class RecordingHTTP: HTTPGetter {
    let body: Data
    var urls: [String] = []
    var headers: [[String: String]] = []
    init(_ body: String) { self.body = Data(body.utf8) }
    func get(_ url: URL, headers: [String: String]) async throws -> Data {
        urls.append(url.absoluteString); self.headers.append(headers); return body
    }
}

struct FakeDownloader: Downloader {
    func download(_ url: String, to dest: URL) async throws {
        try Data(repeating: 7, count: 2048).write(to: dest)
    }
}

enum Fixtures {
    static func tempDir() -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("sm-test-" + UUID().uuidString)
    }

    @MainActor
    static func controller(engine: FakePlaybackEngine, dir: URL = tempDir()) -> MusicController {
        let keys = InMemoryAPIKeyStore()
        return MusicController(catalogs: AppContainer.catalogs(http: NoNetwork(), keys: keys), engine: engine,
                               offline: OfflineLibrary(dir: dir, downloader: FakeDownloader()))
    }
}
