# Third-party terms

Source Music is licensed under GNU GPL version 3. See [../LICENSE](../LICENSE). Third-party components
keep their own licenses and terms.

## Native audio engine: youtubedl-android and FFmpeg

Source Music Android uses `io.github.junkfood02.youtubedl-android:library:0.18.1` and
`io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1`, which include FFmpeg. Those components are
licensed under GNU GPL version 3. Source Music is distributed under GPL-3.0 so the combined work follows
the same license. The complete corresponding source is this repository, including the dependency
versions in `source-music-android/app/build.gradle.kts` and the build instructions in `README.md`.
There is no warranty, including no warranty of fitness for a particular purpose.

## YouTube and YouTube Music

Source Music uses YouTube Data API v3 for optional search and the official embedded YouTube IFrame
Player for video and fallback playback. Native audio extraction uses the bundled engine above for
audio-only playback and downloads. By using these features you agree to the YouTube Terms of Service,
the Google Privacy Policy and the YouTube API Services Terms and Developer Policies.

- Search uses your own Google Cloud API key. The free quota is 10,000 units per day; a search costs
  100 units.
- The app does not block ads, change the official player, bypass paid features, or unlock regional or
  account restrictions.
- Video titles, channel names, thumbnails and playback stay credited to YouTube and the creators.
- YouTube controls its service and can change it at any time. Native extraction can fail, and the app
  then falls back to the official IFrame Player.
- Downloaded audio is kept in app-private storage for personal offline playback. You are responsible
  for following the YouTube Terms and applicable law.

## YouTube API Services

YouTube API Services are provided by Google. See the YouTube Terms of Service
(https://www.youtube.com/t/terms), the Google Privacy Policy (https://policies.google.com/privacy) and
the YouTube API Services Terms and Developer Policies (https://developers.google.com/youtube/terms).

## AI assistant

The AI assistant sends your prompt, and a picture only when you attach one, to the HTTPS AI endpoint
and key that you enter in Settings. No AI provider or key is bundled. The provider's own terms and
privacy policy apply to that request.

## AudD (Room Listen)

Room Listen sends a 10-second audio clip to AudD over HTTPS only when you tap Listen. It needs your own
free AudD API token. AudD's terms and privacy policy apply to the request. Without a token the screen
does not record or send audio.

## Cloud backup Worker

Cloud backup uses a Cloudflare Worker that you deploy under your own Cloudflare account. The app sends
library metadata, playlists, recent plays and saved searches to that HTTPS URL. Audio files stay on the
device. Cloudflare's terms and privacy policy apply to hosting. If you forget the backup code, the
snapshot cannot be read. See `source-music-backend/README.md`.

## GitHub Issues

Optional issue reporting uses the GitHub REST API with a fine-grained personal access token limited to
`toniruffin27-wq/Source-Hub` Issues read/write. The token can be saved in the app or linked from a
sibling Source app that already has one. GitHub's Terms of Service and Privacy Statement apply.

## Other open-source components

Android: Kotlin, Jetpack Compose, AndroidX, Media3, OkHttp, Coil, kotlinx.coroutines, kotlinx.serialization,
and Sentry (crash reporting only when configured). iOS: SwiftUI, AVFoundation, WebKit, MediaPlayer and
CryptoKit. Their own licenses apply.
