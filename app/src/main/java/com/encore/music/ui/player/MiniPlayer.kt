package com.encore.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.encore.music.playback.PlayerConnection
import com.encore.music.playback.PlayerState
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.HeartButton
import com.encore.music.ui.components.PlayPauseIcon
import com.encore.music.ui.components.iconFor
import com.encore.music.ui.components.marquee
import com.encore.music.ui.components.pressScale
import com.encore.music.ui.components.rememberArtworkColor
import kotlinx.coroutines.delay
import kotlin.math.abs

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
    val tint by animateColorAsState(artColor?.let { lerp(base, it, 0.42f) } ?: base, tween(700), label = "miniTint")
    val accent by animateColorAsState(
        artColor?.let { lerp(it, Color.White, 0.25f) } ?: MaterialTheme.colorScheme.primary,
        tween(700),
        label = "miniAccent",
    )
    val progress by rememberProgress(app.player, state.isPlaying, track.id)
    val ring by animateFloatAsState(progress.fraction, tween(260, easing = LinearEasing), label = "miniRing")
    var dragX by remember { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(dragX, spring(dampingRatio = 0.6f), label = "miniDrag")
    val liked = track.id in library.liked
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .height(66.dp)
            .pressScale(interaction, 0.98f)
            .graphicsLayer {
                shape = RoundedCornerShape(22.dp)
                clip = true
                shadowElevation = 14f
            }
            .background(Brush.horizontalGradient(listOf(tint, base)))
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onOpen)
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
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 9.dp, end = 4.dp)
                .graphicsLayer {
                    translationX = offset * 0.6f
                    alpha = 1f - (abs(offset) / 600f).coerceIn(0f, 0.6f)
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SpinningDisc(track.artworkUrl, iconFor(track), state.isPlaying, Modifier.size(48.dp))
            Spacer(Modifier.width(12.dp))
            AnimatedContent(
                targetState = track,
                contentKey = { it.id },
                transitionSpec = {
                    (slideInVertically(tween(360)) { it } + fadeIn(tween(300)))
                        .togetherWith(slideOutVertically(tween(260)) { -it } + fadeOut(tween(200)))
                },
                label = "miniTitle",
                modifier = Modifier.weight(1f),
            ) { t ->
                Column {
                    Text(
                        t.title, maxLines = 1, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold, modifier = Modifier.marquee(),
                    )
                    Text(
                        t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!track.isLive) {
                HeartButton(liked, onToggle = { app.library.toggleLike(track) }, size = 22.dp)
            }
            RingPlayButton(
                fraction = ring,
                showRing = !track.isLive,
                playing = state.isPlaying,
                buffering = state.buffering && state.playWhenReady,
                accent = accent,
                onClick = { app.player.togglePlay() },
            )
            IconButton(onClick = { app.player.next() }, enabled = state.hasNext) {
                Icon(Icons.Rounded.SkipNext, "Next")
            }
        }
    }
}

/** Round artwork that turns like a record while music plays, and stops where it is when paused. */
@Composable
fun SpinningDisc(url: String?, icon: ImageVector, spinning: Boolean, modifier: Modifier = Modifier, periodMs: Int = 10_000) {
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        while (true) {
            rotation.animateTo(rotation.value + 360f, tween(periodMs, easing = LinearEasing))
            rotation.snapTo(rotation.value % 360f)
        }
    }
    val hole = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.graphicsLayer { rotationZ = rotation.value }, contentAlignment = Alignment.Center) {
        Artwork(url, Modifier.fillMaxSize(), CircleShape, icon)
        Box(Modifier.fillMaxSize(0.24f).clip(CircleShape).background(hole.copy(alpha = 0.9f)))
        Box(Modifier.fillMaxSize(0.08f).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)))
    }
}

/** Play/pause with the song's progress drawn as a ring around it. */
@Composable
private fun RingPlayButton(
    fraction: Float,
    showRing: Boolean,
    playing: Boolean,
    buffering: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    Box(
        Modifier
            .size(48.dp)
            .pressScale(interaction, 0.85f)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (showRing) {
            Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                val stroke = 3.dp.toPx()
                val inset = Offset(stroke / 2, stroke / 2)
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(trackColor, 0f, 360f, false, topLeft = inset, size = arcSize, style = Stroke(stroke))
                drawArc(accent, -90f, 360f * fraction, false, topLeft = inset, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        PlayPauseIcon(playing, buffering, MaterialTheme.colorScheme.onSurface, 26.dp)
    }
}
