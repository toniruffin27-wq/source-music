import Foundation

/// Source Music plays YouTube Music only.
enum MusicSource: String, CaseIterable, Codable, Identifiable {
    case youtube

    static let defaultSource: MusicSource = .youtube

    var id: String { rawValue }
    /// Matches the Android enum name (used in accessibility identifiers).
    var tagName: String { rawValue.uppercased() }

    var label: String { "YouTube Music" }
    var shortLabel: String { "YouTube Music" }
    var offlineAllowed: Bool { false }
}

struct Track: Equatable, Hashable, Codable {
    let id: String
    let source: MusicSource
    var title: String
    var artist: String
    var artworkURL: String? = nil
    var durationSec: Int = 0
    /// YouTube video id, played only inside the visible official IFrame Player.
    var youtubeVideoId: String? = nil
    /// App-private file path for a legacy offline file saved by an older app version.
    /// New saves are library bookmarks only because YouTube Music controls downloads.
    var localPath: String? = nil

    var key: String { source.tagName + ":" + id }
    var canSaveToLibrary: Bool { Policy.canSaveToLibrary(self) }
    var isLocalAudioFile: Bool { !(localPath ?? "").isEmpty }

    private enum CodingKeys: String, CodingKey {
        case id, source, title, artist, artworkURL, durationSec, youtubeVideoId, localPath
    }

    /// Tolerates old library.json entries that carry a removed provider name or extra download fields.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        _ = try? c.decode(String.self, forKey: .source)
        source = .youtube
        title = try c.decode(String.self, forKey: .title)
        artist = try c.decode(String.self, forKey: .artist)
        artworkURL = try c.decodeIfPresent(String.self, forKey: .artworkURL)
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        youtubeVideoId = try c.decodeIfPresent(String.self, forKey: .youtubeVideoId)
        localPath = try c.decodeIfPresent(String.self, forKey: .localPath)
    }

    init(id: String, source: MusicSource = .youtube, title: String, artist: String,
         artworkURL: String? = nil, durationSec: Int = 0, youtubeVideoId: String? = nil,
         localPath: String? = nil) {
        self.id = id
        self.source = source
        self.title = title
        self.artist = artist
        self.artworkURL = artworkURL
        self.durationSec = durationSec
        self.youtubeVideoId = youtubeVideoId
        self.localPath = localPath
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(source, forKey: .source)
        try c.encode(title, forKey: .title)
        try c.encode(artist, forKey: .artist)
        try c.encodeIfPresent(artworkURL, forKey: .artworkURL)
        try c.encode(durationSec, forKey: .durationSec)
        try c.encodeIfPresent(youtubeVideoId, forKey: .youtubeVideoId)
        try c.encodeIfPresent(localPath, forKey: .localPath)
    }
}

struct SearchResult: Equatable {
    var tracks: [Track]
    var message: String? = nil
}
