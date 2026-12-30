import AVFoundation
import Foundation

struct EngineState: Equatable {
    var isPlaying = false
    var position: TimeInterval = 0
    var duration: TimeInterval = 0
    /// Increments each time an item finishes.
    var endedCount = 0
}

/// Native audio for legacy offline files. YouTube Music plays in the visible official IFrame Player.
@MainActor
protocol PlaybackEngine: AnyObject {
    var state: EngineState { get }
    var onStateChange: ((EngineState) -> Void)? { get set }
    func play(url: URL, headers: [String: String])
    func pause()
    func resume()
    func seek(to seconds: TimeInterval)
    func setVolume(_ volume: Float)
    func stop()
}

extension PlaybackEngine {
    func setVolume(_ volume: Float) {}
}

@MainActor
final class AVPlaybackEngine: PlaybackEngine {
    private(set) var state = EngineState() {
        didSet { if state != oldValue { onStateChange?(state) } }
    }
    var onStateChange: ((EngineState) -> Void)?
    private let player = AVPlayer()
    private var timeObserver: Any?
    private var endObserver: NSObjectProtocol?

    init() {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        timeObserver = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600), queue: .main) { [weak self] _ in
            Task { @MainActor in self?.publish() }
        }
    }

    func play(url: URL, headers: [String: String]) {
        try? AVAudioSession.sharedInstance().setActive(true)
        let asset = headers.isEmpty ? AVURLAsset(url: url) : AVURLAsset(url: url, options: ["AVURLAssetHTTPHeaderFieldsKey": headers])
        let item = AVPlayerItem(asset: asset)
        if let o = endObserver { NotificationCenter.default.removeObserver(o) }
        endObserver = NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.itemEnded() }
        }
        player.replaceCurrentItem(with: item)
        player.volume = 1
        player.play()
        publish()
    }

    private func itemEnded() {
        var s = state
        s.endedCount += 1
        s.isPlaying = false
        state = s
    }

    func pause() { player.pause(); publish() }
    func resume() { player.play(); publish() }
    func seek(to seconds: TimeInterval) {
        player.seek(to: CMTime(seconds: seconds, preferredTimescale: 600))
        publish()
    }
    func setVolume(_ volume: Float) { player.volume = max(0, min(1, volume)) }
    func stop() {
        player.pause()
        player.replaceCurrentItem(with: nil)
        publish()
    }

    private func publish() {
        var s = state
        s.isPlaying = player.timeControlStatus != .paused
        let pos = player.currentTime().seconds
        s.position = pos.isFinite ? max(pos, 0) : 0
        let d = player.currentItem?.duration.seconds ?? 0
        s.duration = d.isFinite ? d : 0
        state = s
    }
}
