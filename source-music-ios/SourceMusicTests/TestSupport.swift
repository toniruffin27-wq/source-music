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
    var lastVolume: Float = 1

    func play(url: URL, headers: [String: String]) {
        played.append(url); lastHeaders = headers
        state = EngineState(isPlaying: true, position: 0, duration: 10, endedCount: state.endedCount)
    }
    func pause() { pauseCount += 1; state.isPlaying = false }
    func resume() { state.isPlaying = true }
    func seek(to seconds: TimeInterval) { state.position = seconds }
    func setVolume(_ volume: Float) { lastVolume = volume }
    func stop() { stopCount += 1; state.isPlaying = false }
    func finishItem() { var s = state; s.isPlaying = false; s.endedCount += 1; state = s }
}

final class FakeCatalog: MusicCatalog {
    var source: MusicSource { .youtube }
    let tracks: [Track]
    let fail: Bool

    init(tracks: [Track] = Fixtures.tracks, fail: Bool = false) {
        self.tracks = tracks
        self.fail = fail
    }

    func search(_ query: String) async throws -> SearchResult {
        if fail { throw CatalogError.api("network disabled in tests") }
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let found = q.isEmpty ? tracks : tracks.filter {
            $0.title.localizedCaseInsensitiveContains(q) || $0.artist.localizedCaseInsensitiveContains(q)
        }
        return SearchResult(tracks: found)
    }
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

enum Fixtures {
    static let tracks: [Track] = [
        Track(id: "yt1", source: .youtube, title: "Golden Hour", artist: "Kate Radio", durationSec: 180, youtubeVideoId: "yt1"),
        Track(id: "yt2", source: .youtube, title: "Peach Sky", artist: "Kate Radio", durationSec: 200, youtubeVideoId: "yt2"),
        Track(id: "yt3", source: .youtube, title: "Night Geometry", artist: "Kate Radio", durationSec: 240, youtubeVideoId: "yt3"),
    ]

    static func tempDir() -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("sm-test-" + UUID().uuidString)
    }

    @MainActor
    static func controller(
        engine: FakePlaybackEngine,
        dir: URL = tempDir(),
        catalog: MusicCatalog? = nil,
        reporter: EcoIssueReporter? = nil,
        settings: PlaybackSettings = InMemoryPlaybackSettings()
    ) -> MusicController {
        let c = catalog ?? FakeCatalog()
        return MusicController(
            catalogs: [.youtube: c], engine: engine,
            offline: OfflineLibrary(dir: dir), reporter: reporter, settings: settings
        )
    }

    /// Writes an old-format library.json entry plus its app-private audio file.
    @discardableResult
    static func writeLegacyLibrary(dir: URL, id: String = "legacy1") throws -> URL {
        let fm = FileManager.default
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let audio = dir.appendingPathComponent("legacy_" + id + ".mp3")
        try Data(repeating: 5, count: 2048).write(to: audio)
        let json = """
        [{"id":"\(id)","source":"legacy","title":"Legacy Song","artist":"Old Source","artworkUrl":"","durationSec":45,"localPath":"\(audio.path)"}]
        """
        try Data(json.utf8).write(to: dir.appendingPathComponent("library.json"))
        return audio
    }
}
