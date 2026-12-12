# Source Music 0.2.0

Native music player for Kate, in the Source family look (SourceBots / Great Source AI / Sevz).

- **Android**: Kotlin + Jetpack Compose + Media3 ExoPlayer (`source-music-android/`)
- **iOS**: Swift + SwiftUI + AVPlayer + WKWebView (`source-music-ios/`)

Status: builds and automated tests run in GitHub Actions. **UNTESTED on a real phone or tablet.**

## Three sources (browse/search switcher)

| Slot | Source | Search | Playback | Save for Offline |
|---|---|---|---|---|
| 1 (Default) | **YouTube Data API v3** | `search?part=snippet&type=video&videoCategoryId=10` (10,000 units/day free; a search costs 100) | Embedded official **YouTube IFrame Player** only | **No** |
| 2 | **SoundCloud API** | `GET https://api.soundcloud.com/tracks?q=...` (OAuth token) | Native (ExoPlayer / AVPlayer) | **No** (streaming only) |
| 3 | **Jamendo API v3.0** | `GET https://api.jamendo.com/v3.0/tracks/?client_id=...&audioformat=mp32` | Native (ExoPlayer / AVPlayer) | **Yes**, when `audiodownload_allowed` is true |

The active source shows in the top chip row and in the left sidebar. Switching the browse source never stops
or changes the track that is playing; only picking a new track does.

### YouTube rules (enforced in code and shown in the app)
"YouTube policy: video must stay visible (min 200×200), no background audio, no offline downloads, ads untouched."
- The IFrame Player is shown at 240×240 in the album-art card, and pinned at 208×208 on every other screen.
- Playback pauses when the app leaves the foreground or is locked.
- Save for Offline is disabled for YouTube tracks. No stream extraction tools of any kind.

### SoundCloud rules
"SoundCloud policy: streaming only — offline downloads disabled."

### Jamendo offline
Tracks whose artists allow downloads are saved into app-private storage (Android app sandbox, no backup;
iOS Data Protection "complete", excluded from backup) and listed in the Offline Library with the badge
"Offline Ready • Indie / Creative Commons".

## API keys
- Enter your own keys in **API Keys & Settings** (Android: EncryptedSharedPreferences; iOS: Keychain). They are never logged.
- Build-time defaults: `YOUTUBE_DATA_API_KEY` and `JAMENDO_CLIENT_ID` are read from the environment
  (Android `BuildConfig.DEFAULT_YOUTUBE_API_KEY` / `DEFAULT_JAMENDO_CLIENT_ID`) or `Config/Secrets.xcconfig` (iOS,
  git-ignored). CI fills them from repository secrets. A key typed in Settings always wins. No key values are in git.
- With no key at all, each source shows clearly labelled **Demo/Preview** tracks.

## Lock
The app opens on the gold-trimmed `0110` code pad (also "Lock App" in the sidebar). Only a salted SHA-256 of
the code ships. 5 wrong tries = 30 second wait.

## Build and test
Android:
```
cd source-music-android
./gradlew testDebugUnitTest assembleDebug
```
iOS (macOS with Xcode 16):
```
cd source-music-ios
brew install xcodegen && xcodegen generate
xcodebuild test -project SourceMusic.xcodeproj -scheme SourceMusic -destination 'platform=iOS Simulator,name=iPhone 16'
```
See `ARCHITECTURE.md` for the design and `legal/` for privacy and third-party terms.
