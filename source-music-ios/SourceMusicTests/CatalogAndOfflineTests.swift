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
        XCTAssertEqual(r.tracks.count, 1)
        let t = r.tracks[0]
        XCTAssertEqual(t.source, .youtube)
        XCTAssertEqual(t.youtubeVideoId, "vid1")
        XCTAssertEqual(t.title, "Song & Dance")
        XCTAssertNil(t.localPath)
        XCTAssertTrue(http.urls[0].contains("key=KEY"))
    }

    func testNoKeyReturnsClearMessageWithoutNetwork() async throws {
        let http = RecordingHTTP("{}")
        let r = try await YouTubeDataAPIClient(http: http, apiKey: { " " }).search("x")
        XCTAssertTrue(r.tracks.isEmpty)
        XCTAssertTrue(r.message?.hasPrefix("Paste a YouTube Music link") ?? false)
        XCTAssertTrue(http.urls.isEmpty, "no network call without a key")
    }

    func testPastedYouTubeMusicLinkPlaysWithoutAnyAPIKey() async throws {
        let http = RecordingHTTP("{}")
        let client = YouTubeDataAPIClient(http: http, apiKey: { "" })
        for link in [
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD",
            "https://youtu.be/dQw4w9WgXcQ",
            "dQw4w9WgXcQ",
        ] {
            let r = try await client.search(link)
            XCTAssertEqual(r.tracks.count, 1, link)
            XCTAssertEqual(r.tracks.first?.youtubeVideoId, "dQw4w9WgXcQ")
            XCTAssertEqual(r.tracks.first?.source, .youtube)
        }
        XCTAssertNil(YouTubeLink.videoId("https://example.com/watch?v=dQw4w9WgXcQ"))
        XCTAssertTrue(http.urls.isEmpty)
    }

    func testBlankQueryWithKeyDoesNotCallNetwork() async throws {
        let http = RecordingHTTP("{}")
        let r = try await YouTubeDataAPIClient(http: http, apiKey: { "KEY" }).search("  ")
        XCTAssertTrue(r.tracks.isEmpty)
        XCTAssertEqual(r.message, "Type a song, artist or album, or paste a YouTube Music link.")
        XCTAssertTrue(http.urls.isEmpty)
    }

    func testOnlyYouTubeCatalogAndDefaultKey() async throws {
        let keys = InMemoryAPIKeyStore()
        let http = RecordingHTTP(#"{"items":[]}"#)
        let catalogs = AppContainer.catalogs(http: http, keys: keys, defaults: .init(youTube: "DEF_YT"))
        XCTAssertEqual(Array(catalogs.keys), [.youtube])
        _ = try await catalogs[.youtube]!.search("a")
        XCTAssertTrue(http.urls[0].contains("key=DEF_YT"))
        keys.youTubeAPIKey = "MINE"
        _ = try await catalogs[.youtube]!.search("a")
        XCTAssertTrue(http.urls[1].contains("key=MINE"))
    }
}

@MainActor
final class OfflineLibraryTests: XCTestCase {
    func testSavesMetadataOnlyAndSurvivesRestart() async throws {
        let dir = Fixtures.tempDir()
        let lib = OfflineLibrary(dir: dir)
        let saved = try await lib.save(Fixtures.tracks[0])
        XCTAssertNil(saved.localPath, "new saves must not claim a downloaded file")
        XCTAssertEqual(lib.tracks.count, 1)

        let reopened = OfflineLibrary(dir: dir)
        XCTAssertEqual(reopened.tracks.count, 1)
        XCTAssertEqual(reopened.tracks[0].key, saved.key)
        reopened.remove(saved)
        XCTAssertTrue(reopened.tracks.isEmpty)
    }

    func testDuplicateSaveIsDeduplicated() async throws {
        let lib = OfflineLibrary(dir: Fixtures.tempDir())
        _ = try await lib.save(Fixtures.tracks[0])
        _ = try await lib.save(Fixtures.tracks[0])
        XCTAssertEqual(lib.tracks.count, 1)
    }

    func testPreservesLegacyOfflineFileAndRemovesItOnExplicitRemove() async throws {
        let dir = Fixtures.tempDir()
        let audio = try Fixtures.writeLegacyLibrary(dir: dir, id: "legacy1")
        let lib = OfflineLibrary(dir: dir)
        let legacy = try XCTUnwrap(lib.tracks.first)
        XCTAssertEqual(legacy.id, "legacy1")
        XCTAssertEqual(legacy.localPath, audio.path)
        XCTAssertTrue(legacy.isLocalAudioFile)
        XCTAssertTrue(legacy.canSaveToLibrary)

        lib.remove(legacy)
        XCTAssertFalse(FileManager.default.fileExists(atPath: audio.path))
        XCTAssertTrue(lib.tracks.isEmpty)
    }

    func testMissingLegacyFileKeepsBookmarkWithoutClaimingOffline() async throws {
        let dir = Fixtures.tempDir()
        let audio = try Fixtures.writeLegacyLibrary(dir: dir, id: "legacy2")
        try FileManager.default.removeItem(at: audio)
        let lib = OfflineLibrary(dir: dir)
        let bookmark = try XCTUnwrap(lib.tracks.first)
        XCTAssertNil(bookmark.localPath)
        XCTAssertEqual(bookmark.title, "Legacy Song")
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
