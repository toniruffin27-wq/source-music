import XCTest
@testable import SourceMusic

final class CatalogClientsTests: XCTestCase {
    func testYouTubeSearchURLMatchesDataAPIv3() {
        XCTAssertEqual(YouTubeDataAPIClient.searchURL("lofi beats", key: "K1"),
                       "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoCategoryId=10&maxResults=20&q=lofi+beats&key=K1")
    }

    func testYouTubeParsesVideosWithoutStreamURLs() async throws {
        let json = #"{"items":[{"id":{"kind":"youtube#video","videoId":"vid1"},"snippet":{"title":"Song &amp; Dance","channelTitle":"Chan","thumbnails":{"high":{"url":"https://i.ytimg.com/vi/vid1/hq.jpg"}}}},{"id":{"kind":"youtube#channel"}}]}"#
        let http = RecordingHTTP(json)
        let r = try await YouTubeDataAPIClient(http: http, apiKey: { "KEY" }).search("song")
        XCTAssertFalse(r.isDemo)
        XCTAssertEqual(r.tracks.count, 1)
        XCTAssertEqual(r.tracks[0].youtubeVideoId, "vid1")
        XCTAssertEqual(r.tracks[0].title, "Song & Dance")
        XCTAssertNil(r.tracks[0].streamURL)
        XCTAssertTrue(http.urls[0].contains("key=KEY"))
    }

    func testNoKeyFallsBackToLabelledDemoTracks() async throws {
        let http = RecordingHTTP("{}")
        let results = [
            try await YouTubeDataAPIClient(http: http, apiKey: { "" }).search("x"),
            try await SoundCloudAPIClient(http: http, token: { " " }).search("x"),
            try await JamendoAPIClient(http: http, clientId: { "" }).search("x"),
        ]
        for r in results {
            XCTAssertTrue(r.isDemo)
            XCTAssertFalse(r.tracks.isEmpty)
            XCTAssertTrue(r.tracks.allSatisfy { $0.isDemo && $0.title.hasPrefix("Demo/Preview") })
            XCTAssertTrue(r.message?.hasPrefix("Demo/Preview") ?? false)
        }
        XCTAssertTrue(http.urls.isEmpty, "no network call without a key")
    }

    func testDefaultKeysAreUsedOnlyWhenUserKeyIsBlank() async throws {
        let keys = InMemoryAPIKeyStore()
        let http = RecordingHTTP(#"{"items":[],"results":[]}"#)
        let catalogs = AppContainer.catalogs(http: http, keys: keys, defaults: .init(youTube: "DEF_YT", jamendo: "DEF_JM"))
        _ = try await catalogs[.youtube]!.search("a")
        _ = try await catalogs[.jamendo]!.search("a")
        XCTAssertTrue(http.urls[0].contains("key=DEF_YT"))
        XCTAssertTrue(http.urls[1].contains("client_id=DEF_JM"))
        keys.youTubeAPIKey = "MINE"
        _ = try await catalogs[.youtube]!.search("a")
        XCTAssertTrue(http.urls[2].contains("key=MINE"))
    }

    func testSoundCloudSearchSendsOAuthAndParsesCollection() async throws {
        let json = #"{"collection":[{"id":123,"title":"Wave","duration":185000,"artwork_url":"https://i1.sndcdn.com/a.jpg","user":{"username":"dj"}}]}"#
        let http = RecordingHTTP(json)
        let r = try await SoundCloudAPIClient(http: http, token: { "TOKEN" }).search("wave")
        XCTAssertEqual(http.urls[0], "https://api.soundcloud.com/tracks?q=wave&limit=20&access=playable")
        XCTAssertEqual(http.headers[0]["Authorization"], "OAuth TOKEN")
        let t = try XCTUnwrap(r.tracks.first)
        XCTAssertEqual(t.durationSec, 185)
        XCTAssertEqual(t.artist, "dj")
        XCTAssertEqual(t.streamURL, "https://api.soundcloud.com/tracks/123/stream")
        XCTAssertFalse(t.canSaveOffline)
    }

    func testSoundCloudResolvesStreams() async throws {
        let http = RecordingHTTP(#"{"http_mp3_128_url":"https://cf-media.sndcdn.com/x.mp3","hls_mp3_128_url":"https://h/x.m3u8"}"#)
        let c = SoundCloudAPIClient(http: http, token: { "T" })
        let t = try SoundCloudAPIClient.parse(Data(#"[{"id":7,"title":"A"}]"#.utf8))[0]
        let resolved = await c.resolve(t)
        XCTAssertEqual(resolved.streamURL, "https://cf-media.sndcdn.com/x.mp3")
        XCTAssertEqual(http.urls[0], "https://api.soundcloud.com/tracks/7/streams")
    }

    func testJamendoSearchURLAndParsing() async throws {
        XCTAssertEqual(JamendoAPIClient.searchURL("chill out", clientId: "CID"),
                       "https://api.jamendo.com/v3.0/tracks/?client_id=CID&format=json&limit=20&search=chill+out&audioformat=mp32")
        let json = #"{"headers":{"status":"success"},"results":[{"id":"1532771","name":"Free Song","duration":201,"artist_name":"Indie A","image":"https://usercontent.jamendo.com/a.jpg","audio":"https://prod-1.storage.jamendo.com/?trackid=1532771&format=mp32","audiodownload":"https://prod-1.storage.jamendo.com/download/track/1532771/mp32/","audiodownload_allowed":true},{"id":"2","name":"Locked","duration":90,"artist_name":"Indie B","image":"","audio":"https://a/2","audiodownload":"https://d/2","audiodownload_allowed":false}]}"#
        let tracks = try await JamendoAPIClient(http: RecordingHTTP(json), clientId: { "CID" }).search("free").tracks
        XCTAssertEqual(tracks.count, 2)
        XCTAssertTrue(tracks[0].canSaveOffline)
        XCTAssertEqual(tracks[0].durationSec, 201)
        XCTAssertFalse(tracks[1].canSaveOffline)
    }

    func testJamendoErrorHeaderThrows() {
        XCTAssertThrowsError(try JamendoAPIClient.parse(Data(#"{"headers":{"status":"failed","error_message":"bad"},"results":[]}"#.utf8)))
    }
}

@MainActor
final class OfflineLibraryTests: XCTestCase {
    func testSavesDownloadableJamendoAndSurvivesRestart() async throws {
        let dir = Fixtures.tempDir()
        let lib = OfflineLibrary(dir: dir, downloader: FakeDownloader())
        let saved = try await lib.save(DemoCatalog.tracks(.jamendo)[0])
        let path = try XCTUnwrap(saved.localPath)
        XCTAssertTrue(FileManager.default.fileExists(atPath: path))
        XCTAssertTrue(path.hasPrefix(dir.path))
        let reopened = OfflineLibrary(dir: dir, downloader: FakeDownloader())
        XCTAssertEqual(reopened.tracks.count, 1)
        reopened.remove(saved)
        XCTAssertFalse(FileManager.default.fileExists(atPath: path))
        XCTAssertTrue(reopened.tracks.isEmpty)
    }

    func testRefusesYouTubeSoundCloudAndNotAllowedJamendo() async {
        let lib = OfflineLibrary(dir: Fixtures.tempDir(), downloader: FakeDownloader())
        for t in [DemoCatalog.tracks(.youtube)[0], DemoCatalog.tracks(.soundcloud)[0], DemoCatalog.tracks(.jamendo)[1]] {
            do { try await lib.save(t); XCTFail("should refuse \(t.key)") } catch {}
        }
        XCTAssertTrue(lib.tracks.isEmpty)
    }

    func testBundledDemoToneDownloadsForReal() async throws {
        let dir = Fixtures.tempDir()
        let lib = OfflineLibrary(dir: dir, downloader: LiveDownloader())
        let saved = try await lib.save(DemoCatalog.tracks(.jamendo)[0])
        let size = (try FileManager.default.attributesOfItem(atPath: saved.localPath!)[.size] as? NSNumber)?.intValue ?? 0
        XCTAssertGreaterThan(size, 0)
    }
}

/// The repo must contain no stream-extraction tools, no removed provider, and no assistant branding.
final class ForbiddenStringsTests: XCTestCase {
    func testNoBannedStringsAnywhereInTheRepo() throws {
        let banned = ["yt" + "-dlp", "youtube" + "-dl", "7" + "digital", "seven" + "digital", "massive" + "music", "gr" + "ok", "x" + "ai"]
        let exts: Set<String> = ["kt", "kts", "swift", "md", "yml", "yaml", "xml", "xcconfig", "pro", "properties", "json", "html"]
        let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        XCTAssertTrue(FileManager.default.fileExists(atPath: root.appendingPathComponent("source-music-android").path), "repo root not found: \(root.path)")
        let skip: Set<String> = [".git", "build", ".gradle", "DerivedData", ".idea", "SourceMusic.xcodeproj", "unit.xcresult", "ui.xcresult"]
        var hits: [String] = []
        var scanned = 0
        let e = FileManager.default.enumerator(at: root, includingPropertiesForKeys: [.isDirectoryKey])
        while let url = e?.nextObject() as? URL {
            if skip.contains(url.lastPathComponent) { e?.skipDescendants(); continue }
            guard exts.contains(url.pathExtension), let text = try? String(contentsOf: url, encoding: .utf8) else { continue }
            scanned += 1
            let lower = text.lowercased()
            for b in banned where lower.contains(b) { hits.append(url.path.replacingOccurrences(of: root.path, with: "") + " -> " + b) }
        }
        XCTAssertGreaterThan(scanned, 20)
        XCTAssertTrue(hits.isEmpty, "Banned strings found: \(hits)")
    }
}
