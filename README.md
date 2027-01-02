# Source Music 0.4.0

Source Music is the main app of the Source family. It is a single-user music app for Kate with the
Source look: matte gold, champagne, peach and fine-line sacred geometry.

- **Android (main):** Kotlin, Jetpack Compose, Media3, MediaSession. Package `com.sourcemusic.app`.
- **Version:** 0.4.0, version code 4.
- **iOS companion:** Swift, SwiftUI, AVPlayer, WKWebView, MediaPlayer (`source-music-ios/`).
- **License:** GPL-3.0. See [LICENSE](LICENSE) and [legal/THIRD_PARTY_TERMS.md](legal/THIRD_PARTY_TERMS.md).

Status: Android JVM and Compose tests pass, and the debug and release builds complete in CI.
**Not yet signed off on a physical tablet.** Use [HARDWARE-TEST-CHECKLIST.md](HARDWARE-TEST-CHECKLIST.md)
before calling a build device-verified.

## What the Android app does

- **YouTube Music:** Search YouTube Music with an optional YouTube Data API v3 key, paste a link or an
  11-character video id, open playlists, and load more results. Playback uses the native audio engine
  (youtubedl-android with FFmpeg, GPL-3.0). If extraction fails, the app falls back to the visible
  official YouTube IFrame Player. You can switch between audio-only and video mode on Now Playing.
- **Background playback:** On by default. A foreground `PlaybackService` with a MediaSession keeps audio
  playing, shows notification controls, handles audio focus, ducks on short interruptions and pauses when
  headphones are unplugged.
- **Downloads and offline library:** Save a track offline to download its audio into app storage. Offline
  tracks play with no network. Old downloads from 0.3.0 migrate into the new library. Bookmark-only items
  stay clearly marked and need a download to play offline.
- **Queue, playlists and history:** Play next, reorder the queue, limit the queue to 20 to 50 tracks, turn
  on auto-radio for similar songs, auto-download the next 10 queue items, create and edit playlists, and
  reopen recent plays and saved searches.
- **AI assistant:** Chat about music, attach a picture, ask for song options, and match a described mood
  to tracks in your library. Add your own HTTPS AI endpoint and API key in Settings. No AI key is bundled.
- **Room Listen:** Record a 10-second microphone clip when you tap Listen and identify the song through
  AudD. Add a free AudD token in Settings. The clip is sent only after you tap Listen.
- **Cloud backup:** Back up library metadata, playlists, history and saved searches to your own HTTPS
  backup Worker. Restore them on another tablet. Audio files stay on the device and are never uploaded.
  The Worker code is in [source-music-backend](source-music-backend/README.md).
- **Source ecosystem:** Issue reports go to the Source Hub queue. The app links a GitHub token
  automatically from Source Hub, Great Source AI or SourceBots, or uses a token saved in Settings.
  Great Source AI can send song requests to Source Music with `com.sourcemusic.app` as the target.
- **Lock and privacy:** The app opens on the gold-trimmed `0110` pad. Five wrong tries give a 30-second
  lockout that doubles up to 15 minutes and survives restart. Keys are stored with Android Keystore
  encryption on Android or the Keychain on iOS. The manifest requests no broad storage permission and
  allows cleartext traffic only for loopback.

## Android build and test

Use JDK 17 and Android SDK Platform 35 with build-tools 35.0.0. From `source-music-android/`:

```sh
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon assembleDebug
```

Release builds need the shared Source signing secrets (`SIGNING_KEYSTORE_B64`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). CI runs the tests, builds the
debug and signed release APKs, checks the certificate and publishes a GitHub Release on tags such as
`v0.4.0`.

## Cloud backup Worker

The Worker lives in [source-music-backend](source-music-backend/README.md). Create a Cloudflare KV
namespace, put its ID in `wrangler.toml`, deploy with `npx wrangler deploy`, then paste the HTTPS Worker
URL and a private backup code of 12 or more characters in Source Music Settings. The Worker hashes the
code and stores one JSON snapshot per code. Audio is not included.

## Honest limits

- Native audio extraction depends on YouTube and the bundled engine. YouTube changes can break it;
  the official IFrame Player fallback stays available. You must follow the YouTube Terms of Service.
- The backup Worker is not hosted by the project. You deploy your own copy. If you forget the backup
  code, the saved snapshot cannot be read.
- AI features need your own endpoint and key. Room Listen needs your own AudD token and microphone
  permission.
- The cloud backup, AudD lookup, AI assistant, native extraction and background playback features have
  automated tests, but they are not yet device-tested end to end.

## iOS

The iOS project is in `source-music-ios/`. It keeps YouTube search, the official embedded player,
library bookmarks, legacy offline files, lock, notifications and ecosystem issue reporting. iOS tests
run on macOS CI. This release focuses on Android; the iOS target version is 0.4.0 (build 4).

## Docs and policies

- [ARCHITECTURE.md](ARCHITECTURE.md) — modules and data flow.
- [HARDWARE-TEST-CHECKLIST.md](HARDWARE-TEST-CHECKLIST.md) — manual device checks.
- [legal/THIRD_PARTY_TERMS.md](legal/THIRD_PARTY_TERMS.md) — licenses and service terms.
- [legal/PRIVACY_POLICY.md](legal/PRIVACY_POLICY.md) — what stays on device and what leaves it.
- [source-music-backend/README.md](source-music-backend/README.md) — cloud backup setup.
