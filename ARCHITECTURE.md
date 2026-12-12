# Source Music architecture (0.2.0)

Both apps share the same structure and names.

| Piece | Android | iOS |
|---|---|---|
| Source enum (YouTube default) | `model/Models.kt` `MusicSource` | `Models/Models.swift` `MusicSource` |
| Source rules | `compliance/Policy.kt` | `Compliance/Policy.swift` |
| API clients + Demo/Preview | `data/Catalogs.kt` | `Data/Catalogs.swift` |
| Playback owner | `player/MusicController.kt` | `Player/MusicController.swift` |
| Native audio | `playback/ExoPlaybackEngine.kt` | `Playback/PlaybackEngine.swift` (AVPlayer) |
| YouTube IFrame Player | `ui/YouTubePlayer.kt` (WebView) | `UI/YouTubePlayer.swift` (WKWebView) |
| Offline Library | `offline/OfflineLibrary.kt` | `Offline/OfflineLibrary.swift` |
| Keys | `settings/ApiKeyStore.kt` (encrypted prefs) | `Settings/APIKeyStore.swift` (Keychain) |
| 0110 lock | `lock/LockGate.kt` + `ui/LockScreen.kt` | `Lock/LockGate.swift` + `UI/LockView.swift` |
| UI + sidebar | `ui/SourceMusicApp.kt`, `ui/theme/Theme.kt` | `UI/RootView.swift`, `UI/Screens.swift`, `UI/Theme.swift` |

## Playback never stops on a source switch
`MusicController` holds two independent pieces of state:
- `activeBrowseSource`: which catalog Search uses. Changing it only resets search results.
- `nowPlaying`: track, queue, position, playing flag. Only `play(queue, index)` (an explicit pick) replaces it.

YouTube tracks never touch the native engine; they play only in the visible embedded player, which reports state
and progress back through a JavaScript bridge. One web view is kept alive and moved between the Now Playing card and
the pinned player, so changing screens does not stop it. When the app goes to the background
(Android `ON_PAUSE`, iOS `scenePhase != .active`) or locks, a YouTube track is paused.

## Look
Day sky from Great Source AI / SourceBots: `#7EC8F0` top, `#FAD6A0` middle, light peach `#FFD8BE` to
`#FFE5D4` at the bottom. Metallic gold trim `#FFF2B2 → #E6BE68 → #C89B3C → #8F6B24`, gold fill
`#F8E3A0 → #E6C46A → #C9A13B`, dark text `#2A1A04`, icons `#5C4108`. Pill buttons, 24–28 dp/pt cards.
The lock pad copies the SourceBots card (`#D90B1A40 → #E6010208`, gold keys `#F3D27A → #D4AF37 → #B8902E`).

## Tests
Android (JVM, `testDebugUnitTest`): controller (default source, switch keeps playback, explicit pick, background
pause, next/previous, offline), policy flags, lock, API URL building and parsing, default keys, offline library,
repo-wide banned-string scan, Compose UI round trips (Robolectric). Emulator: `SourceMusicInstrumentedTest`.
iOS: the same unit suites in `SourceMusicTests`, plus `SourceMusicUITests` (XCUITest, `-uiTesting` demo mode).
