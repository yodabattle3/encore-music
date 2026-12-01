package com.encore.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.data.Artist
import com.encore.music.data.Audius
import com.encore.music.data.Recommender
import com.encore.music.data.RemotePlaylist
import com.encore.music.data.Track
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.valueOrNull
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.MenuContext
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.Collage
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.PlayShuffleButtons
import com.encore.music.ui.components.SectionHeader
import com.encore.music.ui.components.TrackRow
import com.encore.music.ui.formatCount
import com.encore.music.ui.formatTotal

@Composable
fun PlaylistScreen(id: String) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val playlist = library.playlists.firstOrNull { it.id == id }
    if (playlist == null) {
        Column(Modifier.statusBarsPadding()) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            MessageState(Icons.Rounded.MusicOff, "This playlist was deleted")
        }
        return
    }
    val tracks = playlist.trackIds.mapNotNull { library.tracks[it] }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Spotify-style "Recommended songs" based on what is already in the playlist.
    val seedGenre = remember(playlist.trackIds.size) {
        tracks.mapNotNull { Recommender.baseGenre(it.genre) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }
    val suggestVm: LoadViewModel<List<Track>> = viewModel(key = "suggest:$id:$seedGenre") {
        LoadViewModel {
            if (seedGenre == null) emptyList() else Audius.trending(genre = seedGenre, time = "month", limit = 30)
        }
    }
    val suggestions by suggestVm.state.collectAsStateWithLifecycle()

    TrackListScaffold(
        title = playlist.name,
        subtitle = listOf(playlist.description, "${tracks.size} songs" + tracks.sumOf { it.durationMs }.let { if (it > 0) " • ${formatTotal(it)}" else "" })
            .filter { it.isNotBlank() }.joinToString("\n"),
        tracks = tracks,
        queueTitle = playlist.name,
        art = { Collage(tracks.take(8).map { it.artworkUrl }, Modifier.fillMaxSize(), RoundedCornerShape(12.dp)) },
        menuContext = { MenuContext(playlistId = id) },
        actions = {
            IconButton(onClick = { ui.openSearch() }) { Icon(Icons.Rounded.Search, "Find songs to add") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Playlist options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(
                        text = { Text("Download all") }, leadingIcon = { Icon(Icons.Rounded.Download, null) },
                        onClick = { menu = false; app.downloads.downloadAll(tracks); app.player.toast("Downloading playlist…") },
                    )
                    DropdownMenuItem(
                        text = { Text("Add all to queue") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                        onClick = { menu = false; app.player.addToQueue(tracks) },
                    )
                    DropdownMenuItem(text = { Text("Delete playlist") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; confirmDelete = true })
                }
            }
        },
        empty = {
            MessageState(
                Icons.AutoMirrored.Rounded.PlaylistAdd, "Let's find something for your playlist",
                body = "Use \"Add to playlist\" from any song's menu.", actionLabel = "Search songs", onAction = { ui.openSearch() },
            )
        },
        footer = {
            val list = suggestions.valueOrNull().orEmpty().filter { it.id !in playlist.trackIds }.take(8)
            if (list.isNotEmpty()) {
                item { SectionHeader("Recommended songs", subtitle = "Based on this playlist") }
                itemsIndexed(list, key = { _, t -> "s:${t.id}" }) { i, t ->
                    TrackRow(t, onClick = { app.player.play(list, i, "Recommended for ${playlist.name}") }, trailing = {
                        IconButton(onClick = { app.library.addToPlaylist(id, listOf(t)) }) {
                            Icon(Icons.Rounded.AddCircleOutline, "Add to playlist", tint = MaterialTheme.colorScheme.primary)
                        }
                    })
                }
            }
        },
    )

    if (renaming) {
        var name by remember { mutableStateOf(playlist.name) }
        var desc by remember { mutableStateOf(playlist.description) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Edit playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
                }
            },
            confirmButton = { TextButton(onClick = { app.library.renamePlaylist(id, name, desc); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${playlist.name}\"?") },
            text = { Text("The songs stay in your library; only the playlist is removed.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; ui.back(); app.library.deletePlaylist(id) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private data class RemoteData(val playlist: RemotePlaylist?, val tracks: List<Track>)

@Composable
fun RemotePlaylistScreen(id: String) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val vm: LoadViewModel<RemoteData> = viewModel(key = "remote:$id") {
        LoadViewModel { RemoteData(runCatching { Audius.playlist(id) }.getOrNull(), Audius.playlistTracks(id)) }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val data = state.valueOrNull()
    val playlist = data?.playlist
    val tracks = data?.tracks.orEmpty()
    val saved = library.savedPlaylists.any { it.id == id }

    TrackListScaffold(
        title = playlist?.name ?: if (state is Load.Loading) "Loading…" else "Playlist",
        subtitle = playlist?.let { "${if (it.isAlbum) "Album" else "Playlist"} by ${it.owner} • ${tracks.size} songs" },
        tracks = tracks,
        queueTitle = playlist?.name ?: "Playlist",
        art = { Artwork(playlist?.artworkUrl ?: tracks.firstOrNull()?.artworkUrl, Modifier.fillMaxSize(), RoundedCornerShape(12.dp), Icons.AutoMirrored.Rounded.QueueMusic) },
        numbered = playlist?.isAlbum == true,
        actions = {
            if (playlist != null) {
                IconButton(onClick = { app.library.toggleSavedPlaylist(playlist) }) {
                    Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (saved) "Remove from library" else "Save to library")
                }
                IconButton(onClick = {
                    app.library.createPlaylist(playlist.name, tracks, "Copied from ${playlist.owner}")
                    app.player.toast("Copied to your playlists")
                }) { Icon(Icons.Rounded.Add, "Copy to my playlists") }
            }
        },
        empty = {
            when (val s = state) {
                Load.Loading -> LoadingState()
                is Load.Err -> ErrorState(s.message, onRetry = { vm.reload() })
                is Load.Ok -> MessageState(Icons.Rounded.MusicOff, "This playlist is empty")
            }
        },
    )
}

private data class ArtistData(val artist: Artist?, val tracks: List<Track>)

@Composable
fun ArtistScreen(id: String) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val vm: LoadViewModel<ArtistData> = viewModel(key = "artist:$id") {
        LoadViewModel { ArtistData(runCatching { Audius.artist(id) }.getOrNull(), Audius.artistTracks(id, 100)) }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val data = state.valueOrNull()
    val artist = data?.artist
    val tracks = data?.tracks.orEmpty()
    val popular = remember(tracks) { tracks.sortedByDescending { it.playCount } }
    val following = artist != null && library.followedArtists.any { it.id == artist.id }
    var showAll by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp)) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(artist?.pictureUrl, Modifier.size(180.dp), CircleShape, Icons.Rounded.Person)
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(artist?.name ?: if (state is Load.Loading) "Loading…" else "Artist", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    if (artist?.verified == true) {
                        Spacer(Modifier.size(6.dp))
                        Icon(Icons.Rounded.Verified, "Verified", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.tertiary)
                    }
                }
                if (artist != null) {
                    Text(
                        "${formatCount(artist.followers)} followers • ${artist.trackCount} tracks",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (following) OutlinedButton(onClick = { app.library.toggleFollow(artist) }) { Text("Following") }
                        else Button(onClick = { app.library.toggleFollow(artist) }) { Text("Follow") }
                        FilledTonalButton(onClick = { popular.firstOrNull()?.let(app.player::startRadio) }, enabled = popular.isNotEmpty()) {
                            Icon(Icons.Rounded.Sensors, null)
                            Spacer(Modifier.size(6.dp))
                            Text("Radio")
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        when (val s = state) {
            Load.Loading -> item { LoadingState() }
            is Load.Err -> item { ErrorState(s.message, onRetry = { vm.reload() }) }
            is Load.Ok -> {
                item {
                    PlayShuffleButtons(
                        onPlay = { app.player.play(popular, 0, artist?.name, shuffle = false) },
                        onShuffle = { app.player.play(popular, 0, artist?.name, shuffle = true, randomStart = true) },
                        enabled = popular.isNotEmpty(),
                    )
                }
                item { SectionHeader("Popular") }
                val shown = if (showAll) popular else popular.take(10)
                itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, onClick = { app.player.play(popular, i, artist?.name) }, index = i + 1, subtitle = "${formatCount(t.playCount)} plays")
                }
                if (popular.size > 10) {
                    item {
                        TextButton(onClick = { showAll = !showAll }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(if (showAll) "Show less" else "See all ${popular.size} tracks")
                        }
                    }
                }
                artist?.bio?.let { bio ->
                    item { SectionHeader("About") }
                    item {
                        Text(
                            bio, modifier = Modifier.padding(horizontal = 16.dp), maxLines = 8, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
