import MediaPlayer
import UIKit

@MainActor
protocol NowPlayingPublishing: AnyObject {
    func publish(_ state: NowPlayingState)
}

/// Publishes metadata and playback state to the lock screen / Control Center, and wires remote
/// play, pause, next, previous and seek commands to the controller. YouTube still decides whether
/// background playback is allowed; legacy local audio files can continue in the background.
@MainActor
final class SystemNowPlayingCenter: NSObject, NowPlayingPublishing {
    private weak var controller: MusicController?
    private var lastState = NowPlayingState()
    private var artwork: UIImage?
    private var artworkURL: String?
    private var artworkTask: Task<Void, Never>?

    init(controller: MusicController) {
        self.controller = controller
        super.init()
        configureCommands()
    }

    private func configureCommands() {
        let c = MPRemoteCommandCenter.shared()
        c.playCommand.isEnabled = true
        c.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.controller?.resumeFromSystem() }
            return .success
        }
        c.pauseCommand.isEnabled = true
        c.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.controller?.pause() }
            return .success
        }
        c.togglePlayPauseCommand.isEnabled = true
        c.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.controller?.togglePlayPause() }
            return .success
        }
        c.nextTrackCommand.isEnabled = true
        c.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in await self?.controller?.next() }
            return .success
        }
        c.previousTrackCommand.isEnabled = true
        c.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in await self?.controller?.previous() }
            return .success
        }
        c.changePlaybackPositionCommand.isEnabled = true
        c.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            Task { @MainActor in self?.controller?.seek(to: e.positionTime) }
            return .success
        }
    }

    func publish(_ state: NowPlayingState) {
        lastState = state
        let center = MPNowPlayingInfoCenter.default()
        guard let t = state.track else {
            center.nowPlayingInfo = nil
            center.playbackState = .stopped
            artworkTask?.cancel()
            artwork = nil
            artworkURL = nil
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: t.title,
            MPMediaItemPropertyArtist: t.artist,
            MPMediaItemPropertyAlbumTitle: "YouTube Music",
            MPMediaItemPropertyPlaybackDuration: max(state.duration, 0),
            MPNowPlayingInfoPropertyElapsedPlaybackTime: max(state.position, 0),
            MPNowPlayingInfoPropertyPlaybackRate: state.isPlaying ? 1.0 : 0.0,
        ]
        if let image = artwork {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
        }
        center.nowPlayingInfo = info
        center.playbackState = state.isPlaying ? .playing : .paused
        if let url = t.artworkURL, !url.isEmpty, url != artworkURL {
            loadArtwork(url)
        }
    }

    private func loadArtwork(_ urlString: String) {
        artworkURL = urlString
        artworkTask?.cancel()
        guard let url = URL(string: urlString) else { return }
        artworkTask = Task { [weak self] in
            guard let (data, _) = try? await URLSession.shared.data(from: url),
                  let image = UIImage(data: data), !Task.isCancelled else { return }
            await MainActor.run {
                guard let self, self.artworkURL == urlString else { return }
                self.artwork = image
                self.publish(self.lastState)
            }
        }
    }
}
