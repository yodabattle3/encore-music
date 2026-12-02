package com.encore.music.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.data.Audius
import com.encore.music.data.LocalMusic
import com.encore.music.data.Recommender
import com.encore.music.data.Track
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.valueOrNull
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.MenuContext
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.PlayShuffleButtons
import com.encore.music.ui.components.TrackRow
import com.encore.music.ui.formatTotal

/** Shared layout for any screen that is "a header plus a list of songs". */
@Composable
fun TrackListScaffold(
    title: String,
    subtitle: String?,
    tracks: List<Track>,
    queueTitle: String,
    art: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    menuContext: (Track) -> MenuContext? = { null },
    rowSubtitle: ((Track) -> String?)? = null,
    numbered: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    belowButtons: @Composable () -> Unit = {},
    empty: @Composable () -> Unit = {},
    footer: LazyListScope.() -> Unit = {},
) {
    val ui = LocalActions.current
    val app = ui.app
    var filter by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    // What's shown (and what Play / Shuffle play) follows the search box and sort order.
    val shown = remember(tracks, filter, sort) { filterAndSort(tracks, filter, sort) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                actions()
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(200.dp)) { art() }
                Spacer(Modifier.height(16.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        item {
            PlayShuffleButtons(
                onPlay = { app.player.play(shown, 0, queueTitle, shuffle = false) },
                onShuffle = { app.player.play(shown, 0, queueTitle, shuffle = true, randomStart = true) },
                enabled = shown.isNotEmpty(),
            )
        }
        item { belowButtons() }
        if (tracks.size >= 6) {
            item { ListTools(filter, { filter = it }, sort, { sort = it }) }
        }
        if (tracks.isEmpty()) item { empty() }
        if (tracks.isNotEmpty() && shown.isEmpty()) {
            item { MessageState(Icons.Rounded.MusicOff, "No songs match \"$filter\"") }
        }
        itemsIndexed(shown, key = { i, t -> "$i:${t.id}" }) { i, t ->
            TrackRow(
                t,
                onClick = { app.player.play(shown, i, queueTitle) },
                modifier = Modifier.animateItem(),
                index = if (numbered) i + 1 else null,
                subtitle = rowSubtitle?.invoke(t),
                menuContext = menuContext(t),
            )
        }
        footer()
    }
}

private val LIST_SORTS = listOf("Default order", "Title (A–Z)", "Artist (A–Z)", "Longest first", "Shortest first")

private fun filterAndSort(tracks: List<Track>, filter: String, sort: Int): List<Track> {
    val words = filter.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val matching = if (words.isEmpty()) tracks else tracks.filter { t ->
        val text = "${t.title} ${t.artist} ${t.album.orEmpty()}".lowercase()
        words.all { it in text }
    }
    return when (sort) {
        1 -> matching.sortedBy { it.title.lowercase() }
        2 -> matching.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
        3 -> matching.sortedByDescending { it.durationMs }
        4 -> matching.sortedBy { it.durationMs }
        else -> matching
    }
}

/** Search box and sort menu above a list of songs. */
@Composable
private fun ListTools(filter: String, onFilter: (String) -> Unit, sort: Int, onSort: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = filter,
            onValueChange = onFilter,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Find in this list") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (filter.isNotEmpty()) IconButton(onClick = { onFilter("") }) { Icon(Icons.Rounded.Close, "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
        )
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    Icons.AutoMirrored.Rounded.Sort, "Sort",
                    tint = if (sort != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                LIST_SORTS.forEachIndexed { i, label ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = { onSort(i); menu = false },
                        trailingIcon = { if (i == sort) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    )
                }
            }
        }
    }
}

@Composable
fun GradientIconArt(icon: ImageVector, colors: List<Color>) {
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(84.dp), tint = Color.White) }
}

private fun totalSubtitle(tracks: List<Track>): String {
    val total = tracks.sumOf { it.durationMs }
    return "${tracks.size} songs" + if (total > 0) " • ${formatTotal(total)}" else ""
}

@Composable
fun CollectionScreen(kind: String) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    when (kind) {
        "liked" -> {
            val tracks = library.liked.mapNotNull { library.tracks[it] }
            TrackListScaffold(
                "Liked songs", totalSubtitle(tracks), tracks, "Liked songs",
                art = { GradientIconArt(Icons.Rounded.Favorite, listOf(Color(0xFF7C4DFF), Color(0xFFFF4F7B))) },
                belowButtons = {
                    val downloadable = tracks.filter { app.downloads.canDownload(it) && it.id !in library.downloads }
                    if (downloadable.isNotEmpty()) {
                        DownloadAllRow(downloadable.size) { app.downloads.downloadAll(downloadable) }
                    }
                },
                empty = { MessageState(Icons.Rounded.Favorite, "Songs you like will appear here", body = "Tap the heart on any song to save it.") },
            )
        }
        "downloads" -> {
            val tracks = library.downloads.keys.mapNotNull { library.tracks[it] }
            val bytes = library.downloads.values.sumOf { it.bytes }
            TrackListScaffold(
                "Downloads", "${tracks.size} songs • ${"%.1f".format(bytes / 1_048_576.0)} MB", tracks, "Downloads",
                art = { GradientIconArt(Icons.Rounded.DownloadForOffline, listOf(Color(0xFF00897B), Color(0xFF43A047))) },
                empty = { MessageState(Icons.Rounded.Download, "No downloads yet", body = "Download songs from the song menu to listen offline.") },
            )
        }
        "recent" -> {
            val tracks = remember(library.history.size) { app.library.recentTracks(200) }
            TrackListScaffold(
                "Recently played", "${tracks.size} songs", tracks, "Recently played",
                art = { GradientIconArt(Icons.Rounded.History, listOf(Color(0xFF3949AB), Color(0xFF00ACC1))) },
                empty = { MessageState(Icons.Rounded.History, "Nothing played yet") },
            )
        }
        "top" -> {
            val top = remember(library.history.size) { app.library.mostPlayed(100) }
            val counts = top.associate { it.first.id to it.second }
            TrackListScaffold(
                "Your most played", "All time", top.map { it.first }, "Most played",
                art = { GradientIconArt(Icons.Rounded.TrendingUp, listOf(Color(0xFFF4511E), Color(0xFFFFB86B))) },
                numbered = true,
                rowSubtitle = { t -> "${t.artist} • ${counts[t.id] ?: 0} plays" },
                empty = { MessageState(Icons.Rounded.TrendingUp, "Play some music to see your favourites here") },
            )
        }
        else -> LocalMusicScreen()
    }
}

@Composable
private fun DownloadAllRow(count: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
        androidx.compose.material3.TextButton(onClick = onClick) {
            Icon(Icons.Rounded.Download, null)
            Spacer(Modifier.size(8.dp))
            Text("Download $count songs for offline")
        }
    }
}

private val LOCAL_TABS = listOf("Songs", "Albums", "Artists")
private val SORTS = listOf("Title", "Artist", "Recently added", "Duration")

@Composable
fun LocalMusicScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val context = LocalContext.current
    var granted by remember { mutableStateOf(LocalMusic.hasPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) app.refreshLocal()
    }
    val local by app.localTracks.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("On this device", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (granted) {
                IconButton(onClick = { app.refreshLocal() }) { Icon(Icons.Rounded.Refresh, "Rescan") }
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sort") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        SORTS.forEachIndexed { i, s ->
                            DropdownMenuItem(text = { Text(s) }, onClick = { sort = i; sortMenu = false })
                        }
                    }
                }
            }
        }
        if (!granted) {
            MessageState(
                Icons.Rounded.FolderOff, "Play the music stored on your phone",
                body = "Encore needs permission to read audio files. Nothing leaves your device.",
                actionLabel = "Allow access", onAction = { launcher.launch(LocalMusic.permission) },
            )
            return@Column
        }
        val all = local
        if (all == null) {
            LoadingState()
            return@Column
        }
        if (all.isEmpty()) {
            MessageState(Icons.Rounded.MusicOff, "No music files found", body = "Copy MP3, M4A, FLAC or OGG files to your phone and tap rescan.")
            return@Column
        }
        OutlinedTextField(
            value = filter, onValueChange = { filter = it }, singleLine = true,
            placeholder = { Text("Filter ${all.size} songs") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            shape = RoundedCornerShape(24.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(LOCAL_TABS) { i, t -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(t) }) }
        }
        val needle = filter.trim().lowercase()
        val filtered = remember(all, needle, sort) {
            all.filter {
                needle.isEmpty() || it.title.lowercase().contains(needle) || it.artist.lowercase().contains(needle) ||
                    it.album?.lowercase()?.contains(needle) == true
            }.let { list ->
                when (sort) {
                    1 -> list.sortedBy { it.artist.lowercase() }
                    2 -> list.sortedByDescending { it.addedAt }
                    3 -> list.sortedByDescending { it.durationMs }
                    else -> list.sortedBy { it.title.lowercase() }
                }
            }
        }
        when (tab) {
            0 -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    PlayShuffleButtons(
                        onPlay = { app.player.play(filtered, 0, "On this device", shuffle = false) },
                        onShuffle = { app.player.play(filtered, 0, "On this device", shuffle = true, randomStart = true) },
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                itemsIndexed(filtered, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, onClick = { app.player.play(filtered, i, "On this device") })
                }
            }
            1 -> {
                val albums = remember(filtered) { filtered.groupBy { it.album ?: "Unknown album" }.toList().sortedBy { it.first.lowercase() } }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(albums, key = { "al:${it.first}" }) { (album, songs) ->
                        ListRow(album, "${songs.first().artist} • ${songs.size} songs", songs.first().artworkUrl, icon = Icons.Rounded.Album) { ui.openAlbum(album) }
                    }
                }
            }
            else -> {
                val artists = remember(filtered) { filtered.groupBy { it.artist }.toList().sortedBy { it.first.lowercase() } }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(artists, key = { "ar:${it.first}" }) { (artist, songs) ->
                        ListRow(artist, "${songs.size} songs", songs.first().artworkUrl, icon = Icons.Rounded.Person) {
                            ui.openArtist(songs.first())
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LocalGroupScreen(album: String? = null, artist: String? = null) {
    val app = LocalActions.current.app
    val local by app.localTracks.collectAsState()
    val tracks = remember(local, album, artist) {
        local.orEmpty().filter { (album == null || (it.album ?: "Unknown album") == album) && (artist == null || it.artist == artist) }
            .let { list -> if (album != null) list else list.sortedBy { it.album ?: "" } }
    }
    val title = album ?: artist ?: ""
    TrackListScaffold(
        title,
        if (album != null) "${tracks.firstOrNull()?.artist ?: ""} • ${totalSubtitle(tracks)}" else totalSubtitle(tracks),
        tracks, title,
        art = {
            Artwork(
                tracks.firstOrNull()?.artworkUrl, Modifier.fillMaxSize(),
                if (artist != null) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(12.dp),
                if (artist != null) Icons.Rounded.Person else Icons.Rounded.Album,
            )
        },
        numbered = album != null,
        empty = { MessageState(Icons.Rounded.MusicOff, "Nothing here") },
    )
}

private val TIME_RANGES = listOf("week" to "This week", "month" to "This month", "year" to "This year", "allTime" to "All time")

@Composable
fun BrowseScreen(type: String, value: String) {
    var range by rememberSaveable { mutableIntStateOf(1) }
    val mood = Recommender.MOODS.firstOrNull { it.label == value }
    val key = "browse:$type:$value:${if (type == "genre") range else 0}"
    val vm: LoadViewModel<List<Track>> = viewModel(key = key) {
        LoadViewModel {
            if (type == "mood" && mood != null) Recommender.moodTracks(mood)
            else Audius.trending(genre = value, time = TIME_RANGES[range].first, limit = 60)
        }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val tracks = state.valueOrNull().orEmpty()
    val index = (Audius.GENRES.indexOf(value).takeIf { it >= 0 } ?: Recommender.MOODS.indexOfFirst { it.label == value }.coerceAtLeast(0))
    val palette = listOf(Color(0xFFE91E63), Color(0xFF7C4DFF), Color(0xFF00897B), Color(0xFFF4511E), Color(0xFF3949AB), Color(0xFF43A047))
    TrackListScaffold(
        title = value,
        subtitle = if (type == "genre") "Top ${value} tracks • ${TIME_RANGES[range].second.lowercase()}" else "$value mood mix",
        tracks = tracks,
        queueTitle = value,
        art = {
            GradientIconArt(
                Icons.Rounded.LibraryMusic,
                listOf(palette[index % palette.size], palette[(index + 2) % palette.size]),
            )
        },
        numbered = type == "genre",
        belowButtons = {
            if (type == "genre") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(TIME_RANGES) { i, (_, label) -> FilterChip(selected = range == i, onClick = { range = i }, label = { Text(label) }) }
                }
            }
        },
        empty = {
            when (val s = state) {
                Load.Loading -> LoadingState()
                is Load.Err -> ErrorState(s.message, onRetry = { vm.reload() })
                is Load.Ok -> MessageState(Icons.Rounded.MusicOff, "Nothing here right now")
            }
        },
    )
}
