import Foundation

/// Sandbox Preview provider: used when SEVEN_DIGITAL_CONSUMER_KEY is blank so the UI and the automated
/// Search -> Play -> Save for Offline round-trip work before 7digital sandbox keys are added. No network.
final class SandboxPreviewRepository: SevenDigitalRepository {
    let isSandboxPreview = true
    var subscriptionStatus: SubscriptionStatus
    let catalog: [Track]
    private let audioURL: URL

    init(subscriptionStatus: SubscriptionStatus = .active, bundle: Bundle = .main) {
        self.subscriptionStatus = subscriptionStatus
        self.audioURL = bundle.url(forResource: "sandbox_tone", withExtension: "wav")
            ?? URL(fileURLWithPath: "/dev/null")
        let words = ["Peach Sky", "Morning Light", "Golden Hour", "Sky Bridge", "Ember Road", "Quiet Tide", "North Star", "Velvet Rain"]
        let artists = ["Sandbox Ensemble", "Preview Trio", "Demo Collective"]
        self.catalog = (1...120).map { i in
            let a = i % artists.count
            return Track(
                id: "sandbox-track-\(i)",
                title: "\(words[i % words.count]) \(i)",
                artistId: "sandbox-artist-\(a)",
                artistName: artists[a],
                releaseId: "sandbox-release-\(i / 10)",
                releaseTitle: "Sandbox Sessions Vol. \(i / 10 + 1)",
                durationSeconds: 150 + (i * 7) % 120,
                explicit: i % 5 == 0,
                priceTier: i % 3 == 0 ? "Tier B" : "Tier A",
                artwork: Artwork.fromAnySize("https://artwork.sandbox.invalid/sleeve/\(i)_200.jpg")
            )
        }
    }

    func track(id: String) -> Track? { catalog.first(where: { $0.id == id }) }

    func search(query: String, page: Int, pageSize: Int) async throws -> SearchPage {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        let tracks = catalog.filter { q.isEmpty || $0.title.lowercased().contains(q) || $0.artistName.lowercased().contains(q) }
        var seenReleases = Set<String>()
        var releases: [SearchItem] = []
        var seenArtists = Set<String>()
        var artists: [SearchItem] = []
        for t in tracks {
            if seenReleases.insert(t.releaseId).inserted {
                releases.append(.release(Release(id: t.releaseId, title: t.releaseTitle, artistName: t.artistName, explicit: false, priceTier: "Tier A", artwork: t.artwork)))
            }
            if seenArtists.insert(t.artistId).inserted {
                artists.append(.artist(Artist(id: t.artistId, name: t.artistName, artwork: t.artwork)))
            }
        }
        let all: [SearchItem] = tracks.map { .track($0) } + releases + artists
        let from = min((page - 1) * pageSize, all.count)
        let to = min(from + pageSize, all.count)
        return SearchPage(items: Array(all[from..<to]), page: page, pageSize: pageSize, totalItems: all.count)
    }

    func subscription() async throws -> Subscription { Subscription(status: subscriptionStatus, planName: "Sandbox Preview Plan") }

    func previewStream(trackId: String) async throws -> StreamGrant {
        StreamGrant(trackId: trackId, url: audioURL, isPreview: true, maxDuration: previewLimitSeconds)
    }

    func fullStream(trackId: String) async throws -> StreamGrant {
        StreamGrant(trackId: trackId, url: audioURL, isPreview: false)
    }

    func offlineManifest(trackId: String) async throws -> OfflineManifest {
        OfflineManifest(trackId: trackId, manifestURL: audioURL, drm: .none, licenseURL: nil)
    }

    func purchases() async throws -> [LockerItem] {
        catalog.prefix(3).map { LockerItem(track: $0, formats: ["MP3 320", "FLAC"], drmFreeURL: audioURL) }
    }

    func locker() async throws -> [LockerItem] { try await purchases() }
    func artistBio(artistId: String) async throws -> String? { "Sandbox Preview biography for \(artistId)." }
    func releaseReview(releaseId: String) async throws -> String? { "Sandbox Preview review for \(releaseId)." }

    func radioStations() async throws -> [RadioStation] {
        [
            RadioStation(id: "sandbox-radio-1", name: "Peach Sky Radio", seedDescription: "Warm sandbox picks"),
            RadioStation(id: "sandbox-radio-2", name: "Night Drive", seedDescription: "Low-key sandbox tracks"),
        ]
    }

    func radioTracks(stationId: String) async throws -> [Track] {
        stationId.hasSuffix("1") ? Array(catalog.prefix(10)) : Array(catalog.dropFirst(10).prefix(10))
    }
}
