import Foundation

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

/// Saved library for YouTube Music tracks. YouTube Music controls downloads, so new saves are bookmarks
/// only and never claim to be downloadable. Existing offline files saved by older app versions are
/// preserved, play from app-private storage, and are removed only on explicit user action.
@MainActor
final class OfflineLibrary: ObservableObject {
    @Published private(set) var tracks: [Track] = []
    let dir: URL
    private var indexURL: URL { dir.appendingPathComponent("library.json") }

    init(dir: URL) {
        self.dir = dir
        load()
    }

    func find(_ key: String) -> Track? { tracks.first { $0.key == key } }
    func isSaved(_ t: Track) -> Bool { find(t.key) != nil }

    /// Saves metadata only. No download is attempted and no local file path is set.
    @discardableResult
    func save(_ t: Track) async throws -> Track {
        if let existing = find(t.key) { return existing }
        let fm = FileManager.default
        try fm.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.complete])
        var saved = t
        saved.localPath = nil
        tracks.append(saved)
        try persist()
        return saved
    }

    func remove(_ t: Track) {
        guard let existing = find(t.key) else { return }
        if let p = existing.localPath { try? FileManager.default.removeItem(atPath: p) }
        tracks.removeAll { $0.key == t.key }
        try? persist()
    }

    private func persist() throws {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let data = try JSONEncoder().encode(tracks)
        try data.write(to: indexURL, options: [.atomic, .completeFileProtection])
    }

    private func load() {
        guard let data = try? Data(contentsOf: indexURL),
              let saved = try? JSONDecoder().decode([Track].self, from: data) else { return }
        // Missing legacy files keep their bookmark, but never claim to be an offline file.
        tracks = saved.map { t in
            guard let p = t.localPath else { return t }
            if FileManager.default.fileExists(atPath: p) { return t }
            var copy = t
            copy.localPath = nil
            return copy
        }
    }
}
