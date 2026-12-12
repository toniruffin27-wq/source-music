import AVFoundation
import Foundation

enum SaveResult: Equatable {
    case saved(String)
    case denied(String)
    case failed(String)
}

/// Persists protected media for a manifest; returns the private location.
protocol SegmentPersisting: AnyObject {
    func persist(manifest: OfflineManifest) async throws -> String
    func remove(trackId: String)
}

protocol RenewalScheduling: AnyObject {
    func ensureScheduled()
}

/// Production: AVAssetDownloadURLSession stores FairPlay-protected HLS segments in the app's private container;
/// the persistable keys live in Application Support/offline_drm (NSFileProtectionComplete).
final class HLSSegmentPersister: NSObject, SegmentPersisting, AVAssetDownloadDelegate {
    private let keyCache: FairPlayLicenseCache
    private lazy var session: AVAssetDownloadURLSession = AVAssetDownloadURLSession(
        configuration: .background(withIdentifier: "com.sourcemusic.app.offline"),
        assetDownloadDelegate: self,
        delegateQueue: OperationQueue.main
    )

    init(keyCache: FairPlayLicenseCache) {
        self.keyCache = keyCache
        super.init()
    }

    func persist(manifest: OfflineManifest) async throws -> String {
        let asset = AVURLAsset(url: manifest.manifestURL)
        keyCache.attach(asset)
        guard let task = session.makeAssetDownloadTask(
            asset: asset,
            assetTitle: manifest.trackId,
            assetArtworkData: nil,
            options: [AVAssetDownloadTaskMinimumRequiredMediaBitrateKey: 320_000]
        ) else { throw SevenDigitalError.badResponse }
        task.taskDescription = manifest.trackId
        task.resume()
        return "offline-hls:\(manifest.trackId)"
    }

    func remove(trackId: String) {
        if let path = UserDefaults.standard.string(forKey: "offline-location-\(trackId)") {
            let url = URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent(path)
            try? FileManager.default.removeItem(at: url)
        }
    }

    func urlSession(_ session: URLSession, assetDownloadTask: AVAssetDownloadTask, didFinishDownloadingTo location: URL) {
        guard let trackId = assetDownloadTask.taskDescription else { return }
        UserDefaults.standard.set(location.relativePath, forKey: "offline-location-\(trackId)")
    }
}

/// Sandbox Preview: writes a placeholder protected segment into Application Support/offline_drm.
final class SandboxSegmentPersister: SegmentPersisting {
    private let store: OfflineFileStore
    init(store: OfflineFileStore) { self.store = store }

    func persist(manifest: OfflineManifest) async throws -> String {
        try store.write(Data("sandbox-protected-segment:\(manifest.trackId)".utf8), name: "\(manifest.trackId).seg").path
    }

    func remove(trackId: String) { store.remove(name: "\(trackId).seg") }
}

/// "Save for Offline": entitlement -> /track/manifest -> protected segments + keys -> CoreData -> 30-day renewal.
final class OfflineManager {
    private let repo: SevenDigitalRepository
    private let gate: EntitlementGate
    private let metadata: MetadataStore
    private let persister: SegmentPersisting
    private let fileStore: OfflineFileStore
    private let scheduler: RenewalScheduling
    private let keyCache: FairPlayLicenseCache?
    private let now: () -> Date
    static let licenseWindow: TimeInterval = 30 * 24 * 3600

    init(repo: SevenDigitalRepository, gate: EntitlementGate, metadata: MetadataStore, persister: SegmentPersisting,
         fileStore: OfflineFileStore, scheduler: RenewalScheduling, keyCache: FairPlayLicenseCache? = nil,
         now: @escaping () -> Date = { Date() }) {
        self.repo = repo
        self.gate = gate
        self.metadata = metadata
        self.persister = persister
        self.fileStore = fileStore
        self.scheduler = scheduler
        self.keyCache = keyCache
        self.now = now
    }

    func saveForOffline(_ track: Track) async -> SaveResult {
        if case .denied(let reason) = await gate.checkSaveForOffline() { return .denied(reason) }
        do {
            let manifest = try await repo.offlineManifest(trackId: track.id)
            let path = try await persister.persist(manifest: manifest)
            metadata.saveOffline(OfflineTrackRecord(
                trackId: track.id, title: track.title, artistName: track.artistName,
                manifestURL: manifest.manifestURL.absoluteString, localPath: path,
                licenseExpiresAt: now().addingTimeInterval(TimeInterval(manifest.licenseDurationDays) * 24 * 3600),
                drmFreeOwned: false, savedAt: now()
            ))
            metadata.saveArtwork(track.artwork, ownerId: track.id)
            scheduler.ensureScheduled()
            return .saved(track.id)
        } catch {
            return .failed(error.localizedDescription)
        }
    }

    /// Owned locker tracks with a DRM-free file: kept privately (NSFileProtectionComplete), never exported.
    func saveOwned(_ item: LockerItem) async -> SaveResult {
        guard let url = item.drmFreeURL else { return await saveForOffline(item.track) }
        do {
            let data: Data
            if url.isFileURL {
                data = try Data(contentsOf: url)
            } else {
                data = try await URLSession.shared.data(from: url).0
            }
            let ext = item.formats.contains(where: { $0.uppercased() == "FLAC" }) && url.pathExtension.lowercased() == "flac" ? "flac" : "mp3"
            let saved = try fileStore.write(data, name: "owned-\(item.track.id).\(ext)")
            metadata.saveOffline(OfflineTrackRecord(
                trackId: item.track.id, title: item.track.title, artistName: item.track.artistName,
                manifestURL: url.absoluteString, localPath: saved.path, licenseExpiresAt: .distantFuture,
                drmFreeOwned: true, savedAt: now()
            ))
            return .saved(item.track.id)
        } catch {
            return .failed(error.localizedDescription)
        }
    }

    func remove(trackId: String) {
        persister.remove(trackId: trackId)
        metadata.deleteOffline(trackId: trackId)
    }

    /// Run by the BGAppRefreshTask. Returns the number of licences renewed; lapsed subscriptions are not renewed.
    func renewAllLicenses() async -> Int {
        guard await gate.checkSaveForOffline() == .allowed else { return 0 }
        var renewed = 0
        for record in metadata.offlineTracks() where !record.drmFreeOwned {
            keyCache?.renew(contentIdentifier: record.manifestURL)
            metadata.saveOffline(OfflineTrackRecord(
                trackId: record.trackId, title: record.title, artistName: record.artistName,
                manifestURL: record.manifestURL, localPath: record.localPath,
                licenseExpiresAt: now().addingTimeInterval(Self.licenseWindow),
                drmFreeOwned: false, savedAt: record.savedAt
            ))
            renewed += 1
        }
        return renewed
    }
}
