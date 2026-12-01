package com.encore.music.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.encore.music.playback.PlayerConnection
import com.encore.music.playback.PlayerState
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.iconFor
import com.encore.music.ui.components.marquee
import com.encore.music.ui.components.rememberArtworkColor
import kotlinx.coroutines.delay

data class Progress(val position: Long, val duration: Long, val buffered: Long) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

@Composable
fun rememberProgress(player: PlayerConnection, playing: Boolean, key: Any?): State<Progress> =
    produceState(Progress(player.positionMs(), player.durationMs(), player.bufferedMs()), player, playing, key) {
        while (true) {
            value = Progress(player.positionMs(), player.durationMs(), player.bufferedMs())
            delay(if (playing) 200 else 1000)
        }
    }

@Composable
fun MiniPlayer(state: PlayerState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val track = state.track ?: return
    val artColor = rememberArtworkColor(track.artworkUrl, library.settings.artworkColors)
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val container = artColor?.let { lerp(base, it, 0.28f) } ?: base
    val progress by rememberProgress(app.player, state.isPlaying, track.id)
    var dragX by remember { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(dragX, label = "miniDrag")
    val liked = track.id in library.liked

    Surface(
        onClick = onOpen,
        color = container,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .fillMaxWidth()
            .height(64.dp)
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        when {
                            dragX < -120 -> app.player.next()
                            dragX > 120 -> app.player.previous()
                        }
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                ) { change, amount ->
                    change.consume()
                    dragX += amount
                }
            }
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total < -40) onOpen() },
                ) { change, amount ->
                    change.consume()
                    total += amount
                }
            },
    ) {
        Box {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp).height(62.dp)
                    .graphicsLayer {
                        translationX = offset * 0.6f
                        alpha = 1f - (kotlin.math.abs(offset) / 600f).coerceIn(0f, 0.6f)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(track.artworkUrl, Modifier.size(46.dp), RoundedCornerShape(6.dp), iconFor(track))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title, maxLines = 1, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.marquee(),
                    )
                    Text(
                        track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!track.isLive) {
                    IconButton(onClick = { app.library.toggleLike(track) }) {
                        Icon(
                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            if (liked) "Unlike" else "Like",
                            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                IconButton(onClick = { app.player.togglePlay() }) {
                    if (state.buffering && state.playWhenReady) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            if (state.playWhenReady && state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (state.isPlaying) "Pause" else "Play",
                            Modifier.size(30.dp),
                        )
                    }
                }
                IconButton(onClick = { app.player.next() }, enabled = state.hasNext) {
                    Icon(Icons.Rounded.SkipNext, "Next")
                }
            }
            if (!track.isLive) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp).height(2.dp),
                    color = artColor?.let { lerp(it, Color.White, 0.2f) } ?: MaterialTheme.colorScheme.primary,
                    trackColor = Color.Transparent,
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                )
            }
        }
    }
}
