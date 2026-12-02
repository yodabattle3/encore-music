package com.encore.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.Collage
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.appear
import com.encore.music.ui.components.bouncyClick

private val CHIPS = listOf("All", "Playlists", "Artists", "Stations")

@Composable
fun LibraryScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val local by app.localTracks.collectAsState()
    var chip by rememberSaveable { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your Library", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f).appear())
                IconButton(onClick = ui::openStats) { Icon(Icons.Rounded.Insights, "Your stats") }
                IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, "New playlist") }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(CHIPS) { i, c -> FilterChip(selected = chip == i, onClick = { chip = i }, label = { Text(c) }) }
            }
        }

        if (chip == 0 || chip == 1) {
            item {
                LibraryEntry("Liked songs", "${library.liked.size} songs", gradient = listOf(Color(0xFF7C4DFF), Color(0xFFFF4F7B)), icon = Icons.Rounded.Favorite) {
                    ui.openCollection("liked")
                }
            }
            item {
                LibraryEntry("Downloads", "${library.downloads.size} songs • available offline", gradient = listOf(Color(0xFF00897B), Color(0xFF43A047)), icon = Icons.Rounded.DownloadForOffline) {
                    ui.openCollection("downloads")
                }
            }
            item {
                LibraryEntry(
                    "On this device",
                    local?.let { "${it.size} songs" } ?: "Music files on your phone",
                    gradient = listOf(Color(0xFF3949AB), Color(0xFF1E88E5)), icon = Icons.Rounded.PhoneAndroid,
                ) { ui.openCollection("local") }
            }
            if (chip == 0) {
                item {
                    val spotifyUser by app.spotify.user.collectAsState()
                    LibraryEntry(
                        "Spotify", spotifyUser?.let { "Connected as $it" } ?: "Connect to browse and control Spotify",
                        gradient = listOf(Color(0xFF1B5E20), Color(0xFF43A047)), icon = Icons.Rounded.Cloud,
                    ) { ui.openSpotify() }
                }
                item {
                    val ytUser by app.youtube.user.collectAsState()
                    LibraryEntry(
                        "YouTube Music", ytUser?.let { "Connected as $it" } ?: "Connect to see your playlists and liked songs",
                        gradient = listOf(Color(0xFFB71C1C), Color(0xFFFF5252)), icon = Icons.Rounded.PlayCircle,
                    ) { ui.openYouTube() }
                }
                item {
                    LibraryEntry("Import a playlist", "From Spotify, YouTube Music or a song list", gradient = listOf(Color(0xFF455A64), Color(0xFF90A4AE)), icon = Icons.Rounded.Link) {
                        ui.openImport()
                    }
                }
                item {
                    LibraryEntry("Recently played", "Pick up where you left off", gradient = listOf(Color(0xFF5E35B1), Color(0xFF00ACC1)), icon = Icons.Rounded.History) {
                        ui.openCollection("recent")
                    }
                }
                item {
                    LibraryEntry("Most played", "Your on-repeat songs", gradient = listOf(Color(0xFFF4511E), Color(0xFFFFB86B)), icon = Icons.Rounded.TrendingUp) {
                        ui.openCollection("top")
                    }
                }
            }
            items(library.playlists.sortedByDescending { it.updatedAt }, key = { "p:${it.id}" }) { p ->
                val arts = p.trackIds.take(4).mapNotNull { library.tracks[it]?.artworkUrl }
                LibraryRow(p.name, "Playlist • ${p.trackIds.size} songs", onClick = { ui.openPlaylist(p.id) }) {
                    Collage(arts, Modifier.size(56.dp), RoundedCornerShape(8.dp))
                }
            }
            items(library.savedPlaylists, key = { "r:${it.id}" }) { p ->
                LibraryRow(p.name, "${if (p.isAlbum) "Album" else "Playlist"} • ${p.owner}", onClick = { ui.openRemotePlaylist(p) }) {
                    Artwork(p.artworkUrl, Modifier.size(56.dp), RoundedCornerShape(8.dp), Icons.AutoMirrored.Rounded.QueueMusic)
                }
            }
        }
        if (chip == 0 || chip == 2) {
            items(library.followedArtists, key = { "a:${it.id}" }) { a ->
                LibraryRow(a.name, "Artist", onClick = { ui.openArtist(a) }) {
                    Artwork(a.pictureUrl, Modifier.size(56.dp), CircleShape, Icons.Rounded.Person)
                }
            }
            if (chip == 2 && library.followedArtists.isEmpty()) {
                item { MessageState(Icons.Rounded.Person, "Follow artists to see them here", body = "Open any artist page and tap Follow.") }
            }
        }
        if (chip == 0 || chip == 3) {
            items(library.favoriteStations, key = { "s:${it.id}" }) { st ->
                LibraryRow(st.name, "Station • ${st.subtitle}", onClick = { app.player.play(listOf(st.toTrack()), 0, "Radio") }) {
                    Artwork(st.favicon, Modifier.size(56.dp), RoundedCornerShape(8.dp), Icons.Rounded.Radio)
                }
            }
            if (chip == 3 && library.favoriteStations.isEmpty()) {
                item { MessageState(Icons.Rounded.Radio, "No favourite stations yet", body = "Tap the heart next to a station in the Radio tab.") }
            }
        }
        if (chip == 1 && library.playlists.isEmpty() && library.savedPlaylists.isEmpty()) {
            item {
                MessageState(Icons.Rounded.LibraryMusic, "Create your first playlist", actionLabel = "New playlist", onAction = { creating = true })
            }
        }
    }

    if (creating) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New playlist") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val id = app.library.createPlaylist(name)
                    creating = false
                    ui.openPlaylist(id)
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LibraryEntry(title: String, subtitle: String, gradient: List<Color>, icon: ImageVector, onClick: () -> Unit) {
    LibraryRow(title, subtitle, onClick) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(gradient)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Color.White) }
    }
}

@Composable
private fun LibraryRow(title: String, subtitle: String, onClick: () -> Unit, art: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).appear(distance = 14.dp)
            .bouncyClick(pressed = 0.97f, shape = RoundedCornerShape(16.dp), onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
