package com.encore.music.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.data.Position
import com.encore.music.data.Show
import com.encore.music.data.ShowDetail
import com.encore.music.data.Spoken
import com.encore.music.data.Track
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalDownloadProgress
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.LocalNowPlayingId
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.Aurora
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.PlayingBars
import com.encore.music.ui.components.SectionHeader
import com.encore.music.ui.components.appear
import com.encore.music.ui.components.bouncyClick
import com.encore.music.ui.components.rememberArtworkPalette
import com.encore.music.ui.formatTotal
import com.encore.music.ui.theme.BrandGradient
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val BOOK_GRADIENT = listOf(Color(0xFF00897B), Color(0xFF3949AB))

/** The Podcasts tab: podcasts and free audiobooks, with search, charts and what you follow. */
@Composable
fun PodcastsScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    var books by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<Int?>(null) }
    var subject by rememberSaveable { mutableStateOf<String?>(null) }
    val positions by app.positions.state.collectAsState()

    // Search as you type, after a short pause.
    val results by produceState<Load<List<Show>>?>(null, query, books) {
        val q = query.trim()
        if (q.length < 2) { value = null; return@produceState }
        delay(450)
        value = Load.Loading
        value = runCatching { if (books) Spoken.searchBooks(q) else Spoken.searchPodcasts(q) }
            .fold({ Load.Ok(it) }, { Load.Err("Couldn't search right now. Check your connection.") })
    }
    val chart by produceState<Load<List<Show>>>(Load.Loading, books, category, subject) {
        value = Load.Loading
        value = runCatching { if (books) Spoken.popularBooks(subject) else Spoken.topPodcasts(category) }
            .fold({ Load.Ok(it) }, { Load.Err("Couldn't load this list. Check your connection.") })
    }
    val follows = library.shows.filter { it.book == books }
    val followedPodcasts = library.shows.filter { !it.book }
    val newEpisodes by produceState<List<Track>?>(null, followedPodcasts.map { it.id }) {
        value = if (followedPodcasts.isEmpty()) emptyList() else runCatching { Spoken.newEpisodes(followedPodcasts) }.getOrDefault(emptyList())
    }
    val continuing = remember(positions, books) {
        app.positions.inProgress().filter { (it.track.artistId?.startsWith("book:") == true) == books }.take(10)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp).appear()) {
                Text(
                    if (books) "Audiobooks" else "Podcasts",
                    style = MaterialTheme.typography.headlineLarge.merge(
                        androidx.compose.ui.text.TextStyle(brush = Brush.linearGradient(if (books) BOOK_GRADIENT else BrandGradient)),
                    ),
                )
                Text(
                    if (books) "Thousands of free classics, read aloud" else "Every show, free, with the screen off",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { ModeSwitch(books, onChange = { books = it; query = "" }, Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(if (books) "Search books or authors" else "Search podcasts") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
            )
        }

        val r = results
        if (r != null) {
            when (r) {
                Load.Loading -> item { LoadingState() }
                is Load.Err -> item { MessageState(Icons.Rounded.Search, r.message) }
                is Load.Ok -> {
                    if (r.value.isEmpty()) item { MessageState(Icons.Rounded.Search, "Nothing found for \"${query.trim()}\"") }
                    itemsIndexed(r.value, key = { _, s -> "r:" + s.id }) { i, s -> ShowRow(s, null, Modifier.appear(i)) { ui.openShow(s.id) } }
                }
            }
            return@LazyColumn
        }

        if (continuing.isNotEmpty()) {
            item { SectionHeader("Continue listening", subtitle = "Pick up where you left off") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                    itemsIndexed(continuing, key = { _, p -> p.track.id }) { i, p -> ContinueCard(p, Modifier.appear(i)) }
                }
            }
        }

        if (!books && followedPodcasts.isNotEmpty()) {
            val eps = newEpisodes
            item { SectionHeader("New episodes", subtitle = "From shows you follow") }
            when {
                eps == null -> item { LoadingState() }
                eps.isEmpty() -> item {
                    Text(
                        "No new episodes in the last month.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                else -> items(eps.take(8), key = { "new:" + it.id }) { ep ->
                    EpisodeRow(ep, positions[ep.id], showShow = true) { app.player.playSpoken(listOf(ep), 0, ep.album) }
                }
            }
        }

        if (follows.isNotEmpty()) {
            item { SectionHeader(if (books) "Your books" else "Your podcasts") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                    itemsIndexed(follows, key = { _, s -> s.id }) { i, s ->
                        com.encore.music.ui.components.CoverCard(
                            s.title, s.author, s.artworkUrl, onClick = { ui.openShow(s.id) },
                            modifier = Modifier.appear(i), size = 130.dp,
                            icon = if (s.book) Icons.Rounded.AutoStories else Icons.Rounded.Podcasts,
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(
                when {
                    books && subject != null -> "Popular: $subject"
                    books -> "Most listened audiobooks"
                    category != null -> "Top ${Spoken.PODCAST_CATEGORIES.firstOrNull { it.itunesId == category }?.label ?: ""} podcasts"
                    else -> "Top podcasts"
                },
                subtitle = if (books) "From LibriVox" else "Charts",
            )
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (books) {
                    item { Chip("All", subject == null) { subject = null } }
                    items(Spoken.BOOK_SUBJECTS) { s -> Chip(s, subject == s) { subject = s } }
                } else {
                    item { Chip("All", category == null) { category = null } }
                    items(Spoken.PODCAST_CATEGORIES) { c -> Chip(c.label, category == c.itunesId) { category = c.itunesId } }
                }
            }
        }
        chartItems(chart)
    }
}

private fun LazyListScope.chartItems(chart: Load<List<Show>>) {
    when (chart) {
        Load.Loading -> item { LoadingState() }
        is Load.Err -> item { MessageState(Icons.Rounded.Podcasts, chart.message) }
        is Load.Ok -> itemsIndexed(chart.value, key = { _, s -> "c:" + s.id }) { i, s ->
            val ui = LocalActions.current
            ShowRow(s, i + 1, Modifier.appear(i % 12)) { ui.openShow(s.id) }
        }
    }
}

/** Podcasts | Audiobooks, with a highlight that slides between them. */
@Composable
private fun ModeSwitch(books: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp)).background(colors.surfaceContainerHigh),
    ) {
        val half = maxWidth / 2
        val x by animateDpAsState(if (books) half else 0.dp, spring(dampingRatio = 0.75f, stiffness = 420f), label = "modeX")
        Box(
            Modifier.offset(x = x).width(half).fillMaxHeight().padding(4.dp).clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(if (books) BOOK_GRADIENT else BrandGradient.take(2))),
        )
        Row(Modifier.fillMaxSize()) {
            listOf(false to "Podcasts", true to "Audiobooks").forEach { (value, label) ->
                val tint by animateColorAsState(if (value == books) Color.White else colors.onSurfaceVariant, tween(250), label = "modeTint")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(23.dp)).clickable { onChange(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (value) Icons.Rounded.AutoStories else Icons.Rounded.Podcasts, null, Modifier.size(18.dp), tint = tint)
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = tint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) colors.primary else colors.surfaceContainerHigh, tween(220), label = "chipBg")
    val fg by animateColorAsState(if (selected) colors.onPrimary else colors.onSurface, tween(220), label = "chipFg")
    Box(
        Modifier.bouncyClick(pressed = 0.9f, shape = RoundedCornerShape(50), onClick = onClick).background(bg)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) { Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun ShowRow(show: Show, rank: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val following = LocalLibrary.current.shows.any { it.id == show.id }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 6.dp)
            .bouncyClick(pressed = 0.97f, shape = RoundedCornerShape(14.dp), onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rank != null) {
            Text(
                "$rank", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(30.dp),
            )
        }
        Artwork(show.artworkUrl, Modifier.size(64.dp), RoundedCornerShape(12.dp), if (show.book) Icons.Rounded.AutoStories else Icons.Rounded.Podcasts)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(show.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (show.author.isNotBlank()) {
                Text(show.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (following) Icon(Icons.Rounded.CheckCircle, "Following", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp))
    }
}

/** A started episode or chapter with how far you got. Tap to carry on. */
@Composable
internal fun ContinueCard(p: Position, modifier: Modifier = Modifier) {
    val ui = LocalActions.current
    val app = ui.app
    var loading by remember { mutableStateOf(false) }
    val showId = p.track.artistId
    LaunchedEffect(loading) {
        if (!loading) return@LaunchedEffect
        // For a book, queue the rest of the book after this chapter.
        val chapters = if (showId?.startsWith("book:") == true) runCatching { Spoken.load(showId).episodes }.getOrNull() else null
        val index = chapters?.indexOfFirst { it.id == p.track.id } ?: -1
        if (chapters != null && index >= 0) app.player.playSpoken(chapters, index, p.track.album)
        else app.player.playSpoken(listOf(p.track), 0, p.track.album)
        loading = false
    }
    Column(
        modifier.width(170.dp)
            .bouncyClick(pressed = 0.94f, shape = RoundedCornerShape(16.dp)) { loading = true }
            .padding(4.dp),
    ) {
        Box {
            Artwork(p.track.artworkUrl, Modifier.size(162.dp), RoundedCornerShape(14.dp), com.encore.music.ui.components.iconFor(p.track))
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).clip(CircleShape)
                    .background(Brush.linearGradient(BrandGradient.take(2))),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.PlayArrow, "Resume", tint = Color.White)
            }
        }
        LinearProgressIndicator(
            progress = { p.fraction },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
        )
        Text(p.track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(
            "${formatTotal(p.remainingMs).ifBlank { "<1 min" }} left · ${p.track.album.orEmpty()}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One episode or chapter: date, length or time left, progress, download and a play button. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpisodeRow(
    ep: Track,
    position: Position?,
    modifier: Modifier = Modifier,
    showShow: Boolean = false,
    chapter: Int? = null,
    onPlay: () -> Unit,
) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val isCurrent = LocalNowPlayingId.current == ep.id
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val downloading = LocalDownloadProgress.current[ep.id]
    val downloaded = ep.id in library.downloads
    var expanded by rememberSaveable(ep.id) { mutableStateOf(false) }
    val finished = position?.finished == true
    val started = position != null && !finished && position.positionMs >= 15_000

    Column(
        modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(16.dp))
            .background(if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
            .combinedClickable(onClick = { expanded = !expanded }, onLongClick = { ui.showTrackMenu(ep, null) })
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (chapter == null) {
                Artwork(ep.artworkUrl, Modifier.size(56.dp), RoundedCornerShape(10.dp), com.encore.music.ui.components.iconFor(ep))
                Spacer(Modifier.width(12.dp))
            } else {
                Text(
                    "$chapter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(34.dp), textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(6.dp))
            }
            Column(Modifier.weight(1f)) {
                val meta = buildList {
                    if (showShow) ep.album?.let { add(it) }
                    if (chapter == null && ep.addedAt > 0) add(relativeDate(ep.addedAt))
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    ep.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = if (expanded) 4 else 2, overflow = TextOverflow.Ellipsis,
                    color = if (finished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    when {
                        finished -> {
                            Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(4.dp))
                            Text("Played", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        started -> {
                            LinearProgressIndicator(
                                progress = { position!!.fraction },
                                modifier = Modifier.width(56.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("${formatTotal(position!!.remainingMs)} left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ep.durationMs > 0 -> Text(formatTotal(ep.durationMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (downloaded) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (app.downloads.canDownload(ep) && !downloaded) {
                IconButton(onClick = { app.downloads.download(ep) }) {
                    if (downloading != null) CircularProgressIndicator(progress = { downloading }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Download, "Download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val playingThis = isCurrent && playerState.isPlaying
            Box(
                Modifier.size(42.dp).bouncyClick(pressed = 0.85f, shape = CircleShape) {
                    if (isCurrent) app.player.togglePlay() else onPlay()
                }.background(if (isCurrent) Brush.linearGradient(BrandGradient.take(2)) else Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh))),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(playingThis, transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) }, label = "epPlay") { on ->
                    if (on) Icon(Icons.Rounded.Pause, "Pause", tint = Color.White)
                    else Icon(Icons.Rounded.PlayArrow, if (started) "Resume" else "Play", tint = if (isCurrent) Color.White else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        if (expanded && !ep.notes.isNullOrBlank()) {
            Text(
                ep.notes!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 12, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp),
            )
        }
        if (isCurrent && playerState.isPlaying) {
            PlayingBars(Modifier.padding(top = 6.dp).size(14.dp))
        }
    }
}

private fun relativeDate(at: Long): String {
    val now = System.currentTimeMillis()
    val days = ((now - at) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "Today"
        days == 1 -> "Yesterday"
        days < 7 -> "$days days ago"
        else -> {
            val sameYear = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)
            SimpleDateFormat(if (sameYear) "MMM d" else "MMM d, yyyy", Locale.getDefault()).format(Date(at))
        }
    }
}

/** A podcast or audiobook: follow it, read about it and play its episodes or chapters. */
@Composable
fun ShowScreen(id: String) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val vm: LoadViewModel<ShowDetail> = viewModel(key = "show:$id") { LoadViewModel { Spoken.load(id) } }
    val state by vm.state.collectAsStateWithLifecycle()
    val positions by app.positions.state.collectAsState()
    var oldestFirst by rememberSaveable { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val askNotify = com.encore.music.ui.components.rememberNotificationAsk()

    when (val s = state) {
        Load.Loading -> Column(Modifier.fillMaxSize().statusBarsPadding()) { BackRow(); LoadingState() }
        is Load.Err -> Column(Modifier.fillMaxSize().statusBarsPadding()) { BackRow(); ErrorState(s.message, onRetry = { vm.reload() }) }
        is Load.Ok -> {
            val detail = s.value
            val show = detail.show
            val book = show.book
            val following = library.shows.any { it.id == show.id }
            val episodes = if (book || !oldestFirst) detail.episodes else detail.episodes.reversed()
            val palette = rememberArtworkPalette(show.artworkUrl)
            // Where to pick up: the last chapter or episode you were in, else the first one not yet played.
            val resume = remember(positions, detail) {
                detail.episodes.filter { positions[it.id]?.let { p -> !p.finished && p.positionMs >= 15_000 } == true }
                    .maxByOrNull { positions[it.id]!!.updatedAt }
                    ?: if (book) detail.episodes.firstOrNull { positions[it.id]?.finished != true } else null
            }
            fun play(ep: Track) {
                if (book) app.player.playSpoken(detail.episodes, detail.episodes.indexOf(ep).coerceAtLeast(0), show.title)
                else app.player.playSpoken(listOf(ep), 0, show.title)
            }

            Box(Modifier.fillMaxSize()) {
                Aurora(
                    palette ?: if (book) BOOK_GRADIENT + BOOK_GRADIENT.take(1) else BrandGradient,
                    Modifier.fillMaxWidth().height(420.dp), intensity = 0.38f,
                )
                Box(Modifier.fillMaxWidth().height(420.dp).background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item { Box(Modifier.statusBarsPadding()) { BackRow() } }
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).appear(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Artwork(
                                show.artworkUrl, Modifier.size(200.dp), RoundedCornerShape(20.dp),
                                if (book) Icons.Rounded.AutoStories else Icons.Rounded.Podcasts,
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(show.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (show.author.isNotBlank()) {
                                Text(show.author, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            }
                            Text(
                                if (book) "${detail.episodes.size} chapters · ${formatTotal(detail.episodes.sumOf { it.durationMs })}"
                                else "${detail.episodes.size} episodes",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val target = resume ?: detail.episodes.firstOrNull()
                            if (target != null) {
                                val started = positions[target.id]?.let { !it.finished && it.positionMs >= 15_000 } == true
                                Row(
                                    Modifier.height(48.dp)
                                        .bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(24.dp)) { play(target) }
                                        .background(Brush.linearGradient(if (book) BOOK_GRADIENT else BrandGradient.take(2)))
                                        .padding(horizontal = 22.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        when {
                                            started -> "Resume"
                                            book && target != detail.episodes.first() -> "Continue"
                                            book -> "Start listening"
                                            else -> "Play latest"
                                        },
                                        color = Color.White, fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            FollowButton(following) {
                                val now = app.library.toggleShow(show)
                                app.player.toast(if (now) "Following ${show.title}" else "Unfollowed")
                                if (now && !show.book && app.library.settings.value.episodeAlerts) askNotify()
                            }
                        }
                    }
                    if (show.description.isNotBlank()) {
                        item {
                            Text(
                                show.description,
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (aboutOpen) 40 else 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().clickable { aboutOpen = !aboutOpen }.padding(horizontal = 24.dp, vertical = 4.dp).animateContentSize(),
                            )
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (book) "Chapters" else "Episodes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            if (!book) {
                                TextButton(onClick = { oldestFirst = !oldestFirst }) {
                                    Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (oldestFirst) "Oldest first" else "Newest first")
                                }
                            }
                        }
                    }
                    if (episodes.isEmpty()) {
                        item { MessageState(Icons.Rounded.Podcasts, if (book) "No chapters found" else "No episodes yet") }
                    }
                    itemsIndexed(episodes.take(300), key = { _, e -> e.id }) { i, ep ->
                        EpisodeRow(ep, positions[ep.id], chapter = if (book) i + 1 else null) { play(ep) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowButton(following: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (following) colors.surfaceContainerHighest else Color.Transparent, tween(250), label = "followBg")
    Row(
        Modifier.height(48.dp)
            .bouncyClick(pressed = 0.92f, shape = RoundedCornerShape(24.dp), onClick = onClick)
            .background(bg)
            .then(if (following) Modifier else Modifier.background(colors.onSurface.copy(alpha = 0.08f)))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(following, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "follow") { on ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) Icons.Rounded.Check else Icons.Rounded.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (on) "Following" else "Follow", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun BackRow() {
    val ui = LocalActions.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
    }
}
