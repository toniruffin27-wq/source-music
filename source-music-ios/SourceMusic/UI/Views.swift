import Kingfisher
import SwiftUI

enum Theme {
    static let peachSky = Color(red: 1.0, green: 229.0 / 255.0, blue: 212.0 / 255.0) // #FFE5D4
    static let background = Color(red: 13.0 / 255.0, green: 13.0 / 255.0, blue: 16.0 / 255.0) // #0D0D10
    static let surface = Color(red: 22.0 / 255.0, green: 22.0 / 255.0, blue: 28.0 / 255.0) // #16161C
    static let muted = Color(red: 168.0 / 255.0, green: 163.0 / 255.0, blue: 174.0 / 255.0)
}

struct ArtworkView: View {
    let url: URL?
    let size: CGFloat

    var body: some View {
        KFImage(url)
            .placeholder { RoundedRectangle(cornerRadius: 6).fill(Theme.surface) }
            .resizable()
            .scaledToFill()
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: 6))
    }
}

struct RootView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        TabView {
            TabScreen { SearchView() }
                .tabItem { Label("Search", systemImage: "magnifyingglass") }
            TabScreen { LibraryView() }
                .tabItem { Label("Library", systemImage: "square.stack") }
            TabScreen { RadioView() }
                .tabItem { Label("Radio", systemImage: "dot.radiowaves.left.and.right") }
            TabScreen { ProfileView() }
                .tabItem { Label("Profile", systemImage: "person.crop.circle") }
        }
    }
}

/// Wraps each tab: dark background, Sandbox Preview banner, mini player pinned above the tab bar.
struct TabScreen<Content: View>: View {
    @EnvironmentObject var model: AppModel
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(spacing: 0) {
            if model.isSandbox {
                Text("Sandbox Preview - add your 7digital sandbox keys for live catalog")
                    .font(.caption)
                    .foregroundColor(Theme.peachSky)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 6)
                    .background(Theme.surface)
                    .accessibilityIdentifier("sandbox_banner")
            }
            content()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            MiniPlayerView()
        }
        .background(Theme.background.ignoresSafeArea())
    }
}

struct MiniPlayerView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var player: PlayerViewModel

    var body: some View {
        if let track = player.state.current {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 12) {
                    ArtworkView(url: track.artwork.large600, size: 48)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title)
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .accessibilityIdentifier("now_playing_title")
                        Text(player.state.isPreview ? "30s Preview" : "Full track")
                            .font(.caption2)
                            .foregroundColor(Theme.peachSky)
                            .accessibilityIdentifier(player.state.isPreview ? "preview_badge" : "full_badge")
                    }
                    Spacer()
                    Button(player.state.isPlaying ? "Pause" : "Play") { player.togglePlay() }
                        .buttonStyle(.bordered)
                        .accessibilityIdentifier("toggle_play")
                }
                HStack {
                    Text(player.message ?? "")
                        .font(.caption)
                        .accessibilityIdentifier("player_message")
                    Spacer()
                    Button("Save for Offline") {
                        Task { await player.saveForOffline(track) { model.refreshSaved() } }
                    }
                    .buttonStyle(.borderedProminent)
                    .foregroundColor(Theme.background)
                    .accessibilityIdentifier("save_offline")
                }
            }
            .padding(12)
            .background(Theme.surface)
        }
    }
}

struct SearchView: View {
    @EnvironmentObject var search: SearchViewModel
    @EnvironmentObject var player: PlayerViewModel

    private var tracks: [Track] {
        search.items.compactMap { item in
            if case .track(let t) = item { return t }
            return nil
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            TextField("Search tracks, releases, artists", text: Binding(get: { search.query }, set: { search.queryChanged($0) }))
                .textFieldStyle(.roundedBorder)
                .autocorrectionDisabled(true)
                .textInputAutocapitalization(.never)
                .padding(16)
                .accessibilityIdentifier("search_field")
            if let error = search.error {
                Text(error).foregroundColor(.red)
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    ForEach(search.items) { item in
                        row(item)
                            .onAppear {
                                if item.id == search.items.last?.id {
                                    Task { await search.loadNextPage() }
                                }
                            }
                    }
                    if search.loading {
                        ProgressView().frame(maxWidth: .infinity)
                    }
                }
                .padding(.horizontal, 16)
            }
        }
    }

    @ViewBuilder
    private func row(_ item: SearchItem) -> some View {
        switch item {
        case .track(let t):
            ResultRow(id: t.id, artwork: t.artwork, title: t.title,
                      subtitle: "Track - \(t.artistName) - \(formatDuration(t.durationSeconds))",
                      explicit: t.explicit, price: t.priceTier) {
                Task { await player.play(t, queue: tracks) }
            }
        case .release(let r):
            ResultRow(id: r.id, artwork: r.artwork, title: r.title, subtitle: "Release - \(r.artistName)",
                      explicit: r.explicit, price: r.priceTier, onPlay: nil)
        case .artist(let a):
            ResultRow(id: a.id, artwork: a.artwork, title: a.name, subtitle: "Artist",
                      explicit: false, price: "", onPlay: nil)
        }
    }
}

struct ResultRow: View {
    let id: String
    let artwork: Artwork
    let title: String
    let subtitle: String
    let explicit: Bool
    let price: String
    let onPlay: (() -> Void)?

    var body: some View {
        HStack(spacing: 12) {
            // 200x200 in lists; 600x600 in the player.
            ArtworkView(url: artwork.small200, size: 56)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    if explicit {
                        Text("E")
                            .font(.caption2.bold())
                            .foregroundColor(Theme.background)
                            .padding(.horizontal, 4)
                            .background(Theme.peachSky)
                            .clipShape(RoundedRectangle(cornerRadius: 3))
                            .accessibilityIdentifier("explicit_badge")
                    }
                    Text(title).font(.subheadline.weight(.semibold)).lineLimit(1)
                }
                Text(subtitle).font(.caption).foregroundColor(Theme.muted).lineLimit(1)
                if !price.isEmpty {
                    Text(price).font(.caption2).foregroundColor(Theme.peachSky)
                }
            }
            Spacer()
            if let onPlay = onPlay {
                Button(action: onPlay) {
                    Image(systemName: "play.fill").foregroundColor(Theme.peachSky).padding(8)
                }
                .accessibilityLabel("Play \(title)")
                .accessibilityIdentifier("play_\(id)")
            }
        }
    }
}

struct LibraryView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var player: PlayerViewModel
    @State private var owned: [LockerItem] = []
    @State private var lockerError: String?

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                Text("Saved for Offline").font(.title3.bold()).padding(.vertical, 8)
                if model.savedTracks.isEmpty {
                    Text("Nothing saved for offline yet.").foregroundColor(Theme.muted)
                }
                ForEach(model.savedTracks) { record in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(record.title).font(.subheadline.weight(.semibold))
                        Text(record.artistName + " - " + (record.drmFreeOwned ? "Owned" : "Protected - license renews every 30 days"))
                            .font(.caption).foregroundColor(Theme.muted)
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("offline_\(record.trackId)")
                }
                Divider().padding(.vertical, 8)
                Text("Locker & Purchases").font(.title3.bold())
                if let lockerError = lockerError {
                    Text(lockerError).foregroundColor(Theme.muted)
                }
                ForEach(owned) { item in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(item.track.title).font(.subheadline.weight(.semibold))
                            Text(item.formats.joined(separator: " / ")).font(.caption).foregroundColor(Theme.muted)
                        }
                        Spacer()
                        Button("Play") { Task { await player.play(item.track) } }
                        Button("Save for Offline") {
                            Task { await player.saveOwned(item) { model.refreshSaved() } }
                        }
                    }
                }
            }
            .padding(16)
        }
        .task {
            model.refreshSaved()
            do {
                let repo = model.container.repository
                let all = try await repo.locker() + repo.purchases()
                var seen = Set<String>()
                owned = all.filter { seen.insert($0.track.id).inserted }
            } catch {
                lockerError = "Sign in to see your locker and purchases"
            }
        }
    }
}

struct RadioView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var player: PlayerViewModel
    @State private var stations: [RadioStation] = []

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                Text("Radio").font(.title3.bold()).padding(.vertical, 8)
                ForEach(stations) { station in
                    Button {
                        Task {
                            let tracks = (try? await model.container.repository.radioTracks(stationId: station.id)) ?? []
                            if let first = tracks.first { await player.play(first, queue: tracks) }
                        }
                    } label: {
                        VStack(alignment: .leading) {
                            Text(station.name).font(.headline).foregroundColor(Theme.peachSky)
                            Text(station.seedDescription).font(.caption).foregroundColor(Theme.muted)
                        }
                    }
                    .accessibilityIdentifier("station_\(station.id)")
                }
            }
            .padding(16)
        }
        .task { stations = (try? await model.container.repository.radioStations()) ?? [] }
    }
}

struct ProfileView: View {
    @EnvironmentObject var model: AppModel
    @State private var showLegal = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Subscription") {
                    Text("Status: " + (model.subscription?.status.rawValue ?? "checking..."))
                        .accessibilityIdentifier("subscription_status")
                    if model.isSandbox {
                        Toggle("Sandbox Preview: simulate active subscription", isOn: Binding(
                            get: { model.subscription?.status == .active },
                            set: { value in Task { await model.setSandboxSubscription(active: value) } }
                        ))
                        .accessibilityIdentifier("sandbox_subscription_switch")
                    } else if model.signedIn {
                        Button("Sign out") { Task { await model.signOut() } }
                    } else {
                        Button("Sign in with 7digital") { Task { await model.signIn() } }
                    }
                }
                Section("About") {
                    NavigationLink("Legal: 7digital EULA & Privacy Policy") { LegalView() }
                        .accessibilityIdentifier("open_legal")
                    Text("Source Music v0.1.0").foregroundColor(Theme.muted)
                }
            }
            .scrollContentBackground(.hidden)
            .background(Theme.background)
            .navigationTitle("Profile")
        }
        .task { await model.refreshAccount() }
    }
}

struct LegalView: View {
    private func load(_ name: String) -> String {
        guard let url = Bundle.main.url(forResource: name, withExtension: "md"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return "" }
        return text
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(load("7DIGITAL_EULA_NOTICE")).font(.footnote)
                Divider()
                Text(load("PRIVACY_POLICY")).font(.footnote)
            }
            .padding(16)
            .accessibilityIdentifier("legal_screen")
        }
        .navigationTitle("Legal")
    }
}
