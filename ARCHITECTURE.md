# Source Music architecture

Source Music 0.4.0 has one Android app (`source-music-android/`) and one iOS companion
(`source-music-ios/`). The Android app is the main app. Both are GPL-3.0; see `LICENSE`.

## Android layers

- **`ui/SourceMusicApp.kt`** — Compose screens: Now Playing, Search, Saved / Offline, Playlists / Queue,
  AI Assistant, Room Listen and Settings. The layout shows video mode, progress, queue controls, saved
  searches, playlists, offline storage size, backup controls and key fields. Hardware media keys and
  back navigation are handled here.
- **`player/MusicController.kt`** — single owner of playback state. It runs search paging, playlist
  loading, link and video-id detection, mode switching (PREPARING, NATIVE, IFRAME), the native audio
  engine, downloads, queue rules, auto-radio, history, saved searches, AI helpers, Room Listen, handoff
  from Great Source AI and backup triggers. Stale async results are dropped with a switch token.
- **`audio/NativeAudioExtractor.kt`** — extracts audio with youtubedl-android and FFmpeg on a background
  thread with progress updates and one retry. URLs and keys are never logged.
- **`offline/OfflineLibrary.kt`, `PlaylistStore.kt`, `HistoryStore.kt`** — real downloaded audio in
  app-private storage, legacy 0.3.0 file migration, bookmark-only and cloud-backed flags, playlists,
  recent plays and saved searches. Audio files are never sent to the cloud.
- **`cloud/CloudBackup.kt`** — `LibrarySnapshot` JSON (tracks metadata, playlists, recent, saved
  searches), `CloudBackupClient` using HTTPS with the `X-Backup-Key` header, and `BackupManager` for
  upload and merge restore.
- **`assistant/MusicAssistant.kt`** — chat, picture input, song options and playlist matching against a
  configurable HTTPS AI endpoint.
- **`room/RoomListen.kt`** — 10-second microphone recorder, AudD client and response parser.
- **`settings/ApiKeyStore.kt`, `SharedTokenSync.kt`, `PlaybackSettings.kt`** — Keystore-encrypted keys,
  token link from sibling Source apps through cert-pinned content providers, background playback,
  auto-download, queue limit and service URLs.
- **`data/Catalogs.kt`, `TrackJson.kt`, `Http.kt`** — YouTube Data API v3 search and playlists, paging,
  JSON mapping, and HTTP retry for 403/429/5xx.
- **`playback/PlaybackService.kt`** — foreground media service, notification controls, audio focus.
- **`compliance/Policy.kt`** — user-facing policy text: GPL-3.0 license, YouTube terms, no ad blocking,
  honest offline and cloud labels.
- **`lock/`, `issue/`, `notify/`** — 0110 lock with persisted attempts, issue outbox and GitHub Issues
  transport, notification channels and Android 13+ permission.

## Playback flow

1. A user chooses a search result, playlist item, queue item, link or handoff request.
2. `MusicController` sets state to PREPARING and calls the native extractor into cache.
3. On success the Media3 player starts and state becomes NATIVE. Progress is published to the UI,
   MediaSession and notification.
4. On extraction failure the controller falls back to the visible official IFrame Player and state
   becomes IFRAME. Video mode shows that player at 200 x 200 dp or larger.
5. Save for offline copies completed native audio into the offline library. Cloud backup uploads only
   the metadata snapshot.

## Cloud backup protocol

- Endpoint: `<worker-url>/backup`.
- `POST` with header `X-Backup-Key: <code>` and a JSON snapshot (`version: 1`, `tracks`, `playlists`,
  `recent`, `savedSearches`). `GET` with the same header returns the snapshot.
- The Worker hashes the code with SHA-256, stores the snapshot in KV, limits it to 2 MB and rejects
  codes shorter than 12 characters. See `source-music-backend/`.

## Ecosystem

- Issue reports use a Keystore token, else a linked token from Source Hub, Great Source AI or
  SourceBots via cert-pinned providers under the signature permission
  `com.sourceai.permission.ECOSYSTEM_AUTH`.
- Great Source AI sends song requests with `com.unfiltered.chat.action.SEND_TO_MUSIC`; Source Music
  accepts them only from the pinned sender when the request carries the ecosystem permission.

## iOS companion

The iOS target keeps SwiftUI screens, the official embedded player, library bookmarks, legacy local
files, 0110 lock, notifications, Keychain storage and ecosystem issue reporting. It shares the same
GPL-3.0 license and version 0.4.0 (build 4). It is built and tested on a macOS runner.

## Tests

Android JVM and Robolectric Compose tests cover the controller, playback/fallback behavior, offline
downloads and migration, playlists/history, AI matching, AudD parsing, cloud backup protocol, lock,
compliance text, packaging safety, token sync, UI round trips and a repo-wide forbidden-string scan.
CI also runs an emulator instrumented test and builds the split-free release APK.
