import Foundation

/// The single content backend contract: live 7digital client or the Sandbox Preview provider.
protocol SevenDigitalRepository: AnyObject {
    var isSandboxPreview: Bool { get }
    /// GET /search?type=track,release,artist
    func search(query: String, page: Int, pageSize: Int) async throws -> SearchPage
    /// GET /user/subscription
    func subscription() async throws -> Subscription
    /// 30 s HLS/AAC 320 kbps preview
    func previewStream(trackId: String) async throws -> StreamGrant
    /// GET /track/stream (full-track HLS, subscribers)
    func fullStream(trackId: String) async throws -> StreamGrant
    /// GET /track/manifest (DRM) for Save for Offline
    func offlineManifest(trackId: String) async throws -> OfflineManifest
    /// GET /user/purchases
    func purchases() async throws -> [LockerItem]
    /// GET /user/locker
    func locker() async throws -> [LockerItem]
    func artistBio(artistId: String) async throws -> String?
    func releaseReview(releaseId: String) async throws -> String?
    func radioStations() async throws -> [RadioStation]
    func radioTracks(stationId: String) async throws -> [Track]
}

enum SevenDigitalError: Error, Equatable {
    case http(Int)
    case notSignedIn
    case badResponse
}

/// Live 7digital client: consumer key + shop id on every call, OAuth bearer token on user endpoints.
final class RemoteSevenDigitalRepository: SevenDigitalRepository {
    let isSandboxPreview = false
    private let config: AppConfig
    private let auth: AuthManager
    private let session: URLSession

    init(config: AppConfig, auth: AuthManager, session: URLSession = .shared) {
        self.config = config
        self.auth = auth
        self.session = session
    }

    private func get(_ path: String, _ params: [String: String] = [:], user: Bool = false) async throws -> [String: Any] {
        let base = config.apiBaseURL.absoluteString.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard var components = URLComponents(string: base + path) else { throw SevenDigitalError.badResponse }
        var items = [
            URLQueryItem(name: "oauth_consumer_key", value: config.consumerKey),
            URLQueryItem(name: "shopId", value: config.shopId),
        ]
        items += params.sorted(by: { $0.key < $1.key }).map { URLQueryItem(name: $0.key, value: $0.value) }
        components.queryItems = items
        guard let url = components.url else { throw SevenDigitalError.badResponse }
        var request = URLRequest(url: url)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if user {
            guard let token = await auth.validAccessToken() else { throw SevenDigitalError.notSignedIn }
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        let (data, response) = try await session.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else { throw SevenDigitalError.http(status) }
        return ((try? JSONSerialization.jsonObject(with: data)) as? [String: Any]) ?? [:]
    }

    func search(query: String, page: Int, pageSize: Int) async throws -> SearchPage {
        let json = try await get("/search", ["q": query, "type": "track,release,artist", "page": "\(page)", "pageSize": "\(pageSize)"])
        return SevenDigitalParser.searchPage(json, page: page, pageSize: pageSize)
    }

    func subscription() async throws -> Subscription {
        guard await auth.validAccessToken() != nil else { return Subscription(status: .none) }
        return SevenDigitalParser.subscription(try await get("/user/subscription", user: true))
    }

    func previewStream(trackId: String) async throws -> StreamGrant {
        let json = try await get("/track/preview", ["trackId": trackId, "format": "hls-aac-320"])
        let urlString = ((json["preview"] as? [String: Any])?["url"] as? String) ?? (json["url"] as? String) ?? ""
        guard let url = URL(string: urlString) else { throw SevenDigitalError.badResponse }
        return StreamGrant(trackId: trackId, url: url, isPreview: true, maxDuration: previewLimitSeconds)
    }

    func fullStream(trackId: String) async throws -> StreamGrant {
        let json = try await get("/track/stream", ["trackId": trackId, "format": "hls"], user: true)
        let stream = (json["stream"] as? [String: Any]) ?? json
        guard let url = URL(string: stream["url"] as? String ?? "") else { throw SevenDigitalError.badResponse }
        let drm = stream["drm"] as? [String: Any]
        return StreamGrant(
            trackId: trackId, url: url, isPreview: false, maxDuration: nil,
            drm: drm == nil ? .none : .fairPlay,
            licenseURL: URL(string: drm?["licenseUrl"] as? String ?? "")
        )
    }

    func offlineManifest(trackId: String) async throws -> OfflineManifest {
        let json = try await get("/track/manifest", ["trackId": trackId, "drm": "fairplay"], user: true)
        let manifest = (json["manifest"] as? [String: Any]) ?? json
        guard let url = URL(string: manifest["url"] as? String ?? "") else { throw SevenDigitalError.badResponse }
        let drm = manifest["drm"] as? [String: Any]
        return OfflineManifest(
            trackId: trackId, manifestURL: url, drm: .fairPlay,
            licenseURL: URL(string: (drm?["licenseUrl"] as? String) ?? (manifest["licenseUrl"] as? String) ?? ""),
            licenseDurationDays: (manifest["licenseDurationDays"] as? Int) ?? 30
        )
    }

    func purchases() async throws -> [LockerItem] {
        SevenDigitalParser.lockerItems(try await get("/user/purchases", user: true), rootKey: "purchases")
    }

    func locker() async throws -> [LockerItem] {
        SevenDigitalParser.lockerItems(try await get("/user/locker", user: true), rootKey: "locker")
    }

    func artistBio(artistId: String) async throws -> String? {
        let json = try await get("/artist/details", ["artistId": artistId, "imageSize": "600"])
        let bio = (json["artist"] as? [String: Any])?["bio"] as? String
        return (bio?.isEmpty ?? true) ? nil : bio
    }

    func releaseReview(releaseId: String) async throws -> String? {
        let json = try await get("/release/details", ["releaseId": releaseId, "imageSize": "600"])
        let review = (json["release"] as? [String: Any])?["review"] as? String
        return (review?.isEmpty ?? true) ? nil : review
    }

    func radioStations() async throws -> [RadioStation] {
        [
            RadioStation(id: "chart", name: "Chart Radio", seedDescription: "Built from /track/chart"),
            RadioStation(id: "new", name: "New Releases Radio", seedDescription: "Built from /release/bydate"),
        ]
    }

    func radioTracks(stationId: String) async throws -> [Track] {
        let json = try await get(stationId == "new" ? "/release/bydate" : "/track/chart", ["pageSize": "50"])
        return SevenDigitalParser.searchPage(json, page: 1, pageSize: 50).items.compactMap { item in
            if case .track(let t) = item { return t }
            return nil
        }
    }
}

/// Defensive JSON mapping for 7digital responses.
enum SevenDigitalParser {
    private static func dict(_ any: Any?) -> [String: Any] { (any as? [String: Any]) ?? [:] }
    private static func string(_ any: Any?) -> String {
        if let s = any as? String { return s }
        if let n = any as? NSNumber { return n.stringValue }
        return ""
    }

    static func track(_ o: [String: Any]) -> Track {
        let release = dict(o["release"])
        let artist = o["artist"] != nil ? dict(o["artist"]) : dict(release["artist"])
        let price = dict(o["price"])
        let image = string(release["image"]).isEmpty ? string(o["image"]) : string(release["image"])
        return Track(
            id: string(o["id"]),
            title: string(o["title"]),
            artistId: string(artist["id"]),
            artistName: string(artist["name"]),
            releaseId: string(release["id"]),
            releaseTitle: string(release["title"]),
            durationSeconds: (o["duration"] as? NSNumber)?.intValue ?? 0,
            explicit: (o["explicitContent"] as? Bool) ?? false,
            priceTier: string(price["priceTier"]).isEmpty ? string(price["formattedPrice"]) : string(price["priceTier"]),
            artwork: Artwork.fromAnySize(image)
        )
    }

    static func searchPage(_ json: [String: Any], page: Int, pageSize: Int) -> SearchPage {
        let root: [String: Any] = (json["searchResults"] as? [String: Any]) ?? (json["chart"] as? [String: Any]) ?? json
        let entries = (root["searchResult"] as? [[String: Any]]) ?? (root["chartItem"] as? [[String: Any]]) ?? []
        let items: [SearchItem] = entries.compactMap { entry in
            if let t = entry["track"] as? [String: Any] { return .track(track(t)) }
            if let r = entry["release"] as? [String: Any] {
                return .release(Release(
                    id: string(r["id"]), title: string(r["title"]),
                    artistName: string(dict(r["artist"])["name"]),
                    explicit: (r["explicitContent"] as? Bool) ?? false,
                    priceTier: string(dict(r["price"])["priceTier"]),
                    artwork: Artwork.fromAnySize(string(r["image"]))
                ))
            }
            if let a = entry["artist"] as? [String: Any] {
                return .artist(Artist(id: string(a["id"]), name: string(a["name"]), artwork: Artwork.fromAnySize(string(a["image"]))))
            }
            return nil
        }
        return SearchPage(
            items: items,
            page: (root["page"] as? NSNumber)?.intValue ?? page,
            pageSize: (root["pageSize"] as? NSNumber)?.intValue ?? pageSize,
            totalItems: (root["totalItems"] as? NSNumber)?.intValue ?? items.count
        )
    }

    static func subscription(_ json: [String: Any]) -> Subscription {
        let s = (json["subscription"] as? [String: Any]) ?? json
        switch string(s["status"]).lowercased() {
        case "active", "trial": return Subscription(status: .active, planName: string(s["planName"]))
        case "lapsed", "expired", "cancelled", "suspended": return Subscription(status: .lapsed, planName: string(s["planName"]))
        default: return Subscription(status: .none)
        }
    }

    static func lockerItems(_ json: [String: Any], rootKey: String) -> [LockerItem] {
        let root = (json[rootKey] as? [String: Any]) ?? json
        let entries = (root["lockerRelease"] as? [[String: Any]]) ?? (root["purchase"] as? [[String: Any]]) ?? (root["items"] as? [[String: Any]]) ?? []
        var out: [LockerItem] = []
        for entry in entries {
            let tracks = (entry["lockerTracks"] as? [[String: Any]]) ?? [entry]
            for t in tracks {
                let trackJSON = (t["track"] as? [String: Any]) ?? t
                var formats: [String] = []
                var drmFree: URL?
                for file in (t["downloadUrls"] as? [[String: Any]]) ?? [] {
                    let fmt = string(dict(file["format"])["fileFormat"])
                    formats.append(fmt)
                    if drmFree == nil, ["MP3", "FLAC"].contains(fmt.uppercased()) { drmFree = URL(string: string(file["url"])) }
                }
                out.append(LockerItem(track: track(trackJSON), formats: formats, drmFreeURL: drmFree))
            }
        }
        return out
    }
}
