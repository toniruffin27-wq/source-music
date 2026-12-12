package com.sourcemusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sourcemusic.app.data.model.Artwork
import com.sourcemusic.app.data.model.SearchItem
import com.sourcemusic.app.data.model.formatDuration
import com.sourcemusic.app.ui.theme.PeachSky

@Composable
fun SearchScreen(vm: SearchViewModel, player: PlayerViewModel) {
    val state by vm.state.collectAsState()
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 10
        }
    }
    LaunchedEffect(nearEnd, state.items.size) { if (nearEnd) vm.loadNextPage() }
    val tracks = state.items.filterIsInstance<SearchItem.TrackItem>().map { it.track }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = vm::onQueryChange,
            placeholder = { Text("Search tracks, releases, artists") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("search_field"),
        )
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("search_results")) {
            items(state.items, key = { it.id }) { item ->
                when (item) {
                    is SearchItem.TrackItem -> ResultRow(
                        id = item.track.id,
                        artwork = item.track.artwork,
                        title = item.track.title,
                        subtitle = "Track - ${item.track.artistName} - ${formatDuration(item.track.durationSec)}",
                        explicit = item.track.explicit,
                        price = item.track.priceTier,
                        onPlay = { player.play(item.track, tracks) },
                    )
                    is SearchItem.ReleaseItem -> ResultRow(
                        id = item.release.id, artwork = item.release.artwork, title = item.release.title,
                        subtitle = "Release - ${item.release.artistName}", explicit = item.release.explicit,
                        price = item.release.priceTier, onPlay = null,
                    )
                    is SearchItem.ArtistItem -> ResultRow(
                        id = item.artist.id, artwork = item.artist.artwork, title = item.artist.name,
                        subtitle = "Artist", explicit = false, price = "", onPlay = null,
                    )
                }
            }
            if (state.loading) item { Text("Loading...", modifier = Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun ResultRow(
    id: String,
    artwork: Artwork,
    title: String,
    subtitle: String,
    explicit: Boolean,
    price: String,
    onPlay: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("result_$id"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 200x200 thumbnail in lists; 600x600 in the player.
        AsyncImage(
            model = artwork.small200,
            contentDescription = null,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surface),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (explicit) {
                    Text(
                        "E",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(PeachSky).padding(horizontal = 4.dp).testTag("explicit_badge"),
                    )
                }
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (price.isNotBlank()) Text(price, style = MaterialTheme.typography.labelSmall, color = PeachSky)
        }
        if (onPlay != null) {
            IconButton(onClick = onPlay, modifier = Modifier.testTag("play_$id")) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Play $title", tint = PeachSky)
            }
        }
    }
}
