package com.encore.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.EncoreApp
import com.encore.music.data.Artist
import com.encore.music.data.Audius
import com.encore.music.data.RadioApi
import com.encore.music.data.RemotePlaylist
import com.encore.music.data.Station
import com.encore.music.data.Track
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.CoverCard
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.SectionHeader
import com.encore.music.ui.components.TrackRow
import com.encore.music.ui.formatCount
import com.encore.music.ui.friendlyError
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class SearchResults(
    val query: String = "",
    val loading: Boolean = false,
    val tracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<RemotePlaylist> = emptyList(),
    val local: List<Track> = emptyList(),
    val stations: List<Station> = emptyList(),
    val error: String? = null,
)

@OptIn(FlowPreview::class)
class SearchViewModel(private val app: EncoreApp) : ViewModel() {
    val query = MutableStateFlow("")
    val results = MutableStateFlow(SearchResults())

    init {
        viewModelScope.launch {
            query.debounce(350).map { it.trim() }.distinctUntilChanged().collectLatest { q ->
                if (q.length < 2) results.value = SearchResults(q) else search(q)
            }
        }
    }

    private suspend fun search(q: String) = coroutineScope {
        results.value = results.value.copy(query = q, loading = true, error = null)
        val tracks = async { runCatching { Audius.searchTracks(q, limit = 40) } }
        val artists = async { runCatching { Audius.searchArtists(q, 15) } }
        val playlists = async { runCatching { Audius.searchPlaylists(q, 15) } }
        val stations = async { runCatching { RadioApi.search(q, 20) } }
        val needle = q.lowercase()
        val local = app.localTracks.value.orEmpty().filter {
            it.title.lowercase().contains(needle) || it.artist.lowercase().contains(needle) || it.album?.lowercase()?.contains(needle) == true
        }
        val t = tracks.await()
        results.value = SearchResults(
            query = q,
            tracks = t.getOrDefault(emptyList()),
            artists = artists.await().getOrDefault(emptyList()),
            playlists = playlists.await().getOrDefault(emptyList()),
            stations = stations.await().getOrDefault(emptyList()),
            local = local,
            error = t.exceptionOrNull()?.let(::friendlyError),
        )
    }
}

private val FILTERS = listOf("All", "Songs", "Artists", "Playlists", "On device", "Radio")

@Composable
fun SearchScreen() {
    val actions = LocalActions.current
    val app = actions.app
    val library = LocalLibrary.current
    val vm: SearchViewModel = viewModel { SearchViewModel(app) }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current

    fun saveSearch(q: String = query) = app.library.addSearch(q)

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Songs, artists, playlists, stations") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Rounded.Close, "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { saveSearch(); focus.clearFocus() }),
        )

        if (query.trim().length < 2) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (library.searchHistory.isNotEmpty()) {
                    item { SectionHeader("Recent searches", action = "Clear", onAction = app.library::clearSearchHistory) }
                    items(library.searchHistory, key = { "h:$it" }) { h ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.query.value = h }.padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(16.dp))
                            Text(h, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            IconButton(onClick = { app.library.removeSearch(h) }) { Icon(Icons.Rounded.Close, "Remove") }
                        }
                    }
                }
                item { SectionHeader("Browse all") }
                Audius.GENRES.chunked(2).forEachIndexed { row, pair ->
                    item(key = "g:$row") {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEachIndexed { col, g -> GenreTile(g, row * 2 + col, Modifier.weight(1f)) { actions.openGenre(g) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            return@Column
        }

        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(FILTERS) { i, f -> FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(f) }) }
        }

        if (results.loading && results.tracks.isEmpty()) {
            LoadingState()
            return@Column
        }
        val nothing = results.tracks.isEmpty() && results.artists.isEmpty() && results.playlists.isEmpty() &&
            results.local.isEmpty() && results.stations.isEmpty()
        if (nothing && !results.loading) {
            MessageState(Icons.Rounded.SearchOff, "No results for \"${results.query}\"", body = results.error ?: "Try different words or check the spelling.")
            return@Column
        }

        val playTracks: (List<Track>, Int, String) -> Unit = { list, i, title ->
            saveSearch()
            app.player.play(list, i, title)
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            val showAll = filter == 0
            if (showAll && results.artists.isNotEmpty()) {
                val top = results.artists.first()
                item { SectionHeader("Top result") }
                item { ArtistRow(top) { saveSearch(); actions.openArtist(top) } }
            }
            if (showAll || filter == 1) {
                val list = if (showAll) results.tracks.take(6) else results.tracks
                if (list.isNotEmpty()) {
                    item { SectionHeader("Songs", action = if (showAll && results.tracks.size > 6) "See all" else null, onAction = { filter = 1 }) }
                    itemsIndexed(list, key = { _, t -> "t:${t.id}" }) { i, t ->
                        TrackRow(t, onClick = { playTracks(results.tracks, results.tracks.indexOf(t).coerceAtLeast(i), "Search: ${results.query}") })
                    }
                }
            }
            if ((showAll || filter == 2) && results.artists.isNotEmpty()) {
                if (showAll) {
                    item { SectionHeader("Artists", action = "See all", onAction = { filter = 2 }) }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                            items(results.artists, key = { it.id }) { a ->
                                CoverCard(a.name, "${formatCount(a.followers)} followers", a.pictureUrl, onClick = { saveSearch(); actions.openArtist(a) }, size = 120.dp, circle = true)
                            }
                        }
                    }
                } else {
                    items(results.artists, key = { "a:${it.id}" }) { a -> ArtistRow(a) { saveSearch(); actions.openArtist(a) } }
                }
            }
            if ((showAll || filter == 3) && results.playlists.isNotEmpty()) {
                if (showAll) {
                    item { SectionHeader("Playlists", action = "See all", onAction = { filter = 3 }) }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                            items(results.playlists, key = { it.id }) { p ->
                                CoverCard(p.name, p.owner, p.artworkUrl, onClick = { saveSearch(); actions.openRemotePlaylist(p) })
                            }
                        }
                    }
                } else {
                    items(results.playlists, key = { "p:${it.id}" }) { p ->
                        ListRow(p.name, "${if (p.isAlbum) "Album" else "Playlist"} • ${p.owner}", p.artworkUrl) { saveSearch(); actions.openRemotePlaylist(p) }
                    }
                }
            }
            if ((showAll || filter == 4) && results.local.isNotEmpty()) {
                item { SectionHeader("On this device") }
                val list = if (showAll) results.local.take(5) else results.local
                itemsIndexed(list, key = { _, t -> "l:${t.id}" }) { i, t ->
                    TrackRow(t, onClick = { playTracks(results.local, i, "On this device") })
                }
            }
            if (filter == 4 && results.local.isEmpty()) {
                item { MessageState(Icons.Rounded.SearchOff, "No matching files on this device") }
            }
            if ((showAll || filter == 5) && results.stations.isNotEmpty()) {
                item { SectionHeader("Radio stations") }
                val list = if (showAll) results.stations.take(4) else results.stations
                items(list, key = { "s:${it.id}" }) { st ->
                    ListRow(st.name, st.subtitle, st.favicon, icon = Icons.Rounded.Radio) {
                        saveSearch()
                        app.player.play(listOf(st.toTrack()), 0, "Radio")
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artist.pictureUrl, Modifier.size(56.dp), CircleShape, Icons.Rounded.Person)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(artist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (artist.verified) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.Verified, "Verified", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                }
            }
            Text(
                "Artist • ${formatCount(artist.followers)} followers",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ListRow(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    icon: ImageVector = Icons.AutoMirrored.Rounded.QueueMusic,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artworkUrl, Modifier.size(56.dp), RoundedCornerShape(8.dp), icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}
