# Source Music hardware test checklist

Version 0.3.0 (version code 3). The automated JVM tests pass. **This app is not yet signed off on a real phone or tablet.**

Use a Galaxy Tab A9+ 5G and a Galaxy Tab 11 if available. Tick each item only after you see it work.

## Install and first run
- [ ] Install the signed release APK on the tablet. Remove any older debug install first.
- [ ] Confirm the package is `com.sourcemusic.app`, version `0.3.0` (version code 3), signed with the shared release certificate (SHA-256 `74e8ddb4…0683`).
- [ ] App opens on the 0110 lock screen.
- [ ] Wrong code shows the remaining tries. Restart the app: the attempts and lockout deadline stay.
- [ ] Unlock with 0110.

## YouTube Music
- [ ] Paste a YouTube Music link or 11-character video id in Search. It plays without any API key.
- [ ] Optional: add a YouTube Data API key in Settings. Text search returns results.
- [ ] The embedded player is always at least 200 x 200 dp and stays visible.
- [ ] Tap **Save for Offline**. The item appears under **Saved / Offline** and says "Saved in library (not downloadable)".
- [ ] Turn **Save for offline** off in Settings. The **Save for Offline** button is disabled and says saving is off.
- [ ] Turn **Save for offline** on again. Saving works again after restart.

## Background play
- [ ] With **Play in background** off, leave the app or lock the screen. YouTube playback pauses.
- [ ] Turn **Play in background** on in Settings. Play a track, leave the app, and lock the screen. Playback continues if YouTube allows it.
- [ ] If YouTube pauses playback, the app does not crash and shows the paused state.
- [ ] Notification controls play, pause, next, and previous.
- [ ] Unplug headphones. Playback pauses.
- [ ] A phone call or another audio app pauses playback; audio focus returns when the call ends.
- [ ] Legacy offline files play and continue in the background.

## Screen and tablet
- [ ] Rotate the tablet. Controls stay reachable and the player stays at least 200 x 200 dp.
- [ ] Set font size to 130%. Text does not overlap controls.
- [ ] Sidebar opens on tablet and landscape.
- [ ] Lock from the sidebar. The lock screen shows and playback follows the background setting.

## Network and errors
- [ ] Turn on airplane mode and search. The app shows a clear error and does not crash.
- [ ] Turn off Wi-Fi and mobile data while a track plays. The app shows the paused or error state.
- [ ] Add a GitHub PAT in Settings. A test issue reaches Source-Hub Issues with the `issue-event` label.
- [ ] Without a PAT, a queued issue warns once and stays in the local outbox.
- [ ] No token, API key, or email appears in logs or notifications.

## iOS (needs a Mac with Xcode)
- [ ] Build and run `SourceMusicTests` and `SourceMusicUITests`.
- [ ] Run the same checks for search, saving, background setting, lock, notifications, and lock-screen controls.
