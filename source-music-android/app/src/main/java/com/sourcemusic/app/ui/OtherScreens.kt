package com.sourcemusic.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.RadioStation
import com.sourcemusic.app.data.model.Subscription
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.sandbox.SandboxPreviewRepository
import com.sourcemusic.app.ui.theme.PeachSky
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
}

@Composable
fun LibraryScreen(container: AppContainer, player: PlayerViewModel) {
    val saved by container.offline.savedTracks.collectAsState(initial = emptyList())
    var owned by remember { mutableStateOf<List<LockerItem>>(emptyList()) }
    var lockerError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { (container.repository.locker() + container.repository.purchases()).distinctBy { it.track.id } }
            .onSuccess { owned = it }
            .onFailure { lockerError = "Sign in to see your locker and purchases" }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("library")) {
        item { SectionTitle("Saved for Offline") }
        if (saved.isEmpty()) item { Text("Nothing saved for offline yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(saved, key = { "offline-${it.trackId}" }) { e ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("offline_${e.trackId}")) {
                Text(e.title, fontWeight = FontWeight.SemiBold)
                Text(
                    "${e.artistName} - " + if (e.drmFreeOwned) "Owned" else "Protected - license renews every 30 days",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)); SectionTitle("Locker & Purchases") }
        lockerError?.let { msg -> item { Text(msg, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        items(owned, key = { "owned-${it.track.id}" }) { item ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.track.title, fontWeight = FontWeight.SemiBold)
                    Text(item.formats.joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { player.play(item.track) }) { Text("Play") }
                TextButton(onClick = { player.saveOwned(item) }) { Text("Save for Offline") }
            }
        }
    }
}

@Composable
fun RadioScreen(container: AppContainer, player: PlayerViewModel) {
    var stations by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { stations = runCatching { container.repository.radioStations() }.getOrDefault(emptyList()) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("radio")) {
        item { SectionTitle("Radio") }
        items(stations, key = { it.id }) { s ->
            Column(
                Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        val tracks = runCatching { container.repository.radioTracks(s.id) }.getOrDefault(emptyList())
                        tracks.firstOrNull()?.let { player.play(it, tracks) }
                    }
                }.padding(vertical = 10.dp).testTag("station_${s.id}"),
            ) {
                Text(s.name, fontWeight = FontWeight.SemiBold, color = PeachSky)
                Text(s.seedDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun ProfileScreen(container: AppContainer) {
    var showLegal by remember { mutableStateOf(false) }
    if (showLegal) {
        LegalScreen(onBack = { showLegal = false })
        return
    }
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val signedIn by (container.authManager?.signedIn ?: flowOf(false)).collectAsState(initial = false)
    var sub by remember { mutableStateOf<Subscription?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    LaunchedEffect(signedIn, refreshKey) { sub = container.gate.currentSubscription() }
    val sandbox = container.repository as? SandboxPreviewRepository

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Profile")
        Text("Subscription: " + (sub?.status?.name ?: "checking..."), modifier = Modifier.testTag("subscription_status"))
        if (sandbox != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sandbox Preview: simulate active subscription", modifier = Modifier.weight(1f))
                Switch(
                    checked = sub?.status == SubscriptionStatus.ACTIVE,
                    onCheckedChange = {
                        sandbox.subscriptionStatus = if (it) SubscriptionStatus.ACTIVE else SubscriptionStatus.LAPSED
                        refreshKey++
                    },
                    modifier = Modifier.testTag("sandbox_subscription_switch"),
                )
            }
        } else if (container.authManager != null) {
            if (signedIn) {
                OutlinedButton(onClick = { scope.launch { container.authManager.signOut() } }) { Text("Sign out") }
            } else {
                Button(onClick = { uriHandler.openUri(container.authManager.beginAuthorization().url) }) { Text("Sign in with 7digital") }
            }
        }
        HorizontalDivider()
        TextButton(onClick = { showLegal = true }, modifier = Modifier.testTag("open_legal")) { Text("Legal: 7digital EULA & Privacy Policy") }
        Text("Source Music v0.1.0", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LegalScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val eula = remember { runCatching { context.assets.open("7DIGITAL_EULA_NOTICE.md").bufferedReader().readText() }.getOrDefault("") }
    val privacy = remember { runCatching { context.assets.open("PRIVACY_POLICY.md").bufferedReader().readText() }.getOrDefault("") }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()).testTag("legal_screen")) {
        TextButton(onClick = onBack) { Text("Back") }
        Text(eula, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        Text(privacy, style = MaterialTheme.typography.bodySmall)
    }
}
