# Third-party music sources

Source Music is a personal player. It only uses each service the way that service allows.

## YouTube (YouTube Data API v3 + YouTube IFrame Player)
- Search uses the user's own Google Cloud API key (YouTube API Services Terms and Developer Policies apply).
- Playback happens only in the official embedded IFrame Player, which stays visible at 200×200 or larger.
- No background audio, no offline downloads, no ad blocking, no changes to the player, no stream extraction.

## SoundCloud API
- Search and streaming with the user's own OAuth token. Streaming only; offline downloads are disabled.
- Track titles, artists and artwork stay credited to SoundCloud and the uploader.

## Jamendo API v3.0
- Search and streaming with a Jamendo client_id (non-commercial use).
- Save for Offline only when the track's `audiodownload_allowed` is true. Tracks are Creative Commons licensed
  by their artists; their licence terms apply.
