import SwiftUI

private func fmt(_ seconds: TimeInterval) -> String {
    let s = max(Int(seconds.isFinite ? seconds : 0), 0)
    return "\(s / 60):" + String(format: "%02d", s % 60)
}

struct NowPlayingView: View {
    let host: YouTubeHost?
    let onSearch: () -> Void
    @EnvironmentObject var controller: MusicController
    @EnvironmentObject var offline: OfflineLibrary
    @State private var scrub: Double?

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                albumCard
                if let track = controller.nowPlaying.track {
                    details(track)
                } else {
                    Text("Nothing playing yet").font(.system(size: 20)).foregroundColor(Sm.text)
                        .accessibilityIdentifier("now_title")
                    Text(Policy.youtubeEmpty).font(.system(size: 13)).foregroundColor(Sm.textSoft)
                        .multilineTextAlignment(.center)
                    Button("Search music", action: onSearch).buttonStyle(PillButtonStyle())
                        .accessibilityIdentifier("go_search")
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
        }
    }

    private var albumCard: some View {
        ZStack {
            RoundedRectangle(cornerRadius: Sm.cardRadius).fill(Sm.panel)
            if let t = controller.nowPlaying.track {
                if !t.isLocalAudioFile {
                    YouTubeFrame(host: host, size: Policy.youtubePlayerPt)
                } else if let art = t.artworkURL, let url = URL(string: art) {
                    AsyncImage(url: url) { image in
                        image.resizable().scaledToFill()
                    } placeholder: {
                        Text("♪").font(.system(size: 96)).foregroundColor(Sm.gold)
                    }
                    .frame(width: 264, height: 264)
                    .clipShape(RoundedRectangle(cornerRadius: 22))
                } else {
                    Text("♪").font(.system(size: 96)).foregroundColor(Sm.gold)
                }
            } else {
                Text("♪").font(.system(size: 96)).foregroundColor(Sm.gold)
            }
        }
        .frame(width: 300, height: 300)
        .goldTrim(RoundedRectangle(cornerRadius: Sm.cardRadius), width: 2)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("album_art_card")
    }

    @ViewBuilder
    private func details(_ track: Track) -> some View {
        let now = controller.nowPlaying
        let saved = offline.isSaved(track) || track.localPath != nil
        Text(track.title).font(.system(size: 22, weight: .medium)).foregroundColor(Sm.text).lineLimit(2)
            .multilineTextAlignment(.center)
            .accessibilityIdentifier("now_title")
        Text(track.artist).font(.system(size: 15)).foregroundColor(Sm.textSoft)
            .accessibilityIdentifier("now_artist")
        SourceBadge(track: track)
        let dur = max(now.duration, 0)
        let frac = dur > 0 ? min(max(now.position / dur, 0), 1) : 0
        Slider(value: Binding(get: { scrub ?? frac }, set: { scrub = $0 }), in: 0...1, onEditingChanged: { editing in
            if !editing, let s = scrub {
                if dur > 0 { controller.seek(to: s * dur) }
                scrub = nil
            }
        })
        .tint(Sm.gold)
        .accessibilityIdentifier("progress")
        HStack {
            Text(fmt(now.position)).font(.system(size: 12)).foregroundColor(Sm.textSoft)
            Spacer()
            Text(fmt(dur)).font(.system(size: 12)).foregroundColor(Sm.textSoft)
        }
        HStack(spacing: 22) {
            Button { Task { await controller.previous() } } label: { Image(systemName: "backward.fill") }
                .buttonStyle(RoundIconStyle(size: 56))
                .accessibilityLabel("Previous")
                .accessibilityIdentifier("previous")
            Button { controller.togglePlayPause() } label: { Image(systemName: now.isPlaying ? "pause.fill" : "play.fill") }
                .buttonStyle(RoundIconStyle(size: 76, filled: true))
                .accessibilityLabel(now.isPlaying ? "Pause" : "Play")
                .accessibilityIdentifier("play_pause")
            Button { Task { await controller.next() } } label: { Image(systemName: "forward.fill") }
                .buttonStyle(RoundIconStyle(size: 56))
                .accessibilityLabel("Next")
                .accessibilityIdentifier("next")
        }
        let saveOn = controller.settings.saveForOffline
        let canSave = saveOn && track.canSaveToLibrary && !saved
        Button(saved ? Policy.savedInLibrary + " ✓" : Policy.saveForOffline) {
            Task { await controller.saveForOffline(track) }
        }
        .buttonStyle(PillButtonStyle(enabled: canSave))
        .disabled(!canSave)
        .accessibilityIdentifier("save_offline")
        Text(saveOn ? Policy.note(for: track, saved: saved) : Policy.saveOfflineOff)
            .font(.system(size: 13))
            .foregroundColor(Sm.icon)
            .multilineTextAlignment(.center)
            .accessibilityIdentifier("policy_note")
            .padding(.bottom, 24)
    }
}

struct TrackRow: View {
    let track: Track
    let saved: Bool
    var current = false

    var body: some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 14).fill(Sm.ivory)
                if let art = track.artworkURL, let url = URL(string: art) {
                    AsyncImage(url: url) { $0.resizable().scaledToFill() } placeholder: { Text("♪").foregroundColor(Sm.gold) }
                } else {
                    Text("♪").font(.system(size: 24)).foregroundColor(Sm.gold)
                }
            }
            .frame(width: 52, height: 52)
            .clipShape(RoundedRectangle(cornerRadius: 14))
            VStack(alignment: .leading, spacing: 2) {
                Text(track.title).font(.system(size: 15, weight: .medium)).foregroundColor(Sm.text).lineLimit(1)
                Text(track.artist).font(.system(size: 13)).foregroundColor(Sm.textSoft).lineLimit(1)
                Text(tags).font(.system(size: 11)).foregroundColor(Sm.icon)
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: Sm.rowRadius).fill(current ? AnyShapeStyle(Sm.goldFill) : AnyShapeStyle(Sm.panel)))
        .goldTrim(RoundedRectangle(cornerRadius: Sm.rowRadius), width: 1.25)
        .contentShape(RoundedRectangle(cornerRadius: Sm.rowRadius))
    }

    private var tags: String {
        var t = [track.source.shortLabel]
        if saved { t.append("Saved in library") }
        if track.localPath != nil { t.append("Offline file") }
        return t.joined(separator: " · ")
    }
}

struct SearchView: View {
    let onPlaying: () -> Void
    @EnvironmentObject var controller: MusicController
    @EnvironmentObject var offline: OfflineLibrary
    @State private var query = ""

    var body: some View {
        let state = controller.search
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                TextField("Search YouTube Music or paste a link", text: $query)
                    .textInputAutocapitalization(.never)
                    .submitLabel(.search)
                    .onSubmit { Task { await controller.runSearch(query) } }
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(Capsule().fill(Sm.panel))
                    .goldTrim(Capsule())
                    .accessibilityIdentifier("search_field")
                Button("Search") { Task { await controller.runSearch(query) } }
                    .buttonStyle(PillButtonStyle())
                    .accessibilityIdentifier("search_button")
            }
            if state.loading { ProgressView().tint(Sm.gold).frame(maxWidth: .infinity) }
            if let m = state.message {
                Text(m).font(.system(size: 13)).foregroundColor(Sm.icon)
                    .padding(10)
                    .background(RoundedRectangle(cornerRadius: Sm.rowRadius).fill(Sm.wash))
                    .accessibilityIdentifier("search_message")
            }
            ScrollView {
                LazyVStack(spacing: 10) {
                    ForEach(Array(state.results.enumerated()), id: \.element.key) { i, t in
                        Button {
                            Task { await controller.play(state.results, index: i) }
                            onPlaying()
                        } label: {
                            TrackRow(track: t, saved: offline.isSaved(t))
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("track_" + t.key)
                    }
                }
                .padding(.vertical, 4)
            }
        }
        .padding(.horizontal, 16)
        .onAppear { query = controller.search.query }
        .task {
            let s = controller.search
            if s.results.isEmpty && !s.loading && s.query.isEmpty { await controller.runSearch(query) }
        }
    }
}

struct OfflineView: View {
    let onPlaying: () -> Void
    @EnvironmentObject var controller: MusicController
    @EnvironmentObject var offline: OfflineLibrary

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(Policy.youtubeEmpty).font(.system(size: 15, weight: .medium)).foregroundColor(Sm.icon)
                .accessibilityIdentifier("offline_badge")
            Text("Saved items are library bookmarks because YouTube Music controls downloads. Legacy offline files stay playable; nothing is faked as a download.")
                .font(.system(size: 13)).foregroundColor(Sm.textSoft)
            if offline.tracks.isEmpty {
                Text("No saved items yet. Play a YouTube Music track, then tap Save for Offline.")
                    .foregroundColor(Sm.text)
                    .accessibilityIdentifier("offline_empty")
            }
            ScrollView {
                LazyVStack(spacing: 10) {
                    ForEach(Array(offline.tracks.enumerated()), id: \.element.key) { i, t in
                        HStack {
                            Button {
                                Task { await controller.play(offline.tracks, index: i) }
                                onPlaying()
                            } label: { TrackRow(track: t, saved: true) }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("offline_" + t.key)
                            Button("Remove") { controller.removeOffline(t) }
                                .font(.system(size: 13))
                                .foregroundColor(Sm.icon)
                                .padding(.horizontal, 12).padding(.vertical, 6)
                                .goldTrim(Capsule(), width: 1)
                        }
                    }
                }
            }
        }
        .padding(.horizontal, 16)
    }
}

struct QueueView: View {
    @EnvironmentObject var controller: MusicController

    var body: some View {
        let now = controller.nowPlaying
        VStack(alignment: .leading, spacing: 8) {
            Text("Up next").font(.system(size: 15, weight: .medium)).foregroundColor(Sm.text)
            if now.queue.isEmpty {
                Text("The queue is empty. Play something from Search or the Saved library.")
                    .font(.system(size: 13)).foregroundColor(Sm.textSoft)
            }
            ScrollView {
                LazyVStack(spacing: 10) {
                    ForEach(Array(now.queue.enumerated()), id: \.offset) { i, t in
                        Button { Task { await controller.play(now.queue, index: i) } } label: {
                            TrackRow(track: t, saved: t.localPath != nil, current: i == now.index)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .padding(.horizontal, 16)
    }
}

struct SettingsView: View {
    let keys: APIKeyStore
    let settings: PlaybackSettings
    let issueReporter: EcoIssueReporter?
    @EnvironmentObject var controller: MusicController
    @State private var yt = ""
    @State private var gh = ""

    var body: some View {
        let s = settings
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text("YOUTUBE MUSIC").font(.system(size: 12)).kerning(1).foregroundColor(Sm.textSoft)
                field("YouTube Data API key (optional search)", $yt, "key_youtube")
                note("A free Google Cloud key enables in-app search (10,000 units/day; a search costs 100). Playback uses the official embedded YouTube IFrame Player. " + Policy.youtubeNotice)
                Text("PLAYBACK & OFFLINE").font(.system(size: 12)).kerning(1).foregroundColor(Sm.textSoft).padding(.top, 6)
                Toggle("Play in background", isOn: Binding(
                    get: { s.playInBackground },
                    set: { s.playInBackground = $0 }
                ))
                .tint(Sm.gold)
                .accessibilityIdentifier("setting_play_background")
                note("Keep audio playing when you leave the app or lock the screen. YouTube may still pause playback.")
                Toggle("Save for offline", isOn: Binding(
                    get: { s.saveForOffline },
                    set: { s.saveForOffline = $0 }
                ))
                .tint(Sm.gold)
                .accessibilityIdentifier("setting_save_offline")
                note("Save songs to the offline library. YouTube Music controls downloads, so YouTube tracks stay as library items; old offline files stay playable.")
                Text("ECOSYSTEM").font(.system(size: 12)).kerning(1).foregroundColor(Sm.textSoft).padding(.top, 6)
                field("GitHub PAT (optional, issue reporting)", $gh, "key_github")
                note("Fine-grained PAT for toniruffin27-wq with Issues read/write on Source-Hub only. Stored in Keychain; never logged. Without a PAT, issues stay queued on this device and warn once.")
                Button("Save & send queued issues") {
                    keys.youTubeAPIKey = yt
                    keys.githubPat = gh
                    Task { await issueReporter?.flush() }
                    controller.notice = "Saved. Queued issues will send when a PAT and network are available."
                }
                .buttonStyle(PillButtonStyle())
                .accessibilityIdentifier("save_keys")
                .padding(.top, 6)
                note("Keys are stored in the iOS Keychain and sent only to their own HTTPS service. Source Music is YouTube Music only.")
                Text("Source Music " + (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "") + " · UNTESTED on a device")
                    .font(.system(size: 12)).foregroundColor(Sm.icon)
            }
            .padding(.horizontal, 16)
        }
        .onAppear {
            yt = keys.youTubeAPIKey
            gh = keys.githubPat
        }
    }

    private func field(_ label: String, _ binding: Binding<String>, _ id: String) -> some View {
        SecureField(label, text: binding)
            .textInputAutocapitalization(.never)
            .padding(.horizontal, 18)
            .padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 24).fill(Sm.panel))
            .goldTrim(RoundedRectangle(cornerRadius: 24))
            .accessibilityIdentifier(id)
    }

    private func note(_ text: String) -> some View {
        Text(text).font(.system(size: 12)).foregroundColor(Sm.textSoft)
    }
}
