package com.encore.music.ui.components

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Material's "emphasized" curve: quick start, long gentle landing. */
val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

// ---- Press feedback ----

/** Shrinks slightly while pressed and springs back, so taps feel physical. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.94f): Modifier {
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (isPressed) pressed else 1f,
        spring(dampingRatio = 0.45f, stiffness = 700f),
        label = "press",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * A click (and optional long-press) with a bouncy press effect and the normal ripple.
 * Pass [shape] to clip the ripple and anything drawn after this modifier (like a background).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.bouncyClick(
    pressed: Float = 0.95f,
    enabled: Boolean = true,
    shape: Shape? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return this
        .pressScale(interaction, pressed)
        .then(if (shape != null) Modifier.clip(shape) else Modifier)
        .combinedClickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

// ---- Entrance animation ----

/**
 * Fades and lifts content in the first time it appears. [index] staggers items in a list.
 * Remembered across scrolling, so items don't replay the animation.
 */
@Composable
fun Modifier.appear(index: Int = 0, distance: Dp = 28.dp): Modifier {
    var shown by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (shown) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!shown) {
            shown = true
            delay(index.coerceIn(0, 10) * 55L)
            progress.animateTo(1f, tween(520, easing = Emphasized))
        }
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * distance.toPx()
    }
}

// ---- Loading shimmer ----

/** A soft light sweeping across placeholder shapes while content loads. */
@Composable
fun Modifier.shimmer(shape: RoundedCornerShape = RoundedCornerShape(8.dp)): Modifier {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val sweep = transition.animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "sweep",
    )
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    return this.clip(shape).drawWithCache {
        onDrawBehind {
            val w = size.width
            val x = w * sweep.value
            drawRect(
                Brush.linearGradient(
                    listOf(base, highlight, base),
                    start = Offset(x - w * 0.6f, 0f),
                    end = Offset(x, size.height),
                ),
            )
        }
    }
}

/** Placeholder rows shown while a list loads. */
@Composable
fun SkeletonRows(count: Int = 6, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        repeat(count) { i ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).appear(i, 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(52.dp).shimmer(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) 0.7f else 0.55f).height(14.dp).shimmer(RoundedCornerShape(7.dp)))
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) 0.4f else 0.5f).height(11.dp).shimmer(RoundedCornerShape(6.dp)))
                }
            }
        }
    }
}

// ---- Artwork colours ----

private val paletteCache = HashMap<String, List<Color>>()

/** Three colours pulled from the artwork (vivid, dark and muted), for animated backgrounds. */
@Composable
fun rememberArtworkPalette(url: String?, enabled: Boolean = true): List<Color>? {
    val context = LocalContext.current
    var colors by remember(url) { mutableStateOf(url?.let { synchronized(paletteCache) { paletteCache[it] } }) }
    LaunchedEffect(url, enabled) {
        if (!enabled || url == null || colors != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).allowHardware(false).size(128).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        val found = withContext(Dispatchers.Default) {
            val p = Palette.from(bitmap).generate()
            val swatches = listOfNotNull(
                p.vibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.lightVibrantSwatch,
                p.darkMutedSwatch, p.dominantSwatch,
            ).map { Color(it.rgb) }.distinct()
            if (swatches.isEmpty()) null else List(3) { swatches[it % swatches.size] }
        } ?: return@LaunchedEffect
        synchronized(paletteCache) { paletteCache[url] = found }
        colors = found
    }
    return if (enabled) colors else null
}

// ---- Aurora background ----

/**
 * Slowly drifting blobs of colour, like light through stained glass. Colour changes cross-fade.
 * [colors] should hold three colours.
 */
@Composable
fun Aurora(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    base: Color = MaterialTheme.colorScheme.background,
    intensity: Float = 0.55f,
    periodMs: Int = 22_000,
) {
    val c0 by animateColorAsState(colors.getOrElse(0) { base }, tween(900), label = "aurora0")
    val c1 by animateColorAsState(colors.getOrElse(1) { colors.getOrElse(0) { base } }, tween(900), label = "aurora1")
    val c2 by animateColorAsState(colors.getOrElse(2) { colors.getOrElse(0) { base } }, tween(900), label = "aurora2")
    val baseColor by animateColorAsState(base, tween(600), label = "auroraBase")
    val transition = rememberInfiniteTransition(label = "aurora")
    val phase = transition.animateFloat(
        initialValue = 0f, targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing)),
        label = "phase",
    )
    Canvas(modifier) {
        val p = phase.value
        val w = size.width
        val h = size.height
        val r = max(w, h) * 0.62f
        drawRect(baseColor)
        val blobs = listOf(
            c0 to Offset(w * (0.18f + 0.14f * cos(p)), h * (0.12f + 0.08f * sin(2 * p))),
            c1 to Offset(w * (0.86f + 0.12f * sin(p + 1f)), h * (0.28f + 0.10f * cos(p))),
            c2 to Offset(w * (0.48f + 0.22f * cos(p + 2.2f)), h * (0.62f + 0.09f * sin(p + 0.7f))),
        )
        blobs.forEach { (color, center) ->
            drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = intensity), color.copy(alpha = 0f)), center, r),
                radius = r,
                center = center,
            )
        }
    }
}

// ---- Seek bar ----

/**
 * A progress line that ripples like a sound wave while music plays and flattens when paused.
 * Tap or drag to seek; [onScrub] reports the drag position so the time label can follow it.
 */
@Composable
fun WavySeekBar(
    fraction: Float,
    playing: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onScrub: (Float?) -> Unit = {},
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val amplitude by animateFloatAsState(if (playing && drag == null) 1f else 0f, tween(600), label = "amp")
    val thumb by animateFloatAsState(if (drag != null) 1.7f else 1f, spring(dampingRatio = 0.5f), label = "thumb")
    val transition = rememberInfiniteTransition(label = "wave")
    val phase = transition.animateFloat(
        initialValue = 0f, targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "wavePhase",
    )
    val shownFraction = (drag ?: fraction).coerceIn(0f, 1f)
    val input = if (!enabled) Modifier else Modifier
        .pointerInput(Unit) {
            detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = {
                    drag = (it.x / size.width).coerceIn(0f, 1f)
                    scrub(drag)
                },
                onDragEnd = {
                    drag?.let(seek)
                    drag = null
                    scrub(null)
                },
                onDragCancel = {
                    drag = null
                    scrub(null)
                },
            ) { change, _ ->
                change.consume()
                drag = (change.position.x / size.width).coerceIn(0f, 1f)
                scrub(drag)
            }
        }
    Canvas(modifier.fillMaxWidth().height(34.dp).then(input)) {
        val pad = 8.dp.toPx()
        val width = size.width - pad * 2
        val cy = size.height / 2
        val x = pad + width * shownFraction
        val stroke = 4.dp.toPx()
        val amp = 3.2.dp.toPx() * amplitude
        val waveLength = 26.dp.toPx()
        drawLine(color.copy(alpha = 0.22f), Offset(min(x + 6.dp.toPx(), pad + width), cy), Offset(pad + width, cy), stroke, StrokeCap.Round)
        if (x > pad) {
            val path = Path()
            val k = (2 * PI / waveLength).toFloat()
            path.moveTo(pad, cy + amp * sin(pad * k - phase.value))
            var px = pad
            while (px < x) {
                px = min(px + 3f, x)
                path.lineTo(px, cy + amp * sin(px * k - phase.value))
            }
            drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        drawCircle(color, 6.dp.toPx() * thumb, Offset(x, cy))
    }
}

// ---- Buttons ----

/** Play/pause icon that spins and pops between states. */
@Composable
fun PlayPauseIcon(playing: Boolean, buffering: Boolean, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = if (buffering) 2 else if (playing) 1 else 0,
        transitionSpec = {
            (scaleIn(spring(dampingRatio = 0.5f, stiffness = 500f), initialScale = 0.4f) + fadeIn(tween(120)))
                .togetherWith(scaleOut(tween(120), targetScale = 0.4f) + fadeOut(tween(100)))
        },
        contentAlignment = Alignment.Center,
        modifier = modifier,
        label = "playPause",
    ) { s ->
        when (s) {
            2 -> CircularProgressIndicator(Modifier.size(size * 0.8f), color = tint, strokeWidth = 3.dp)
            1 -> Icon(Icons.Rounded.Pause, "Pause", Modifier.size(size), tint = tint)
            else -> Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(size), tint = tint)
        }
    }
}

/** A round play button with a bouncy press and an animated icon. */
@Composable
fun BigPlayButton(
    playing: Boolean,
    buffering: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.onSurface,
    content: Color = MaterialTheme.colorScheme.surface,
    size: Dp = 76.dp,
) {
    val bg by animateColorAsState(container, tween(500), label = "playBg")
    // Round while paused, a softer squircle while playing.
    val corner by animateFloatAsState(if (playing) 32f else 50f, spring(dampingRatio = 0.6f), label = "playShape")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(size)
            .pressScale(interaction, 0.88f)
            .clip(RoundedCornerShape(corner.toInt()))
            .background(bg)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PlayPauseIcon(playing, buffering, content, size * 0.52f)
    }
}

/** Heart that pops when you like a song. */
@Composable
fun HeartButton(liked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, size: Dp = 26.dp, idleTint: Color = MaterialTheme.colorScheme.onSurface) {
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(liked) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        if (liked) {
            scale.animateTo(1f, keyframes {
                durationMillis = 420
                0.6f at 0
                1.35f at 160
                0.92f at 280
                1f at 420
            })
        } else {
            scale.animateTo(0.8f, tween(90))
            scale.animateTo(1f, spring(dampingRatio = 0.5f))
        }
    }
    val tint by animateColorAsState(if (liked) MaterialTheme.colorScheme.primary else idleTint, tween(250), label = "heart")
    val haptic = LocalHapticFeedback.current
    IconButton(onClick = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onToggle()
    }, modifier = modifier) {
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Unlike" else "Like",
            tint = tint,
            modifier = Modifier.size(size).graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        )
    }
}

/** Blends a colour toward black or white so text on top of it stays readable. */
fun Color.toned(dark: Boolean, amount: Float): Color = lerp(this, if (dark) Color.Black else Color.White, amount)
