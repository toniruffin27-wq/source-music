import Foundation

/// App-private Application Support/offline_drm. Every file is written with NSFileProtectionComplete and the
/// folder is excluded from backups. Nothing here is ever exported.
final class OfflineFileStore {
    let rootDirectory: URL
    private let fileManager: FileManager

    init(rootDirectory: URL? = nil, fileManager: FileManager = .default) {
        self.fileManager = fileManager
        let base = (try? fileManager.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? fileManager.temporaryDirectory
        var root = rootDirectory ?? base.appendingPathComponent("offline_drm", isDirectory: true)
        try? fileManager.createDirectory(at: root, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.complete])
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? root.setResourceValues(values)
        self.rootDirectory = root
    }

    @discardableResult
    func write(_ data: Data, name: String) throws -> URL {
        let url = rootDirectory.appendingPathComponent(name)
        try data.write(to: url, options: [.atomic, .completeFileProtection])
        try? fileManager.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: url.path)
        return url
    }

    func read(name: String) -> Data? {
        try? Data(contentsOf: rootDirectory.appendingPathComponent(name))
    }

    func remove(name: String) {
        try? fileManager.removeItem(at: rootDirectory.appendingPathComponent(name))
    }

    func protection(ofFileNamed name: String) -> FileProtectionType? {
        let attributes = try? fileManager.attributesOfItem(atPath: rootDirectory.appendingPathComponent(name).path)
        return attributes?[.protectionKey] as? FileProtectionType
    }
}
