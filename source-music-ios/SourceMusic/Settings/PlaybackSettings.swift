import Foundation

/// User choices for offline saving and background playback.
protocol PlaybackSettings: AnyObject {
    var saveForOffline: Bool { get set }
    var playInBackground: Bool { get set }
}

final class InMemoryPlaybackSettings: PlaybackSettings {
    var saveForOffline: Bool
    var playInBackground: Bool

    init(saveForOffline: Bool = true, playInBackground: Bool = false) {
        self.saveForOffline = saveForOffline
        self.playInBackground = playInBackground
    }
}

final class UserDefaultsPlaybackSettings: PlaybackSettings {
    private let defaults: UserDefaults
    private let saveKey = "source_music_save_for_offline"
    private let backgroundKey = "source_music_play_in_background"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    var saveForOffline: Bool {
        get { defaults.object(forKey: saveKey) as? Bool ?? true }
        set { defaults.set(newValue, forKey: saveKey) }
    }

    var playInBackground: Bool {
        get { defaults.object(forKey: backgroundKey) as? Bool ?? false }
        set { defaults.set(newValue, forKey: backgroundKey) }
    }
}
