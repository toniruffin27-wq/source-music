# Source Music hardware test checklist

Version 0.4.0 (version code 4). Automated JVM and Compose tests pass. **This app is not yet signed off
on a real phone or tablet.** Tick each item only after you see it work.

Use a Galaxy Tab A9+ 5G and a Galaxy Tab S11 if available.

## Install and first run

- [ ] Install `SourceMusic-v0.4.0.apk` on the tablet. Remove an older debug build first.
- [ ] Confirm the package is `com.sourcemusic.app`, version `0.4.0` (version code 4), signed with the
      shared release certificate (SHA-256 `74e8ddb4…0683`).
- [ ] Confirm About/Settings shows GPL-3.0 and the link to the third-party terms.
- [ ] The app opens on the `0110` lock screen. Wrong code shows remaining tries.
- [ ] Restart the app. Failed attempts and the lockout deadline stay.
- [ ] Unlock with `0110`.

## Search, playlists and playback

- [ ] Add a YouTube Data API key in Settings. Text search returns results and Load more adds a page.
- [ ] Turn the Search switch to playlists. Playlist results show song counts, and opening one lists its
      songs.
- [ ] Paste a YouTube Music link and an 11-character video id. Each plays without a search key.
- [ ] Play a song. Now Playing shows art, title, artist, progress and queue controls.
- [ ] Native audio extraction starts and plays. If extraction fails, the official IFrame fallback
      appears and plays.
- [ ] Switch to video mode. The official player stays visible at 200 x 200 dp or larger.
- [ ] Play a track, leave the app and lock the screen. With Play in background on, audio continues and
      notification controls work.
- [ ] Unplug headphones. Playback pauses. Take a call or start another audio app. Audio focus returns
      after the interruption.

## Offline and library

- [ ] Tap Save for offline on a track. The download shows progress and completes.
- [ ] Turn on airplane mode. The downloaded track plays from Saved / Offline.
- [ ] Saved / Offline shows device storage size in bytes.
- [ ] Install over an older 0.3.0 build with a legacy offline file and confirm it appears and plays.
- [ ] Turn Save for offline off in Settings. The save control says saving is off and is disabled.
- [ ] Remove an offline track. Its file is deleted only after your explicit action.

## Queue, playlists and history

- [ ] Add tracks to the queue, use Play next, and reorder items.
- [ ] Set the queue limit between 20 and 50 and check the queue trims correctly.
- [ ] Turn on auto-radio and let a track end. A related track is added or played.
- [ ] Turn on auto-download next 10. Upcoming queue items download.
- [ ] Create a playlist, add a track, rename it and reopen it after restart.
- [ ] Play tracks, then check Recent plays and Saved searches after restart.

## AI assistant and Room Listen

- [ ] Open AI Assistant with no key. It explains that an AI endpoint and key are needed.
- [ ] Add an HTTPS AI endpoint and key in Settings, then ask a music question. A reply appears.
- [ ] Attach a picture and ask for song options. Options appear as selectable tracks.
- [ ] Ask for a playlist from a mood. Matching library tracks appear.
- [ ] Add an AudD token, open Room Listen, allow microphone permission, play music near the tablet and
      tap Listen. A 10-second clip is recorded and a match or clear error appears.
- [ ] Deny microphone permission. The screen explains the permission is needed and does not crash.

## Cloud backup

- [ ] Deploy your own Worker from `source-music-backend/` and paste its HTTPS URL in Settings.
- [ ] Enter a backup code shorter than 12 characters. The app refuses it with a clear message.
- [ ] Back up with a valid code. The message shows track and playlist counts.
- [ ] Restore on a second install or after clearing data. Tracks metadata, playlists, recent plays and
      saved searches return. The app says audio files are not included.
- [ ] Use a wrong backup code. The app reports that no backup was found.
- [ ] Check the Worker KV entry. It has JSON metadata and no audio data.

## Source ecosystem

- [ ] With a token saved in Source Hub, Great Source AI or SourceBots, Settings shows it is linked
      automatically. Save your own token to override it, then clear it to return to the linked one.
- [ ] With no token, a queued issue warns once and stays in the local outbox.
- [ ] With a GitHub token, send saved reports. A test issue reaches Source Hub Issues with the
      `issue-event` label.
- [ ] In Great Source AI say "play <song> on Source Music". Source Music opens and searches for the song.
- [ ] No token, API key or email appears in logs or notifications.

## Screen and tablet

- [ ] Rotate the tablet. Controls stay reachable and text does not overlap.
- [ ] Set font size to 130%. All screens remain usable.
- [ ] Lock from the sidebar. The lock screen shows and playback follows the background setting.

## iOS (needs a Mac with Xcode)

- [ ] Build and run `SourceMusicTests` and `SourceMusicUITests`.
- [ ] Run the same checks for search, saving, background setting, lock, notifications and lock-screen
      controls.
