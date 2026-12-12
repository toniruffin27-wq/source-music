# Source Music architecture

Both apps share one shape: **UI -> view model -> EntitlementGate / OfflineManager -> SevenDigitalRepository**.
`SevenDigitalRepository` has two implementations: the live 7digital client and the Sandbox Preview provider
(used when the consumer key is blank).

All 7digital calls carry `oauth_consumer_key` + `shopId` and `Accept: application/json`; user calls add
`Authorization: Bearer <access token>` obtained through the silent-refresh path.

## Screen / flow -> endpoint map

| Screen / flow | 7digital endpoint(s) | Android implementation | iOS implementation | Local storage | DRM / entitlement rule |
| --- | --- | --- | --- | --- | --- |
| **Auth** (Profile -> Sign in) | `GET {AUTH}/oauth2/authorize` (code + PKCE S256), `POST {AUTH}/oauth2/token` (`authorization_code`, `refresh_token`) | `AuthManager`, `Pkce`, `HttpTokenEndpoint`; browser + `sourcemusic://oauth/callback` intent filter | `AuthManager` (actor), `PKCE`, `HTTPTokenEndpoint`, `WebAuthenticator` (ASWebAuthenticationSession) | EncryptedSharedPreferences (AES256-GCM) / Keychain `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly` | State checked; token refreshed silently 60 s before expiry, one refresh shared by concurrent callers; failed refresh signs out |
| **Search** | `GET /search?q=&type=track,release,artist&page=&pageSize=50` | `SearchViewModel` (300 ms debounce, 50/page), `SearchScreen` | `SearchViewModel`, `SearchView` | Coil / Kingfisher image cache; artwork URLs in Room / CoreData | Public catalogue; shows 200x200 art (600x600 in player), explicit `E` badge, duration, price tier |
| **Now Playing** (mini player) | `GET /user/subscription` then `GET /track/stream` (full HLS) or preview (`/track/preview`, HLS/AAC 320, 30 s) | `EntitlementGate.resolvePlayback`, `ExoPlaybackEngine` (Media3: gapless playlist, 5 s equal-power crossfade on two players, `ClippingConfiguration` 30 s) | `EntitlementGate`, `AVPlaybackEngine` (AVQueuePlayer gapless, two-AVPlayer 5 s crossfade, `forwardPlaybackEndTime` 30 s) | Offline cache (`filesDir/offline_drm` SimpleCache) reused for saved tracks | Subscription checked on **every** play; not active / signed out / error => 30 s preview |
| **Library / Save for Offline** | `GET /user/subscription`, `GET /track/manifest` (Widevine/PlayReady DASH on Android, FairPlay HLS on iOS) | `OfflineManager`, `MediaDrmLicenseCache` (`OfflineLicenseHelper`), `Media3SegmentStore` (`DownloadManager`), `LicenseRenewalScheduler` (`PeriodicWorkRequest` 30 days) | `OfflineManager`, `FairPlayLicenseCache` (persistable keys), `HLSSegmentPersister` (`AVAssetDownloadURLSession`), `LicenseRenewalScheduler` (`BGAppRefreshTask`, 30 days) | Android: encrypted segments in `filesDir/offline_drm`, keySetId + expiry in Room `offline_tracks`. iOS: keys in Application Support/`offline_drm` with `NSFileProtectionComplete`, state in CoreData `OfflineTrack` | Subscribers only; licence expiry = now + 30 days; renewal job skips lapsed users; no DRM-free export, ever |
| **Locker / Purchases** (Library) | `GET /user/locker`, `GET /user/purchases` | `LibraryScreen`, `OfflineManager.saveOwned`, `PrivateOwnedFileStore` | `LibraryView`, `OfflineManager.saveOwned` | DRM-free MP3/FLAC (only where 7digital delivers it) kept in `filesDir/offline_owned` / Application Support (`NSFileProtectionComplete`) | Owned tracks play without subscription; files never leave app-private storage; UI says "Save for Offline" |
| **Radio** | `GET /track/chart`, `GET /release/bydate` (station seeds) | `RadioScreen` | `RadioView` | - | Each queued track passes the entitlement gate (preview when not subscribed) |
| **Profile / Entitlements / Legal** | `GET /user/subscription` | `ProfileScreen`, `LegalScreen` (assets `7DIGITAL_EULA_NOTICE.md`, `PRIVACY_POLICY.md`) | `ProfileView`, `LegalView` (bundle resources) | - | Shows status; Sandbox Preview toggle simulates active/lapsed |
| **Metadata** (bios, reviews, artwork) | `GET /artist/details`, `GET /release/details` (`imageSize=600`) | `MetadataCache` over Room (`artist_bios`, `release_reviews`, `artwork` 600/1200) | `MetadataCache` over CoreData (`ArtistBio`, `ReleaseReview`, `ArtworkCache`) | 7-day read-through cache | - |

## Platform notes

**Android**: `android:allowBackup="false"` plus data-extraction rules excluding everything; R8 (`isMinifyEnabled`,
`isShrinkResources`) with `proguard-rules.pro`; Sentry auto-init disabled in the manifest and started only when
`SENTRY_DSN` is set.

**iOS**: `com.apple.developer.default-data-protection = NSFileProtectionComplete` entitlement, the CoreData store and
every offline file are written with complete protection and excluded from backup. The CoreData model is built in Swift
(`MetadataStore.model`). `project.yml` is the source of truth; CI generates the Xcode project with XcodeGen.

## Tests

| Area | Android | iOS |
| --- | --- | --- |
| PKCE S256 (RFC 7636 vector) | `PkceTest` | `PKCETests` |
| Silent refresh / state check | `AuthManagerTest` | `AuthManagerTests` |
| Entitlement gate -> 30 s preview | `EntitlementGateTest` | `EntitlementGateTests` |
| Debounce + pagination | `SearchViewModelTest` | `SearchViewModelTests` |
| 30-day renewal scheduling | `OfflineAndRenewalTest` (WorkManager test harness) | `OfflineTests` (BGAppRefreshTaskRequest) |
| Search -> Play -> Save for Offline | `SearchPlayOfflineRoundTripTest` (Robolectric Compose + emulator `androidTest`) | `SearchPlayOfflineUITests` (XCUITest) |
