import Foundation
import SwiftUI

/// Catalog search: 300 ms debounce, 50 results per page, append-on-scroll pagination.
@MainActor
final class SearchViewModel: ObservableObject {
    @Published var query = ""
    @Published private(set) var items: [SearchItem] = []
    @Published private(set) var page = 0
    @Published private(set) var hasMore = false
    @Published private(set) var loading = false
    @Published private(set) var error: String?

    private let repo: SevenDigitalRepository
    private let debounceNanos: UInt64
    private var debounceTask: Task<Void, Never>?
    static let debounceMilliseconds: UInt64 = 300

    init(repo: SevenDigitalRepository, debounceMilliseconds: UInt64 = SearchViewModel.debounceMilliseconds) {
        self.repo = repo
        self.debounceNanos = debounceMilliseconds * 1_000_000
    }

    func queryChanged(_ q: String) {
        query = q
        debounceTask?.cancel()
        let delay = debounceNanos
        debounceTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: delay)
            guard !Task.isCancelled, let self = self else { return }
            if q.trimmingCharacters(in: .whitespaces).isEmpty {
                self.items = []
                self.page = 0
                self.hasMore = false
            } else {
                await self.load(q, page: 1, replace: true)
            }
        }
    }

    func loadNextPage() async {
        guard !loading, hasMore, !query.isEmpty else { return }
        await load(query, page: page + 1, replace: false)
    }

    private func load(_ q: String, page: Int, replace: Bool) async {
        loading = true
        error = nil
        do {
            let result = try await repo.search(query: q, page: page, pageSize: sevenDigitalPageSize)
            guard q == query else { loading = false; return }
            items = replace ? result.items : items + result.items
            self.page = result.page
            hasMore = result.hasMore
        } catch {
            self.error = "Search failed"
        }
        loading = false
    }
}

@MainActor
final class PlayerViewModel: ObservableObject {
    @Published private(set) var state = PlayerState()
    @Published private(set) var message: String?
    private let container: AppContainer
    static let queueWindow = 10

    init(container: AppContainer) {
        self.container = container
        container.engine.onStateChange = { [weak self] newState in
            Task { @MainActor in self?.state = newState }
        }
    }

    /// Entitlement is checked for every item before it is queued.
    func play(_ track: Track, queue: [Track]? = nil) async {
        let list = queue ?? [track]
        let start = list.firstIndex(where: { $0.id == track.id }) ?? 0
        let window = Array(list[start...].prefix(Self.queueWindow))
        var entries: [QueueEntry] = []
        for t in window {
            if let saved = container.metadataStore.offlineTrack(id: t.id), saved.drmFreeOwned {
                entries.append(QueueEntry(track: t, grant: StreamGrant(trackId: t.id, url: URL(fileURLWithPath: saved.localPath), isPreview: false)))
                continue
            }
            if let decision = try? await container.gate.resolvePlayback(trackId: t.id) {
                entries.append(QueueEntry(track: t, grant: decision.grant))
            }
        }
        guard let first = entries.first else {
            message = "Playback unavailable"
            return
        }
        container.engine.play(queue: entries, startIndex: 0)
        state = container.engine.state
        message = first.grant.isPreview ? "30s Preview" : "Full track"
    }

    func togglePlay() {
        if state.isPlaying { container.engine.pause() } else { container.engine.resume() }
        state = container.engine.state
    }

    func saveForOffline(_ track: Track, onSaved: @escaping () -> Void) async {
        let result = await container.offline.saveForOffline(track)
        message = describe(result)
        if case .saved = result { onSaved() }
    }

    func saveOwned(_ item: LockerItem, onSaved: @escaping () -> Void) async {
        let result = await container.offline.saveOwned(item)
        message = describe(result)
        if case .saved = result { onSaved() }
    }

    private func describe(_ result: SaveResult) -> String {
        switch result {
        case .saved: return "Saved for Offline"
        case .denied(let reason): return reason
        case .failed(let reason): return "Could not save: \(reason)"
        }
    }
}

@MainActor
final class AppModel: ObservableObject {
    let container: AppContainer
    let search: SearchViewModel
    let player: PlayerViewModel
    @Published private(set) var savedTracks: [OfflineTrackRecord] = []
    @Published private(set) var subscription: Subscription?
    @Published private(set) var signedIn = false

    init(container: AppContainer) {
        self.container = container
        self.search = SearchViewModel(repo: container.repository)
        self.player = PlayerViewModel(container: container)
        refreshSaved()
    }

    var isSandbox: Bool { container.repository.isSandboxPreview }

    func refreshSaved() {
        savedTracks = container.metadataStore.offlineTracks()
    }

    func refreshAccount() async {
        signedIn = await container.auth?.isSignedIn ?? false
        subscription = await container.gate.currentSubscription()
    }

    func setSandboxSubscription(active: Bool) async {
        (container.repository as? SandboxPreviewRepository)?.subscriptionStatus = active ? .active : .lapsed
        await refreshAccount()
    }

    func signIn() async {
        guard let auth = container.auth else { return }
        let request = await auth.beginAuthorization()
        do {
            let callback = try await WebAuthenticator().authenticate(url: request.url, callbackScheme: AppConfig.callbackScheme)
            try await auth.completeAuthorization(callbackURL: callback)
        } catch {
            NSLog("Sign in failed: \(error)")
        }
        await refreshAccount()
    }

    func signOut() async {
        await container.auth?.signOut()
        await refreshAccount()
    }
}
