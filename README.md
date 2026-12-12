# Source Music

Native music app backed solely by the **7digital API** (catalogue, locker, purchases, subscription streaming).

| Folder | Platform | Stack |
| --- | --- | --- |
| `source-music-android/` | Android 7.0+ (minSdk 24, target/compile 35) | 100% Kotlin, Jetpack Compose, Media3 ExoPlayer, Room, WorkManager, Coil, EncryptedSharedPreferences |
| `source-music-ios/` | iOS 16.0+ | 100% Swift, SwiftUI, AVFoundation, CoreData (programmatic model), BackgroundTasks, Kingfisher (SPM), Keychain |
| `legal/` | both | `7DIGITAL_EULA_NOTICE.md`, `PRIVACY_POLICY.md` (bundled into both apps; shown in Profile -> Legal) |

No cross-platform framework, no ad SDKs, no analytics. Crash reporting (Sentry) is optional and inert until a DSN is supplied.
Offline listening is always called **Save for Offline**; protected content never leaves app-private storage.

See [ARCHITECTURE.md](ARCHITECTURE.md) for the screen -> endpoint map.

---

## 1. 7digital sandbox keys

Until a consumer key is set, both apps run the clearly labelled **Sandbox Preview** provider (bundled demo catalogue,
bundled tone audio, no network). It implements the same `SevenDigitalRepository` interface as the live client, so the
UI and the automated round-trip tests work out of the box.

### Android

Either environment variables (CI) or `source-music-android/local.properties` (git-ignored):

```properties
SEVEN_DIGITAL_CONSUMER_KEY=your-sandbox-consumer-key
SEVEN_DIGITAL_SHOP_ID=34
SEVEN_DIGITAL_API_URL=https://api.7digital.com/1.2
SEVEN_DIGITAL_AUTH_URL=https://account.7digital.com
SENTRY_DSN=
```

These become `BuildConfig.SEVEN_DIGITAL_CONSUMER_KEY`, `BuildConfig.SEVEN_DIGITAL_API_URL`, `BuildConfig.SEVEN_DIGITAL_AUTH_URL`,
`BuildConfig.SEVEN_DIGITAL_SHOP_ID`, `BuildConfig.SENTRY_DSN`. Environment variables win over `local.properties`.
OAuth redirect URI: `sourcemusic://oauth/callback` (register it with 7digital).

### iOS

```bash
cp source-music-ios/Config/Secrets.example.xcconfig source-music-ios/Config/Secrets.xcconfig   # git-ignored
```

Fill in `SEVEN_DIGITAL_CONSUMER_KEY`, `SEVEN_DIGITAL_SHOP_ID`, `SEVEN_DIGITAL_FAIRPLAY_CERT_URL`, optional `SENTRY_DSN`,
and `SOURCE_MUSIC_TEAM_ID` (Apple team). In `.xcconfig` files write `//` as `/$()/`
(e.g. `https:/$()/api.7digital.com/1.2`). Values flow into Info.plist and are read by `AppConfig.fromBundle()`.

> Endpoint paths (`/search`, `/track/stream`, `/track/manifest`, `/user/subscription`, `/user/locker`, `/user/purchases`)
> and the OAuth 2.0 + PKCE identity endpoints (`/oauth2/authorize`, `/oauth2/token`) follow the product brief. Confirm them
> against the 7digital sandbox documentation that comes with your keys; each one is a single constant in the live client.

## 2. Build & test

### Android (JDK 17)

```bash
cd source-music-android
./gradlew testDebugUnitTest          # unit tests + Compose round-trip (Robolectric)
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease            # R8 minified + resource shrinking; unsigned unless keystore.properties exists
./gradlew connectedDebugAndroidTest  # instrumentation round-trip on a device/emulator
```

### iOS (Xcode 16, macOS 15)

```bash
brew install xcodegen
cd source-music-ios
xcodegen generate                    # creates SourceMusic.xcodeproj from project.yml
xcodebuild test -project SourceMusic.xcodeproj -scheme SourceMusic \
  -destination 'platform=iOS Simulator,name=iPhone 16'
```

The scheme runs `SourceMusicTests` (unit) and `SourceMusicUITests` (XCUITest Search -> Play -> Save for Offline).

### CI

- `.github/workflows/android.yml`: unit + Compose tests, `assembleDebug` + `assembleRelease` (R8), aapt/size/SHA-256 check,
  APK artifact, emulator instrumentation test, guarded Play Console **internal** track upload.
- `.github/workflows/ios.yml` (macos-15): XcodeGen, Simulator build, unit tests, XCUITest round-trip, guarded TestFlight upload.

Deploy jobs skip themselves unless their secrets exist:

| Workflow | Secrets |
| --- | --- |
| Android -> Play internal | `PLAY_SERVICE_ACCOUNT_JSON`, `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` |
| iOS -> TestFlight | `APPLE_TEAM_ID`, `APPLE_CERT_P12_BASE64`, `APPLE_CERT_PASSWORD`, `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8_BASE64` |

## 3. Release signing (Kate signs locally)

### Android

```bash
keytool -genkeypair -v -keystore source-music-release.jks -alias sourcemusic -keyalg RSA -keysize 4096 -validity 10000
```

Create `source-music-android/keystore.properties` (git-ignored):

```properties
storeFile=../source-music-release.jks
storePassword=...
keyAlias=sourcemusic
keyPassword=...
```

Then `./gradlew bundleRelease` (Play) or `./gradlew assembleRelease` (signed APK). Keep the keystore and passwords offline;
losing them means you can never update the app. Enrol in Play App Signing when creating the Play Console listing.

### iOS

1. Set `SOURCE_MUSIC_TEAM_ID` in `Config/Secrets.xcconfig`, run `xcodegen generate`, open `SourceMusic.xcodeproj`.
2. Signing & Capabilities: Automatic signing with your team (Data Protection = Complete is already in the entitlements).
3. Product -> Archive -> Distribute App -> App Store Connect -> Upload -> TestFlight.

## 4. Commercial reality check

7digital is a **B2B wholesale** platform:

- Production access needs a **signed commercial contract** and **minimum monthly commitments**.
- A-la-carte purchases need **your own PCI-DSS compliant payment flow** (this repo contains no payment processing).
- The **sandbox is free; production is not**.
- FairPlay (iOS) and Widevine/PlayReady (Android) licence servers and certificates are provisioned through that agreement.

Build and test against the sandbox first. **Treat the 7digital contract as a blocking dependency for launch.** The bundled
EULA notice is a placeholder until replaced with the exact end user terms from the signed agreement.
