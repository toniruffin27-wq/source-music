# Source Music privacy policy

Source Music keeps your music library, downloaded audio, playlists, recent plays and saved searches on
your device by default. There are no accounts, ads or analytics SDKs.

## What stays on the device

- Downloaded audio files, the offline library, playlists, recent plays, saved searches, playback
  settings and AI options are stored in app-private storage.
- Lock attempts, the lockout deadline and the 0110 lock stay on the device.
- API keys, the GitHub token, the AudD token and the backup code are stored with Android Keystore
  encryption on Android and in the Keychain on iOS. They are never logged.
- Issue reports stay in a local outbox until a GitHub token is available.

## What leaves the device, and only when you use that feature

- **YouTube:** search text and video or playlist ids go to YouTube Data API v3 and YouTube over HTTPS.
- **Native audio engine:** the video id is used to fetch audio from YouTube Music over HTTPS for
  playback or an offline save.
- **AI assistant:** your message, and a picture only when you attach one, goes to the HTTPS endpoint
  you configure. No prompt is sent when no endpoint is set.
- **Room Listen:** a 10-second microphone clip goes to AudD over HTTPS only after you tap Listen. The
  app asks for microphone permission first. The clip is not kept by the app after the request.
- **Cloud backup:** library metadata, playlists, recent plays and saved searches go to the HTTPS
  Worker URL you configure. Audio files are not uploaded. The backup code travels only in the
  `X-Backup-Key` header; the Worker hashes it and does not store it.
- **Issue reports:** a redacted error report goes to GitHub Issues for `toniruffin27-wq/Source-Hub`
  when a GitHub token is available. Messages, prompts, document content and secrets are not included.
- **Linked GitHub token:** with your permission, Source Music asks a sibling Source app on the same
  device for its saved GitHub token through a cert-pinned provider. The token is used in memory and
  is not written to Source Music storage.

## Your choices

- Keep the AI endpoint, AudD token, GitHub token and backup URL blank to keep those features local.
- Deny microphone permission; Room Listen disables recording and shows a message.
- Use the same backup code on your own tablets to move metadata. Delete the Worker or its KV data to
  remove cloud snapshots.
- Removing a downloaded track deletes its audio file. Uninstalling the app deletes all local data.
  Export or back up first if you may want it again.

## Permissions

Android asks for internet access, network state, foreground media playback, notifications (Android
13+), wake lock and microphone. It does not request broad storage access. Cleartext traffic is blocked
except for local loopback.
