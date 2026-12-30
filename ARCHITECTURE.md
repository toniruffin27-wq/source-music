# Source Music architecture (0.3.0)

Both apps share the same structure and names.

| Piece | Android | iOS |
|---|---|---|
| Source enum (YouTube Music only) | `model/Models.kt` `MusicSource` | `Models/Models.swift` `MusicSource` |
| Source rules | `compliance/Policy.kt` | `Compliance/Policy.swift` |
| YouTube search client | `data/Catalogs.kt` | `Data/Catalogs.swift` |
| Playback owner | `player/MusicController.kt` | `Player/MusicController.swift` |
| Native audio (legacy files) | `playback/ExoPlaybackEngine.kt` | `Playback/PlaybackEngine.swift` (AVPlayer) |
| Playback service / lock screen | `playback/PlaybackService.kt` + `AudioFocusPolicy.kt` | `Playback/NowPlayingCenter.swift` |
| Official IFrame Player | `ui/YouTubePlayer.kt` (WebView) | `UI/YouTubePlayer.swift` (WKWebView) |
| Saved library | `offline/OfflineLibrary.kt` | `Offline/OfflineLibrary.swift` |
| Secrets | `settings/ApiKeyStore.kt` (encrypted prefs) | `Settings/APIKeyStore.swift` (Keychain) |
| Playback settings | `settings/PlaybackSettings.kt` | `Settings/PlaybackSettings.swift` |
| Lock | `lock/LockGate.kt` + `ui/LockScreen.kt` | `Lock/LockGate.swift` + `UI/LockView.swift` |
| Notifications | `EcoNotify.kt` | `Ecosystem/EcoNotify.swift` |
| Issue outbox / reporter | `issue/EcoIssue*.kt` | `Ecosystem/EcoIssue*.swift` |
| UI + sidebar | `ui/SourceMusicApp.kt`, `ui/theme/Theme.kt` | `UI/RootView.swift`, `UI/Screens.swift`, `UI/Theme.swift` |

## Source policy
Only YouTube Music is supported. Search uses the optional free YouTube Data API v3 key; a pasted YouTube Music /
YouTube link or 11-character video id needs no key at all. Playback uses only the official embedded IFrame
Player at 240×240 (Now Playing) or 208×208 (pinned on other screens), never below 200. No stream extraction,
no ad scripts, no download bypass.

## Playback
- YouTube tracks play in one long-lived WebView that moves between the Now Playing card and the pinned frame.
  On Android, a foreground `PlaybackService` with a `MediaSessionCompat` keeps the process alive, shows
  notification controls, handles audio focus (pause, transient pause/resume, duck), and pauses on
  `ACTION_AUDIO_BECOMING_NOISY`. The **Play in background** setting (off by default) decides whether the
  app pauses the embedded player when it leaves the foreground or locks. If YouTube still blocks background
  playback, the player pauses; the app never bypasses it.
- Legacy offline files saved by older versions play through ExoPlayer/AVPlayer and may continue in the background
  under the foreground service / iOS audio background mode. Lock-screen controls seek, play, pause, and skip.
- The 500 ms progress tick is throttled before it reaches the Android service so the service is not restarted
  twice per second.

## Saved library
The **Save for offline** setting (on by default) controls the **Save for Offline** button. New saves are
metadata bookmarks only: no download starts and `localPath` stays empty. The UI says
"Saved in library (not downloadable)". On load, old-format entries are migrated: an existing app-private audio
file is preserved and playable; a missing file keeps its bookmark without claiming to be offline. The lock gate
never touches this directory.

## Lock
Only the salted SHA-256 hash of `0110` ships. Failed attempts, lockout level, and deadline live in a
`LockStateStore` (SharedPreferences / UserDefaults) and are reloaded at launch, so restart/reboot does not reset
them. Lockouts grow 30s, 60s, 120s, 240s, 480s (cap 900s). The app always starts locked.

## Notifications and issue bus
Channels on Android: `source_status` (default), `ecosystem_issues` (high), `playback` (low). Channel creation is
centralized in `EcoNotify`. On iOS local notifications use `UNUserNotificationCenter`; authorization is requested
once.

`IssueEvent` follows `docs/ecosystem/schemas.json`. Events go first to a local JSON outbox, deduped by
fingerprint + dedupe_key, then to GitHub Issues on `Source-Hub` with labels `issue-event`, `app:source_music`,
`severity:<level>`. Retry delays: 1m, 5m, 15m, 1h. A missing PAT or failed send keeps the event queued and shows
one warning per fingerprint. Tokens, PATs, and emails are redacted before events leave the app.

## Look
Day sky from Great Source AI / SourceBots: `#7EC8F0` top, `#FAD6A0` middle, light peach `#FFD8BE` to
`#FFE5D4` at the bottom. Metallic gold trim `#FFF2B2 → #E6BE68 → #C89B3C → #8F6B24`, gold fill
`#F8E3A0 → #E6C46A → #C9A13B`, dark text `#2A1A04`, icons `#5C4108`. Pill buttons, 24–28 dp/pt cards.
The lock pad copies the SourceBots card (`#D90B1A40 → #E6010208`, gold keys `#F3D27A → #D4AF37 → #B8902E`).
Sacred geometry stays in the lock icon language and low-opacity gold line work.

## Tests
Android (JVM, `testDebugUnitTest`): YouTube-only policy, catalog URL/parsing, HTTPS guard, lock persistence and
exponential lockout, audio-focus decisions, controller playback/background/saved-library behavior, IssueEvent
schema/redaction/outbox/backoff/reporter, Compose UI round trips (Robolectric), repo-wide banned-string scan.
Emulator: `SourceMusicInstrumentedTest`.

iOS: `SourceMusicTests` mirrors those suites, plus `SourceMusicUITests` (`-uiTesting` uses a local fixture catalog
and a same-size placeholder player). The repo-wide banned-string scan also runs in the iOS unit target.
