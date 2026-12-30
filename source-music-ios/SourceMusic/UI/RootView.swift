import SwiftUI

enum Screen: String, CaseIterable, Identifiable {
    case nowPlaying = "NOW_PLAYING"
    case search = "SEARCH"
    case offline = "OFFLINE"
    case queue = "QUEUE"
    case settings = "SETTINGS"

    var id: String { rawValue }
    var label: String {
        switch self {
        case .nowPlaying: return "Now Playing"
        case .search: return "Search"
        case .offline: return "Saved / Offline"
        case .queue: return "Playlists / Queue"
        case .settings: return "Settings & Ecosystem"
        }
    }
}

struct RootView: View {
    let container: AppContainer
    @EnvironmentObject var controller: MusicController
    @Environment(\.scenePhase) private var scenePhase
    @State private var locked = true

    private var videoId: String? {
        guard let t = controller.nowPlaying.track, t.source == .youtube, !t.isLocalAudioFile else { return nil }
        return t.youtubeVideoId
    }

    var body: some View {
        ZStack {
            if locked {
                LockView(gate: container.lockGate) { locked = false }
            } else {
                MainShell(container: container) {
                    if controller.onAppBackgrounded() { container.youTube?.pause() }
                    container.lockGate.lock()
                    locked = true
                }
            }
        }
        .onChange(of: scenePhase) { phase in
            if phase != .active {
                if controller.onAppBackgrounded() { container.youTube?.pause() }
            }
        }
        .onChange(of: videoId) { id in
            if let id { container.youTube?.load(id) } else { container.youTube?.clear() }
        }
        .onChange(of: controller.nowPlaying.isPlaying) { playing in
            if videoId != nil { container.youTube?.setPlaying(playing) }
        }
        .onChange(of: controller.youTubeSeek) { seek in
            if let s = seek { container.youTube?.seek(s); controller.consumeYouTubeSeek() }
        }
    }
}

struct MainShell: View {
    let container: AppContainer
    let onLock: () -> Void
    @EnvironmentObject var controller: MusicController
    @State private var screen: Screen = .nowPlaying
    @State private var sidebarOpen = false

    var body: some View {
        ZStack(alignment: .leading) {
            Sm.sky.ignoresSafeArea()
            VStack(spacing: 0) {
                topBar
                if let yt = controller.nowPlaying.track, yt.source == .youtube, !yt.isLocalAudioFile,
                   !(yt.youtubeVideoId ?? "").isEmpty, screen != .nowPlaying {
                    PinnedYouTube(track: yt, host: container.youTube)
                }
                Group {
                    switch screen {
                    case .nowPlaying: NowPlayingView(host: container.youTube) { screen = .search }
                    case .search: SearchView { screen = .nowPlaying }
                    case .offline: OfflineView { screen = .nowPlaying }
                    case .queue: QueueView()
                    case .settings: SettingsView(keys: container.keys, settings: container.settings, issueReporter: container.issueReporter)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            }
            if sidebarOpen {
                Color.black.opacity(0.25).ignoresSafeArea()
                    .onTapGesture { sidebarOpen = false }
                Sidebar(screen: screen,
                        onScreen: { screen = $0; sidebarOpen = false },
                        onLock: { sidebarOpen = false; onLock() })
                    .transition(.move(edge: .leading))
            }
            if let n = controller.notice {
                VStack {
                    Spacer()
                    Text(n)
                        .font(.system(size: 14))
                        .foregroundColor(Sm.text)
                        .padding(14)
                        .background(RoundedRectangle(cornerRadius: Sm.rowRadius).fill(Sm.panel))
                        .goldTrim(RoundedRectangle(cornerRadius: Sm.rowRadius))
                        .padding(16)
                        .accessibilityIdentifier("notice")
                }
                .frame(maxWidth: .infinity)
                .allowsHitTesting(false)
                .task(id: n) {
                    try? await Task.sleep(nanoseconds: 3_500_000_000)
                    if controller.notice == n { controller.notice = nil }
                }
            }
        }
        .animation(.easeOut(duration: 0.2), value: sidebarOpen)
    }

    private var topBar: some View {
        HStack(spacing: 12) {
            Button { sidebarOpen = true } label: { Image(systemName: "line.3.horizontal") }
                .buttonStyle(RoundIconStyle(size: 44))
                .accessibilityLabel("Open menu")
                .accessibilityIdentifier("menu_button")
            VStack(alignment: .leading, spacing: 2) {
                Text("Source Music").font(.system(size: 20, weight: .medium)).foregroundColor(Sm.icon)
                Text(screen.label).font(.system(size: 13)).foregroundColor(Sm.textSoft)
            }
            Spacer()
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
    }
}

struct SourceBadge: View {
    let track: Track
    var body: some View {
        Text(track.source.label + (track.localPath != nil ? " · Legacy offline file" : " · Official player"))
            .font(.system(size: 12))
            .foregroundColor(Sm.icon)
            .padding(.horizontal, 12)
            .padding(.vertical, 5)
            .background(Capsule().fill(Sm.wash))
            .goldTrim(Capsule(), width: 1)
            .accessibilityIdentifier("source_badge")
    }
}

struct PinnedYouTube: View {
    let track: Track
    let host: YouTubeHost?
    @EnvironmentObject var controller: MusicController

    var body: some View {
        HStack(spacing: 10) {
            YouTubeFrame(host: host, size: Policy.youtubePinnedPlayerPt)
            VStack(alignment: .leading, spacing: 6) {
                Text(track.title).font(.system(size: 15, weight: .medium)).foregroundColor(Sm.text).lineLimit(3)
                Text(track.artist).font(.system(size: 13)).foregroundColor(Sm.textSoft).lineLimit(1)
                Button { controller.togglePlayPause() } label: {
                    Image(systemName: controller.nowPlaying.isPlaying ? "pause.fill" : "play.fill")
                }
                .buttonStyle(RoundIconStyle(size: 48, filled: true))
                .accessibilityLabel(controller.nowPlaying.isPlaying ? "Pause" : "Play")
                .accessibilityIdentifier("pinned_play_pause")
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: Sm.cardRadius).fill(Sm.panel))
        .goldTrim(RoundedRectangle(cornerRadius: Sm.cardRadius))
        .padding(.horizontal, 16)
        .padding(.vertical, 4)
    }
}

struct Sidebar: View {
    let screen: Screen
    let onScreen: (Screen) -> Void
    let onLock: () -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                Text("Source Music").font(.system(size: 24, weight: .light)).foregroundColor(Sm.icon).padding(.bottom, 2)
                Text("YouTube Music only").font(.system(size: 12)).foregroundColor(Sm.textSoft).padding(.bottom, 6)
                Text("LIBRARY").font(.system(size: 12)).kerning(1).foregroundColor(Sm.textSoft).padding(.top, 6)
                ForEach(Screen.allCases) { sc in
                    row(sc.label, selected: sc == screen, id: "nav_" + sc.rawValue) { onScreen(sc) }
                }
                row("Lock App", selected: false, id: "nav_LOCK", icon: "lock.fill", action: onLock)
                    .padding(.top, 10)
            }
            .padding(16)
        }
        .frame(width: 300)
        .frame(maxHeight: .infinity)
        .background(UnevenRoundedPanel().fill(Sm.panel).ignoresSafeArea())
        .overlay(UnevenRoundedPanel().strokeBorder(Sm.goldTrim, lineWidth: 1.5).ignoresSafeArea())
    }

    private func row(_ text: String, selected: Bool, id: String, icon: String? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon { Image(systemName: icon).foregroundColor(Sm.icon) }
                Text(text).font(.system(size: 16, weight: selected ? .medium : .regular)).foregroundColor(Sm.text)
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(Capsule().fill(selected ? AnyShapeStyle(Sm.goldFill) : AnyShapeStyle(Color.clear)))
            .overlay(Capsule().strokeBorder(selected ? AnyShapeStyle(Sm.goldTrim) : AnyShapeStyle(Color.clear), lineWidth: 1.5))
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }
}

/// Sidebar panel: square on the left edge, 28pt rounded corners on the right (iOS 16 compatible).
struct UnevenRoundedPanel: InsettableShape {
    var inset: CGFloat = 0
    func path(in rect: CGRect) -> Path {
        let r = rect.insetBy(dx: inset, dy: inset)
        let radius = min(28, r.height / 2)
        var p = Path()
        p.move(to: CGPoint(x: r.minX, y: r.minY))
        p.addLine(to: CGPoint(x: r.maxX - radius, y: r.minY))
        p.addArc(center: CGPoint(x: r.maxX - radius, y: r.minY + radius), radius: radius, startAngle: .degrees(-90), endAngle: .degrees(0), clockwise: false)
        p.addLine(to: CGPoint(x: r.maxX, y: r.maxY - radius))
        p.addArc(center: CGPoint(x: r.maxX - radius, y: r.maxY - radius), radius: radius, startAngle: .degrees(0), endAngle: .degrees(90), clockwise: false)
        p.addLine(to: CGPoint(x: r.minX, y: r.maxY))
        p.closeSubpath()
        return p
    }
    func inset(by amount: CGFloat) -> UnevenRoundedPanel { var s = self; s.inset += amount; return s }
}
