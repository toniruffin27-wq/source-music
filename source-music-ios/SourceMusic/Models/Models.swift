import Foundation

/// 7digital artwork URLs carry a size suffix (..._200.jpg). Every size is derived from one URL.
struct Artwork: Hashable, Codable {
    let small200: URL?
    let large600: URL?
    let xl1200: URL?

    static let empty = Artwork(small200: nil, large600: nil, xl1200: nil)

    static func fromAnySize(_ raw: String) -> Artwork {
        guard !raw.isEmpty else { return .empty }
        func sized(_ px: Int) -> URL? {
            guard let regex = try? NSRegularExpression(pattern: "_(\\d+)\\.(jpg|jpeg|png)$", options: [.caseInsensitive]) else {
                return URL(string: raw)
            }
            let range = NSRange(raw.startIndex..., in: raw)
            let replaced = regex.stringByReplacingMatches(in: raw, options: [], range: range, withTemplate: "_\(px).$2")
            return URL(string: replaced)
        }
        return Artwork(small200: sized(200), large600: sized(600), xl1200: sized(1200))
    }
}

struct Track: Identifiable, Hashable, Codable {
    let id: String
    let title: String
    let artistId: String
    let artistName: String
    let releaseId: String
    let releaseTitle: String
    let durationSeconds: Int
    let explicit: Bool
    let priceTier: String
    let artwork: Artwork
}

struct Release: Identifiable, Hashable {
    let id: String
    let title: String
    let artistName: String
    let explicit: Bool
    let priceTier: String
    let artwork: Artwork
}

struct Artist: Identifiable, Hashable {
    let id: String
    let name: String
    let artwork: Artwork
}

enum SearchItem: Identifiable, Hashable {
    case track(Track)
    case release(Release)
    case artist(Artist)

    var id: String {
        switch self {
        case .track(let t): return "track-\(t.id)"
        case .release(let r): return "release-\(r.id)"
        case .artist(let a): return "artist-\(a.id)"
        }
    }
}

struct SearchPage {
    let items: [SearchItem]
    let page: Int
    let pageSize: Int
    let totalItems: Int
    var hasMore: Bool { page * pageSize < totalItems }
}

enum SubscriptionStatus: String {
    case active, lapsed, none
}

struct Subscription: Equatable {
    let status: SubscriptionStatus
    var planName: String = ""
}

enum DRMKind: String, Codable {
    case none, fairPlay
}

/// A playable stream. Previews are capped at maxDuration (30 s).
struct StreamGrant: Equatable {
    let trackId: String
    let url: URL
    let isPreview: Bool
    var maxDuration: TimeInterval?
    var drm: DRMKind = .none
    var licenseURL: URL?
}

/// /track/manifest result for Save for Offline.
struct OfflineManifest: Equatable {
    let trackId: String
    let manifestURL: URL
    let drm: DRMKind
    let licenseURL: URL?
    var licenseDurationDays: Int = 30
}

struct LockerItem: Identifiable, Hashable {
    let track: Track
    let formats: [String]
    let drmFreeURL: URL?
    var id: String { track.id }
}

struct RadioStation: Identifiable, Hashable {
    let id: String
    let name: String
    let seedDescription: String
}

let previewLimitSeconds: TimeInterval = 30
let sevenDigitalPageSize = 50

func formatDuration(_ seconds: Int) -> String {
    let s = max(0, seconds)
    if s >= 3600 { return String(format: "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60) }
    return String(format: "%d:%02d", s / 60, s % 60)
}
