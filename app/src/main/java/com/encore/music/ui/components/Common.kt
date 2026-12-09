package com.encore.music.ui.components

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import com.encore.music.ui.theme.BrandGradient
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalDownloadProgress
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.LocalNowPlayingId
import com.encore.music.ui.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    icon: ImageVector = Icons.Rounded.MusicNote,
    contentDescription: String? = null,
) {
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainer),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxSize(0.45f),
        )
        if (url != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

fun iconFor(track: Track): ImageVector = when (track.source) {
    Source.RADIO -> Icons.Rounded.Radio
    Source.PODCAST -> if (track.artistId?.startsWith("book:") == true) Icons.Rounded.AutoStories else Icons.Rounded.Podcasts
    else -> Icons.Rounded.MusicNote
}

private val artColorCache = HashMap<String, Color>()

/** A vivid colour pulled from the artwork, for tinting the player like the big streaming apps do. */
@Composable
fun rememberArtworkColor(url: String?, enabled: Boolean = true): Color? {
    val context = LocalContext.current
    var color by remember(url) { mutableStateOf(url?.let { synchronized(artColorCache) { artColorCache[it] } }) }
    LaunchedEffect(url, enabled) {
        if (!enabled || url == null || color != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(url).allowHardware(false).size(128).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        val rgb = withContext(Dispatchers.Default) {
            val p = Palette.from(bitmap).generate()
            (p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch)?.rgb
        } ?: return@LaunchedEffect
        val c = Color(rgb)
        synchronized(artColorCache) { artColorCache[url] = c }
        color = c
    }
    return if (enabled) color else null
}

/** Three bouncing bars shown beside the song that is playing. */
@Composable
fun PlayingBars(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, animate: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "bars")
    val heights = listOf(0, 180, 360).map { delay ->
        if (animate) transition.animateFloat(
            initialValue = 0.25f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420, delayMillis = delay), RepeatMode.Reverse),
            label = "bar",
        ).value else 0.5f
    }
    Row(modifier.size(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        heights.forEach { h ->
            Box(Modifier.weight(1f).fillMaxHeight(h).clip(RoundedCornerShape(1.dp)).background(color))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    subtitle: String? = null,
    showArt: Boolean = true,
    menuContext: com.encore.music.ui.MenuContext? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val actions = LocalActions.current
    val library = LocalLibrary.current
    val nowPlaying = LocalNowPlayingId.current
    val progress = LocalDownloadProgress.current[track.id]
    val isCurrent = nowPlaying == track.id
    val liked = track.id in library.liked
    val downloaded = track.id in library.downloads
    val highlight by animateColorAsState(
        if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
        tween(400),
        label = "rowHighlight",
    )
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(highlight)
            .combinedClickable(onClick = onClick, onLongClick = { actions.showTrackMenu(track, menuContext) })
            .padding(start = 10.dp, end = 0.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                if (isCurrent) PlayingBars() else Text(
                    "$index", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        if (showArt) {
            Box {
                Artwork(track.artworkUrl, Modifier.size(52.dp), RoundedCornerShape(10.dp), iconFor(track))
                if (isCurrent && index == null) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) { PlayingBars(color = Color.White) }
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (liked) {
                    Icon(Icons.Rounded.Favorite, "Liked", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                }
                if (downloaded) {
                    Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(4.dp))
                } else if (progress != null) {
                    CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    subtitle ?: buildString {
                        append(track.artist)
                        if (track.durationMs > 0) append(" • ").append(formatDuration(track.durationMs))
                    },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
        IconButton(onClick = { actions.showTrackMenu(track, menuContext) }) {
            Icon(Icons.Rounded.MoreVert, "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box(
            Modifier.padding(end = 10.dp, bottom = 4.dp).width(4.dp).height(if (subtitle != null) 36.dp else 22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(BrandGradient.take(2))),
        )
        Column(Modifier.weight(1f)) {
            if (subtitle != null) {
                Text(subtitle.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackCard(track: Track, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 148.dp) {
    val actions = LocalActions.current
    val isCurrent = LocalNowPlayingId.current == track.id
    Column(
        modifier
            .width(size)
            .bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(16.dp), onLongClick = { actions.showTrackMenu(track, null) }, onClick = onClick)
            .padding(4.dp),
    ) {
        Box {
            Artwork(track.artworkUrl, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(14.dp), iconFor(track))
            if (isCurrent) {
                Box(
                    Modifier.padding(8.dp).align(Alignment.BottomEnd).size(28.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { PlayingBars(Modifier.size(12.dp), MaterialTheme.colorScheme.onPrimary) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun CoverCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 148.dp,
    circle: Boolean = false,
    icon: ImageVector = Icons.AutoMirrored.Rounded.QueueMusic,
) {
    val shape = if (circle) CircleShape else RoundedCornerShape(14.dp)
    Column(
        modifier.width(size).bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(16.dp), onClick = onClick).padding(4.dp),
        horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(artworkUrl, Modifier.fillMaxWidth().aspectRatio(1f), shape, if (circle) Icons.Rounded.Person else icon)
        Spacer(Modifier.height(6.dp))
        Text(
            title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, textAlign = if (circle) TextAlign.Center else TextAlign.Start,
        )
        Text(
            subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = if (circle) TextAlign.Center else TextAlign.Start,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

/** 2x2 artwork collage for playlists. */
@Composable
fun Collage(urls: List<String?>, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp), icon: ImageVector = Icons.AutoMirrored.Rounded.QueueMusic) {
    val distinct = urls.filterNotNull().distinct()
    if (distinct.size < 4) {
        Artwork(distinct.firstOrNull(), modifier, shape, icon)
        return
    }
    Column(modifier.clip(shape)) {
        Row(Modifier.weight(1f)) {
            Artwork(distinct[0], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            Artwork(distinct[1], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
        }
        Row(Modifier.weight(1f)) {
            Artwork(distinct[2], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
            Artwork(distinct[3], Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp))
        }
    }
}

@Composable
fun PlayShuffleButtons(onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onPlay,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.weight(1f).height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(BrandGradient.take(2)))
                .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
        ) {
            Icon(Icons.Rounded.PlayArrow, null)
            Spacer(Modifier.width(6.dp))
            Text("Play", fontWeight = FontWeight.Bold)
        }
        FilledTonalButton(onClick = onShuffle, enabled = enabled, modifier = Modifier.weight(1f).height(48.dp)) {
            Icon(Icons.Rounded.Shuffle, null)
            Spacer(Modifier.width(6.dp))
            Text("Shuffle")
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    SkeletonRows(6, modifier)
}

@Composable
fun MessageState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp).appear(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val float = rememberInfiniteTransition(label = "float").animateFloat(
            initialValue = -4f, targetValue = 4f,
            animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
            label = "floatY",
        )
        Box(
            Modifier
                .size(88.dp)
                .graphicsLayer { translationY = float.value * density }
                .clip(CircleShape)
                .background(Brush.linearGradient(BrandGradient.map { it.copy(alpha = 0.22f) })),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) =
    MessageState(Icons.Rounded.CloudOff, "Couldn't load this", modifier, message, "Retry", onRetry)

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.marquee(): Modifier = this.basicMarquee(iterations = Int.MAX_VALUE)

val ListBottomPadding = PaddingValues(bottom = 24.dp)
