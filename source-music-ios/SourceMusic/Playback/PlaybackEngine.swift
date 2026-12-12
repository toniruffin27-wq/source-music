import AVFoundation
import Foundation

struct QueueEntry: Equatable {
    let track: Track
    let grant: StreamGrant
}

struct PlayerState: Equatable {
    var current: Track?
    var isPlaying = false
    var isPreview = false
    var index = 0
    var queueCount = 0
}

protocol PlaybackEngine: AnyObject {
    var state: PlayerState { get }
    var onStateChange: ((PlayerState) -> Void)? { get set }
    var crossfadeEnabled: Bool { get set }
    func play(queue: [QueueEntry], startIndex: Int)
    func pause()
    func resume()
    func skipNext()
}

/// Equal-power 5 s crossfade.
enum CrossfadeCurve {
    static let duration: TimeInterval = 5

    static func volumes(elapsed: TimeInterval, duration: TimeInterval = CrossfadeCurve.duration) -> (outgoing: Float, incoming: Float) {
        let t = min(max(elapsed / duration, 0), 1)
        return (Float(cos(t * Double.pi / 2)), Float(sin(t * Double.pi / 2)))
    }

    static func shouldStart(position: TimeInterval, itemDuration: TimeInterval, fade: TimeInterval = CrossfadeCurve.duration) -> Bool {
        itemDuration > fade * 2 && itemDuration - position <= fade
    }
}

/// AVFoundation engine.
/// - Gapless: with crossfade off, the queue is enqueued on an AVQueuePlayer (gapless item transitions).
/// - Crossfade: two AVPlayers; the next item starts 5 s before the end and volumes follow CrossfadeCurve.
/// - Previews are capped at 30 s via forwardPlaybackEndTime.
/// - FairPlay assets are attached to the FairPlayLicenseCache content key session (offline keys reused).
final class AVPlaybackEngine: PlaybackEngine {
    private(set) var state = PlayerState() {
        didSet { onStateChange?(state) }
    }
    var onStateChange: ((PlayerState) -> Void)?
    var crossfadeEnabled = true

    private let queuePlayer = AVQueuePlayer()
    private let fadePlayers = [AVPlayer(), AVPlayer()]
    private var active = 0
    private var queue: [QueueEntry] = []
    private var index = 0
    private var fadeStart: Date?
    private var timer: Timer?
    private let keyCache: FairPlayLicenseCache?

    init(keyCache: FairPlayLicenseCache? = nil) {
        self.keyCache = keyCache
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
    }

    private func makeItem(_ entry: QueueEntry) -> AVPlayerItem {
        let asset = AVURLAsset(url: entry.grant.url)
        if entry.grant.drm == .fairPlay {
            keyCache?.attach(asset)
        }
        let item = AVPlayerItem(asset: asset)
        if let maxDuration = entry.grant.maxDuration {
            item.forwardPlaybackEndTime = CMTime(seconds: maxDuration, preferredTimescale: 600)
        }
        return item
    }

    func play(queue newQueue: [QueueEntry], startIndex: Int) {
        guard !newQueue.isEmpty else { return }
        stopAll()
        try? AVAudioSession.sharedInstance().setActive(true)
        queue = newQueue
        index = min(max(startIndex, 0), newQueue.count - 1)
        active = 0
        if crossfadeEnabled {
            let player = fadePlayers[active]
            player.volume = 1
            player.replaceCurrentItem(with: makeItem(queue[index]))
            player.play()
            startTimer()
        } else {
            for entry in queue[index...] {
                queuePlayer.insert(makeItem(entry), after: nil)
            }
            queuePlayer.play()
        }
        publish(playing: true)
    }

    private func stopAll() {
        timer?.invalidate()
        timer = nil
        fadeStart = nil
        queuePlayer.removeAllItems()
        for p in fadePlayers {
            p.pause()
            p.replaceCurrentItem(with: nil)
        }
    }

    private func startTimer() {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
            self?.tick()
        }
    }

    private func effectiveDuration(_ item: AVPlayerItem) -> TimeInterval {
        let natural = item.duration.seconds
        let end = item.forwardPlaybackEndTime
        if end.isValid && !end.isIndefinite {
            return natural.isFinite ? min(natural, end.seconds) : end.seconds
        }
        return natural
    }

    private func tick() {
        guard crossfadeEnabled, !queue.isEmpty else { return }
        let outgoing = fadePlayers[active]
        let incoming = fadePlayers[1 - active]
        guard let item = outgoing.currentItem else { return }
        let duration = effectiveDuration(item)
        let position = outgoing.currentTime().seconds
        if fadeStart == nil, index < queue.count - 1, duration.isFinite,
           CrossfadeCurve.shouldStart(position: position, itemDuration: duration) {
            fadeStart = Date()
            incoming.volume = 0
            incoming.replaceCurrentItem(with: makeItem(queue[index + 1]))
            incoming.play()
        }
        if let start = fadeStart {
            let v = CrossfadeCurve.volumes(elapsed: Date().timeIntervalSince(start))
            outgoing.volume = v.outgoing
            incoming.volume = v.incoming
            if v.incoming >= 0.999 {
                outgoing.pause()
                outgoing.replaceCurrentItem(with: nil)
                active = 1 - active
                index += 1
                fadeStart = nil
                publish(playing: true)
            }
        }
    }

    func pause() {
        queuePlayer.pause()
        fadePlayers.forEach { $0.pause() }
        publish(playing: false)
    }

    func resume() {
        if crossfadeEnabled { fadePlayers[active].play() } else { queuePlayer.play() }
        publish(playing: true)
    }

    func skipNext() {
        guard index < queue.count - 1 else { return }
        fadeStart = nil
        index += 1
        if crossfadeEnabled {
            fadePlayers[1 - active].pause()
            let player = fadePlayers[active]
            player.volume = 1
            player.replaceCurrentItem(with: makeItem(queue[index]))
            player.play()
        } else {
            queuePlayer.advanceToNextItem()
        }
        publish(playing: true)
    }

    private func publish(playing: Bool) {
        let entry = index < queue.count ? queue[index] : nil
        state = PlayerState(
            current: entry?.track,
            isPlaying: playing && entry != nil,
            isPreview: entry?.grant.isPreview ?? false,
            index: index,
            queueCount: queue.count
        )
    }
}
