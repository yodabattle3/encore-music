package com.encore.music.ui.player

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.encore.music.playback.PlayerState
import com.encore.music.playback.SleepTimer
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalDownloadProgress
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.Aurora
import com.encore.music.ui.components.BigPlayButton
import com.encore.music.ui.components.Emphasized
import com.encore.music.ui.components.HeartButton
import com.encore.music.ui.components.WavySeekBar
import com.encore.music.ui.components.bouncyClick
import com.encore.music.ui.components.iconFor
import com.encore.music.ui.components.marquee
import com.encore.music.ui.components.rememberArtworkPalette
import com.encore.music.ui.components.toned
import com.encore.music.ui.formatDuration
import com.encore.music.ui.theme.isDark
import kotlin.math.abs

private data class ArtKey(val track: Track, val index: Int)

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
    val palette = rememberArtworkPalette(track.artworkUrl, settings.artworkColors)
        ?: listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary)
    val accent by animateColorAsState(palette.first().let { if (dark) it.toned(false, 0.2f) else it.toned(true, 0.15f) }, tween(700), label = "accent")
    val glow by animateColorAsState(palette.first(), tween(700), label = "glow")
    val background = MaterialTheme.colorScheme.background
    val liked = track.id in library.liked
    val downloaded = track.id in library.downloads
    val downloading = LocalDownloadProgress.current[track.id]
    val timer by SleepTimer.state.collectAsStateWithLifecycle()

    var panel by rememberSaveable { mutableStateOf<Int?>(null) }
    var showSleep by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    // Swipe the player down to close it.
    val scope = rememberCoroutineScope()
    val pull = remember { androidx.compose.animation.core.Animatable(0f) }
    val collapse by rememberUpdatedState(onCollapse)

    Box(
        Modifier
            .fillMaxSize()
            .background(background)
            // Swallow touches so nothing underneath receives them.
            .pointerInput(Unit) { },
    ) {
        // Living background: drifting colours from the artwork, plus a soft blurred copy of it.
        Aurora(palette, Modifier.fillMaxSize(), intensity = if (dark) 0.6f else 0.45f)
        if (Build.VERSION.SDK_INT >= 31 && track.artworkUrl != null) {
            AnimatedContent(
                targetState = track.artworkUrl,
                transitionSpec = { fadeIn(tween(800)).togetherWith(fadeOut(tween(800))) },
                label = "backdrop",
            ) { url ->
                Artwork(
                    url,
                    Modifier.fillMaxSize().graphicsLayer { alpha = if (dark) 0.35f else 0.25f }.blur(80.dp),
                    RoundedCornerShape(0.dp),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to background.copy(alpha = 0.05f), 0.55f to background.copy(alpha = 0.35f), 1f to background.copy(alpha = 0.9f)),
            ),
        )

        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = pull.value
                    alpha = 1f - (pull.value / 1400f).coerceIn(0f, 0.4f)
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (pull.value > 220f) collapse() else scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.7f)) }
                        },
                        onDragCancel = { scope.launch { pull.animateTo(0f) } },
                    ) { change, amount ->
                        change.consume()
                        scope.launch { pull.snapTo((pull.value + amount).coerceAtLeast(0f)) }
                    }
                }
                .statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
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
                            Source.PODCAST -> track.album ?: "Podcast"
                        },
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { ui.showTrackMenu(track, null) }) { Icon(Icons.Rounded.MoreVert, "More options") }
            }

            // Artwork: slides in the direction you skipped, breathes while playing, swipe to change song.
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                val side = min(maxWidth, maxHeight)
                AnimatedContent(
                    targetState = ArtKey(track, state.index),
                    contentKey = { it.track.id },
                    transitionSpec = {
                        val dir = if (targetState.index >= initialState.index) 1 else -1
                        (
                            slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 320f)) { it * dir } +
                                fadeIn(tween(260)) +
                                scaleIn(tween(460, easing = Emphasized), initialScale = 0.82f)
                            ).togetherWith(
                            slideOutHorizontally(tween(340, easing = Emphasized)) { -it * dir } +
                                fadeOut(tween(220)) +
                                scaleOut(tween(340), targetScale = 0.82f),
                        )
                    },
                    contentAlignment = Alignment.Center,
                    label = "art",
                ) { key ->
                    ArtworkCard(key.track, state.isPlaying, side, glow)
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = track,
                    contentKey = { it.id },
                    transitionSpec = {
                        (slideInVertically(tween(420, easing = Emphasized)) { it / 2 } + fadeIn(tween(360)))
                            .togetherWith(slideOutVertically(tween(260)) { -it / 2 } + fadeOut(tween(200)))
                    },
                    label = "titles",
                    modifier = Modifier.weight(1f),
                ) { t ->
                    Column {
                        Text(t.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.marquee())
                        Text(
                            t.artist, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable(enabled = !t.isLive) { ui.openArtist(t) },
                        )
                    }
                }
                if (!track.isLive && !track.isSpoken) HeartButton(liked, onToggle = { app.library.toggleLike(track) }, size = 30.dp)
            }

            Spacer(Modifier.height(8.dp))
            if (track.isLive) {
                LiveBadge(state.queueTitle ?: "Radio")
            } else {
                SeekBar(state, accent)
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (track.isSpoken) {
                    NudgeButton(Icons.Rounded.Replay10, "Back 10 seconds", enabled = true, direction = -1) { app.player.seekBy(-10_000) }
                } else {
                    ToggleIcon(Icons.Rounded.Shuffle, "Shuffle", state.shuffle, accent) { app.player.toggleShuffle() }
                }
                NudgeButton(Icons.Rounded.SkipPrevious, "Previous", enabled = true, direction = -1) { app.player.previous() }
                BigPlayButton(
                    playing = state.isPlaying,
                    buffering = state.buffering && state.playWhenReady,
                    onClick = { app.player.togglePlay() },
                    modifier = Modifier.shadow(20.dp, CircleShape, clip = false, ambientColor = glow, spotColor = glow),
                )
                NudgeButton(Icons.Rounded.SkipNext, "Next", enabled = state.hasNext, direction = 1) { app.player.next() }
                if (track.isSpoken) {
                    NudgeButton(Icons.Rounded.Forward30, "Forward 30 seconds", enabled = true, direction = 1) { app.player.seekBy(30_000) }
                } else {
                    ToggleIcon(
                        if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Repeat", state.repeat != Player.REPEAT_MODE_OFF, accent,
                    ) { app.player.cycleRepeat() }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                val timerOn = timer != SleepTimer.State.Off
                IconButton(onClick = { showSleep = true }) {
                    Icon(Icons.Rounded.Bedtime, "Sleep timer", tint = if (timerOn) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (track.isSpoken) {
                    // Podcasts and audiobooks have their own speed: each tap steps to the next one.
                    val speeds = listOf(0.8f, 1f, 1.2f, 1.5f, 1.75f, 2f)
                    TextButton(onClick = {
                        val next = speeds.firstOrNull { it > settings.spokenSpeed + 0.01f } ?: speeds.first()
                        app.player.setSpokenSpeed(next)
                    }) {
                        Icon(Icons.Rounded.Speed, null, Modifier.size(20.dp), tint = if (settings.spokenSpeed != 1f) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text("${"%.2f".format(settings.spokenSpeed).trimEnd('0').trimEnd('.')}x", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    TextButton(onClick = { showSpeed = true }) {
                        Icon(Icons.Rounded.Speed, null, Modifier.size(20.dp), tint = if (settings.speed != 1f || settings.pitch != 1f) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text("${"%.2f".format(settings.speed).trimEnd('0').trimEnd('.')}x", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { ui.openEqualizer() }) {
                    Icon(Icons.Rounded.GraphicEq, "Equalizer", tint = if (settings.eqEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (app.downloads.canDownload(track)) {
                    IconButton(onClick = { if (downloaded) app.downloads.remove(track.id) else app.downloads.download(track) }) {
                        when {
                            downloaded -> Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = accent)
                            downloading != null -> CircularProgressIndicator(progress = { downloading }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = accent)
                            else -> Icon(Icons.Rounded.Download, "Download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (!track.isLive && !track.isSpoken) {
                    IconButton(onClick = { ui.showAddToPlaylist(listOf(track)) }) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                PANEL_TABS.forEachIndexed { i, label ->
                    if (i == 1 && track.isLive) return@forEachIndexed
                    if (i > 0 && track.isSpoken) return@forEachIndexed
                    Box(
                        Modifier
                            .bouncyClick(shape = RoundedCornerShape(50)) { panel = i }
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f))
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        Text(label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = panel != null,
            enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 400f)) { it } + fadeIn(),
            exit = slideOutVertically(tween(280, easing = Emphasized)) { it } + fadeOut(tween(250)),
        ) {
            PlayerPanel(state, initialTab = panel ?: 0, onClose = { panel = null })
        }
    }

    if (showSleep) SleepTimerDialog(onDismiss = { showSleep = false })
    if (showSpeed) SpeedDialog(settings.speed, settings.pitch, onDismiss = { showSpeed = false })
    androidx.activity.compose.BackHandler(enabled = panel != null) { panel = null }
}

val PANEL_TABS = listOf("Up next", "Lyrics", "Related")

/** The big cover: glows in the artwork's colour and gently pulses while the song plays. */
@Composable
private fun ArtworkCard(track: Track, playing: Boolean, side: androidx.compose.ui.unit.Dp, glow: Color) {
    val app = LocalActions.current.app
    val haptic = LocalHapticFeedback.current
    var dragX by remember(track.id) { mutableFloatStateOf(0f) }
    var hearts by remember { mutableStateOf(0) }
    val burst = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(hearts) {
        if (hearts == 0) return@LaunchedEffect
        burst.snapTo(0f)
        burst.animateTo(1f, tween(650, easing = Emphasized))
    }
    val offset by animateFloatAsState(dragX, spring(dampingRatio = 0.6f, stiffness = 400f), label = "artDrag")
    val scale by animateFloatAsState(if (playing || track.isLive) 1f else 0.86f, spring(dampingRatio = 0.55f, stiffness = 260f), label = "artScale")
    val breathing = rememberInfiniteTransition(label = "breathe")
    val pulse = breathing.animateFloat(
        initialValue = 1f, targetValue = 1.025f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "pulse",
    )
    Box(
        Modifier
            .size(side)
            .graphicsLayer {
                val s = scale * (if (playing) pulse.value else 1f)
                translationX = offset
                rotationZ = offset / 50f
                scaleX = s
                scaleY = s
                alpha = 1f - (abs(offset) / 900f).coerceIn(0f, 0.5f)
            }
            .shadow(32.dp, RoundedCornerShape(24.dp), ambientColor = glow, spotColor = glow)
            .pointerInput(track.id) {
                // Double-tap the cover to like the song.
                detectTapGestures(onDoubleTap = {
                    if (track.isLive) return@detectTapGestures
                    if (!app.library.isLiked(track.id)) app.library.toggleLike(track)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    hearts++
                })
            }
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
        Artwork(track.hiResArtwork, Modifier.fillMaxSize(), RoundedCornerShape(24.dp), iconFor(track))
        if (hearts > 0 && burst.value < 1f) {
            Icon(
                Icons.Rounded.Favorite, null,
                tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(side / 3).graphicsLayer {
                    val p = burst.value
                    val s = if (p < 0.35f) p / 0.35f * 1.2f else 1.2f - (p - 0.35f) * 0.4f
                    scaleX = s
                    scaleY = s
                    alpha = if (p < 0.6f) 0.95f else (1f - p) / 0.4f * 0.95f
                },
            )
        }
    }
}

@Composable
private fun LiveBadge(title: String) {
    val pulse = rememberInfiniteTransition(label = "live").animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "liveDot",
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).graphicsLayer { alpha = pulse.value }.clip(CircleShape).background(MaterialTheme.colorScheme.error))
        Spacer(Modifier.width(8.dp))
        Text(
            "LIVE • $title", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shuffle / repeat: lights up in the artwork colour, with a dot underneath when on. */
@Composable
private fun ToggleIcon(icon: ImageVector, description: String, on: Boolean, accent: Color, onClick: () -> Unit) {
    val tint by animateColorAsState(if (on) accent else MaterialTheme.colorScheme.onSurface, tween(250), label = "toggleTint")
    val dot by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.5f), label = "toggleDot")
    Box(Modifier.size(48.dp).bouncyClick(pressed = 0.85f, shape = CircleShape, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = tint)
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).size(4.dp)
                .graphicsLayer { scaleX = dot; scaleY = dot }
                .clip(CircleShape).background(accent),
        )
    }
}

/** Skip buttons that give a little kick in the direction they skip. */
@Composable
private fun NudgeButton(icon: ImageVector, description: String, enabled: Boolean, direction: Int, onClick: () -> Unit) {
    var kicks by remember { mutableStateOf(0) }
    val kick = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(kicks) {
        if (kicks == 0) return@LaunchedEffect
        kick.snapTo(0f)
        kick.animateTo(1f, tween(110))
        kick.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 500f))
    }
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(60.dp).bouncyClick(pressed = 0.85f, enabled = enabled, shape = CircleShape) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            kicks++
            onClick()
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, description,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(42.dp).graphicsLayer { translationX = kick.value * direction * 10.dp.toPx() },
        )
    }
}

@Composable
private fun SeekBar(state: PlayerState, accent: Color) {
    val app = LocalActions.current.app
    val progress by rememberProgress(app.player, state.isPlaying, state.track?.id)
    var scrub by remember { mutableStateOf<Float?>(null) }
    val duration = progress.duration
    Column(Modifier.fillMaxWidth()) {
        WavySeekBar(
            fraction = progress.fraction,
            playing = state.isPlaying,
            onSeek = { app.player.seekTo((it * duration).toLong()) },
            onScrub = { scrub = it },
            enabled = duration > 0,
            color = accent,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            val shown = scrub?.let { (it * duration).toLong() } ?: progress.position
            Text(formatDuration(shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                "-" + formatDuration((duration - shown).coerceAtLeast(0)),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
