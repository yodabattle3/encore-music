package com.encore.music.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.encore.music.data.Lyrics
import com.encore.music.data.LyricsApi
import com.encore.music.playback.YtQueue
import com.encore.music.ui.Load
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.Aurora
import com.encore.music.ui.components.BigPlayButton
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.PlayingBars
import com.encore.music.ui.components.SkeletonRows
import com.encore.music.ui.components.WavySeekBar
import com.encore.music.ui.components.bouncyClick
import com.encore.music.ui.components.marquee
import com.encore.music.ui.components.rememberArtworkPalette
import com.encore.music.ui.formatDuration
import com.encore.music.ui.friendlyError
import com.encore.music.ui.player.LyricsLines
import com.encore.music.ui.theme.isDark
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** YouTube asks for players of at least 200 × 200; a little extra keeps rounding on the safe side. */
private val MIN_PLAYER = 204.dp

/**
 * The one YouTube player, shared by the full player screen and the dock above the tabs. The video
 * is drawn wherever the screen showing it asks, so it keeps playing while you browse Encore.
 */
@Stable
class YtPlayerState {
    var player by mutableStateOf<YouTubePlayer?>(null)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var position by mutableFloatStateOf(0f)
    var duration by mutableFloatStateOf(0f)
    var errorsInRow by mutableIntStateOf(0)
    var stopped by mutableStateOf<String?>(null)

    /** Where the full player screen and the dock want the video, in window coordinates. */
    var screenSlot by mutableStateOf<Rect?>(null)
    var dockSlot by mutableStateOf<Rect?>(null)

    fun togglePlay() {
        player?.let { if (playing) it.pause() else it.play() }
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(seconds: Float) {
        player?.seekTo(seconds)
    }

    fun reset() {
        player = null
        playing = false
        buffering = true
        position = 0f
        duration = 0f
        errorsInRow = 0
        stopped = null
    }
}

val LocalYtPlayer = staticCompositionLocalOf { YtPlayerState() }

private fun LayoutCoordinates.slotRect(): Rect {
    val p = positionInRoot()
    return Rect(p.x, p.y, p.x + size.width, p.y + size.height)
}

// ---- The player itself ----

/**
 * Hosts YouTube's official embedded player above all screens. YouTube's rules say the video must
 * stay visible, so it pauses whenever neither the player screen nor the dock is showing, and when
 * Encore goes to the background (where Encore's own player can take over with free copies).
 */
@Composable
fun YtPlayerHost(expanded: Boolean, covered: Boolean) {
    val app = LocalActions.current.app
    val queue by app.youtubeQueue.state.collectAsStateWithLifecycle()
    val q = queue
    if (q?.current != null) YtHost(q, expanded, covered)
}

@Composable
private fun YtHost(q: YtQueue, expanded: Boolean, covered: Boolean) {
    val app = LocalActions.current.app
    val yt = LocalYtPlayer.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val video = q.current ?: return
    val currentId by rememberUpdatedState(video.id)
    val currentTitle by rememberUpdatedState(video.song.title)

    val view = remember {
        YouTubePlayerView(context).apply {
            enableAutomaticInitialization = false
            val options = IFramePlayerOptions.Builder(context)
                .controls(1)
                .rel(0)
                .ivLoadPolicy(3)
                .ccLoadPolicy(1)
                .build()
            initialize(
                object : AbstractYouTubePlayerListener() {
                    override fun onReady(youTubePlayer: YouTubePlayer) {
                        yt.player = youTubePlayer
                    }

                    override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                        val isPlaying = state == PlayerConstants.PlayerState.PLAYING
                        yt.playing = isPlaying
                        yt.buffering = state == PlayerConstants.PlayerState.BUFFERING
                        app.ytHandoff.onYouTubeState(isPlaying)
                        if (isPlaying) {
                            yt.errorsInRow = 0
                            yt.stopped = null
                            // Only one thing should be playing: pause Encore's own player.
                            app.player.pause()
                        }
                        if (state == PlayerConstants.PlayerState.ENDED && !app.youtubeQueue.next()) {
                            yt.playing = false
                        }
                    }

                    override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
                        yt.position = second
                        app.youtubeQueue.rememberPosition(currentId, second)
                        app.ytHandoff.onPosition(second)
                    }

                    override fun onVideoDuration(youTubePlayer: YouTubePlayer, seconds: Float) {
                        if (seconds > 0f) yt.duration = seconds
                    }

                    override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                        val why = when {
                            error.name.contains("EMBED") -> "can only be played on YouTube"
                            error.name.contains("NOT_FOUND") -> "was removed or is private"
                            else -> "couldn't be played"
                        }
                        app.youtubeQueue.markBlocked(currentId)
                        yt.errorsInRow++
                        yt.buffering = false
                        if (yt.errorsInRow >= 3) {
                            yt.stopped = "Several songs in a row wouldn't play here. You can still open them in YouTube Music."
                            yt.playing = false
                        } else {
                            app.player.toast("\"$currentTitle\" $why, so Encore skipped it.")
                            if (!app.youtubeQueue.next()) yt.playing = false
                        }
                    }
                },
                true,
                options,
            )
        }
    }

    DisposableEffect(lifecycle, view) {
        // Pauses when Encore goes to the background, as YouTube requires.
        lifecycle.addObserver(view)
        onDispose {
            lifecycle.removeObserver(view)
            view.release()
            yt.reset()
            app.ytHandoff.onYouTubeState(false)
        }
    }

    // Don't let the screen time out mid-song: YouTube's player stops when the screen goes off.
    LaunchedEffect(yt.playing) { view.keepScreenOn = yt.playing }

    LaunchedEffect(yt.player, q.index, video.id) {
        val p = yt.player ?: return@LaunchedEffect
        yt.position = 0f
        yt.duration = video.durationMs / 1000f
        yt.buffering = true
        p.loadVideo(video.id, app.youtubeQueue.resumePosition(video.id))
    }

    // Starting something in Encore's own player ends the YouTube session.
    LaunchedEffect(Unit) {
        app.player.state.map { it.isPlaying }.distinctUntilChanged().drop(1).collect { playing ->
            if (playing) app.youtubeQueue.clear()
        }
    }

    val slot = if (expanded) yt.screenSlot else yt.dockSlot
    val visible = slot != null && !covered
    // Nothing may hide YouTube's player while it plays, so pause when it can't be seen.
    LaunchedEffect(visible) {
        if (!visible) {
            delay(500)
            yt.pause()
        }
    }

    val last = remember { arrayOfNulls<Rect>(1) }
    if (slot != null) last[0] = slot
    val r = slot ?: last[0] ?: Rect(0f, 0f, 1f, 1f)
    val density = LocalDensity.current
    Box(
        Modifier
            .offset { if (visible) IntOffset(r.left.roundToInt(), r.top.roundToInt()) else IntOffset(-100_000, 0) }
            .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() }),
    ) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
    }
}

// ---- Dock above the tabs ----

/** The YouTube player while you browse: the video on the left, controls on the right. */
@Composable
fun YtDock(onExpand: () -> Unit) {
    val app = LocalActions.current.app
    val yt = LocalYtPlayer.current
    val queue by app.youtubeQueue.state.collectAsStateWithLifecycle()
    val q = queue ?: return
    val video = q.current ?: return
    DisposableEffect(Unit) { onDispose { yt.dockSlot = null } }

    Row(
        Modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .height(MIN_PLAYER + 12.dp)
            .graphicsLayer {
                shape = RoundedCornerShape(24.dp)
                clip = true
                shadowElevation = 14f
            }
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(MIN_PLAYER)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .onGloballyPositioned { yt.dockSlot = it.slotRect() },
        )
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "YOUTUBE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { app.youtubeQueue.clear() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, "Stop YouTube", Modifier.size(18.dp))
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().clickable(onClick = onExpand)) {
                Text(
                    video.song.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    video.song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { yt.togglePlay() }, modifier = Modifier.size(36.dp)) {
                    Icon(if (yt.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (yt.playing) "Pause" else "Play")
                }
                IconButton(onClick = { app.youtubeQueue.next() }, enabled = q.hasNext, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next")
                }
                IconButton(onClick = onExpand, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.OpenInFull, "Open player", Modifier.size(20.dp))
                }
            }
        }
    }
}

// ---- Full player screen ----

/**
 * Plays YouTube songs inside Encore through YouTube's official embedded player. YouTube's rules
 * say the video must stay visible, so this screen keeps it on show and playback pauses when
 * Encore goes to the background.
 */
@Composable
fun YouTubePlayerScreen() {
    val ui = LocalActions.current
    val queue by ui.app.youtubeQueue.state.collectAsStateWithLifecycle()
    val q = queue
    var hadQueue by remember { mutableStateOf(false) }
    LaunchedEffect(q == null) {
        if (q != null) hadQueue = true else if (hadQueue) ui.back()
    }
    if (q?.current == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.Rounded.KeyboardArrowDown, "Close") }
            MessageState(Icons.Rounded.MusicNote, "Nothing playing", body = "Pick a song in YouTube Music (Library → YouTube Music) to play it here.")
        }
        return
    }
    YtPlayerContent(q)
}

@Composable
private fun YtPlayerContent(q: YtQueue) {
    val ui = LocalActions.current
    val app = ui.app
    val yt = LocalYtPlayer.current
    val context = LocalContext.current
    val video = q.current ?: return
    val song = video.song
    val settings = LocalLibrary.current.settings
    val dark = isDark(settings, isSystemInDarkTheme())
    val coverage by app.ytHandoff.coverage.collectAsStateWithLifecycle()

    var scrub by remember { mutableStateOf<Float?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var screenOff by remember { mutableStateOf(false) }
    val duration = if (yt.duration > 0f) yt.duration else video.durationMs / 1000f
    val position = yt.position

    DisposableEffect(Unit) { onDispose { yt.screenSlot = null } }

    val palette = rememberArtworkPalette(video.thumbnail, settings.artworkColors)
        ?: listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary)
    val accent = palette.first()

    Box(Modifier.fillMaxSize()) {
        Aurora(palette, Modifier.fillMaxSize(), intensity = if (dark) 0.45f else 0.35f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.Rounded.KeyboardArrowDown, "Shrink player", Modifier.size(30.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING FROM YOUTUBE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(q.title ?: "YouTube Music", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = {
                    yt.pause()
                    app.ytHandoff.skipNext()
                    try {
                        context.startActivity(app.youtube.openIntent(video.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: ActivityNotFoundException) {
                        app.player.toast("No app can open this")
                    }
                }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in YouTube Music") }
            }

            // YouTube's player is drawn here by YtPlayerHost. Nothing may cover it.
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                val height = max(maxWidth * (9f / 16f), MIN_PLAYER)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(height)
                        .background(Color.Black)
                        .onGloballyPositioned { yt.screenSlot = it.slotRect() },
                )
            }

            AnimatedContent(
                targetState = song,
                transitionSpec = {
                    (slideInVertically(tween(380)) { it / 2 } + fadeIn(tween(380)))
                        .togetherWith(slideOutVertically(tween(260)) { -it / 2 } + fadeOut(tween(200)))
                },
                label = "ytTitle",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            ) { s ->
                Column {
                    Text(s.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.marquee())
                    Text(s.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Column(Modifier.padding(horizontal = 16.dp)) {
                WavySeekBar(
                    fraction = if (duration > 0f) (position / duration).coerceIn(0f, 1f) else 0f,
                    playing = yt.playing,
                    onSeek = { f -> yt.seekTo(f * duration) },
                    onScrub = { scrub = it },
                    enabled = duration > 0f,
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    val shown = scrub?.let { it * duration } ?: position
                    Text(formatDuration((shown * 1000).toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(formatDuration((duration * 1000).toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shuffleTint by animateColorAsState(if (q.shuffle) accent else MaterialTheme.colorScheme.onSurface, label = "ytShuffle")
                IconButton(onClick = { app.youtubeQueue.toggleShuffle() }) { Icon(Icons.Rounded.Shuffle, "Shuffle", tint = shuffleTint) }
                IconButton(
                    onClick = {
                        if (position > 3f || !q.hasPrevious) yt.seekTo(0f) else app.youtubeQueue.previous()
                    },
                    modifier = Modifier.size(56.dp),
                ) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(38.dp)) }
                BigPlayButton(
                    playing = yt.playing,
                    buffering = yt.buffering && !yt.playing,
                    onClick = { yt.togglePlay() },
                    container = MaterialTheme.colorScheme.onSurface,
                    content = MaterialTheme.colorScheme.surface,
                    size = 70.dp,
                )
                IconButton(onClick = { app.youtubeQueue.next() }, enabled = q.hasNext, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(38.dp))
                }
                val lyricsTint by animateColorAsState(if (tab == 1) accent else MaterialTheme.colorScheme.onSurface, label = "ytLyrics")
                IconButton(onClick = { tab = if (tab == 1) 0 else 1 }) { Icon(Icons.Rounded.Lyrics, "Lyrics", tint = lyricsTint) }
            }

            yt.stopped?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
            }

            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Up next", "Lyrics").forEachIndexed { i, label ->
                    val selected = tab == i
                    val bg by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        label = "ytTab",
                    )
                    val fg by animateColorAsState(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface, label = "ytTabText")
                    Box(
                        Modifier.bouncyClick(shape = RoundedCornerShape(50)) { tab = i }.background(bg).padding(horizontal = 16.dp, vertical = 8.dp),
                    ) { Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) }
                }
            }

            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(250)).togetherWith(fadeOut(tween(150))) },
                label = "ytPanel",
                modifier = Modifier.weight(1f),
            ) { t ->
                if (t == 0) {
                    YtUpNext(q)
                } else {
                    YtLyrics(video.asLookupTrack(), (position * 1000).toLong()) { ms -> yt.seekTo(ms / 1000f) }
                }
            }

            if (screenOff) {
                ScreenOffPlayDialog(
                    videos = q.videos.drop(q.index).filter { it.id !in q.blocked },
                    title = q.title,
                    onDismiss = { screenOff = false },
                    onPlaying = {
                        yt.pause()
                        app.youtubeQueue.clear()
                        ui.openPlayer()
                    },
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val note = when {
                    !settings.screenOffSwitch -> "YouTube's player only plays while it's on screen."
                    coverage.found == 0 && coverage.searching -> "Finding copies that play with the screen off…"
                    coverage.found == 0 -> "These songs are only on YouTube, so they pause when the screen turns off."
                    coverage.current == false -> "This song pauses with the screen off, but ${coverage.found} coming up will keep playing."
                    else -> "Screen off? Encore keeps going with ${coverage.found} of the next ${coverage.total} songs from Audius or your phone."
                }
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { screenOff = true }) {
                    Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Without video")
                }
            }
        }
    }
}

@Composable
private fun YtUpNext(q: YtQueue) {
    val app = LocalActions.current.app
    val listState = rememberLazyListState()
    val coverage by app.ytHandoff.coverage.collectAsStateWithLifecycle()
    LaunchedEffect(q.index) { listState.animateScrollToItem((q.index - 1).coerceAtLeast(0)) }
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 12.dp), modifier = Modifier.fillMaxSize()) {
        itemsIndexed(q.videos, key = { i, v -> "$i:${v.id}" }) { i, v ->
            val current = i == q.index
            val blocked = v.id in q.blocked
            val hasCopy = remember(coverage, v.id) { app.ytHandoff.copyOf(v.id) != null }
            val bg by animateColorAsState(
                if (current) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                label = "ytRow",
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .clickable(enabled = !blocked) { app.youtubeQueue.skipTo(i) }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .graphicsLayer { alpha = if (blocked) 0.4f else if (i < q.index) 0.6f else 1f },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Artwork(v.thumbnail, Modifier.size(48.dp), RoundedCornerShape(10.dp))
                    if (current) PlayingBars(color = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    val s = v.song
                    Text(
                        s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    )
                    Text(
                        if (blocked) "Can't play outside YouTube" else listOf(s.artist, if (v.durationMs > 0) formatDuration(v.durationMs) else "").filter { it.isNotBlank() }.joinToString(" • "),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasCopy && !blocked) {
                    Icon(
                        Icons.Rounded.Headphones, "Plays with the screen off",
                        Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun YtLyrics(track: com.encore.music.data.Track, positionMs: Long, onSeek: (Long) -> Unit) {
    val lyrics by produceState<Load<Lyrics?>>(Load.Loading, track.id) {
        value = Load.Loading
        value = runCatching { LyricsApi.find(track) }.fold({ Load.Ok(it) }, { Load.Err(friendlyError(it)) })
    }
    when (val l = lyrics) {
        Load.Loading -> SkeletonRows(4)
        is Load.Err -> MessageState(Icons.Rounded.MusicOff, "Couldn't load lyrics", body = l.message)
        is Load.Ok -> {
            val v = l.value
            when {
                v == null -> MessageState(Icons.Rounded.Lyrics, "No lyrics found for this song")
                v.instrumental -> MessageState(Icons.Rounded.MusicOff, "♪ Instrumental ♪")
                v.synced != null -> LyricsLines(v.synced, positionMs, onSeek, Modifier.fillMaxSize())
                else -> Text(
                    v.plain.orEmpty(), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                )
            }
        }
    }
}
