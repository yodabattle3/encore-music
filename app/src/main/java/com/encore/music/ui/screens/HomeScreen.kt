package com.encore.music.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import com.encore.music.ui.components.Aurora
import com.encore.music.ui.components.Emphasized
import com.encore.music.ui.components.appear
import com.encore.music.ui.components.bouncyClick
import com.encore.music.ui.theme.BrandGradient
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.EncoreApp
import com.encore.music.data.Audius
import com.encore.music.data.Mix
import com.encore.music.data.Mixes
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
    val mixes: List<Mix> = emptyList(),
)

private suspend fun loadHome(app: EncoreApp, topGenre: String?): HomeFeed = coroutineScope {
    val mixes = async {
        runCatching { Mixes.build(app.library.state.value, app.localTracks.value.orEmpty()) }.getOrDefault(emptyList())
            .also { if (it.isNotEmpty()) app.mixes.value = it }
    }
    val trending = async { Audius.trending(limit = 30) }
    val underground = async { runCatching { Audius.underground(20) }.getOrDefault(emptyList()) }
    val playlists = async { runCatching { Audius.trendingPlaylists(15) }.getOrDefault(emptyList()) }
    val stations = async { runCatching { RadioApi.top(15) }.getOrDefault(emptyList()) }
    val forYou = async {
        topGenre?.let { runCatching { Audius.trending(genre = it, time = "month", limit = 20) }.getOrNull() }.orEmpty()
    }
    HomeFeed(trending.await(), underground.await(), playlists.await(), stations.await(), forYou.await(), topGenre, mixes.await())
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
    val vm: LoadViewModel<HomeFeed> = viewModel(key = "home") { LoadViewModel { loadHome(app, topGenre) } }
    val wrappedYear = remember { wrappedYear() }
    val showWrapped = remember(library.history.size) { wrappedYear != null && hasWrapped(library.history, wrappedYear) }
    val state by vm.state.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val localTracks by app.localTracks.collectAsState()
    val recent = remember(library.history.firstOrNull()?.at) { app.library.recentTracks(30).filter { !it.isSpoken }.take(12) }
    val positions by app.positions.state.collectAsState()
    val continuing = remember(positions) { app.positions.inProgress().take(10) }
    val weekMs = remember(library.history.size) {
        val since = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        library.history.filter { it.at >= since }.sumOf { it.listenedMs }
    }

    val listState = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.reload() }, modifier = Modifier.fillMaxSize()) {
        Aurora(
            listOf(colors.primary, colors.secondary, colors.tertiary),
            Modifier
                .fillMaxWidth()
                .height(340.dp)
                .graphicsLayer {
                    val scrolled = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else 600f
                    alpha = (1f - scrolled / 500f).coerceIn(0f, 1f)
                    translationY = -scrolled * 0.4f
                },
            intensity = 0.32f,
        )
        Box(
            Modifier.fillMaxWidth().height(340.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, colors.background))),
        )
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 4.dp, top = 16.dp).appear(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            greeting(),
                            style = MaterialTheme.typography.headlineLarge.merge(TextStyle(brush = Brush.linearGradient(BrandGradient))),
                        )
                        Text("What are we playing today?", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    }
                    IconButton(onClick = actions::openStats) { Icon(Icons.Rounded.Insights, "Your stats") }
                    IconButton(onClick = actions::openSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                }
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(Recommender.MOODS) { i, mood ->
                        Box(
                            Modifier
                                .appear(i, 14.dp)
                                .bouncyClick(pressed = 0.9f, shape = RoundedCornerShape(50)) { actions.openMood(mood.label) }
                                .background(colors.surfaceContainerHigh.copy(alpha = 0.85f))
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) { Text(mood.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }

            if (showWrapped && wrappedYear != null) {
                item { WrappedCard(wrappedYear, onClick = actions::openWrapped) }
            }

            if (recent.isNotEmpty()) {
                item { SectionHeader("Quick picks", subtitle = "Jump back in", modifier = Modifier.appear(1)) }
                item { QuickPicksGrid(recent.take(6)) { i -> app.player.play(recent, i, "Recently played") } }
            }

            if (continuing.isNotEmpty()) {
                item { SectionHeader("Continue listening", subtitle = "Podcasts and audiobooks you started", modifier = Modifier.appear(2)) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                        itemsIndexed(continuing, key = { _, p -> p.track.id }) { i, p -> ContinueCard(p, Modifier.appear(i)) }
                    }
                }
            }

            if (weekMs > 60_000) {
                item { WeekCard(weekMs, onClick = actions::openStats) }
            }

            when (val s = state) {
                Load.Loading -> item { LoadingState() }
                is Load.Err -> item { ErrorState(s.message, onRetry = { vm.reload() }) }
                is Load.Ok -> {
                    val feed = s.value
                    if (feed.mixes.isNotEmpty()) {
                        item { SectionHeader("Made for you", subtitle = "Your mixes, updated daily", modifier = Modifier.appear()) }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                                itemsIndexed(feed.mixes, key = { _, m -> m.id }) { i, m -> MixCard(m, Modifier.appear(i)) }
                            }
                        }
                    }
                    if (feed.forYou.isNotEmpty() && feed.forYouGenre != null) {
                        item {
                            SectionHeader(
                                "Your ${feed.forYouGenre} mix", subtitle = "Made for you", action = "More",
                                onAction = { actions.openGenre(feed.forYouGenre) },
                            )
                        }
                        item { TrackCarousel(feed.forYou, "Your ${feed.forYouGenre} mix") }
                    }
                    item { SectionHeader("Trending this week", action = "Play all", onAction = { app.player.play(feed.trending, 0, "Trending") }, modifier = Modifier.appear()) }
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
            TrackCard(t, onClick = { app.player.play(tracks, i, title) }, modifier = Modifier.appear(i))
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
                        Modifier.weight(1f).height(60.dp)
                            .appear(row * 2 + col, 16.dp)
                            .bouncyClick(
                                pressed = 0.95f, shape = RoundedCornerShape(14.dp),
                                onLongClick = { actions.showTrackMenu(t, null) },
                            ) { onPlay(row * 2 + col) }
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(t.artworkUrl, Modifier.size(60.dp), RoundedCornerShape(0.dp), iconFor(t))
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
            .height(88.dp)
            .appear(index, 16.dp)
            .bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(18.dp), onClick = onClick)
            .background(Brush.linearGradient(listOf(base, lerpColor(base, Color.Black, 0.35f)))),
    ) {
        Text(
            name.take(1),
            style = MaterialTheme.typography.displayLarge,
            color = Color.White.copy(alpha = 0.18f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp).graphicsLayer { rotationZ = 18f; translationY = 18f * density },
        )
        Text(name, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(14.dp))
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** "Your week in music": a shimmering gradient card whose minutes count up when it appears. */
@Composable
private fun WeekCard(weekMs: Long, onClick: () -> Unit) {
    val count = remember { Animatable(0f) }
    LaunchedEffect(weekMs) { count.animateTo(weekMs.toFloat(), tween(1400, easing = Emphasized)) }
    val sweep = rememberInfiniteTransition(label = "week").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse),
        label = "weekSweep",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .appear(2)
            .bouncyClick(pressed = 0.97f, shape = RoundedCornerShape(24.dp), onClick = onClick)
            .drawBehindGradient { sweep.value }
            .padding(22.dp),
    ) {
        Column {
            Text("YOUR WEEK IN MUSIC", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
            Text(formatTotal(count.value.toLong()), style = MaterialTheme.typography.displaySmall, color = Color.White)
            Text("See your top songs, artists and listening habits", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

/** "Your 2026 Wrapped": a glowing card that opens the year-in-review story. */
@Composable
private fun WrappedCard(year: Int, onClick: () -> Unit) {
    val sweep = rememberInfiniteTransition(label = "wrapped").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Reverse),
        label = "wrappedSweep",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .appear(1)
            .bouncyClick(pressed = 0.97f, shape = RoundedCornerShape(24.dp), onClick = onClick)
            .drawBehind {
                val w = size.width
                val t = sweep.value
                drawRect(
                    Brush.linearGradient(
                        listOf(Color(0xFF1DB954), Color(0xFF9B6BFF), Color(0xFFFF4F7B)),
                        start = Offset(-w * 0.6f + w * t, 0f),
                        end = Offset(w * 0.6f + w * t, size.height),
                    ),
                )
            }
            .padding(22.dp),
    ) {
        Column {
            Text("ENCORE WRAPPED", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
            Text("Your $year in music", style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Black)
            Text("Your top songs, artists and more. Tap to watch.", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

private fun Modifier.drawBehindGradient(progress: () -> Float): Modifier = this.drawBehind {
    val w = size.width
    val t = progress()
    drawRect(
        Brush.linearGradient(
            BrandGradient,
            start = Offset(-w * 0.5f + w * t, 0f),
            end = Offset(w * 0.5f + w * t, size.height),
        ),
    )
}
