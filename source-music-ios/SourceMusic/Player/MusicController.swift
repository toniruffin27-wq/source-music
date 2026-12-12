import Foundation

/// What is playing right now. Owned by the controller and never touched by browse-source changes.
struct NowPlayingState: Equatable {
    var track: Track?
    var queue: [Track] = []
    var index = -1
    var isPlaying = false
    var position: TimeInterval = 0
    var duration: TimeInterval = 0
}

struct SearchState: Equatable {
    var source: MusicSource = .defaultSource
    var query = ""
    var loading = false
    var results: [Track] = []
    var isDemo = false
    var message: String?
}

/// The single owner of playback. activeBrowseSource only decides where Search looks; switching it never stops,
/// pauses or replaces the current track. Only play() (an explicit user pick) changes what plays.
@MainActor
final class MusicController: ObservableObject {
    @Published private(set) var activeBrowseSource: MusicSource = .defaultSource
    @Published private(set) var nowPlaying = NowPlayingState()
    @Published private(set) var search = SearchState()
    @Published var notice: String?
    /// Pending seek for the embedded YouTube player (seconds), consumed by the player view.
    @Published private(set) var youTubeSeek: TimeInterval?

    let offline: OfflineLibrary
    private let catalogs: [MusicSource: MusicCatalog]
    private let engine: PlaybackEngine
    private var lastEnded = 0
    private var searchToken = 0

    init(catalogs: [MusicSource: MusicCatalog], engine: PlaybackEngine, offline: OfflineLibrary) {
        self.catalogs = catalogs
        self.engine = engine
        self.offline = offline
        engine.onStateChange = { [weak self] s in self?.onEngine(s) }
    }

    private func onEngine(_ s: EngineState) {
        guard let t = nowPlaying.track, t.source != .youtube else { return }
        var n = nowPlaying
        n.isPlaying = s.isPlaying
        n.position = s.position
        if s.duration > 0 { n.duration = s.duration }
        nowPlaying = n
        if s.endedCount > lastEnded {
            lastEnded = s.endedCount
            Task { await self.next() }
        }
    }

    // MARK: Browse source (never touches playback)

    func selectBrowseSource(_ source: MusicSource) {
        guard source != activeBrowseSource else { return }
        activeBrowseSource = source
        searchToken += 1
        let q = search.query
        search = SearchState(source: source, query: q)
        if !q.trimmingCharacters(in: .whitespaces).isEmpty {
            Task { await self.runSearch(q) }
        }
    }

    func runSearch(_ query: String) async {
        let source = activeBrowseSource
        guard let catalog = catalogs[source] else { return }
        searchToken += 1
        let token = searchToken
        search = SearchState(source: source, query: query, loading: true)
        var next = SearchState(source: source, query: query)
        do {
            let r = try await catalog.search(query)
            next.results = r.tracks
            next.isDemo = r.isDemo
            next.message = r.message ?? (r.tracks.isEmpty ? "No results." : nil)
        } catch {
            next.message = "Search failed: " + error.localizedDescription
        }
        if token == searchToken && activeBrowseSource == source { search = next }
    }

    // MARK: Playback (explicit user actions only)

    func play(_ queue: [Track], index: Int) async {
        guard !queue.isEmpty else { return }
        let i = min(max(index, 0), queue.count - 1)
        let pick = queue[i]
        let t = offline.find(pick.key) ?? pick
        nowPlaying = NowPlayingState(track: t, queue: queue, index: i, isPlaying: true, position: 0, duration: TimeInterval(t.durationSec))
        if t.source == .youtube {
            // YouTube plays only in the visible embedded IFrame Player.
            engine.stop()
            return
        }
        var resolved = t
        if t.localPath == nil, let catalog = catalogs[t.source] { resolved = await catalog.resolve(t) }
        guard nowPlaying.track?.key == t.key else { return }
        let url: URL?
        if let p = resolved.localPath { url = URL(fileURLWithPath: p) }
        else if let s = resolved.streamURL { url = DemoCatalog.resolveURL(s) }
        else { url = nil }
        guard let playURL = url else { notice = "This track has no playable stream."; return }
        let headers = resolved.localPath == nil ? (catalogs[t.source]?.streamHeaders() ?? [:]) : [:]
        engine.play(url: playURL, headers: headers)
    }

    func togglePlayPause() {
        guard let t = nowPlaying.track else { return }
        var n = nowPlaying
        if t.source != .youtube {
            if n.isPlaying { engine.pause() } else { engine.resume() }
        }
        n.isPlaying = !nowPlaying.isPlaying
        nowPlaying = n
    }

    func next() async {
        let n = nowPlaying
        if n.index < n.queue.count - 1 { await play(n.queue, index: n.index + 1) }
        else { nowPlaying.isPlaying = false }
    }

    func previous() async {
        let n = nowPlaying
        guard n.track != nil else { return }
        if n.position > 3 || n.index <= 0 { seek(to: 0) } else { await play(n.queue, index: n.index - 1) }
    }

    func seek(to seconds: TimeInterval) {
        guard let t = nowPlaying.track else { return }
        if t.source == .youtube { youTubeSeek = seconds } else { engine.seek(to: seconds) }
        nowPlaying.position = seconds
    }

    func consumeYouTubeSeek() { youTubeSeek = nil }

    /// Reports from the embedded YouTube player.
    func onYouTubeState(playing: Bool?, ended: Bool) {
        guard nowPlaying.track?.source == .youtube else { return }
        if ended { Task { await self.next() }; return }
        if let p = playing, p != nowPlaying.isPlaying { nowPlaying.isPlaying = p }
    }

    func onYouTubeProgress(position: TimeInterval, duration: TimeInterval) {
        guard nowPlaying.track?.source == .youtube else { return }
        nowPlaying.position = position
        nowPlaying.duration = duration
    }

    /// App left the foreground or locked. YouTube must not keep playing as background audio, so it is paused.
    @discardableResult
    func onAppBackgrounded() -> Bool {
        if Policy.youtubePauseInBackground, nowPlaying.track?.source == .youtube, nowPlaying.isPlaying {
            nowPlaying.isPlaying = false
            return true
        }
        return false
    }

    // MARK: Offline

    func saveForOffline(_ track: Track) async {
        if let refusal = Policy.offlineRefusal(track) { notice = refusal; return }
        do {
            let saved = try await offline.save(track)
            if nowPlaying.track?.key == saved.key { nowPlaying.track = saved }
            notice = "Saved for offline: " + saved.title + " — " + Policy.jamendoBadge
        } catch {
            notice = "Save for Offline failed: " + error.localizedDescription
        }
    }

    func removeOffline(_ track: Track) { offline.remove(track) }
}
