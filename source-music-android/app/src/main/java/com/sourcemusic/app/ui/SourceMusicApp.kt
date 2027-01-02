package com.sourcemusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.BuildConfig
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.player.NowPlayingState
import com.sourcemusic.app.settings.SharedTokenSync
import com.sourcemusic.app.ui.theme.Sm
import com.sourcemusic.app.ui.theme.SourceMusicTheme
import com.sourcemusic.app.ui.theme.goldTrim
import kotlinx.coroutines.launch

enum class Screen(val label: String) {
    NOW_PLAYING("Now Playing"),
    SEARCH("Search"),
    OFFLINE("Saved / Offline"),
    QUEUE("Playlists / Queue"),
    SETTINGS("Settings & Ecosystem"),
}

/**
 * Root. [embedYouTube] is false only in JVM tests, which get a same-size placeholder instead of a WebView.
 */
@Composable
fun SourceMusicApp(container: AppContainer, embedYouTube: Boolean = true) {
    SourceMusicTheme {
        val controller = container.controller
        var locked by remember { mutableStateOf(container.lockGate.isLocked) }
        val context = LocalContext.current
        val host = if (embedYouTube) remember { YouTubeHost(context, controller) } else null
        DisposableEffect(host) { onDispose { host?.destroy() } }

        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val obs = LifecycleEventObserver { _, e ->
                when (e) {
                    Lifecycle.Event.ON_PAUSE -> { if (controller.onAppBackgrounded()) host?.onBackground() }
                    Lifecycle.Event.ON_RESUME -> host?.onForeground()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(obs)
            onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
        }

        val now by controller.nowPlaying.collectAsState()
        val seek by controller.youTubeSeek.collectAsState()
        val pendingSong by controller.pendingSongRequest.collectAsState()
        LaunchedEffect(locked, pendingSong?.id) {
            if (!locked && pendingSong != null) controller.processPendingSongRequest()
        }
        val videoId = now.track?.takeIf { !it.isLocalAudioFile }?.youtubeVideoId
        if (host != null) {
            LaunchedEffect(videoId) { if (videoId != null) host.load(videoId) else host.clear() }
            LaunchedEffect(videoId, now.isPlaying) { if (videoId != null) host.setPlaying(now.isPlaying) }
            LaunchedEffect(seek) { seek?.let { host.seek(it); controller.consumeYouTubeSeek() } }
        }

        if (locked) {
            LockScreen(container.lockGate) { locked = false }
        } else {
            MainShell(container, host) {
                if (controller.onAppBackgrounded()) host?.onBackground()
                container.lockGate.lock()
                locked = true
            }
        }
    }
}

@Composable
private fun MainShell(container: AppContainer, host: YouTubeHost?, onLock: () -> Unit) {
    val controller = container.controller
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var screen by rememberSaveable { mutableStateOf(Screen.NOW_PLAYING) }
    val now by controller.nowPlaying.collectAsState()
    val notice by controller.notice.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        controller.clearNotice()
        snackbar.showSnackbar(n)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            Sidebar(
                screen = screen,
                onScreen = { screen = it; scope.launch { drawerState.close() } },
                onLock = { scope.launch { drawerState.close() }; onLock() },
            )
        },
    ) {
        Box(Modifier.fillMaxSize().background(Sm.sky)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                TopBar(screen.label) { scope.launch { drawerState.open() } }
                val yt = now.track?.takeIf { !it.isLocalAudioFile && it.youtubeVideoId != null }
                if (yt != null && screen != Screen.NOW_PLAYING) PinnedYouTube(yt, now, host, controller)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (screen) {
                        Screen.NOW_PLAYING -> NowPlayingScreen(controller, host) { screen = Screen.SEARCH }
                        Screen.SEARCH -> SearchScreen(controller) { screen = Screen.NOW_PLAYING }
                        Screen.OFFLINE -> OfflineScreen(controller) { screen = Screen.NOW_PLAYING }
                        Screen.QUEUE -> QueueScreen(controller)
                        Screen.SETTINGS -> SettingsScreen(container)
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
}

// ---------------------------------------------------------------- shared pieces

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, tag: String? = null, onClick: () -> Unit) {
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(Sm.Pill)
            .background(Sm.goldFill)
            .goldTrim(Sm.Pill)
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Sm.Text, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, size: Int, tag: String, filled: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(if (filled) Sm.goldFill else androidx.compose.ui.graphics.SolidColor(Sm.Panel))
            .goldTrim(CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Sm.Icon, modifier = Modifier.size((size * 0.48f).dp))
    }
}

@Composable
private fun TopBar(title: String, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.Filled.Menu, "Open menu", 44, "menu_button", onClick = onMenu)
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Source Music", color = Sm.Icon, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Text(title, color = Sm.TextSoft, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SourceBadge(track: Track) {
    val text = track.source.label + (if (track.localPath != null) " · Legacy offline file" else " · Official player")
    Box(Modifier.clip(Sm.Pill).background(Sm.Wash).goldTrim(Sm.Pill, 1f).padding(horizontal = 12.dp, vertical = 5.dp).testTag("source_badge")) {
        Text(text, color = Sm.Icon, fontSize = 12.sp)
    }
}

@Composable
fun YouTubeFrame(host: YouTubeHost?, sizeDp: Int) {
    require(sizeDp >= Policy.YOUTUBE_MIN_PLAYER_DP) { "YouTube player must be at least 200dp" }
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black).testTag("youtube_player")
            .semantics { contentDescription = "YouTube player " + sizeDp + "dp" },
        contentAlignment = Alignment.Center,
    ) {
        if (host != null) AndroidView(factory = { host.detach() }, modifier = Modifier.fillMaxSize())
        else Text("YouTube IFrame Player", color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun PinnedYouTube(track: Track, now: NowPlayingState, host: YouTubeHost?, controller: MusicController) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(Sm.Card).background(Sm.Panel).goldTrim(Sm.Card).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YouTubeFrame(host, Policy.YOUTUBE_PINNED_PLAYER_DP)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = Sm.Text, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Sm.TextSoft, fontSize = 13.sp, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            RoundIcon(if (now.isPlaying) SmIcons.Pause else Icons.Filled.PlayArrow, if (now.isPlaying) "Pause" else "Play", 48, "pinned_play_pause", filled = true) {
                controller.togglePlayPause()
            }
        }
    }
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0')
}

// ---------------------------------------------------------------- sidebar

@Composable
private fun Sidebar(screen: Screen, onScreen: (Screen) -> Unit, onLock: () -> Unit) {
    ModalDrawerSheet(
        drawerContainerColor = Sm.Panel,
        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        modifier = Modifier.goldTrim(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("Source Music", color = Sm.Icon, fontSize = 24.sp, fontWeight = FontWeight.Light)
            Text("YouTube Music only", color = Sm.TextSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(14.dp))
            Text("LIBRARY", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
            Screen.entries.forEach { sc -> SidebarRow(sc.label, selected = sc == screen, tag = "nav_" + sc.name) { onScreen(sc) } }
            Spacer(Modifier.height(12.dp))
            SidebarRow("Lock App", selected = false, tag = "nav_LOCK", icon = Icons.Filled.Lock, onClick = onLock)
        }
    }
}

@Composable
private fun SidebarRow(text: String, selected: Boolean, tag: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(Sm.Pill)
            .background(if (selected) Sm.goldFill else androidx.compose.ui.graphics.SolidColor(Color.Transparent))
            .then(if (selected) Modifier.goldTrim(Sm.Pill) else Modifier)
            .clickable(onClick = onClick).testTag(tag).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = Sm.Icon, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Sm.Text, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
    }
}

// ---------------------------------------------------------------- Now Playing

@Composable
private fun NowPlayingScreen(controller: MusicController, host: YouTubeHost?, onSearch: () -> Unit) {
    val now by controller.nowPlaying.collectAsState()
    val offline by controller.offline.tracks.collectAsState()
    val track = now.track
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(300.dp).clip(Sm.Card).background(Sm.Panel).goldTrim(Sm.Card, 2f).testTag("album_art_card"),
            contentAlignment = Alignment.Center,
        ) {
            when {
                track == null -> Text("♪", color = Sm.Gold, fontSize = 96.sp)
                track.isLocalAudioFile && track.artworkUrl != null -> AsyncImage(
                    model = track.artworkUrl, contentDescription = "Album art",
                    contentScale = ContentScale.Crop, modifier = Modifier.size(264.dp).clip(RoundedCornerShape(22.dp)),
                )
                track.isLocalAudioFile -> Text("♪", color = Sm.Gold, fontSize = 96.sp)
                track.youtubeVideoId != null -> YouTubeFrame(host, Policy.YOUTUBE_PLAYER_DP)
                track.artworkUrl != null -> AsyncImage(
                    model = track.artworkUrl, contentDescription = "Album art",
                    contentScale = ContentScale.Crop, modifier = Modifier.size(264.dp).clip(RoundedCornerShape(22.dp)),
                )
                else -> Text("♪", color = Sm.Gold, fontSize = 96.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (track == null) {
            Text("Nothing playing yet", color = Sm.Text, fontSize = 20.sp, modifier = Modifier.testTag("now_title"))
            Spacer(Modifier.height(8.dp))
            Text(Policy.YOUTUBE_EMPTY, color = Sm.TextSoft, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            PillButton("Search music", tag = "go_search", onClick = onSearch)
            return@Column
        }
        Text(track.title, color = Sm.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("now_title"))
        Text(track.artist, color = Sm.TextSoft, fontSize = 15.sp, modifier = Modifier.testTag("now_artist"))
        Spacer(Modifier.height(8.dp))
        SourceBadge(track)
        Spacer(Modifier.height(12.dp))

        var scrub by remember { mutableFloatStateOf(-1f) }
        val dur = now.durationMs.coerceAtLeast(0L)
        val frac = if (dur > 0) (now.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
        Slider(
            value = if (scrub >= 0f) scrub else frac,
            onValueChange = { scrub = it },
            onValueChangeFinished = { if (dur > 0 && scrub >= 0f) controller.seekTo((scrub * dur).toLong()); scrub = -1f },
            colors = SliderDefaults.colors(thumbColor = Sm.Gold, activeTrackColor = Sm.Gold, inactiveTrackColor = Sm.Gold.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth().testTag("progress"),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(now.positionMs), color = Sm.TextSoft, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(fmt(dur), color = Sm.TextSoft, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            RoundIcon(SmIcons.SkipPrevious, "Previous", 56, "previous") { controller.previous() }
            RoundIcon(if (now.isPlaying) SmIcons.Pause else Icons.Filled.PlayArrow, if (now.isPlaying) "Pause" else "Play", 76, "play_pause", filled = true) {
                controller.togglePlayPause()
            }
            RoundIcon(SmIcons.SkipNext, "Next", 56, "next") { controller.next() }
        }
        Spacer(Modifier.height(16.dp))
        val saved = offline.any { it.key == track.key } || track.localPath != null
        val saveOn = controller.settings.saveForOffline
        PillButton(
            if (saved) Policy.SAVED_IN_LIBRARY + " ✓" else Policy.SAVE_FOR_OFFLINE,
            enabled = saveOn && track.canSaveToLibrary && !saved,
            tag = "save_offline",
        ) { controller.saveForOffline(track) }
        Spacer(Modifier.height(10.dp))
        Text(
            if (!saveOn) Policy.SAVE_OFFLINE_OFF else Policy.note(track, saved),
            color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.testTag("policy_note").padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- Search

@Composable
private fun SearchScreen(controller: MusicController, onPlaying: () -> Unit) {
    val state by controller.search.collectAsState()
    val offline by controller.offline.tracks.collectAsState()
    var q by rememberSaveable { mutableStateOf(state.query) }
    LaunchedEffect(Unit) { if (state.results.isEmpty() && !state.loading && state.query.isBlank()) controller.search(q) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true, shape = Sm.Pill,
                placeholder = { Text("Search YouTube Music or paste a link") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { controller.search(q) }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sm.Gold, unfocusedBorderColor = Sm.Gold, focusedContainerColor = Sm.Panel, unfocusedContainerColor = Sm.Panel),
                modifier = Modifier.weight(1f).testTag("search_field"),
            )
            Spacer(Modifier.width(8.dp))
            PillButton("Search", tag = "search_button") { controller.search(q) }
        }
        Spacer(Modifier.height(8.dp))
        if (state.loading) CircularProgressIndicator(color = Sm.Gold, modifier = Modifier.align(Alignment.CenterHorizontally))
        state.message?.let {
            Text(it, color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.clip(Sm.Row).background(Sm.Wash).padding(10.dp).testTag("search_message"))
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp)) {
            itemsIndexed(state.results, key = { _, t -> t.key }) { i, t ->
                TrackRow(t, saved = offline.any { it.key == t.key }) { controller.play(state.results, i); onPlaying() }
            }
        }
    }
}

@Composable
private fun TrackRow(t: Track, saved: Boolean, current: Boolean = false, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Sm.Row)
            .background(if (current) Sm.goldFill else androidx.compose.ui.graphics.SolidColor(Sm.Panel))
            .goldTrim(Sm.Row, 1.25f).clickable(onClick = onClick).testTag("track_" + t.key).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Sm.Ivory), contentAlignment = Alignment.Center) {
            if (t.artworkUrl != null) AsyncImage(model = t.artworkUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("♪", color = Sm.Gold, fontSize = 24.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, color = Sm.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artist, color = Sm.TextSoft, fontSize = 13.sp, maxLines = 1)
            val tags = listOfNotNull(
                t.source.shortLabel,
                if (saved) "Saved in library" else null,
                if (t.localPath != null) "Offline file" else null,
            )
            Text(tags.joinToString(" · "), color = Sm.Icon, fontSize = 11.sp)
        }
        trailing?.invoke()
    }
}

// ---------------------------------------------------------------- Saved library, Queue, Settings

@Composable
private fun OfflineScreen(controller: MusicController, onPlaying: () -> Unit) {
    val tracks by controller.offline.tracks.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(Policy.YOUTUBE_EMPTY, color = Sm.Icon, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("offline_badge"))
        Text("Saved items are library bookmarks because YouTube Music controls downloads. Legacy offline files stay playable; nothing is faked as a download.", color = Sm.TextSoft, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        if (tracks.isEmpty()) Text("No saved items yet. Play a YouTube Music track, then tap Save for Offline.", color = Sm.Text, modifier = Modifier.testTag("offline_empty"))
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(tracks, key = { _, t -> t.key }) { i, t ->
                TrackRow(t, saved = true, trailing = {
                    Text("Remove", color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.clip(Sm.Pill).goldTrim(Sm.Pill, 1f).clickable { controller.removeOffline(t) }.padding(horizontal = 12.dp, vertical = 6.dp))
                }) { controller.play(tracks, i); onPlaying() }
            }
        }
    }
}

@Composable
private fun QueueScreen(controller: MusicController) {
    val now by controller.nowPlaying.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Up next", color = Sm.Text, fontWeight = FontWeight.Medium)
        if (now.queue.isEmpty()) Text("The queue is empty. Play something from Search or the Saved library.", color = Sm.TextSoft, fontSize = 13.sp)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(now.queue, key = { i, t -> t.key + "#" + i }) { i, t ->
                TrackRow(t, saved = t.localPath != null, current = i == now.index) { controller.play(now.queue, i) }
            }
        }
    }
}

@Composable
private fun SettingsScreen(container: AppContainer) {
    val keys = container.keys
    val context = LocalContext.current
    var yt by remember { mutableStateOf(keys.youTubeApiKey) }
    var gh by remember { mutableStateOf(keys.githubPat) }
    var linkedGithub by remember { mutableStateOf(SharedTokenSync.githubPatSource(context)) }
    var playBg by remember { mutableStateOf(container.settings.playInBackground) }
    var saveOff by remember { mutableStateOf(container.settings.saveForOffline) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("YOUTUBE MUSIC", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        KeyField("YouTube Data API key (optional search)", yt, "key_youtube") { yt = it }
        Text("A free Google Cloud key enables in-app search (10,000 units/day; a search costs 100). Playback uses the official embedded YouTube IFrame Player. " + Policy.YOUTUBE_NOTICE, color = Sm.TextSoft, fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))
        Text("PLAYBACK & OFFLINE", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        SettingToggle(
            "Play in background",
            "Keep audio playing when you leave the app or lock the screen. YouTube may still pause playback.",
            playBg, "setting_play_background",
        ) { playBg = it; container.settings.playInBackground = it }
        SettingToggle(
            "Save for offline",
            "Save songs to the offline library. YouTube Music controls downloads, so YouTube tracks stay as library items; old offline files stay playable.",
            saveOff, "setting_save_offline",
        ) { saveOff = it; container.settings.saveForOffline = it }
        Spacer(Modifier.height(16.dp))
        Text("ECOSYSTEM", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        KeyField("GitHub PAT (optional override, issue reporting)", gh, "key_github") { gh = it }
        Text(
            when {
                gh.isNotBlank() -> "Using the PAT saved in Source Music (stored encrypted, never logged)."
                linkedGithub.isNotEmpty() -> "Auto-linked from $linkedGithub. No paste needed. Leave this blank to keep automatic linking, or enter a PAT to override."
                else -> "No GitHub token linked yet. Save one in Source Hub, Great Source AI or SourceBots and it links automatically, or enter one here. Issues stay queued until a token is available."
            },
            color = Sm.TextSoft, fontSize = 12.sp,
            modifier = Modifier.testTag("github_link_status"),
        )
        Spacer(Modifier.height(14.dp))
        PillButton("Save & send queued issues", tag = "save_keys") {
            keys.youTubeApiKey = yt; keys.githubPat = gh
            linkedGithub = SharedTokenSync.githubPatSource(context)
            container.issueReporter?.requestFlush()
            if (yt.isNotBlank()) container.controller.retryPendingSongRequest()
            container.controller.showNotice("Saved. Queued issues will send when a token and network are available.")
        }
        Spacer(Modifier.height(18.dp))
        Text("Keys are stored encrypted on this device and sent only to their own HTTPS service. Source Music is YouTube Music only.", color = Sm.TextSoft, fontSize = 12.sp)
        Text("Source Music " + BuildConfig.VERSION_NAME + " · UNTESTED on a device", color = Sm.Icon, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp))
    }
}

@Composable
private fun SettingToggle(title: String, detail: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Sm.Text, fontWeight = FontWeight.Medium)
            Text(detail, color = Sm.TextSoft, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(checkedThumbColor = Sm.Text, checkedTrackColor = Sm.Gold),
        )
    }
}

@Composable
private fun KeyField(label: String, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(24.dp),
        visualTransformation = PasswordVisualTransformation(),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sm.Gold, unfocusedBorderColor = Sm.Gold, focusedContainerColor = Sm.Panel, unfocusedContainerColor = Sm.Panel),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag(tag),
    )
}
