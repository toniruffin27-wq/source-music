import Foundation

protocol HTTPGetter {
    func get(_ url: URL, headers: [String: String]) async throws -> Data
}

enum CatalogError: Error, LocalizedError, Equatable {
    case http(Int)
    case api(String)
    case badURL

    var errorDescription: String? {
        switch self {
        case .http(let code): return "HTTP \(code)"
        case .api(let message): return message
        case .badURL: return "Bad URL"
        }
    }
}

struct URLSessionGetter: HTTPGetter {
    var session: URLSession = .shared

    func get(_ url: URL, headers: [String: String]) async throws -> Data {
        var req = URLRequest(url: url)
        req.timeoutInterval = 30
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        let (data, response) = try await session.data(for: req)
        // Error bodies and keys are never logged.
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            throw CatalogError.http(http.statusCode)
        }
        return data
    }
}

/// Same encoding as Java's URLEncoder (space -> '+').
func enc(_ s: String) -> String {
    let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._*")
    return (s.addingPercentEncoding(withAllowedCharacters: allowed) ?? "").replacingOccurrences(of: "%20", with: "+")
}

func decodeEntities(_ s: String) -> String {
    s.replacingOccurrences(of: "&amp;", with: "&")
        .replacingOccurrences(of: "&quot;", with: "\"")
        .replacingOccurrences(of: "&#39;", with: "'")
        .replacingOccurrences(of: "&lt;", with: "<")
        .replacingOccurrences(of: "&gt;", with: ">")
}

private func idString(_ any: Any?) -> String {
    if let n = any as? NSNumber { return n.stringValue }
    if let s = any as? String { return s }
    return ""
}

private func nonEmpty(_ any: Any?) -> String? {
    guard let s = any as? String, !s.isEmpty, s != "null" else { return nil }
    return s
}

/// One browse/search source.
protocol MusicCatalog {
    var source: MusicSource { get }
    func search(_ query: String) async throws -> SearchResult
    /// Final playable form of a track (e.g. a resolved stream URL).
    func resolve(_ track: Track) async -> Track
    /// Extra request headers for streaming this source's audio.
    func streamHeaders() -> [String: String]
}

/// YouTube Data API v3 search (10,000 units/day free; a search costs 100). Playback is IFrame-only.
struct YouTubeDataAPIClient: MusicCatalog {
    let http: HTTPGetter
    let apiKey: () -> String
    var source: MusicSource { .youtube }

    static let endpoint = "https://www.googleapis.com/youtube/v3/search"

    static func searchURL(_ query: String, key: String) -> String {
        endpoint + "?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=" + enc(query) + "&key=" + enc(key)
    }

    func search(_ query: String) async throws -> SearchResult {
        let key = apiKey().trimmingCharacters(in: .whitespacesAndNewlines)
        if key.isEmpty { return SearchResult(tracks: DemoCatalog.tracks(.youtube), isDemo: true, message: DemoCatalog.noKeyYouTube) }
        guard let url = URL(string: Self.searchURL(query, key: key)) else { throw CatalogError.badURL }
        return SearchResult(tracks: try Self.parse(try await http.get(url, headers: [:])), isDemo: false)
    }

    func resolve(_ track: Track) async -> Track { track }
    func streamHeaders() -> [String: String] { [:] }

    static func parse(_ data: Data) throws -> [Track] {
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let items = root["items"] as? [[String: Any]] else { return [] }
        return items.compactMap { item -> Track? in
            guard let idObj = item["id"] as? [String: Any], let vid = nonEmpty(idObj["videoId"]) else { return nil }
            let sn = item["snippet"] as? [String: Any] ?? [:]
            let thumbs = sn["thumbnails"] as? [String: Any]
            let art = ["high", "medium", "default"].compactMap { k in nonEmpty((thumbs?[k] as? [String: Any])?["url"]) }.first
            return Track(
                id: vid, source: .youtube,
                title: decodeEntities(sn["title"] as? String ?? "Untitled"),
                artist: decodeEntities(sn["channelTitle"] as? String ?? "YouTube"),
                artworkURL: art, youtubeVideoId: vid
            )
        }
    }
}

/// SoundCloud API search + stream (OAuth access token from Settings). Streaming only.
struct SoundCloudAPIClient: MusicCatalog {
    let http: HTTPGetter
    let token: () -> String
    var source: MusicSource { .soundcloud }

    static let endpoint = "https://api.soundcloud.com/tracks"

    static func searchURL(_ query: String) -> String { endpoint + "?q=" + enc(query) + "&limit=20&access=playable" }
    static func streamsURL(_ id: String) -> String { endpoint + "/" + enc(id) + "/streams" }
    static func authHeaders(_ token: String) -> [String: String] { ["Authorization": "OAuth " + token] }

    private var currentToken: String { token().trimmingCharacters(in: .whitespacesAndNewlines) }

    func search(_ query: String) async throws -> SearchResult {
        let t = currentToken
        if t.isEmpty { return SearchResult(tracks: DemoCatalog.tracks(.soundcloud), isDemo: true, message: DemoCatalog.noKeySoundCloud) }
        guard let url = URL(string: Self.searchURL(query)) else { throw CatalogError.badURL }
        return SearchResult(tracks: try Self.parse(try await http.get(url, headers: Self.authHeaders(t))), isDemo: false)
    }

    func resolve(_ track: Track) async -> Track {
        let t = currentToken
        if track.isDemo || t.isEmpty { return track }
        guard let url = URL(string: Self.streamsURL(track.id)),
              let data = try? await http.get(url, headers: Self.authHeaders(t)),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let stream = Self.parseStreamURL(obj) else { return track }
        var copy = track
        copy.streamURL = stream
        return copy
    }

    func streamHeaders() -> [String: String] {
        let t = currentToken
        return t.isEmpty ? [:] : Self.authHeaders(t)
    }

    static func parseStreamURL(_ o: [String: Any]) -> String? {
        ["http_mp3_128_url", "hls_mp3_128_url", "hls_aac_160_url"].compactMap { nonEmpty(o[$0]) }.first
    }

    static func parse(_ data: Data) throws -> [Track] {
        let root = try JSONSerialization.jsonObject(with: data)
        let arr: [[String: Any]]
        if let a = root as? [[String: Any]] { arr = a }
        else if let d = root as? [String: Any], let c = d["collection"] as? [[String: Any]] { arr = c }
        else { arr = [] }
        return arr.compactMap { o -> Track? in
            let id = idString(o["id"])
            if id.isEmpty { return nil }
            let user = o["user"] as? [String: Any]
            let durationMs = (o["duration"] as? NSNumber)?.intValue ?? 0
            return Track(
                id: id, source: .soundcloud,
                title: o["title"] as? String ?? "Untitled",
                artist: nonEmpty(user?["username"]) ?? "SoundCloud",
                artworkURL: nonEmpty(o["artwork_url"]),
                durationSec: durationMs / 1000,
                streamURL: nonEmpty(o["stream_url"]) ?? (endpoint + "/" + id + "/stream")
            )
        }
    }
}

/// Jamendo API v3.0: search + stream + Save for Offline when audiodownload_allowed is true.
struct JamendoAPIClient: MusicCatalog {
    let http: HTTPGetter
    let clientId: () -> String
    var source: MusicSource { .jamendo }

    static let endpoint = "https://api.jamendo.com/v3.0/tracks/"

    static func searchURL(_ query: String, clientId: String) -> String {
        endpoint + "?client_id=" + enc(clientId) + "&format=json&limit=20&search=" + enc(query) + "&audioformat=mp32"
    }

    func search(_ query: String) async throws -> SearchResult {
        let id = clientId().trimmingCharacters(in: .whitespacesAndNewlines)
        if id.isEmpty { return SearchResult(tracks: DemoCatalog.tracks(.jamendo), isDemo: true, message: DemoCatalog.noKeyJamendo) }
        guard let url = URL(string: Self.searchURL(query, clientId: id)) else { throw CatalogError.badURL }
        return SearchResult(tracks: try Self.parse(try await http.get(url, headers: [:])), isDemo: false)
    }

    func resolve(_ track: Track) async -> Track { track }
    func streamHeaders() -> [String: String] { [:] }

    static func parse(_ data: Data) throws -> [Track] {
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [] }
        if let headers = root["headers"] as? [String: Any], (headers["status"] as? String) == "failed" {
            throw CatalogError.api("Jamendo: " + ((headers["error_message"] as? String) ?? "request failed"))
        }
        let arr = root["results"] as? [[String: Any]] ?? []
        return arr.compactMap { o -> Track? in
            let id = idString(o["id"])
            if id.isEmpty { return nil }
            let duration = (o["duration"] as? NSNumber)?.intValue ?? Int(o["duration"] as? String ?? "") ?? 0
            let allowed = (o["audiodownload_allowed"] as? Bool) ?? ((o["audiodownload_allowed"] as? NSNumber)?.boolValue ?? false)
            return Track(
                id: id, source: .jamendo,
                title: o["name"] as? String ?? "Untitled",
                artist: o["artist_name"] as? String ?? "Jamendo",
                artworkURL: nonEmpty(o["image"]) ?? nonEmpty(o["album_image"]),
                durationSec: duration,
                streamURL: nonEmpty(o["audio"]),
                downloadURL: nonEmpty(o["audiodownload"]),
                downloadAllowed: allowed
            )
        }
    }
}

/// Clearly labelled Demo/Preview tracks so the app and tests work before any key is entered.
enum DemoCatalog {
    static let demoAudio = "bundle://sandbox_tone.wav"
    static let noKeyYouTube = "Demo/Preview tracks — add your YouTube Data API key in API Keys & Settings for real search."
    static let noKeySoundCloud = "Demo/Preview tracks — add your SoundCloud OAuth token in API Keys & Settings for real search."
    static let noKeyJamendo = "Demo/Preview tracks — add your Jamendo client_id in API Keys & Settings for real search."

    static func tracks(_ source: MusicSource) -> [Track] {
        switch source {
        case .youtube:
            return [Track(id: "demo-yt-1", source: .youtube, title: "Demo/Preview: Lofi Radio", artist: "Lofi Girl (YouTube)", youtubeVideoId: "jfKfPfyJRdk", isDemo: true)]
        case .soundcloud:
            return [
                Track(id: "demo-sc-1", source: .soundcloud, title: "Demo/Preview: Golden Hour Tone", artist: "Source Music Demo", durationSec: 45, streamURL: demoAudio, isDemo: true),
                Track(id: "demo-sc-2", source: .soundcloud, title: "Demo/Preview: Peach Sky Tone", artist: "Source Music Demo", durationSec: 45, streamURL: demoAudio, isDemo: true),
            ]
        case .jamendo:
            return [
                Track(id: "demo-jm-1", source: .jamendo, title: "Demo/Preview: Creative Commons Tone", artist: "Source Music Demo", durationSec: 45,
                      streamURL: demoAudio, downloadURL: demoAudio, downloadAllowed: true, isDemo: true),
                Track(id: "demo-jm-2", source: .jamendo, title: "Demo/Preview: Stream-Only Tone", artist: "Source Music Demo", durationSec: 45,
                      streamURL: demoAudio, downloadURL: nil, downloadAllowed: false, isDemo: true),
            ]
        }
    }

    /// bundle:// URLs point at resources inside the app.
    static func resolveURL(_ s: String) -> URL? {
        let prefix = "bundle://"
        if s.hasPrefix(prefix) {
            let name = String(s.dropFirst(prefix.count)) as NSString
            return Bundle.main.url(forResource: name.deletingPathExtension, withExtension: name.pathExtension)
        }
        return URL(string: s)
    }
}
