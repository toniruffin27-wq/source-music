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

private func nonEmpty(_ any: Any?) -> String? {
    guard let s = any as? String, !s.isEmpty, s != "null" else { return nil }
    return s
}

/// One search catalog. Source Music ships only the YouTube Music path.
protocol MusicCatalog {
    var source: MusicSource { get }
    func search(_ query: String) async throws -> SearchResult
}

/// YouTube Data API v3 search (10,000 units/day free; a search costs 100). Playback is IFrame-only.
struct YouTubeDataAPIClient: MusicCatalog {
    let http: HTTPGetter
    let apiKey: () -> String
    var source: MusicSource { .youtube }

    static let endpoint = "https://www.googleapis.com/youtube/v3/search"
    static let noKeyMessage = "Paste a YouTube Music link or video id to play it here, or add a free YouTube Data API key in Settings to search. YouTube Music controls playback and downloads."

    static func searchURL(_ query: String, key: String) -> String {
        endpoint + "?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=" + enc(query) + "&key=" + enc(key)
    }

    func search(_ query: String) async throws -> SearchResult {
        // Zero-key path: a pasted YouTube Music link or video id plays in the official IFrame Player.
        if let track = YouTubeLink.track(query) { return SearchResult(tracks: [track]) }
        let key = apiKey().trimmingCharacters(in: .whitespacesAndNewlines)
        if key.isEmpty { return SearchResult(tracks: [], message: Self.noKeyMessage) }
        if query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return SearchResult(tracks: [], message: "Type a song, artist or album, or paste a YouTube Music link.")
        }
        guard let url = URL(string: Self.searchURL(query, key: key)) else { throw CatalogError.badURL }
        return SearchResult(tracks: try Self.parse(try await http.get(url, headers: [:])))
    }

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
                artist: decodeEntities(sn["channelTitle"] as? String ?? "YouTube Music"),
                artworkURL: art, youtubeVideoId: vid
            )
        }
    }
}

/// Parses YouTube / YouTube Music links and raw 11-character video ids without any API key.
enum YouTubeLink {
    private static let hosts: Set<String> = ["youtu.be", "www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com"]

    static func valid(_ s: String) -> Bool {
        s.range(of: "^[A-Za-z0-9_-]{11}$", options: .regularExpression) != nil
    }

    static func videoId(_ input: String) -> String? {
        let s = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if valid(s) { return s }
        guard let c = URLComponents(string: s), let host = c.host?.lowercased(), hosts.contains(host) else { return nil }
        if host == "youtu.be" {
            let id = c.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            return valid(id) ? id : nil
        }
        guard let id = c.queryItems?.first(where: { $0.name == "v" })?.value else { return nil }
        return valid(id) ? id : nil
    }

    static func track(_ input: String) -> Track? {
        guard let id = videoId(input) else { return nil }
        return Track(id: id, source: .youtube, title: "YouTube Music video", artist: "YouTube Music", youtubeVideoId: id)
    }
}
