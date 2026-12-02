package com.encore.music.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.encore.music.data.LyricLine
import com.encore.music.data.Lyrics
import com.encore.music.data.LyricsApi
import com.encore.music.data.Recommender
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.encore.music.playback.PlayerState
import com.encore.music.playback.SleepTimer
import com.encore.music.ui.Load
import com.encore.music.ui.LocalActions
import com.encore.music.ui.MenuContext
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.PlayingBars
import com.encore.music.ui.components.TrackRow
import com.encore.music.ui.components.iconFor
import com.encore.music.ui.friendlyError
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerPanel(state: PlayerState, initialTab: Int, onClose: () -> Unit) {
    val track = state.track ?: return
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }
    val tabs = if (track.isLive) listOf(PANEL_TABS[0], PANEL_TABS[2]) else PANEL_TABS
    val selected = if (track.isLive && tab == 1) 0 else tab
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Back to player") }
                Artwork(track.artworkUrl, Modifier.size(40.dp), RoundedCornerShape(6.dp), iconFor(track))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PrimaryTabRow(selectedTabIndex = tabs.indexOf(PANEL_TABS[selected]).coerceAtLeast(0)) {
                tabs.forEach { label ->
                    val i = PANEL_TABS.indexOf(label)
                    Tab(selected = selected == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            when (selected) {
                0 -> QueueTab(state)
                1 -> LyricsTab(track, state.isPlaying)
                else -> RelatedTab(track)
            }
        }
    }
}

private val ROW_HEIGHT = 64.dp

@Composable
private fun QueueTab(state: PlayerState) {
    val ui = LocalActions.current
    val app = ui.app
    val queue by app.player.queue.collectAsStateWithLifecycle()
    val latestQueue by rememberUpdatedState(queue)
    val listState = rememberLazyListState()
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) { if (state.index > 0) listState.scrollToItem((state.index).coerceAtLeast(0)) }

    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.shuffle, onClick = { app.player.toggleShuffle() }, label = { Text("Shuffle") }, leadingIcon = { Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)) })
            FilterChip(
                selected = state.repeat != Player.REPEAT_MODE_OFF, onClick = { app.player.cycleRepeat() },
                label = { Text(when (state.repeat) { Player.REPEAT_MODE_ONE -> "Repeat one"; Player.REPEAT_MODE_ALL -> "Repeat all"; else -> "Repeat" }) },
                leadingIcon = { Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, null, Modifier.size(18.dp)) },
            )
            FilterChip(
                selected = app.library.settings.collectAsStateWithLifecycle().value.autoplay,
                onClick = { app.library.updateSettings { it.copy(autoplay = !it.autoplay) } },
                label = { Text("Autoplay") },
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { app.player.clearUpNext() }, enabled = state.index < queue.lastIndex) { Text("Clear") }
        }
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(queue, key = { _, e -> e.mediaId }) { i, entry ->
                val isDragging = entry.mediaId == draggingId
                val isCurrent = i == state.index
                val played = i < state.index
                Row(
                    Modifier
                        .then(if (isDragging) Modifier else Modifier.animateItem())
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                        .fillMaxWidth()
                        .height(ROW_HEIGHT)
                        .background(
                            when {
                                isDragging -> MaterialTheme.colorScheme.surfaceContainerHighest
                                isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                else -> MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        )
                        .clickable { app.player.skipTo(entry.index) }
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Artwork(entry.track.artworkUrl, Modifier.size(48.dp).graphicsLayer { alpha = if (played) 0.5f else 1f }, RoundedCornerShape(6.dp), iconFor(entry.track))
                        if (isCurrent) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { PlayingBars(animate = state.isPlaying) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).graphicsLayer { alpha = if (played) 0.55f else 1f }) {
                        Text(
                            entry.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(entry.track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!isCurrent) {
                        IconButton(onClick = { app.player.removeAt(entry.index) }) { Icon(Icons.Rounded.Close, "Remove from queue", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Icon(
                        Icons.Rounded.DragHandle, "Drag to reorder",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(48.dp)
                            .padding(12.dp)
                            .pointerInput(entry.mediaId) {
                                detectDragGestures(
                                    onDragStart = { draggingId = entry.mediaId; dragOffset = 0f },
                                    onDragEnd = { draggingId = null; dragOffset = 0f },
                                    onDragCancel = { draggingId = null; dragOffset = 0f },
                                ) { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    val current = latestQueue.indexOfFirst { it.mediaId == entry.mediaId }
                                    if (current < 0) return@detectDragGestures
                                    val steps = (dragOffset / rowPx).toInt()
                                    if (steps != 0) {
                                        val target = (current + steps).coerceIn(0, latestQueue.lastIndex)
                                        if (target != current) {
                                            app.player.move(current, target)
                                            dragOffset -= (target - current) * rowPx
                                        }
                                    }
                                }
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsTab(track: Track, playing: Boolean) {
    val lyrics by produceState<Load<Lyrics?>>(Load.Loading, track.id) {
        value = Load.Loading
        value = runCatching { LyricsApi.find(track) }.fold({ Load.Ok(it) }, { Load.Err(friendlyError(it)) })
    }
    when (val l = lyrics) {
        Load.Loading -> LoadingState()
        is Load.Err -> MessageState(Icons.Rounded.MusicOff, "Couldn't load lyrics", body = l.message)
        is Load.Ok -> {
            val value = l.value
            when {
                value == null -> MessageState(Icons.Rounded.Lyrics, "No lyrics found for this song", body = "Lyrics come from the community-run LRCLIB library.")
                value.instrumental -> MessageState(Icons.Rounded.MusicOff, "♪ Instrumental ♪")
                value.synced != null -> SyncedLyrics(value, playing)
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                    Text(value.plain.orEmpty(), style = MaterialTheme.typography.titleLarge, lineHeight = MaterialTheme.typography.titleLarge.lineHeight * 1.2f)
                    Spacer(Modifier.height(24.dp))
                    Text("Lyrics from LRCLIB", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, playing: Boolean) {
    val app = LocalActions.current.app
    val lines = lyrics.synced.orEmpty()
    val progress by rememberProgress(app.player, playing, lines.size)
    LyricsLines(lines, progress.position, onSeek = { app.player.seekTo(it) })
}

/** Auto-scrolling synced lyrics; tap a line to jump there. Shared by Encore and Spotify playback. */
@Composable
fun LyricsLines(lines: List<LyricLine>, positionMs: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val current = lines.indexOfLast { it.timeMs <= positionMs + 250 }
    val listState = rememberLazyListState()
    var userScrollAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) userScrollAt = System.currentTimeMillis()
    }
    LaunchedEffect(current) {
        if (current >= 0 && System.currentTimeMillis() - userScrollAt > 3_000) {
            listState.animateScrollToItem((current - 2).coerceAtLeast(0))
        }
    }

    LazyColumn(modifier, state = listState, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(lines) { i, line ->
            val active = i == current
            // The sung line grows and lights up; the rest fade back.
            val scale by animateFloatAsState(if (active) 1.07f else 1f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "lyricScale")
            val color by animateColorAsState(
                if (active) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = if (i < current) 0.3f else 0.45f),
                tween(350),
                label = "lyricColor",
            )
            Text(
                line.text.ifBlank { "♪" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = color,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clickable {
                        userScrollAt = 0L
                        onSeek(line.timeMs)
                    },
            )
        }
        item {
            Text("Synced lyrics from LRCLIB • tap a line to jump", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp))
        }
    }
}

@Composable
private fun RelatedTab(track: Track) {
    val ui = LocalActions.current
    val app = ui.app
    val related by produceState<Load<List<Track>>>(Load.Loading, track.id) {
        value = Load.Loading
        value = runCatching {
            val local = if (track.source == Source.LOCAL) app.localLibrary() else emptyList()
            Recommender.radioFor(track, local, setOf(track.id), 25)
        }.fold({ Load.Ok(it) }, { Load.Err(friendlyError(it)) })
    }
    when (val r = related) {
        Load.Loading -> LoadingState()
        is Load.Err -> MessageState(Icons.Rounded.MusicOff, "Couldn't load related songs", body = r.message)
        is Load.Ok -> if (r.value.isEmpty()) {
            MessageState(Icons.Rounded.MusicOff, if (track.isLive) "Related songs aren't available for live radio" else "Nothing related found")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { app.player.addToQueue(r.value) }) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add all to queue")
                        }
                    }
                }
                itemsIndexed(r.value, key = { _, t -> t.id }) { _, t ->
                    TrackRow(t, onClick = { app.player.playNext(listOf(t)); app.player.next() }, trailing = {
                        IconButton(onClick = { app.player.addToQueue(listOf(t)) }) {
                            Icon(Icons.Rounded.AddCircleOutline, "Add to queue", tint = MaterialTheme.colorScheme.primary)
                        }
                    }, menuContext = MenuContext())
                }
            }
        }
    }
}

@Composable
fun SleepTimerDialog(onDismiss: () -> Unit) {
    val timer by SleepTimer.state.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                when (val t = timer) {
                    is SleepTimer.State.At -> {
                        val left = ((t.endAt - now) / 1000).coerceAtLeast(0)
                        Text("Stopping in ${left / 60}:${"%02d".format(left % 60)} (fades out gently)", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    SleepTimer.State.EndOfTrack -> Text("Stopping at the end of this song", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
                    SleepTimer.State.Off -> Unit
                }
                listOf(5, 10, 15, 30, 45, 60, 90).forEach { m ->
                    Text(
                        if (m < 60) "$m minutes" else if (m == 60) "1 hour" else "1.5 hours",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { SleepTimer.start(m); onDismiss() }.padding(vertical = 10.dp),
                    )
                }
                Text(
                    "End of song", style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clickable { SleepTimer.endOfTrack(); onDismiss() }.padding(vertical = 10.dp),
                )
            }
        },
        confirmButton = {
            if (timer != SleepTimer.State.Off) TextButton(onClick = { SleepTimer.cancel(); onDismiss() }) { Text("Turn off") }
            else TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun SpeedDialog(speed: Float, pitch: Float, onDismiss: () -> Unit) {
    val app = LocalActions.current.app
    var s by remember { mutableFloatStateOf(speed) }
    var p by remember { mutableFloatStateOf(pitch) }
    fun apply() = app.player.setSpeed(s, p)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Speed & pitch") },
        text = {
            Column {
                Text("Speed: ${"%.2f".format(s)}x", style = MaterialTheme.typography.bodyLarge)
                Slider(value = s, onValueChange = { s = (it * 20).roundToInt() / 20f }, valueRange = 0.5f..2f, onValueChangeFinished = { apply() })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f).forEach { v ->
                        FilterChip(selected = s == v, onClick = { s = v; apply() }, label = { Text("${v}x") })
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Pitch: ${"%.2f".format(p)}", style = MaterialTheme.typography.bodyLarge)
                Slider(value = p, onValueChange = { p = (it * 20).roundToInt() / 20f }, valueRange = 0.5f..2f, onValueChangeFinished = { apply() })
                Text("Tip: raise speed and pitch together for a \"nightcore\" sound, or lower both for \"slowed\".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { apply(); onDismiss() }) { Text("Done") } },
        dismissButton = { TextButton(onClick = { s = 1f; p = 1f; apply() }) { Text("Reset") } },
    )
}
