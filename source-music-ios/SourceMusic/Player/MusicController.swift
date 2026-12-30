import Foundation

/// What is playing right now. Owned by the controller.
struct NowPlayingState: Equatable {
    var track: Track?
    var queue: [Track] = []
    var index = -1
    var isPlaying = false
    var position: TimeInterval = 0
    var duration: TimeInterval = 0
}

struct SearchState: Equatable {
    var query = ""
    var loading = false
    var results: [Track] = []
    var message: String?
}

/// The single owner of playback. YouTube Music plays only in the visible official IFrame Player; legacy
/// offline files saved by older versions play through the native engine and may continue in the background.
@MainActor
final class MusicController: ObservableObject {
    @Published private(set) var nowPlaying = NowPlayingState()
    @Published private(set) var search = SearchState()
    @Published var notice: String?
    /// Pending seek for the embedded YouTube player (seconds), consumed by the player view.
    @Published private(set) var youTubeSeek: TimeInterval?

    let offline: OfflineLibrary
    let settings: PlaybackSettings
    private let catalog: MusicCatalog?
    private let engine: PlaybackEngine
    private let reporter: EcoIssueReporter?
    private var lastEnded = 0
    private var searchToken = 0
    private var ducked = false

    var nowPlayingPublisher: NowPlayingPublishing? {
        didSet { nowPlayingPublisher?.publish(nowPlaying) }
    }

    init(catalogs: [MusicSource: MusicCatalog], engine: PlaybackEngine, offline: OfflineLibrary,
         reporter: EcoIssueReporter? = nil, settings: PlaybackSettings = InMemoryPlaybackSettings()) {
        self.catalog = catalogs[.youtube]
        self.engine = engine
        self.offline = offline
        self.settings = settings
        self.reporter = reporter
        engine.onStateChange = { [weak self] s in self?.onEngine(s) }
    }

    private func setNowPlaying(_ next: NowPlayingState) {
        if next == nowPlaying { return }
        nowPlaying = next
        nowPlayingPublisher?.publish(next)
    }

    private func onEngine(_ s: EngineState) {
        guard let t = nowPlaying.track, t.isLocalAudioFile else { return }
        var n = nowPlaying
        n.isPlaying = s.isPlaying
        n.position = s.position
        if s.duration > 0 { n.duration = s.duration }
        setNowPlaying(n)
        if s.endedCount > lastEnded {
            lastEnded = s.endedCount
            Task { await self.next() }
        }
    }

    // MARK: Search

    func runSearch(_ query: String) async {
        guard let catalog else {
            search = SearchState(query: query, message: "Search is not available.")
            return
        }
        searchToken += 1
        let token = searchToken
        search = SearchState(query: query, loading: true)
        var next = SearchState(query: query)
        do {
            let r = try await catalog.search(query)
            next.results = r.tracks
            next.message = r.message ?? (r.tracks.isEmpty ? "No results." : nil)
        } catch {
            reporter?.report(
                severity: "error", category: "network", code: "SEARCH_FAILED",
                message: "Search request failed (\(type(of: error))).",
                screen: "search", operation: "search"
            )
            next.message = "Search failed. Check the network and try again."
        }
        if token == searchToken { search = next }
    }

    // MARK: Playback (explicit user actions only)

    func play(_ queue: [Track], index: Int) async {
        guard !queue.isEmpty else { return }
        let i = min(max(index, 0), queue.count - 1)
        let pick = queue[i]
        let t = offline.find(pick.key) ?? pick
        lastEnded = 0
        setNowPlaying(NowPlayingState(track: t, queue: queue, index: i, isPlaying: true, position: 0, duration: TimeInterval(t.durationSec)))

        if !t.isLocalAudioFile {
            // YouTube Music plays only in the visible official IFrame Player.
            engine.stop()
            if (t.youtubeVideoId ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                notice = "This track has no playable video id."
                reporter?.report(
                    severity: "warning", category: "logic", code: "TRACK_NO_VIDEO_ID",
                    message: "A selected track had no playable YouTube Music video id.",
                    screen: "now_playing", operation: "play"
                )
                var n = nowPlaying
                n.isPlaying = false
                setNowPlaying(n)
            }
            return
        }

        var resolved = t
        if let p = t.localPath, !FileManager.default.fileExists(atPath: p) {
            reporter?.report(
                severity: "warning", category: "runtime", code: "LEGACY_FILE_MISSING",
                message: "A saved legacy offline file was missing. Falling back to the YouTube player.",
                screen: "now_playing", operation: "play"
            )
            resolved.localPath = nil
            guard nowPlaying.track?.key == t.key else { return }
            var n = nowPlaying
            n.track = resolved
            setNowPlaying(n)
            engine.stop()
            return
        }
        guard let path = resolved.localPath, nowPlaying.track?.key == t.key else { return }
        engine.setVolume(ducked ? 0.25 : 1.0)
        engine.play(url: URL(fileURLWithPath: path), headers: [:])
    }

    func togglePlayPause() {
        guard nowPlaying.track != nil else { return }
        if nowPlaying.isPlaying { pause() } else { resumeFromSystem() }
    }

    /// Pauses current playback. Used by UI, remote commands and background policy.
    func pause() {
        guard let t = nowPlaying.track, nowPlaying.isPlaying else { return }
        if t.isLocalAudioFile { engine.pause() }
        var n = nowPlaying
        n.isPlaying = false
        setNowPlaying(n)
    }

    /// Resumes current playback from lock-screen controls or media commands.
    func resumeFromSystem() {
        guard let t = nowPlaying.track, !nowPlaying.isPlaying else { return }
        if t.isLocalAudioFile { engine.resume() }
        var n = nowPlaying
        n.isPlaying = true
        setNowPlaying(n)
    }

    func next() async {
        let n = nowPlaying
        if n.index < n.queue.count - 1 {
            await play(n.queue, index: n.index + 1)
        } else {
            var copy = n
            copy.isPlaying = false
            setNowPlaying(copy)
        }
    }

    func previous() async {
        let n = nowPlaying
        guard n.track != nil else { return }
        if n.position > 3 || n.index <= 0 { seek(to: 0) } else { await play(n.queue, index: n.index - 1) }
    }

    func seek(to seconds: TimeInterval) {
        guard let t = nowPlaying.track else { return }
        let clamped = max(seconds, 0)
        if t.isLocalAudioFile { engine.seek(to: clamped) } else { youTubeSeek = clamped }
        var n = nowPlaying
        n.position = clamped
        setNowPlaying(n)
    }

    func consumeYouTubeSeek() { youTubeSeek = nil }

    /// Reports from the embedded YouTube player.
    func onYouTubeState(playing: Bool?, ended: Bool) {
        guard let t = nowPlaying.track, !t.isLocalAudioFile else { return }
        if ended {
            Task { await self.next() }
            return
        }
        if let p = playing, p != nowPlaying.isPlaying {
            var n = nowPlaying
            n.isPlaying = p
            setNowPlaying(n)
        }
    }

    func onYouTubeProgress(position: TimeInterval, duration: TimeInterval) {
        guard let t = nowPlaying.track, !t.isLocalAudioFile else { return }
        var n = nowPlaying
        n.position = max(position, 0)
        n.duration = max(duration, 0)
        setNowPlaying(n)
    }

    /// Audio-focus ducking for native legacy files. The WebView player controls its own volume.
    func setDucked(_ duck: Bool) {
        ducked = duck
        engine.setVolume(duck ? 0.25 : 1.0)
    }

    /// App left the foreground or locked. YouTube Music pauses only when Play in background is off;
    /// legacy local audio continues under the background-audio capability. Returns true when playback was paused.
    @discardableResult
    func onAppBackgrounded() -> Bool {
        guard let t = nowPlaying.track, !t.isLocalAudioFile,
              !settings.playInBackground, Policy.youtubePauseInBackground, nowPlaying.isPlaying else { return false }
        var n = nowPlaying
        n.isPlaying = false
        setNowPlaying(n)
        return true
    }

    // MARK: Saved library

    func saveForOffline(_ track: Track) async {
        guard settings.saveForOffline else { notice = Policy.saveOfflineOff; return }
        if !Policy.canSaveToLibrary(track) { notice = Policy.youtubeNotice; return }
        do {
            let saved = try await offline.save(track)
            notice = "Saved in library (not downloadable): " + saved.title
            EcoNotify.status(title: "Saved to library", body: "Saved in library (not downloadable).")
        } catch {
            reporter?.report(
                severity: "error", category: "runtime", code: "LIBRARY_SAVE_FAILED",
                message: "Could not save an item to the library (\(type(of: error))).",
                screen: "saved", operation: "save"
            )
            notice = "Could not save to library. Try again."
            EcoNotify.status(title: "Could not save to library", body: "A problem was saved to the issue queue.")
        }
    }

    func removeOffline(_ track: Track) { offline.remove(track) }
}
