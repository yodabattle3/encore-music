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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Lyrics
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val video = q.current ?: return
    val song = video.song
    val settings = LocalLibrary.current.settings
    val dark = isDark(settings, isSystemInDarkTheme())

    var player by remember { mutableStateOf<YouTubePlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableFloatStateOf(0f) }
    var duration by remember { mutableFloatStateOf(video.durationMs / 1000f) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var errorsInRow by remember { mutableIntStateOf(0) }
    var stopped by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var screenOff by remember { mutableStateOf(false) }
    val currentId by rememberUpdatedState(video.id)
    val currentTitle by rememberUpdatedState(song.title)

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
                        player = youTubePlayer
                    }

                    override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                        playing = state == PlayerConstants.PlayerState.PLAYING
                        buffering = state == PlayerConstants.PlayerState.BUFFERING
                        if (playing) {
                            errorsInRow = 0
                            stopped = null
                            // Only one thing should be playing: pause Encore's own player.
                            app.player.pause()
                        }
                        if (state == PlayerConstants.PlayerState.ENDED && !app.youtubeQueue.next()) {
                            playing = false
                        }
                    }

                    override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
                        position = second
                        app.youtubeQueue.rememberPosition(currentId, second)
                    }

                    override fun onVideoDuration(youTubePlayer: YouTubePlayer, seconds: Float) {
                        if (seconds > 0f) duration = seconds
                    }

                    override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                        val why = when {
                            error.name.contains("EMBED") -> "can only be played on YouTube"
                            error.name.contains("NOT_FOUND") -> "was removed or is private"
                            else -> "couldn't be played"
                        }
                        app.youtubeQueue.markBlocked(currentId)
                        errorsInRow++
                        buffering = false
                        if (errorsInRow >= 3) {
                            stopped = "Several songs in a row wouldn't play here. You can still open them in YouTube Music."
                            playing = false
                        } else {
                            app.player.toast("\"$currentTitle\" $why, so Encore skipped it.")
                            if (!app.youtubeQueue.next()) playing = false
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
        }
    }

    // Don't let the screen time out mid-song: YouTube's player stops when the screen goes off.
    LaunchedEffect(playing) { view.keepScreenOn = playing }

    LaunchedEffect(player, q.index, video.id) {
        val p = player ?: return@LaunchedEffect
        position = 0f
        duration = video.durationMs / 1000f
        buffering = true
        p.loadVideo(video.id, app.youtubeQueue.resumePosition(video.id))
    }

    val palette = rememberArtworkPalette(video.thumbnail, settings.artworkColors)
        ?: listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary)
    val accent = palette.first()

    Box(Modifier.fillMaxSize()) {
        Aurora(palette, Modifier.fillMaxSize(), intensity = if (dark) 0.45f else 0.35f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.Rounded.KeyboardArrowDown, "Close player", Modifier.size(30.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING FROM YOUTUBE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(q.title ?: "YouTube Music", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = {
                    player?.pause()
                    try {
                        context.startActivity(app.youtube.openIntent(video.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: ActivityNotFoundException) {
                        app.player.toast("No app can open this")
                    }
                }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in YouTube Music") }
            }

            // YouTube's player. Nothing may cover it, so it sits on its own.
            AndroidView(
                factory = { view },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).aspectRatio(16f / 9f),
            )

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
                    fraction = if (duration > 0f) position / duration else 0f,
                    playing = playing,
                    onSeek = { f -> player?.seekTo(f * duration) },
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
                        if (position > 3f || !q.hasPrevious) player?.seekTo(0f) else app.youtubeQueue.previous()
                    },
                    modifier = Modifier.size(56.dp),
                ) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(38.dp)) }
                BigPlayButton(
                    playing = playing,
                    buffering = buffering && !playing,
                    onClick = { player?.let { if (playing) it.pause() else it.play() } },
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

            stopped?.let {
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
                    YtLyrics(video.asLookupTrack(), (position * 1000).toLong()) { ms -> player?.seekTo(ms / 1000f) }
                }
            }

            if (screenOff) {
                ScreenOffPlayDialog(
                    videos = q.videos.drop(q.index).filter { it.id !in q.blocked },
                    title = q.title,
                    onDismiss = { screenOff = false },
                    onPlaying = {
                        player?.pause()
                        ui.back()
                        ui.openPlayer()
                    },
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "YouTube's player only plays while it's on screen.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { screenOff = true }) {
                    Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Screen-off play")
                }
            }
        }
    }
}

@Composable
private fun YtUpNext(q: YtQueue) {
    val app = LocalActions.current.app
    val listState = rememberLazyListState()
    LaunchedEffect(q.index) { listState.animateScrollToItem((q.index - 1).coerceAtLeast(0)) }
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 12.dp), modifier = Modifier.fillMaxSize()) {
        itemsIndexed(q.videos, key = { i, v -> "$i:${v.id}" }) { i, v ->
            val current = i == q.index
            val blocked = v.id in q.blocked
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
                    if (current) PlayingBars(color = androidx.compose.ui.graphics.Color.White)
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
