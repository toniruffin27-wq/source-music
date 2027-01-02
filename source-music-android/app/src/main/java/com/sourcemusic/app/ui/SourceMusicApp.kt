package com.sourcemusic.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.BuildConfig
import com.sourcemusic.app.assistant.AiMessage
import com.sourcemusic.app.assistant.AiSongOption
import com.sourcemusic.app.assistant.MusicAssistant
import com.sourcemusic.app.cloud.BackupState
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.model.SearchType
import com.sourcemusic.app.model.Track
import com.sourcemusic.app.model.YouTubePlaylist
import com.sourcemusic.app.offline.Playlist
import com.sourcemusic.app.offline.SavedSearch
import com.sourcemusic.app.player.MusicController
import com.sourcemusic.app.player.NowPlayingState
import com.sourcemusic.app.player.PlaybackMode
import com.sourcemusic.app.room.RoomState
import com.sourcemusic.app.room.RoomRecognizer
import com.sourcemusic.app.settings.PlaybackSettings
import com.sourcemusic.app.settings.SharedTokenSync
import com.sourcemusic.app.ui.theme.Sm
import com.sourcemusic.app.ui.theme.SourceMusicTheme
import com.sourcemusic.app.ui.theme.goldTrim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

enum class Screen(val label: String) {
    NOW_PLAYING("Now Playing"),
    SEARCH("Search"),
    OFFLINE("Saved / Offline"),
    QUEUE("Playlists / Queue"),
    AI("AI Music Assistant"),
    ROOM("Room Listen"),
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
        val iframeId = now.track
            ?.takeIf { now.mode == PlaybackMode.IFRAME && !it.youtubeVideoId.isNullOrBlank() }
            ?.youtubeVideoId
        if (host != null) {
            LaunchedEffect(iframeId) { if (iframeId != null) host.load(iframeId) else host.clear() }
            LaunchedEffect(iframeId, now.isPlaying) { if (iframeId != null) host.setPlaying(now.isPlaying) }
            LaunchedEffect(seek) { seek?.let { host.seek(it); controller.consumeYouTubeSeek() } }
        }

        if (locked) {
            LockScreen(container.lockGate) { locked = false }
        } else {
            MainShell(container, host) {
                controller.onAppBackgrounded()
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
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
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
        Box(
            Modifier
                .fillMaxSize()
                .background(Sm.sky)
                .focusRequester(focusRequester)
                .focusable()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.Spacebar, Key.MediaPlayPause -> { controller.togglePlayPause(); true }
                        Key.MediaNext -> { controller.next(); true }
                        Key.MediaPrevious -> { controller.previous(); true }
                        Key.DirectionRight -> {
                            controller.seekTo(controller.nowPlaying.value.positionMs + 5_000L); true
                        }
                        Key.DirectionLeft -> {
                            controller.seekTo((controller.nowPlaying.value.positionMs - 5_000L).coerceAtLeast(0L)); true
                        }
                        else -> false
                    }
                },
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                TopBar(screen.label) { scope.launch { drawerState.open() } }
                val pinned = now.track?.takeIf {
                    screen != Screen.NOW_PLAYING && now.mode == PlaybackMode.IFRAME && !it.youtubeVideoId.isNullOrBlank()
                }
                if (pinned != null) PinnedYouTube(pinned, now, host, controller)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (screen) {
                        Screen.NOW_PLAYING -> NowPlayingScreen(container, host) { screen = Screen.SEARCH }
                        Screen.SEARCH -> SearchScreen(container) { screen = Screen.NOW_PLAYING }
                        Screen.OFFLINE -> OfflineScreen(container) { screen = Screen.NOW_PLAYING }
                        Screen.QUEUE -> QueueScreen(container)
                        Screen.AI -> AssistantScreen(container)
                        Screen.ROOM -> RoomListenScreen(container)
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
private fun MiniButton(text: String, tag: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(Sm.Pill)
            .background(Sm.goldFill)
            .goldTrim(Sm.Pill, 1f)
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Sm.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TogglePill(text: String, active: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(Sm.Pill)
            .background(if (active) Sm.goldFill else androidx.compose.ui.graphics.SolidColor(Sm.Panel))
            .goldTrim(Sm.Pill, 1.25f)
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Sm.Text, fontSize = 13.sp, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal)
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
private fun SourceBadge(track: Track, mode: PlaybackMode, offline: Boolean) {
    val text = track.source.label + " · " + when {
        track.localPath != null && track.cloudBacked -> "Offline file · Cloud backed up"
        track.localPath != null -> "Offline file"
        mode == PlaybackMode.IFRAME -> "Official YouTube video"
        mode == PlaybackMode.PREPARING -> "Preparing native audio"
        mode == PlaybackMode.NATIVE -> "Native audio"
        offline -> "Saved in library"
        else -> "Ready"
    }
    Box(Modifier.clip(Sm.Pill).background(Sm.Wash).goldTrim(Sm.Pill, 1f).padding(horizontal = 12.dp, vertical = 5.dp).testTag("source_badge")) {
        Text(text, color = Sm.Icon, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> bytes.toString() + " B"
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
            Text("YouTube Music · Native audio", color = Sm.TextSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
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
private fun NowPlayingScreen(container: AppContainer, host: YouTubeHost?, onSearch: () -> Unit) {
    val controller = container.controller
    val now by controller.nowPlaying.collectAsState()
    val offline by controller.offline.tracks.collectAsState()
    val downloading by controller.downloading.collectAsState()
    val track = now.track
    val art = track?.artworkUrl ?: track?.youtubeVideoId?.let { "https://i.ytimg.com/vi/" + it + "/hqdefault.jpg" }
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
                now.mode == PlaybackMode.IFRAME && !track.isLocalAudioFile -> YouTubeFrame(host, Policy.YOUTUBE_PLAYER_DP)
                art != null -> AsyncImage(
                    model = art, contentDescription = "Album art",
                    contentScale = ContentScale.Crop, modifier = Modifier.size(264.dp).clip(RoundedCornerShape(22.dp)),
                )
                else -> Text("♪", color = Sm.Gold, fontSize = 96.sp)
            }
            if (track != null && now.mode == PlaybackMode.PREPARING) {
                CircularProgressIndicator(color = Sm.Gold, modifier = Modifier.testTag("preparing_audio"))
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
        SourceBadge(track, now.mode, offline.any { it.key == track.key })
        if (now.mode == PlaybackMode.PREPARING) {
            Spacer(Modifier.height(6.dp))
            val pct = if (now.preparingProgress >= 0f) ((now.preparingProgress * 100).roundToInt().coerceIn(0, 100)).toString() + "%" else ""
            Text("Preparing audio… " + pct, color = Sm.Icon, fontSize = 12.sp, modifier = Modifier.testTag("preparing_text"))
        }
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
        Spacer(Modifier.height(10.dp))
        if (track.youtubeVideoId != null && !track.isLocalAudioFile) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (now.mode != PlaybackMode.IFRAME) {
                    MiniButton("Watch music video", tag = "watch_video") { controller.playInIframe() }
                } else {
                    MiniButton("Audio only", tag = "audio_only") { controller.playAudioOnly() }
                }
                MiniButton("Queue", tag = "now_queue") { controller.enqueue(listOf(track), playNext = false) }
            }
            Spacer(Modifier.height(10.dp))
        }
        val savedEntry = offline.firstOrNull { it.key == track.key }
        val downloaded = savedEntry?.localPath != null
        val busy = track.key in downloading
        val saveOn = container.settings.saveForOffline
        PillButton(
            when {
                downloaded -> Policy.SAVED_IN_LIBRARY + " ✓"
                busy -> "Downloading…"
                else -> Policy.SAVE_FOR_OFFLINE
            },
            enabled = saveOn && track.canSaveToLibrary && !downloaded && !busy,
            tag = "save_offline",
        ) { controller.saveForOffline(track) }
        Spacer(Modifier.height(10.dp))
        val noteTrack = if (savedEntry?.localPath != null) track.copy(localPath = savedEntry.localPath, cloudBacked = savedEntry.cloudBacked) else track
        Text(
            if (!saveOn) Policy.SAVE_OFFLINE_OFF else Policy.note(noteTrack, savedEntry != null),
            color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.testTag("policy_note").padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- Search

@Composable
private fun SearchScreen(container: AppContainer, onPlaying: () -> Unit) {
    val controller = container.controller
    val state by controller.search.collectAsState()
    val offline by controller.offline.tracks.collectAsState()
    val savedSearches by container.history.savedSearches.collectAsState()
    var q by rememberSaveable { mutableStateOf(state.query) }
    var type by rememberSaveable { mutableStateOf(SearchType.VIDEOS) }
    var playNext by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (state.results.isEmpty() && state.playlists.isEmpty() && !state.loading && state.query.isBlank()) controller.search("", type) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true, shape = Sm.Pill,
                placeholder = { Text("Search YouTube Music or paste a link") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { controller.search(q, type) }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sm.Gold, unfocusedBorderColor = Sm.Gold, focusedContainerColor = Sm.Panel, unfocusedContainerColor = Sm.Panel),
                modifier = Modifier.weight(1f).testTag("search_field"),
            )
            Spacer(Modifier.width(8.dp))
            PillButton("Search", tag = "search_button") { controller.search(q, type) }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TogglePill("Songs", type == SearchType.VIDEOS, "search_type_videos") {
                type = SearchType.VIDEOS
                if (q.isNotBlank()) controller.search(q, type)
            }
            TogglePill("Playlists", type == SearchType.PLAYLISTS, "search_type_playlists") {
                type = SearchType.PLAYLISTS
                if (q.isNotBlank()) controller.search(q, type)
            }
            Spacer(Modifier.weight(1f))
            Text(if (playNext) "Queue adds: play next" else "Queue adds: end of queue", color = Sm.TextSoft, fontSize = 11.sp)
            Switch(
                checked = playNext,
                onCheckedChange = { playNext = it },
                modifier = Modifier.testTag("play_next_toggle"),
                colors = SwitchDefaults.colors(checkedThumbColor = Sm.Text, checkedTrackColor = Sm.Gold),
            )
        }
        if (savedSearches.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("SAVED SEARCHES", color = Sm.TextSoft, fontSize = 11.sp, letterSpacing = 1.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                items(savedSearches, key = { it.id }) { s ->
                    Row(
                        Modifier.clip(Sm.Pill).background(Sm.Wash).goldTrim(Sm.Pill, 1f)
                            .clickable { controller.openSavedSearch(s); q = s.query; type = SearchType.VIDEOS }
                            .testTag("saved_search_" + s.id).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.query.ifBlank { "saved search" }, color = Sm.Text, fontSize = 12.sp, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                        Text("×", color = Sm.Icon, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { controller.removeSavedSearch(s.id) }.padding(horizontal = 3.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        val view = state.playlistView
        if (view != null) {
            PlaylistView(container, view, offline, downloading = controller.downloading.collectAsState().value, playNext = playNext, onPlaying = onPlaying)
            return@Column
        }
        if (state.loading) CircularProgressIndicator(color = Sm.Gold, modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp))
        state.message?.let {
            Text(it, color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.clip(Sm.Row).background(Sm.Wash).padding(10.dp).testTag("search_message"))
        }
        if (state.results.isNotEmpty() || state.playlists.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.results.isNotEmpty()) {
                    MiniButton("Queue all", tag = "queue_all") { controller.enqueue(state.results, playNext) }
                    MiniButton("Save all offline", tag = "save_all_search") { controller.saveAllForOffline(state.results) }
                }
                Spacer(Modifier.weight(1f))
                MiniButton("Save search", tag = "save_search") { controller.saveCurrentSearch() }
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
            if (state.type == SearchType.PLAYLISTS) {
                items(state.playlists, key = { it.id }) { p ->
                    PlaylistRow(p) { controller.openPlaylist(p) }
                }
            } else {
                itemsIndexed(state.results, key = { _, t -> t.key }) { i, t ->
                    TrackRow(
                        t,
                        saved = offline.any { it.key == t.key },
                        trailing = {
                            MiniButton("Queue") { controller.enqueue(listOf(t), playNext) }
                        },
                    ) { controller.play(state.results, i); onPlaying() }
                }
            }
            if (state.nextPageToken != null) {
                item {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.Center) {
                        PillButton(if (state.loadingMore) "Loading…" else "Show more", enabled = !state.loadingMore, tag = "show_more") { controller.searchMore() }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistView(
    container: AppContainer,
    view: com.sourcemusic.app.player.PlaylistViewState,
    offline: List<Track>,
    downloading: Set<String>,
    playNext: Boolean,
    onPlaying: () -> Unit,
) {
    val controller = container.controller
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniButton("← Back", tag = "playlist_back") { controller.closePlaylist() }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(view.playlist?.title ?: "Playlist", color = Sm.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(view.playlist?.artist.orEmpty() + if (view.tracks.isNotEmpty()) " · " + view.tracks.size + " songs" else "", color = Sm.TextSoft, fontSize = 12.sp, maxLines = 1)
            }
        }
        if (view.loading) CircularProgressIndicator(color = Sm.Gold, modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp))
        view.message?.let {
            Text(it, color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.clip(Sm.Row).background(Sm.Wash).padding(10.dp).testTag("playlist_message"))
        }
        if (view.tracks.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniButton("Play all", tag = "playlist_play") { controller.play(view.tracks, 0); onPlaying() }
                MiniButton("Queue all", tag = "playlist_queue") { controller.enqueue(view.tracks, playNext) }
                MiniButton("Save all offline", tag = "playlist_save_all") { controller.saveAllForOffline(view.tracks) }
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
            itemsIndexed(view.tracks, key = { _, t -> t.key }) { i, t ->
                val busy = t.key in downloading
                TrackRow(
                    t,
                    saved = offline.any { it.key == t.key && it.localPath != null },
                    trailing = {
                        MiniButton(if (busy) "…" else "Save", enabled = !busy) { controller.saveForOffline(t) }
                    },
                ) { controller.play(view.tracks, i); onPlaying() }
            }
            if (view.nextPageToken != null) {
                item {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.Center) {
                        PillButton(if (view.loading) "Loading…" else "Show more", enabled = !view.loading, tag = "playlist_show_more") { controller.loadMorePlaylist() }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(p: YouTubePlaylist, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Sm.Row).background(Sm.Panel)
            .goldTrim(Sm.Row, 1.25f).clickable(onClick = onOpen).testTag("playlist_" + p.id).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Sm.Ivory), contentAlignment = Alignment.Center) {
            if (p.artworkUrl != null) AsyncImage(model = p.artworkUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("♪", color = Sm.Gold, fontSize = 24.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, color = Sm.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.artist, color = Sm.TextSoft, fontSize = 13.sp, maxLines = 1)
            Text("Playlist" + if (p.itemCount > 0) " · " + p.itemCount + " songs" else "", color = Sm.Icon, fontSize = 11.sp)
        }
        MiniButton("Open") { onOpen() }
    }
}

@Composable
private fun TrackRow(t: Track, saved: Boolean, current: Boolean = false, tagPrefix: String = "track_", trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Sm.Row)
            .background(if (current) Sm.goldFill else androidx.compose.ui.graphics.SolidColor(Sm.Panel))
            .goldTrim(Sm.Row, 1.25f).clickable(onClick = onClick).testTag(tagPrefix + t.key).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Sm.Ivory), contentAlignment = Alignment.Center) {
            val art = t.artworkUrl ?: t.youtubeVideoId?.let { "https://i.ytimg.com/vi/" + it + "/hqdefault.jpg" }
            if (art != null) AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("♪", color = Sm.Gold, fontSize = 24.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, color = Sm.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artist, color = Sm.TextSoft, fontSize = 13.sp, maxLines = 1)
            val tags = listOfNotNull(
                t.source.shortLabel,
                if (t.localPath != null) "Offline file" else if (saved) "Saved in library" else null,
                if (t.cloudBacked) "Cloud backup" else null,
            )
            Text(tags.joinToString(" · "), color = Sm.Icon, fontSize = 11.sp)
        }
        trailing?.invoke()
    }
}

// ---------------------------------------------------------------- Saved library, Queue, Settings

@Composable
private fun OfflineScreen(container: AppContainer, onPlaying: () -> Unit) {
    val controller = container.controller
    val tracks by controller.offline.tracks.collectAsState()
    val recent by container.history.recent.collectAsState()
    val playlists by container.playlists.playlists.collectAsState()
    val downloading by controller.downloading.collectAsState()
    var newPlaylistName by remember { mutableStateOf("") }
    var addTarget by remember { mutableStateOf<Track?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Text("Saved / Offline · " + formatBytes(controller.offline.deviceBytes()) + " on device", color = Sm.Icon, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("offline_badge"))
            Text("Downloaded songs play without a network. Bookmark-only items need Save for offline. Cloud backup keeps library metadata, playlists and history; audio files stay on the device.", color = Sm.TextSoft, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPlaylistName, onValueChange = { newPlaylistName = it }, singleLine = true, shape = Sm.Pill,
                    placeholder = { Text("New playlist name") },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sm.Gold, unfocusedBorderColor = Sm.Gold, focusedContainerColor = Sm.Panel, unfocusedContainerColor = Sm.Panel),
                    modifier = Modifier.weight(1f).testTag("playlist_name_field"),
                )
                Spacer(Modifier.width(8.dp))
                MiniButton("Create from saved", tag = "create_playlist") {
                    if (tracks.isNotEmpty()) {
                        container.playlists.create(newPlaylistName, tracks)
                        newPlaylistName = ""
                        controller.showNotice("Playlist created from saved songs.")
                    } else controller.showNotice("Save songs first.")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("SAVED SONGS", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        }
        if (tracks.isEmpty()) {
            item { Text("No saved songs yet. Play a YouTube Music track, then tap Save for offline.", color = Sm.Text, modifier = Modifier.padding(vertical = 10.dp).testTag("offline_empty")) }
        }
        itemsIndexed(tracks, key = { _, t -> t.key }) { i, t ->
            val input = addTarget
            if (input != null && input.key == t.key) {
                AddToPlaylistDialog(
                    track = t,
                    playlists = playlists,
                    onDismiss = { addTarget = null },
                    onAdd = { p -> container.playlists.addTrack(p.id, t); addTarget = null; controller.showNotice("Added to " + p.name) },
                    onCreate = { name -> val p = container.playlists.create(name, listOf(t)); addTarget = null; controller.showNotice("Created " + p.name) },
                )
            }
            val bookmarkOnly = t.localPath == null
            val busy = t.key in downloading
            TrackRow(
                t, saved = true,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (bookmarkOnly) MiniButton(if (busy) "…" else "Download", tag = "download_" + t.key, enabled = !busy) { controller.saveForOffline(t) }
                        MiniButton("Add", tag = "playlist_add_" + t.key) { addTarget = t }
                        MiniButton("Remove", tag = "remove_" + t.key) { controller.removeOffline(t) }
                    }
                },
            ) { controller.play(tracks, i); onPlaying() }
        }
        if (playlists.isNotEmpty()) {
            item {
                Spacer(Modifier.height(10.dp))
                Text("PLAYLISTS", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
            }
            items(playlists, key = { "playlist_" + it.id }) { p ->
                PlaylistLibraryRow(
                    p,
                    onPlay = {
                        if (p.tracks.isEmpty()) controller.showNotice("Playlist is empty.")
                        else { controller.play(p.tracks, 0); onPlaying() }
                    },
                    onDelete = { container.playlists.delete(p.id); controller.showNotice("Playlist deleted: " + p.name) },
                )
            }
        }
        if (recent.isNotEmpty()) {
            item {
                Spacer(Modifier.height(10.dp))
                Text("RECENT PLAYS", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(Modifier.height(4.dp))
            }
            val recentList = recent.take(20)
            itemsIndexed(recentList, key = { _, t -> "recent_" + t.key }) { i, t ->
                TrackRow(
                    t, saved = tracks.any { it.key == t.key }, tagPrefix = "recent_",
                    trailing = { MiniButton("Queue") { controller.enqueue(listOf(t), playNext = false) } },
                ) { controller.play(recentList, i); onPlaying() }
            }
        }
    }
}

@Composable
private fun PlaylistLibraryRow(p: Playlist, onPlay: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Sm.Row).background(Sm.Panel).goldTrim(Sm.Row, 1.25f).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, color = Sm.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.tracks.size.toString() + " songs", color = Sm.TextSoft, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniButton("Play", tag = "library_playlist_play_" + p.id, onClick = onPlay)
            MiniButton("Delete", tag = "library_playlist_delete_" + p.id, onClick = onDelete)
        }
    }
}

@Composable
private fun AddToPlaylistDialog(
    track: Track,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onAdd: (Playlist) -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                Text(track.title, color = Sm.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                playlists.forEach { p ->
                    Text(
                        p.name + " (" + p.tracks.size + ")",
                        color = Sm.Text,
                        modifier = Modifier.fillMaxWidth().clickable { onAdd(p) }.padding(vertical = 8.dp),
                    )
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    placeholder = { Text("New playlist name") },
                    modifier = Modifier.fillMaxWidth().testTag("add_playlist_name"),
                )
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onCreate(name) }) { Text("Create & add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun QueueScreen(container: AppContainer) {
    val controller = container.controller
    val now by controller.nowPlaying.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Up next · " + now.queue.size + " / " + container.settings.queueLimit + " · Auto-download next 10: " + if (container.settings.autoDownloadQueue) "On" else "Off", color = Sm.TextSoft, fontSize = 12.sp, modifier = Modifier.testTag("queue_summary"))
        Spacer(Modifier.height(6.dp))
        if (now.queue.isEmpty()) Text("The queue is empty. Play something from Search, a playlist, or the Saved library.", color = Sm.TextSoft, fontSize = 13.sp)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(now.queue, key = { i, t -> t.key + "#" + i }) { i, t ->
                TrackRow(
                    t, saved = t.localPath != null, current = i == now.index,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            MiniButton("↑", tag = "queue_up_" + i, enabled = i > 0) { controller.moveInQueue(i, i - 1) }
                            MiniButton("↓", tag = "queue_down_" + i, enabled = i < now.queue.lastIndex) { controller.moveInQueue(i, i + 1) }
                            MiniButton("Remove", tag = "queue_remove_" + i) { controller.removeFromQueue(i) }
                        }
                    },
                ) { controller.play(now.queue, i) }
            }
        }
    }
}

// ---------------------------------------------------------------- AI assistant

@Composable
private fun AssistantScreen(container: AppContainer) {
    val assistant = container.assistant
    val controller = container.controller
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    if (assistant == null) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Text("AI Music Assistant", color = Sm.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            Text("The AI assistant is not set up in this build.", color = Sm.TextSoft)
        }
        return
    }
    val state by assistant.state.collectAsState()
    val offlineTracks by container.offline.tracks.collectAsState()
    var prompt by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    try {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        if (bytes == null || bytes.isEmpty()) null
                        else if (bytes.size > 4 * 1024 * 1024) ByteArray(0)
                        else bytes
                    } catch (_: Exception) { null }
                }
                when {
                    encoded == null -> controller.showNotice("That picture could not be opened.")
                    encoded.isEmpty() -> controller.showNotice("Picture is larger than 4 MB. Pick a smaller picture.")
                    else -> assistant.attachImage(
                        Base64.encodeToString(encoded, Base64.NO_WRAP),
                        uri.lastPathSegment?.substringAfterLast('/') ?: "picture",
                        context.contentResolver.getType(uri),
                    )
                }
            }
        }
    }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) runCatching { listState.animateScrollToItem(state.messages.lastIndex) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("AI Music Assistant", color = Sm.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Text("Chat, attach a picture, play or save song lists, and organize playlists.", color = Sm.TextSoft, fontSize = 12.sp)
            }
            MiniButton("Organize saved", tag = "ai_organize") { assistant.organize(offlineTracks) }
        }
        if (state.messages.isEmpty()) {
            Text(
                "Ask for songs by mood, artist, genre or activity. Attach a picture for matching ideas. Add an AI API key in Settings if you have not yet.",
                color = Sm.Icon, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(state.messages, key = { i, _ -> i }) { _, m -> AssistantMessage(m, controller, offlineTracks) }
        }
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                CircularProgressIndicator(color = Sm.Gold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Thinking…", color = Sm.TextSoft, fontSize = 12.sp)
            }
        }
        state.attachedImageBase64?.let {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Picture attached: " + (state.attachedImageName ?: "picture"), color = Sm.Icon, fontSize = 12.sp, modifier = Modifier.weight(1f))
                MiniButton("Remove", tag = "ai_remove_picture") { assistant.clearImage() }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            MiniButton("Picture", tag = "ai_picture") { imagePicker.launch("image/*") }
            Spacer(Modifier.width(6.dp))
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it }, singleLine = true, shape = Sm.Pill,
                placeholder = { Text("Ask for songs…") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (prompt.isNotBlank()) { assistant.send(prompt); prompt = "" }
                }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sm.Gold, unfocusedBorderColor = Sm.Gold, focusedContainerColor = Sm.Panel, unfocusedContainerColor = Sm.Panel),
                modifier = Modifier.weight(1f).testTag("ai_prompt"),
            )
            Spacer(Modifier.width(6.dp))
            PillButton("Send", enabled = !state.loading && prompt.isNotBlank(), tag = "ai_send") {
                assistant.send(prompt); prompt = ""
            }
        }
    }
}

@Composable
private fun AssistantMessage(m: AiMessage, controller: MusicController, savedTracks: List<Track>) {
    Column(
        Modifier.fillMaxWidth().clip(Sm.Row)
            .background(if (m.user) Sm.Wash else Sm.Panel)
            .goldTrim(Sm.Row, 1.25f).padding(10.dp),
    ) {
        Text(if (m.user) "You" else "AI", color = Sm.Icon, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Text(m.text, color = Sm.Text, fontSize = 14.sp)
        if (m.imageName != null) Text("Picture: " + m.imageName, color = Sm.TextSoft, fontSize = 11.sp)
        if (m.options.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            m.options.forEach { opt ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(opt.title, color = Sm.Text, fontWeight = FontWeight.Medium, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(opt.query, opt.reason).filter { it.isNotBlank() }.joinToString(" · "), color = Sm.TextSoft, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    MiniButton("Play", tag = "ai_play_" + opt.title) { controller.playAiOption(opt) }
                    Spacer(Modifier.width(4.dp))
                    MiniButton("Save", tag = "ai_save_" + opt.title) { controller.downloadQuery(opt.query.ifBlank { opt.title }) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                MiniButton("Save all offline", tag = "ai_save_all") { controller.downloadAiOptions(m.options) }
                MiniButton("Save list to playlist", tag = "ai_options_playlist") { controller.saveOptionsToPlaylist(m.options) }
            }
        }
        if (m.playlists.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            m.playlists.forEach { p ->
                Text("Playlist idea: " + p.name + " — " + p.titles.joinToString(", "), color = Sm.TextSoft, fontSize = 12.sp)
            }
            MiniButton("Create playlists", tag = "ai_create_playlists") {
                controller.createPlaylistsFromSuggestions(savedTracks, m.playlists)
            }
        }
    }
}

// ---------------------------------------------------------------- Room Listen

@Composable
private fun RoomListenScreen(container: AppContainer) {
    val controller = container.controller
    val room = container.room
    val context = LocalContext.current
    if (room == null) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Text("Room Listen", color = Sm.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            Text("Room listening is not set up in this build. Add an AudD token in Settings on the full Android build.", color = Sm.TextSoft)
        }
        return
    }
    val state by room.state.collectAsState()
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) room.start() else controller.showNotice("Microphone permission is required to listen to the room.")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text("Room Listen", color = Sm.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Text("Source Music records up to " + RoomRecognizer.SECONDS + " seconds from the microphone and sends it over HTTPS to AudD to identify the song. The recording is deleted afterwards. Nothing records until you tap the button.", color = Sm.TextSoft, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Text(
            if (container.keys.audDToken.isBlank()) "No AudD token saved. Add your free token in Settings → Room Listen." else "AudD token saved (encrypted on this device).",
            color = Sm.Icon, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp).testTag("room_token_status"),
        )
        Spacer(Modifier.height(14.dp))
        when (val s = state) {
            is RoomState.Idle -> {
                PillButton("Listen for " + RoomRecognizer.SECONDS + " seconds", tag = "room_listen") {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) room.start()
                    else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            is RoomState.Recording -> {
                PillButton("Listening… " + s.secondsLeft + " s left", enabled = false, tag = "room_listen") {}
                Spacer(Modifier.height(8.dp))
                MiniButton("Cancel", tag = "room_cancel") { room.cancel() }
            }
            is RoomState.Identifying -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Sm.Gold, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Asking AudD…", color = Sm.Text)
                }
            }
            is RoomState.Found -> {
                val song = s.song
                Column(Modifier.fillMaxWidth().clip(Sm.Card).background(Sm.Panel).goldTrim(Sm.Card).padding(14.dp).testTag("room_state")) {
                    Text("Recognized song", color = Sm.Icon, fontSize = 12.sp)
                    if (song.artworkUrl != null) {
                        AsyncImage(model = song.artworkUrl, contentDescription = "Album art", contentScale = ContentScale.Crop, modifier = Modifier.size(120.dp).padding(top = 8.dp).clip(RoundedCornerShape(16.dp)))
                    }
                    Text(song.title, color = Sm.Text, fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                    Text(song.artist + if (song.album.isNotBlank()) " · " + song.album else "", color = Sm.TextSoft, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiniButton("Play on YouTube Music", tag = "room_play") { controller.playQuery(song.query) }
                        MiniButton("Save offline", tag = "room_save") { controller.downloadQuery(song.query) }
                    }
                    Spacer(Modifier.height(8.dp))
                    MiniButton("Listen again", tag = "room_again") { room.reset(); room.start() }
                }
            }
            is RoomState.Message -> {
                Text(s.text, color = Sm.Icon, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clip(Sm.Row).background(Sm.Wash).padding(12.dp).testTag("room_state"))
                Spacer(Modifier.height(10.dp))
                PillButton("Try again", tag = "room_listen") {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) room.start()
                    else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

// ---------------------------------------------------------------- Settings

@Composable
private fun SettingsScreen(container: AppContainer) {
    val keys = container.keys
    val settings = container.settings
    val context = LocalContext.current
    val backupManager = container.backupManager
    val backupState: BackupState = if (backupManager != null) {
        val s by backupManager.state.collectAsState()
        s
    } else BackupState()
    var yt by remember { mutableStateOf(keys.youTubeApiKey) }
    var gh by remember { mutableStateOf(keys.githubPat) }
    var linkedGithub by remember { mutableStateOf(SharedTokenSync.githubPatSource(context)) }
    var aiKey by remember { mutableStateOf(keys.aiApiKey) }
    var auddToken by remember { mutableStateOf(keys.audDToken) }
    var backupCode by remember { mutableStateOf(keys.backupCode) }
    var aiBase by remember { mutableStateOf(settings.aiBaseUrl) }
    var aiModel by remember { mutableStateOf(settings.aiModel) }
    var cloudUrl by remember { mutableStateOf(settings.cloudBackupUrl) }
    var playBg by remember { mutableStateOf(settings.playInBackground) }
    var saveOff by remember { mutableStateOf(settings.saveForOffline) }
    var autoDl by remember { mutableStateOf(settings.autoDownloadQueue) }
    var autoRadio by remember { mutableStateOf(settings.autoRadio) }
    var queueLimit by remember { mutableFloatStateOf(settings.queueLimit.toFloat()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("YOUTUBE MUSIC", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        KeyField("YouTube Data API key (optional search / playlists)", yt, "key_youtube") { yt = it }
        Text("A free Google Cloud key enables in-app search, playlist search and playlist items (10,000 units/day; a search costs 100). Paste a link to play without a key. Native audio uses the on-device engine; the official YouTube player is the fallback and video mode.", color = Sm.TextSoft, fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))

        Text("PLAYBACK & OFFLINE", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        SettingToggle(
            "Play in background",
            "Keep native audio playing when you leave the app or lock the screen. The embedded YouTube fallback follows this switch too.",
            playBg, "setting_play_background",
        ) { playBg = it; settings.playInBackground = it }
        SettingToggle(
            "Save for offline",
            "Allow Save for offline, downloads of YouTube Music tracks to app-private storage, and auto-download for queued songs.",
            saveOff, "setting_save_offline",
        ) { saveOff = it; settings.saveForOffline = it }
        SettingToggle(
            "Auto-download queued songs",
            "Download the next 10 songs in the queue automatically when they are not saved yet. Uses the native audio engine.",
            autoDl, "setting_auto_download",
        ) { autoDl = it; settings.autoDownloadQueue = it }
        SettingToggle(
            "Auto-radio",
            "When the queue ends, pick a random song from a YouTube Music mix of the current artist.",
            autoRadio, "setting_auto_radio",
        ) { autoRadio = it; settings.autoRadio = it }
        Text("Queue limit: " + queueLimit.roundToInt() + " songs (20–50)", color = Sm.Text, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Slider(
            value = queueLimit,
            onValueChange = { queueLimit = it },
            onValueChangeFinished = { settings.queueLimit = queueLimit.roundToInt() },
            valueRange = PlaybackSettings.MIN_QUEUE_LIMIT.toFloat()..PlaybackSettings.MAX_QUEUE_LIMIT.toFloat(),
            steps = PlaybackSettings.MAX_QUEUE_LIMIT - PlaybackSettings.MIN_QUEUE_LIMIT - 1,
            colors = SliderDefaults.colors(thumbColor = Sm.Gold, activeTrackColor = Sm.Gold, inactiveTrackColor = Sm.Gold.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth().testTag("setting_queue_limit"),
        )
        Spacer(Modifier.height(10.dp))

        Text("AI MUSIC ASSISTANT", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        KeyField("AI API key (OpenAI-compatible)", aiKey, "key_ai") { aiKey = it }
        PlainField("AI base URL", aiBase, "ai_base_url") { aiBase = it }
        PlainField("AI model", aiModel, "ai_model") { aiModel = it }
        Text("Works with any OpenAI-compatible chat endpoint. Picture input needs a vision model. Without a key, the assistant explains how to set one up. Loopback local endpoints are allowed without a key.", color = Sm.TextSoft, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))

        Text("ROOM LISTEN (AUDD)", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        KeyField("AudD API token", auddToken, "key_audd") { auddToken = it }
        Text("Free token from audd.io. Used only when you tap Listen on the Room Listen screen. The microphone records 10 seconds and sends it to AudD over HTTPS.", color = Sm.TextSoft, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))

        Text("CLOUD BACKUP", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        PlainField("Backup Worker URL (HTTPS)", cloudUrl, "cloud_url") { cloudUrl = it }
        KeyField("Backup code (12+ characters)", backupCode, "key_backup") { backupCode = it }
        Text("Deploy source-music-backend as a free Cloudflare Worker, then paste its URL here. Backup code is stored encrypted and sent only in a request header. Backup copies library metadata, playlists, saved searches and recent plays; audio files stay on this device. Device storage: " + formatBytes(container.offline.deviceBytes()) + ".", color = Sm.TextSoft, fontSize = 12.sp)
        backupState.message?.let { msg ->
            Text(msg, color = Sm.Icon, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp).testTag("backup_status"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            MiniButton(if (backupState.busy) "Working…" else "Back up now", tag = "backup_now", enabled = !backupState.busy && backupManager != null) {
                settings.cloudBackupUrl = cloudUrl.trim()
                keys.backupCode = backupCode
                backupManager?.backup()
            }
            MiniButton("Restore from cloud", tag = "backup_restore", enabled = !backupState.busy && backupManager != null) {
                settings.cloudBackupUrl = cloudUrl.trim()
                keys.backupCode = backupCode
                backupManager?.restore()
            }
        }
        Spacer(Modifier.height(14.dp))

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

        Text("AUDIO ENGINE", color = Sm.TextSoft, fontSize = 12.sp, letterSpacing = 1.sp)
        MiniButton("Update audio engine", tag = "update_engine") { container.controller.updateAudioEngine() }
        Text("Downloads the latest extractor script over HTTPS. If an update fails, the bundled engine keeps working.", color = Sm.TextSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(14.dp))

        PillButton("Save & send queued issues", tag = "save_keys") {
            keys.youTubeApiKey = yt; keys.githubPat = gh
            keys.aiApiKey = aiKey; keys.audDToken = auddToken; keys.backupCode = backupCode
            settings.aiBaseUrl = aiBase.trim().ifBlank { PlaybackSettings.DEFAULT_AI_BASE_URL }
            settings.aiModel = aiModel.trim().ifBlank { PlaybackSettings.DEFAULT_AI_MODEL }
            settings.cloudBackupUrl = cloudUrl.trim()
            settings.queueLimit = queueLimit.roundToInt()
            linkedGithub = SharedTokenSync.githubPatSource(context)
            container.issueReporter?.requestFlush()
            if (yt.isNotBlank()) container.controller.retryPendingSongRequest()
            container.controller.showNotice("Saved. Queued issues will send when a token and network are available.")
        }
        Spacer(Modifier.height(18.dp))
        Text("Keys are stored encrypted on this device and sent only to their own HTTPS service. Source Music is YouTube Music only.", color = Sm.TextSoft, fontSize = 12.sp)
        Text("Source Music " + BuildConfig.VERSION_NAME + " · GPL-3.0", color = Sm.Icon, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp))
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

@Composable
private fun PlainField(label: String, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(24.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Sm.Gold, unfocusedBorderColor = Sm.Gold, focusedContainerColor = Sm.Panel, unfocusedContainerColor = Sm.Panel),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag(tag),
    )
}
