# Source Music privacy policy

Source Music is a single-user app. It has no accounts, ads, analytics, or tracking.

## Data kept on this device
- Search queries and results are shown in the app. Search uses the optional YouTube Data API key you enter.
- Saved library bookmarks live in app-private storage (Android app sandbox, no backup; iOS app container with
  Data Protection and excluded from backup). Legacy offline files stay in app-private storage until you remove
  them.
- The 0110 lock code is kept only as a salted SHA-256 hash. Failed attempts and the lockout deadline are stored
  locally so a restart does not reset them.
- API keys and a GitHub PAT you enter are stored encrypted on this device (Android Keystore-backed encrypted
  preferences; iOS Keychain) and are sent only to the service they belong to: Google for YouTube search, GitHub
  for issue reporting.

## Issue reports
When you add a GitHub PAT, runtime issues are sent as IssueEvents to the private Source-Hub GitHub Issues queue.
Each event contains the app version, severity, category, code, a short message, a stack trace and context such
as the screen and operation. Tokens, PATs, email addresses and document/text content are redacted or never
included. Without a PAT, events stay in a local outbox and are not sent.

## Network
All remote calls use HTTPS. Cleartext is allowed only for loopback (`127.0.0.1`, `localhost`) so local tests and
local models keep working. Playback uses the official embedded YouTube IFrame Player; no stream extraction is
used.

## Contact
This is a personal app for Kate. There is no third-party data sale or sharing.
