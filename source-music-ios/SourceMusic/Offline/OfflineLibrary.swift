import Foundation

protocol Downloader {
    func download(_ url: String, to dest: URL) async throws
}

enum OfflineError: Error, LocalizedError, Equatable {
    case refused(String)
    case failed(String)

    var errorDescription: String? {
        switch self {
        case .refused(let m): return m
        case .failed(let m): return m
        }
    }
}

/// Downloads Jamendo audio (or copies the bundled demo tone).
struct LiveDownloader: Downloader {
    func download(_ url: String, to dest: URL) async throws {
        if url.hasPrefix("bundle://") {
            guard let src = DemoCatalog.resolveURL(url) else { throw OfflineError.failed("Missing bundled audio") }
            try FileManager.default.copyItem(at: src, to: dest)
            return
        }
        guard let u = URL(string: url) else { throw OfflineError.failed("Bad download URL") }
        let (tmp, response) = try await URLSession.shared.download(from: u)
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            throw OfflineError.failed("HTTP \(http.statusCode)")
        }
        try FileManager.default.moveItem(at: tmp, to: dest)
    }
}

/// Offline Library for Jamendo tracks whose artist allowed downloads. Files live in the app container with
/// iOS Data Protection (complete) and are excluded from backup. YouTube and SoundCloud are always refused.
@MainActor
final class OfflineLibrary: ObservableObject {
    @Published private(set) var tracks: [Track] = []
    let dir: URL
    private let downloader: Downloader
    private var indexURL: URL { dir.appendingPathComponent("library.json") }

    init(dir: URL, downloader: Downloader) {
        self.dir = dir
        self.downloader = downloader
        load()
    }

    func find(_ key: String) -> Track? { tracks.first { $0.key == key } }
    func isSaved(_ t: Track) -> Bool { find(t.key) != nil }

    @discardableResult
    func save(_ t: Track) async throws -> Track {
        if let refusal = Policy.offlineRefusal(t) { throw OfflineError.refused(refusal) }
        if let existing = find(t.key) { return existing }
        let fm = FileManager.default
        try fm.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.complete])
        let safe = String(t.id.filter { $0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" })
        var file = dir.appendingPathComponent("jamendo_" + safe + ".mp3")
        let part = dir.appendingPathComponent("jamendo_" + safe + ".part")
        try? fm.removeItem(at: part)
        try await downloader.download(t.downloadURL ?? "", to: part)
        let size = ((try? fm.attributesOfItem(atPath: part.path))?[.size] as? NSNumber)?.intValue ?? 0
        if size <= 0 { try? fm.removeItem(at: part); throw OfflineError.failed("Download was empty") }
        try? fm.removeItem(at: file)
        try fm.moveItem(at: part, to: file)
        try? fm.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: file.path)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? file.setResourceValues(values)
        var saved = t
        saved.localPath = file.path
        tracks.append(saved)
        persist()
        return saved
    }

    func remove(_ t: Track) {
        guard let existing = find(t.key) else { return }
        if let p = existing.localPath { try? FileManager.default.removeItem(atPath: p) }
        tracks.removeAll { $0.key == t.key }
        persist()
    }

    private func persist() {
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        if let data = try? JSONEncoder().encode(tracks) {
            try? data.write(to: indexURL, options: [.atomic, .completeFileProtection])
        }
    }

    private func load() {
        guard let data = try? Data(contentsOf: indexURL),
              let saved = try? JSONDecoder().decode([Track].self, from: data) else { return }
        tracks = saved.filter { t in t.localPath.map { FileManager.default.fileExists(atPath: $0) } ?? false }
    }
}
