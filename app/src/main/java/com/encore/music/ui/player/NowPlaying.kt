package com.encore.music.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.encore.music.data.Source
import com.encore.music.playback.PlayerState
import com.encore.music.playback.SleepTimer
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalDownloadProgress
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.iconFor
import com.encore.music.ui.components.marquee
import com.encore.music.ui.components.rememberArtworkColor
import com.encore.music.ui.formatDuration
import com.encore.music.ui.theme.isDark
import kotlin.math.abs

@Composable
fun NowPlayingScreen(state: PlayerState, onCollapse: () -> Unit) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val track = state.track
    if (track == null) {
        LaunchedEffect(Unit) { onCollapse() }
        return
    }
    val settings = library.settings
    val dark = isDark(settings, androidx.compose.foundation.isSystemInDarkTheme())
    val artColor = rememberArtworkColor(track.artworkUrl, settings.artworkColors)
    val background = MaterialTheme.colorScheme.background
    val top = artColor?.let { lerp(it, if (dark) Color.Black else Color.White, if (dark) 0.35f else 0.55f) }
        ?: MaterialTheme.colorScheme.surfaceContainerHighest
    val liked = track.id in library.liked
    val downloaded = track.id in library.downloads
    val downloading = LocalDownloadProgress.current[track.id]
    val timer by SleepTimer.state.collectAsStateWithLifecycle()

    var panel by rememberSaveable { mutableStateOf<Int?>(null) }
    var showSleep by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(background)
            .background(Brush.verticalGradient(0f to top, 0.75f to background))
            // Swallow touches so nothing underneath receives them.
            .pointerInput(Unit) { }
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, "Close player", Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (track.isLive) "LISTENING LIVE" else "PLAYING FROM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        state.queueTitle ?: when (track.source) {
                            Source.LOCAL -> "Your device"
                            Source.RADIO -> "Radio"
                            Source.AUDIUS -> "Encore"
                        },
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { ui.showTrackMenu(track, null) }) { Icon(Icons.Rounded.MoreVert, "More options") }
            }

            // Artwork: swipe left/right to change song.
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                val side = min(maxWidth, maxHeight)
                var dragX by remember(track.id) { mutableFloatStateOf(0f) }
                val offset by animateFloatAsState(dragX, label = "artDrag")
                val scale by animateFloatAsState(if (state.isPlaying || track.isLive) 1f else 0.9f, label = "artScale")
                Box(
                    Modifier
                        .size(side)
                        .graphicsLayer {
                            translationX = offset
                            rotationZ = offset / 60f
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - (abs(offset) / 900f).coerceIn(0f, 0.5f)
                        }
                        .shadow(24.dp, RoundedCornerShape(16.dp))
                        .pointerInput(track.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        dragX < -160 -> app.player.next()
                                        dragX > 160 -> app.player.previous()
                                    }
                                    dragX = 0f
                                },
                                onDragCancel = { dragX = 0f },
                            ) { change, amount ->
                                change.consume()
                                dragX += amount
                            }
                        },
                ) {
                    Artwork(track.hiResArtwork, Modifier.fillMaxSize(), RoundedCornerShape(16.dp), iconFor(track))
                    if (track.isLive) {
                        Surface(
                            color = MaterialTheme.colorScheme.error, shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                        ) {
                            Text("● LIVE", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                        modifier = Modifier.marquee(),
                    )
                    Text(
                        track.artist, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable(enabled = !track.isLive) { ui.openArtist(track) },
                    )
                }
                if (!track.isLive) {
                    IconButton(onClick = { app.library.toggleLike(track) }) {
                        Icon(
                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            if (liked) "Unlike" else "Like",
                            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (track.isLive) {
                Text(
                    "Live stream • ${state.queueTitle ?: "Radio"}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp), textAlign = TextAlign.Center,
                )
            } else {
                SeekBar(state)
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { app.player.toggleShuffle() }) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = { app.player.previous() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(40.dp))
                }
                Surface(
                    onClick = { app.player.togglePlay() },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.buffering && state.playWhenReady) {
                            CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.surface, strokeWidth = 3.dp)
                        } else {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (state.isPlaying) "Pause" else "Play",
                                Modifier.size(40.dp), tint = MaterialTheme.colorScheme.surface,
                            )
                        }
                    }
                }
                IconButton(onClick = { app.player.next() }, enabled = state.hasNext, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(40.dp))
                }
                IconButton(onClick = { app.player.cycleRepeat() }) {
                    Icon(
                        if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Repeat",
                        tint = if (state.repeat != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                val timerOn = timer != SleepTimer.State.Off
                IconButton(onClick = { showSleep = true }) {
                    Icon(Icons.Rounded.Bedtime, "Sleep timer", tint = if (timerOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { showSpeed = true }) {
                    Icon(Icons.Rounded.Speed, null, Modifier.size(20.dp), tint = if (settings.speed != 1f || settings.pitch != 1f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text("${"%.2f".format(settings.speed).trimEnd('0').trimEnd('.')}x", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { ui.openEqualizer() }) {
                    Icon(Icons.Rounded.GraphicEq, "Equalizer", tint = if (settings.eqEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (app.downloads.canDownload(track)) {
                    IconButton(onClick = { if (downloaded) app.downloads.remove(track.id) else app.downloads.download(track) }) {
                        when {
                            downloaded -> Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = MaterialTheme.colorScheme.primary)
                            downloading != null -> CircularProgressIndicator(progress = { downloading }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            else -> Icon(Icons.Rounded.Download, "Download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (!track.isLive) {
                    IconButton(onClick = { ui.showAddToPlaylist(listOf(track)) }) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                PANEL_TABS.forEachIndexed { i, label ->
                    if (i == 1 && track.isLive) return@forEachIndexed
                    TextButton(onClick = { panel = i }) {
                        Text(label.uppercase(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = panel != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            PlayerPanel(state, initialTab = panel ?: 0, onClose = { panel = null })
        }
    }

    if (showSleep) SleepTimerDialog(onDismiss = { showSleep = false })
    if (showSpeed) SpeedDialog(settings.speed, settings.pitch, onDismiss = { showSpeed = false })
    androidx.activity.compose.BackHandler(enabled = panel != null) { panel = null }
}

val PANEL_TABS = listOf("Up next", "Lyrics", "Related")

@Composable
private fun SeekBar(state: PlayerState) {
    val app = LocalActions.current.app
    val progress by rememberProgress(app.player, state.isPlaying, state.track?.id)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = progress.duration
    val value = dragging ?: progress.fraction
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = value,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { app.player.seekTo((it * duration).toLong()) }
                dragging = null
            },
            enabled = duration > 0,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = MaterialTheme.colorScheme.onSurface,
                inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
            ),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                formatDuration(if (dragging != null) (value * duration).toLong() else progress.position),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "-" + formatDuration((duration - (value * duration).toLong()).coerceAtLeast(0)),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
