package com.encore.music.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.data.Audius
import com.encore.music.data.RadioApi
import com.encore.music.data.Recommender
import com.encore.music.data.RemotePlaylist
import com.encore.music.data.Station
import com.encore.music.data.Track
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.CoverCard
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.SectionHeader
import com.encore.music.ui.components.TrackCard
import com.encore.music.ui.components.iconFor
import com.encore.music.ui.formatTotal
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.Calendar

data class HomeFeed(
    val trending: List<Track>,
    val underground: List<Track>,
    val playlists: List<RemotePlaylist>,
    val stations: List<Station>,
    val forYou: List<Track>,
    val forYouGenre: String?,
)

private suspend fun loadHome(topGenre: String?): HomeFeed = coroutineScope {
    val trending = async { Audius.trending(limit = 30) }
    val underground = async { runCatching { Audius.underground(20) }.getOrDefault(emptyList()) }
    val playlists = async { runCatching { Audius.trendingPlaylists(15) }.getOrDefault(emptyList()) }
    val stations = async { runCatching { RadioApi.top(15) }.getOrDefault(emptyList()) }
    val forYou = async {
        topGenre?.let { runCatching { Audius.trending(genre = it, time = "month", limit = 20) }.getOrNull() }.orEmpty()
    }
    HomeFeed(trending.await(), underground.await(), playlists.await(), stations.await(), forYou.await(), topGenre)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen() {
    val actions = LocalActions.current
    val app = actions.app
    val library = LocalLibrary.current
    val topGenre = remember {
        library.history.take(300).mapNotNull { Recommender.baseGenre(it.genre) }
            .filter { it in Audius.GENRES }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }
    val vm: LoadViewModel<HomeFeed> = viewModel(key = "home") { LoadViewModel { loadHome(topGenre) } }
    val state by vm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val localTracks by app.localTracks.collectAsState()
    val recent = remember(library.history.firstOrNull()?.at) { app.library.recentTracks(12) }
    val weekMs = remember(library.history.size) {
        val since = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        library.history.filter { it.at >= since }.sumOf { it.listenedMs }
    }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.reload() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(greeting(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = actions::openStats) { Icon(Icons.Rounded.Insights, "Your stats") }
                    IconButton(onClick = actions::openSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                }
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(Recommender.MOODS) { mood ->
                        FilterChip(selected = false, onClick = { actions.openMood(mood.label) }, label = { Text(mood.label) })
                    }
                }
            }

            if (recent.isNotEmpty()) {
                item { SectionHeader("Quick picks", subtitle = "Jump back in") }
                item { QuickPicksGrid(recent.take(6)) { i -> app.player.play(recent, i, "Recently played") } }
            }

            if (weekMs > 60_000) {
                item {
                    Surface(
                        onClick = actions::openStats,
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Box(
                            Modifier.background(
                                Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)),
                            ).padding(20.dp),
                        ) {
                            Column {
                                Text("YOUR WEEK IN MUSIC", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimary)
                                Text(formatTotal(weekMs), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary)
                                Text("See your top songs, artists and listening habits", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
            }

            when (val s = state) {
                Load.Loading -> item { LoadingState() }
                is Load.Err -> item { ErrorState(s.message, onRetry = { vm.reload() }) }
                is Load.Ok -> {
                    val feed = s.value
                    if (feed.forYou.isNotEmpty() && feed.forYouGenre != null) {
                        item {
                            SectionHeader(
                                "Your ${feed.forYouGenre} mix", subtitle = "Made for you", action = "More",
                                onAction = { actions.openGenre(feed.forYouGenre) },
                            )
                        }
                        item { TrackCarousel(feed.forYou, "Your ${feed.forYouGenre} mix") }
                    }
                    item { SectionHeader("Trending this week", action = "Play all", onAction = { app.player.play(feed.trending, 0, "Trending") }) }
                    item { TrackCarousel(feed.trending, "Trending") }

                    item { SectionHeader("Browse genres") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(Audius.GENRES.take(14)) { i, g -> GenreTile(g, i, Modifier.width(150.dp)) { actions.openGenre(g) } }
                        }
                    }

                    if (feed.playlists.isNotEmpty()) {
                        item { SectionHeader("Trending playlists") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                                items(feed.playlists, key = { it.id }) { p ->
                                    CoverCard(p.name, p.owner, p.artworkUrl, onClick = { actions.openRemotePlaylist(p) })
                                }
                            }
                        }
                    }
                    if (feed.underground.isNotEmpty()) {
                        item { SectionHeader("Underground gems", subtitle = "Rising artists") }
                        item { TrackCarousel(feed.underground, "Underground gems") }
                    }
                    localTracks?.takeIf { it.isNotEmpty() }?.let { local ->
                        item {
                            SectionHeader("On this device", action = "See all", onAction = { actions.openCollection("local") })
                        }
                        item { TrackCarousel(local.sortedByDescending { it.addedAt }.take(15), "On this device") }
                    }
                    if (feed.stations.isNotEmpty()) {
                        item { SectionHeader("Popular radio", subtitle = "Live now") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                                items(feed.stations, key = { it.id }) { st ->
                                    CoverCard(
                                        st.name, st.country.ifBlank { "Live" }, st.favicon,
                                        onClick = { app.player.play(listOf(st.toTrack()), 0, "Radio") },
                                        size = 120.dp, icon = Icons.Rounded.Radio,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
fun TrackCarousel(tracks: List<Track>, title: String) {
    val app = LocalActions.current.app
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
            TrackCard(t, onClick = { app.player.play(tracks, i, title) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickPicksGrid(tracks: List<Track>, onPlay: (Int) -> Unit) {
    val actions = LocalActions.current
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tracks.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { col, t ->
                    Row(
                        Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .combinedClickable(onClick = { onPlay(row * 2 + col) }, onLongClick = { actions.showTrackMenu(t, null) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(t.artworkUrl, Modifier.size(56.dp), RoundedCornerShape(0.dp), iconFor(t))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            t.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private val tilePalette = listOf(
    0xFFE91E63, 0xFF7C4DFF, 0xFF00897B, 0xFFF4511E, 0xFF3949AB, 0xFF43A047, 0xFF8E24AA,
    0xFFD81B60, 0xFF00ACC1, 0xFF6D4C41, 0xFFFB8C00, 0xFF5E35B1, 0xFF1E88E5, 0xFFC0CA33,
)

@Composable
fun GenreTile(name: String, index: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val base = Color(tilePalette[index % tilePalette.size])
    Box(
        modifier
            .height(84.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(base, base.copy(alpha = 0.65f))))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Text(name, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
    }
}
