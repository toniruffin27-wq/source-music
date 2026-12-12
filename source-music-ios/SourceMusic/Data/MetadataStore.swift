import CoreData
import Foundation

struct OfflineTrackRecord: Identifiable, Equatable {
    let trackId: String
    let title: String
    let artistName: String
    let manifestURL: String
    let localPath: String
    let licenseExpiresAt: Date
    let drmFreeOwned: Bool
    let savedAt: Date
    var id: String { trackId }
}

/// CoreData cache (programmatic NSManagedObjectModel, no .xcdatamodeld): artist bios, release reviews,
/// 600/1200 artwork URLs and offline catalog state. The SQLite store uses NSFileProtectionComplete.
final class MetadataStore {
    let container: NSPersistentContainer
    private let context: NSManagedObjectContext

    static let model: NSManagedObjectModel = {
        func attribute(_ name: String, _ type: NSAttributeType, optional: Bool = false) -> NSAttributeDescription {
            let a = NSAttributeDescription()
            a.name = name
            a.attributeType = type
            a.isOptional = optional
            return a
        }
        func entity(_ name: String, _ attributes: [NSAttributeDescription]) -> NSEntityDescription {
            let e = NSEntityDescription()
            e.name = name
            e.managedObjectClassName = NSStringFromClass(NSManagedObject.self)
            e.properties = attributes
            return e
        }
        let model = NSManagedObjectModel()
        model.entities = [
            entity("ArtistBio", [attribute("artistId", .stringAttributeType), attribute("text", .stringAttributeType), attribute("cachedAt", .dateAttributeType)]),
            entity("ReleaseReview", [attribute("releaseId", .stringAttributeType), attribute("text", .stringAttributeType), attribute("cachedAt", .dateAttributeType)]),
            entity("ArtworkCache", [attribute("ownerId", .stringAttributeType), attribute("url600", .stringAttributeType), attribute("url1200", .stringAttributeType), attribute("cachedAt", .dateAttributeType)]),
            entity("OfflineTrack", [
                attribute("trackId", .stringAttributeType),
                attribute("title", .stringAttributeType),
                attribute("artistName", .stringAttributeType),
                attribute("manifestURL", .stringAttributeType),
                attribute("localPath", .stringAttributeType),
                attribute("licenseExpiresAt", .dateAttributeType),
                attribute("drmFreeOwned", .booleanAttributeType),
                attribute("savedAt", .dateAttributeType),
            ]),
        ]
        return model
    }()

    init(inMemory: Bool = false) {
        container = NSPersistentContainer(name: "SourceMusic", managedObjectModel: MetadataStore.model)
        let description: NSPersistentStoreDescription
        if inMemory {
            description = NSPersistentStoreDescription()
            description.type = NSInMemoryStoreType
        } else {
            let dir = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
                ?? FileManager.default.temporaryDirectory
            description = NSPersistentStoreDescription(url: dir.appendingPathComponent("SourceMusic.sqlite"))
            description.setOption(FileProtectionType.complete as NSObject, forKey: NSPersistentStoreFileProtectionKey)
        }
        container.persistentStoreDescriptions = [description]
        container.loadPersistentStores { _, error in
            if let error = error { NSLog("Source Music store failed to load: \(error)") }
        }
        context = container.newBackgroundContext()
        context.mergePolicy = NSMergeByPropertyObjectTrumpMergePolicy
    }

    private func fetch(_ entity: String, key: String, value: String) -> NSManagedObject? {
        let request = NSFetchRequest<NSManagedObject>(entityName: entity)
        request.predicate = NSPredicate(format: "%K == %@", key, value)
        request.fetchLimit = 1
        return (try? context.fetch(request))?.first
    }

    private func upsert(_ entity: String, key: String, value: String, fields: [String: Any]) {
        context.performAndWait {
            let object = fetch(entity, key: key, value: value) ?? NSEntityDescription.insertNewObject(forEntityName: entity, into: context)
            object.setValue(value, forKey: key)
            for (k, v) in fields { object.setValue(v, forKey: k) }
            try? context.save()
        }
    }

    func cachedText(entity: String, key: String, id: String, maxAge: TimeInterval) -> String? {
        var result: String?
        context.performAndWait {
            if let o = fetch(entity, key: key, value: id),
               let cachedAt = o.value(forKey: "cachedAt") as? Date,
               Date().timeIntervalSince(cachedAt) < maxAge {
                result = o.value(forKey: "text") as? String
            }
        }
        return result
    }

    func saveArtistBio(_ text: String, artistId: String) {
        upsert("ArtistBio", key: "artistId", value: artistId, fields: ["text": text, "cachedAt": Date()])
    }

    func saveReleaseReview(_ text: String, releaseId: String) {
        upsert("ReleaseReview", key: "releaseId", value: releaseId, fields: ["text": text, "cachedAt": Date()])
    }

    func saveArtwork(_ artwork: Artwork, ownerId: String) {
        upsert("ArtworkCache", key: "ownerId", value: ownerId, fields: [
            "url600": artwork.large600?.absoluteString ?? "",
            "url1200": artwork.xl1200?.absoluteString ?? "",
            "cachedAt": Date(),
        ])
    }

    func saveOffline(_ r: OfflineTrackRecord) {
        upsert("OfflineTrack", key: "trackId", value: r.trackId, fields: [
            "title": r.title, "artistName": r.artistName, "manifestURL": r.manifestURL, "localPath": r.localPath,
            "licenseExpiresAt": r.licenseExpiresAt, "drmFreeOwned": r.drmFreeOwned, "savedAt": r.savedAt,
        ])
    }

    func offlineTracks() -> [OfflineTrackRecord] {
        var out: [OfflineTrackRecord] = []
        context.performAndWait {
            let request = NSFetchRequest<NSManagedObject>(entityName: "OfflineTrack")
            request.sortDescriptors = [NSSortDescriptor(key: "savedAt", ascending: false)]
            out = ((try? context.fetch(request)) ?? []).map { o in
                OfflineTrackRecord(
                    trackId: o.value(forKey: "trackId") as? String ?? "",
                    title: o.value(forKey: "title") as? String ?? "",
                    artistName: o.value(forKey: "artistName") as? String ?? "",
                    manifestURL: o.value(forKey: "manifestURL") as? String ?? "",
                    localPath: o.value(forKey: "localPath") as? String ?? "",
                    licenseExpiresAt: o.value(forKey: "licenseExpiresAt") as? Date ?? .distantPast,
                    drmFreeOwned: o.value(forKey: "drmFreeOwned") as? Bool ?? false,
                    savedAt: o.value(forKey: "savedAt") as? Date ?? .distantPast
                )
            }
        }
        return out
    }

    func offlineTrack(id: String) -> OfflineTrackRecord? { offlineTracks().first(where: { $0.trackId == id }) }

    func deleteOffline(trackId: String) {
        context.performAndWait {
            if let o = fetch("OfflineTrack", key: "trackId", value: trackId) {
                context.delete(o)
                try? context.save()
            }
        }
    }
}

/// Read-through cache for bios/reviews over the repository.
final class MetadataCache {
    private let repo: SevenDigitalRepository
    private let store: MetadataStore
    private let maxAge: TimeInterval = 7 * 24 * 3600

    init(repo: SevenDigitalRepository, store: MetadataStore) {
        self.repo = repo
        self.store = store
    }

    func artistBio(_ artistId: String) async -> String? {
        if let cached = store.cachedText(entity: "ArtistBio", key: "artistId", id: artistId, maxAge: maxAge) { return cached }
        guard let fresh = try? await repo.artistBio(artistId: artistId) else { return nil }
        store.saveArtistBio(fresh, artistId: artistId)
        return fresh
    }

    func releaseReview(_ releaseId: String) async -> String? {
        if let cached = store.cachedText(entity: "ReleaseReview", key: "releaseId", id: releaseId, maxAge: maxAge) { return cached }
        guard let fresh = try? await repo.releaseReview(releaseId: releaseId) else { return nil }
        store.saveReleaseReview(fresh, releaseId: releaseId)
        return fresh
    }
}
