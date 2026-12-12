import Foundation

/// The three browse/search sources. YouTube Data API is the default on first launch.
enum MusicSource: String, CaseIterable, Codable, Identifiable {
    case youtube
    case soundcloud
    case jamendo

    static let defaultSource: MusicSource = .youtube

    var id: String { rawValue }
    /// Matches the Android enum names (used in accessibility identifiers).
    var tagName: String { rawValue.uppercased() }

    var label: String {
        switch self {
        case .youtube: return "YouTube Data API"
        case .soundcloud: return "SoundCloud API"
        case .jamendo: return "Jamendo API"
        }
    }

    var shortLabel: String {
        switch self {
        case .youtube: return "YouTube"
        case .soundcloud: return "SoundCloud"
        case .jamendo: return "Jamendo"
        }
    }

    var offlineAllowed: Bool { self == .jamendo }
}

struct Track: Equatable, Hashable, Codable {
    let id: String
    let source: MusicSource
    var title: String
    var artist: String
    var artworkURL: String? = nil
    var durationSec: Int = 0
    /// Direct audio URL (SoundCloud / Jamendo / bundled demo). Never set for YouTube.
    var streamURL: String? = nil
    /// YouTube video id, played only inside the visible embedded IFrame Player.
    var youtubeVideoId: String? = nil
    /// Jamendo audiodownload URL.
    var downloadURL: String? = nil
    /// Jamendo audiodownload_allowed.
    var downloadAllowed: Bool = false
    var isDemo: Bool = false
    /// App-private file path once saved for offline (Jamendo only).
    var localPath: String? = nil

    var key: String { source.tagName + ":" + id }
    var canSaveOffline: Bool { Policy.canSaveOffline(self) }
}

struct SearchResult: Equatable {
    var tracks: [Track]
    var isDemo: Bool
    var message: String? = nil
}
