# Source Music 0.3.0

A single-user music app for Kate in the Source family look (gold, champagne, peach, sacred geometry).

- **Android**: Kotlin + Jetpack Compose + Media3 ExoPlayer + MediaSession (`source-music-android/`)
- **iOS**: Swift + SwiftUI + AVPlayer + WKWebView + MediaPlayer (`source-music-ios/`)

Status: Android unit, Compose, and build checks pass. iOS tests run in GitHub Actions on a Mac runner.
**UNTESTED on a real phone or tablet.** Use [HARDWARE-TEST-CHECKLIST.md](HARDWARE-TEST-CHECKLIST.md) before
calling a release finished.

## One source: YouTube Music

Source Music is **YouTube Music only**. There are no other music providers, demo tracks, or third-party catalogs.

| Path | How it works |
|---|---|
| Search (optional) | YouTube Data API v3 (`10,000` units/day free; a search costs `100`). A free key in Settings enables in-app search. Playback and the saved library work without paid keys. |
| Playback | The official embedded YouTube **IFrame Player** in a WebView that is always at least 200×200 dp/pt and visible. No stream extraction, no ad changes. |
| Saved library | Use **Save for Offline** on Now Playing or turn it off in **Settings → Playback & Offline**. YouTube Music controls downloads, so the app says **"Saved in library (not downloadable)"** and never fakes a download. |
| Legacy offline files | Files saved by older app versions stay in app-private storage and remain playable on Android/iOS. Removing an item deletes its file only on explicit user action. |

### Honest limits
- **Settings → Playback & Offline** has **Play in background** (off by default). When it is on, Source Music does
  not pause the embedded player when the app leaves the foreground or locks. YouTube may still pause playback.
  Legacy local files always continue in the background.
- On Android, a foreground `PlaybackService` with a MediaSession keeps the process alive, shows notification
  controls, requests audio focus, ducks on transient focus loss, and pauses on headphone unplug. It does **not**
  bypass YouTube restrictions.
- On iOS, lock-screen / Control Center controls and background audio are wired for allowed legacy local audio.
  YouTube playback pauses when the scene is inactive unless **Play in background** is on.

### No-key behavior
- No developer key is needed to play: paste any YouTube Music / YouTube link or 11-character video id into
  Search and it plays in the official embedded player.
- Without a YouTube Data API key, text search shows a clear message and does not make a network call.
- No paid API keys are required anywhere.

## Saved library
Saved items are listed under **Saved / Offline**. Tap **Save for Offline** on Now Playing. The switch
**Save for offline** in **Settings → Playback & Offline** can turn saving off. The screen explains:
"Saved items are library bookmarks because YouTube Music controls downloads. Legacy offline files stay playable;
nothing is faked as a download."

## Lock
The app opens on the gold-trimmed `0110` code pad (also "Lock App" in the sidebar). Only a salted SHA-256 of
the code ships. Failed attempts and the lockout deadline are persisted on device and survive restart/reboot.
5 wrong tries = 30 seconds, then 60s, 120s, 240s, 480s, capped at 15 minutes. Saved music is never wiped by a lock.

## Notifications
One helper (`EcoNotify`) owns channels:
- `source_status` — default importance, saves and finishes
- `ecosystem_issues` — high importance, warnings and errors
- `playback` — low importance, media controls

Android 13+ asks for notification permission once with a clear reason; core features still work if denied.

## Issue reporting (zero-cost ecosystem bus)
Optional GitHub PAT in **Settings & Ecosystem** (Android: Keystore-backed encrypted preferences; iOS: Keychain).
Use a fine-grained PAT for `toniruffin27-wq` with **Issues read/write** on `Source-Hub` only. Never use a password,
never log the token. Issues are emitted as `IssueEvent` JSON to GitHub Issues labelled
`issue-event`, `app:source_music`, `severity:<level>` on `toniruffin27-wq/Source-Hub`.

When a PAT or network is missing, events stay in a local outbox and retry after 1m, 5m, 15m, 1h. The app shows
one local warning per fingerprint. Messages and stack traces are redacted for tokens, PATs, and emails before
they leave the device. Shared schemas live in `docs/ecosystem/schemas.json`.

## Security
- All remote traffic is HTTPS. Cleartext is permitted only for `127.0.0.1` and `localhost` (local testing).
- Android manifest permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `WAKE_LOCK`. No storage permissions.
- iOS has no third-party API keys except the optional YouTube search key and GitHub PAT.
- API keys and PAT are never written to source, Gradle files, logs, or notifications.

## Build and test
Android:
```
cd source-music-android
./gradlew testDebugUnitTest assembleDebug assembleRelease
```
Release builds are never debug-signed. CI signs release builds with the shared Source ecosystem release key
(certificate SHA-256 `74e8ddb4…0683`, the same key as Source-Hub, SourceBots, Great Source AI and Source Reader
AI) when the repository secrets `SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and
`SIGNING_KEY_PASSWORD` exist. For a local signed release, export `SIGNING_KEYSTORE` (path to the `.jks`),
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`, or add a git-ignored
`keystore.properties`. Without a key the release APK is unsigned. Pushing a tag such as `v0.3.0` publishes the
signed APK on the Releases page. CI builds a signed Play bundle only when Play secrets exist.

## Install on Android
The signed release APK is `SourceMusic-v0.3.0.apk` on the Releases page. Download it on the tablet, enable
"Install unknown apps" for your browser or file manager, tap the APK, and allow the install. Remove any debug
install first: Android will refuse the signed release over the debug key. The debug APK is
`source-music-android/app/build/outputs/apk/debug/app-debug.apk`. It uses the Android debug key and is not a
Play Store build. Neither APK has been checked on a real tablet yet. Do not use the debug APK for payments or
store upload.

iOS (macOS with Xcode 16):
```
cd source-music-ios
brew install xcodegen && xcodegen generate
xcodebuild test -project SourceMusic.xcodeproj -scheme SourceMusic -destination 'platform=iOS Simulator,name=iPhone 16'
```
See `ARCHITECTURE.md` for the design and `legal/` for privacy and third-party terms.

## License
Source Music is under a personal-use license: see [LICENSE](LICENSE). Third-party components, YouTube API
Services terms, and GitHub terms are in [legal/THIRD_PARTY_TERMS.md](legal/THIRD_PARTY_TERMS.md). The privacy
policy is in [legal/PRIVACY_POLICY.md](legal/PRIVACY_POLICY.md).
