package com.sourcemusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.ui.theme.PeachSky
import com.sourcemusic.app.ui.theme.SourceMusicTheme

enum class Tab(val label: String) { SEARCH("Search"), LIBRARY("Library"), RADIO("Radio"), PROFILE("Profile") }

@Composable
fun SourceMusicApp(container: AppContainer) {
    SourceMusicTheme {
        val scope = rememberCoroutineScope()
        val searchVm = remember { SearchViewModel(container.repository, scope) }
        val playerVm = remember {
            PlayerViewModel(container.gate, container.engine, container.offline, container.database.offlineDao(), scope)
        }
        var tab by rememberSaveable { mutableStateOf(Tab.SEARCH) }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    MiniPlayer(playerVm)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { tab = t },
                                modifier = Modifier.testTag("tab_${t.name}"),
                                icon = {
                                    Icon(
                                        when (t) {
                                            Tab.SEARCH -> Icons.Filled.Search
                                            Tab.LIBRARY -> Icons.Filled.List
                                            Tab.RADIO -> Icons.Filled.Star
                                            Tab.PROFILE -> Icons.Filled.Person
                                        },
                                        contentDescription = t.label,
                                    )
                                },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (container.repository.isSandboxPreview) {
                    Text(
                        "Sandbox Preview - add your 7digital sandbox keys for live catalog",
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("sandbox_banner"),
                        style = MaterialTheme.typography.labelMedium,
                        color = PeachSky,
                    )
                }
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        Tab.SEARCH -> SearchScreen(searchVm, playerVm)
                        Tab.LIBRARY -> LibraryScreen(container, playerVm)
                        Tab.RADIO -> RadioScreen(container, playerVm)
                        Tab.PROFILE -> ProfileScreen(container)
                    }
                }
            }
        }
    }
}

@Composable
fun MiniPlayer(vm: PlayerViewModel) {
    val state by vm.engine.state.collectAsState()
    val message by vm.message.collectAsState()
    val track = state.current ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().testTag("now_playing")) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = track.artwork.large600,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surface),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("now_playing_title"))
                    Text(
                        if (state.isPreview) "30s Preview" else "Full track",
                        style = MaterialTheme.typography.labelSmall,
                        color = PeachSky,
                        modifier = Modifier.testTag(if (state.isPreview) "preview_badge" else "full_badge"),
                    )
                }
                OutlinedButton(onClick = { if (state.isPlaying) vm.engine.pause() else vm.engine.resume() }) {
                    Text(if (state.isPlaying) "Pause" else "Play")
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(message.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).testTag("player_message"))
                Button(
                    onClick = { vm.saveForOffline(track) },
                    colors = ButtonDefaults.buttonColors(containerColor = PeachSky),
                    modifier = Modifier.testTag("save_offline"),
                ) { Text("Save for Offline") }
            }
        }
    }
}
