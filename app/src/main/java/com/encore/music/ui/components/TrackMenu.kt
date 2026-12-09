package com.encore.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.encore.music.data.Source
import com.encore.music.data.Station
import com.encore.music.data.Track
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.MenuContext
import com.encore.music.ui.shareTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenuSheet(track: Track, context: MenuContext?, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val app = actions.app
    val library = LocalLibrary.current
    val androidContext = LocalContext.current
    val liked = track.id in library.liked
    val downloaded = track.id in library.downloads
    val stationId = track.id.removePrefix("radio:")
    val favoriteStation = track.isLive && library.favoriteStations.any { it.id == stationId }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(track.artworkUrl, Modifier.size(56.dp), RoundedCornerShape(8.dp), iconFor(track))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            fun act(block: () -> Unit) {
                block()
                onDismiss()
            }

            if (track.isSpoken) {
                val finished = app.positions[track.id]?.finished == true
                val book = track.artistId?.startsWith("book:") == true
                MenuItem(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") { act { app.player.playNext(listOf(track)) } }
                MenuItem(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue") { act { app.player.addToQueue(listOf(track)) } }
                MenuItem(Icons.Rounded.Person, if (book) "Go to book" else "Go to podcast") { act { actions.openArtist(track) } }
                MenuItem(Icons.Rounded.Favorite, if (finished) "Mark as unplayed" else "Mark as played") {
                    act { app.positions.markFinished(track, !finished) }
                }
                if (app.downloads.canDownload(track)) {
                    if (downloaded) MenuItem(Icons.Rounded.Delete, "Remove download") { act { app.downloads.remove(track.id) } }
                    else MenuItem(Icons.Rounded.Download, "Download") {
                        act {
                            app.downloads.download(track)
                            app.player.toast("Downloading…")
                        }
                    }
                }
            } else if (!track.isLive) {
                MenuItem(Icons.AutoMirrored.Rounded.PlaylistPlay, "Play next") { act { app.player.playNext(listOf(track)) } }
                MenuItem(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue") { act { app.player.addToQueue(listOf(track)) } }
                MenuItem(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Remove from Liked songs" else "Add to Liked songs") {
                    act {
                        val nowLiked = app.library.toggleLike(track)
                        app.player.toast(if (nowLiked) "Added to Liked songs" else "Removed from Liked songs")
                    }
                }
                MenuItem(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist") { act { actions.showAddToPlaylist(listOf(track)) } }
                MenuItem(Icons.Rounded.Sensors, "Start song radio") { act { app.player.startRadio(track) } }
                if (track.source == Source.AUDIUS && track.artistId != null || track.source == Source.LOCAL) {
                    MenuItem(Icons.Rounded.Person, "Go to artist") { act { actions.openArtist(track) } }
                }
                if (app.downloads.canDownload(track)) {
                    if (downloaded) MenuItem(Icons.Rounded.Delete, "Remove download") { act { app.downloads.remove(track.id) } }
                    else MenuItem(Icons.Rounded.Download, "Download") {
                        act {
                            app.downloads.download(track)
                            app.player.toast("Downloading…")
                        }
                    }
                }
            } else {
                MenuItem(if (favoriteStation) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (favoriteStation) "Remove from favourite stations" else "Add to favourite stations") {
                    act {
                        app.library.toggleFavoriteStation(
                            Station(id = stationId, name = track.title, url = track.streamUrl, favicon = track.artworkUrl, tags = track.genre ?: ""),
                        )
                    }
                }
            }
            context?.playlistId?.let { pid ->
                MenuItem(Icons.Rounded.PlaylistRemove, "Remove from this playlist") { act { app.library.removeFromPlaylist(pid, track.id) } }
            }
            context?.queueIndex?.let { qi ->
                MenuItem(Icons.Rounded.RemoveCircleOutline, "Remove from queue") { act { app.player.removeAt(qi) } }
            }
            MenuItem(Icons.Rounded.Share, "Share") { act { shareTrack(androidContext, track) } }
            Spacer(Modifier.size(12.dp))
        }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun AddToPlaylistDialog(tracks: List<Track>, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val app = actions.app
    val library = LocalLibrary.current
    var creating by remember { mutableStateOf(library.playlists.isEmpty()) }
    var name by remember { mutableStateOf("") }

    if (creating) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("New playlist") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    app.library.createPlaylist(name, tracks)
                    app.player.toast("Saved to $name")
                    onDismiss()
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(40.dp).padding(8.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("New playlist", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                items(library.playlists, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val added = app.library.addToPlaylist(p.id, tracks)
                            app.player.toast(if (added == 0) "Already in ${p.name}" else "Added to ${p.name}")
                            onDismiss()
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Collage(library.tracks(p.trackIds.take(4)).map { it.artworkUrl }, Modifier.size(40.dp), RoundedCornerShape(6.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.trackIds.size} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

private fun com.encore.music.data.LibraryState.tracks(ids: List<String>) = ids.mapNotNull { tracks[it] }
