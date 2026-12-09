package com.encore.music.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.encore.music.data.PlayEvent
import com.encore.music.data.Recommender
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.Aurora
import com.encore.music.ui.components.Emphasized
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.appear
import com.encore.music.ui.components.bouncyClick
import com.encore.music.ui.formatTotal
import kotlinx.coroutines.launch
import java.util.Calendar

/** Wrapped season: November and December show this year, January shows last year. */
fun wrappedYear(): Int? {
    val cal = Calendar.getInstance()
    return when (cal.get(Calendar.MONTH)) {
        Calendar.NOVEMBER, Calendar.DECEMBER -> cal.get(Calendar.YEAR)
        Calendar.JANUARY -> cal.get(Calendar.YEAR) - 1
        else -> null
    }
}

private fun yearBounds(year: Int): LongRange {
    val start = Calendar.getInstance().apply { clear(); set(year, Calendar.JANUARY, 1) }.timeInMillis
    val end = Calendar.getInstance().apply { clear(); set(year + 1, Calendar.JANUARY, 1) }.timeInMillis
    return start until end
}

private fun isMusic(e: PlayEvent) = !e.trackId.startsWith("pod:") && !e.trackId.startsWith("radio:")

fun hasWrapped(history: List<PlayEvent>, year: Int): Boolean {
    val range = yearBounds(year)
    return history.count { it.at in range && isMusic(it) } >= 15
}

private class WrappedData(
    val year: Int,
    val totalMs: Long,
    val songs: List<Pair<PlayEvent, Int>>,
    val artists: List<Triple<String, Long, String?>>,
    val genre: String?,
    val genreShare: Int,
    val genreCount: Int,
    val first: PlayEvent?,
    val byHour: LongArray,
    val distinctArtists: Int,
    val distinctSongs: Int,
    val spokenMs: Long,
    val topShow: String?,
    /** Track ids of your most played songs, best first. */
    val topIds: List<String>,
)

private fun buildWrapped(history: List<PlayEvent>, year: Int): WrappedData? {
    val range = yearBounds(year)
    val all = history.filter { it.at in range }
    val music = all.filter(::isMusic)
    if (music.size < 15) return null
    val spoken = all.filter { it.trackId.startsWith("pod:") }
    val byTrack = music.groupBy { it.trackId }.map { (_, ev) -> ev.first() to ev.size }.sortedByDescending { it.second }
    val artists = music.filter { it.artist.isNotBlank() }.groupBy { it.artist }
        .map { (a, ev) -> Triple(a, ev.sumOf { it.listenedMs }, ev.firstNotNullOfOrNull { it.artworkUrl }) }
        .sortedByDescending { it.second }
    val genres = music.mapNotNull { Recommender.baseGenre(it.genre) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    val genreTotal = genres.sumOf { it.value }.coerceAtLeast(1)
    val cal = Calendar.getInstance()
    val byHour = LongArray(24)
    music.forEach { cal.timeInMillis = it.at; byHour[cal.get(Calendar.HOUR_OF_DAY)] += it.listenedMs }
    return WrappedData(
        year = year,
        totalMs = music.sumOf { it.listenedMs },
        songs = byTrack.take(5),
        artists = artists.take(5),
        genre = genres.firstOrNull()?.key,
        genreShare = ((genres.firstOrNull()?.value ?: 0) * 100 / genreTotal),
        genreCount = genres.size,
        first = music.minByOrNull { it.at },
        byHour = byHour,
        distinctArtists = artists.size,
        distinctSongs = byTrack.size,
        spokenMs = spoken.sumOf { it.listenedMs },
        topShow = spoken.groupBy { it.artist }.maxByOrNull { (_, ev) -> ev.sumOf { it.listenedMs } }?.key,
        topIds = byTrack.take(50).map { it.first.trackId },
    )
}

private enum class Slide { INTRO, MINUTES, FIRST, GENRE, ARTIST, ARTISTS, SONG, SONGS, PERSONA, SPOKEN, SUMMARY }

private fun slidesFor(d: WrappedData): List<Slide> = buildList {
    add(Slide.INTRO); add(Slide.MINUTES)
    if (d.first != null) add(Slide.FIRST)
    if (d.genre != null) add(Slide.GENRE)
    if (d.artists.isNotEmpty()) add(Slide.ARTIST)
    if (d.artists.size >= 3) add(Slide.ARTISTS)
    if (d.songs.isNotEmpty()) add(Slide.SONG)
    if (d.songs.size >= 3) add(Slide.SONGS)
    add(Slide.PERSONA)
    if (d.spokenMs > 10 * 60_000) add(Slide.SPOKEN)
    add(Slide.SUMMARY)
}

private val SLIDE_COLORS = mapOf(
    Slide.INTRO to listOf(Color(0xFF1DB954), Color(0xFF9B6BFF), Color(0xFFFF4F7B)),
    Slide.MINUTES to listOf(Color(0xFFFF9A5A), Color(0xFFFF4F7B), Color(0xFFFFC107)),
    Slide.FIRST to listOf(Color(0xFF00B4D8), Color(0xFF3A0CA3), Color(0xFF4CC9F0)),
    Slide.GENRE to listOf(Color(0xFFE91E63), Color(0xFF7C4DFF), Color(0xFFFF9A5A)),
    Slide.ARTIST to listOf(Color(0xFF9B6BFF), Color(0xFF00ACC1), Color(0xFFFF4F7B)),
    Slide.ARTISTS to listOf(Color(0xFF43A047), Color(0xFF00897B), Color(0xFFC0CA33)),
    Slide.SONG to listOf(Color(0xFFFF4F7B), Color(0xFFFFC107), Color(0xFF9B6BFF)),
    Slide.SONGS to listOf(Color(0xFF3949AB), Color(0xFFD81B60), Color(0xFF00ACC1)),
    Slide.PERSONA to listOf(Color(0xFF5E35B1), Color(0xFF1E88E5), Color(0xFF26C6DA)),
    Slide.SPOKEN to listOf(Color(0xFF00897B), Color(0xFF3949AB), Color(0xFF43A047)),
    Slide.SUMMARY to listOf(Color(0xFF1DB954), Color(0xFFFF4F7B), Color(0xFF9B6BFF)),
)

private const val SLIDE_MS = 6500
private val NIGHT = Color(0xFF0A0A12)

/** Your year in music as a full-screen story: tap to go on, hold to pause. */
@Composable
fun WrappedScreen() {
    val ui = LocalActions.current
    val library = LocalLibrary.current
    val year = remember { wrappedYear() ?: Calendar.getInstance().get(Calendar.YEAR) }
    val data = remember(library.history.size) { buildWrapped(library.history, year) }
    if (data == null) {
        Box(Modifier.fillMaxSize().background(NIGHT).systemBarsPadding()) {
            IconButton(onClick = { ui.back() }, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            MessageState(
                Icons.Rounded.Insights, "Your $year Wrapped isn't ready yet",
                body = "Listen to a few more songs this year, then come back.",
                modifier = Modifier.align(Alignment.Center),
            )
        }
        return
    }
    val slides = remember(data) { slidesFor(data) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val slide = slides[index.coerceIn(0, slides.lastIndex)]

    fun go(to: Int) {
        val target = to.coerceIn(0, slides.lastIndex)
        scope.launch {
            progress.snapTo(0f)
            index = target
        }
    }

    // Each slide runs for a few seconds, then moves on by itself (except the last).
    LaunchedEffect(index, paused) {
        if (paused) return@LaunchedEffect
        if (slide == Slide.SUMMARY) { progress.snapTo(1f); return@LaunchedEffect }
        val left = 1f - progress.value
        progress.animateTo(1f, tween((left * SLIDE_MS).toInt().coerceAtLeast(1), easing = LinearEasing))
        progress.snapTo(0f)
        if (index < slides.lastIndex) index++
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(NIGHT)) {
        val width = constraints.maxWidth.toFloat()
        Aurora(SLIDE_COLORS[slide] ?: SLIDE_COLORS.getValue(Slide.INTRO), Modifier.fillMaxSize(), base = NIGHT, intensity = 0.62f, periodMs = 14_000)
        Box(
            Modifier.fillMaxSize().pointerInput(slides.size) {
                detectTapGestures(
                    onPress = {
                        paused = true
                        tryAwaitRelease()
                        paused = false
                    },
                    onTap = { offset -> if (offset.x < width * 0.3f) go(index - 1) else if (slides[index] != Slide.SUMMARY) go(index + 1) },
                )
            },
        )
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    slides.indices.forEach { i ->
                        val fill = when {
                            i < index -> 1f
                            i == index -> progress.value
                            else -> 0f
                        }
                        Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(Color.White))
                        }
                    }
                }
                IconButton(onClick = { ui.back() }) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            }
            AnimatedContent(
                targetState = index,
                transitionSpec = {
                    (fadeIn(tween(450)) + scaleIn(tween(550, easing = Emphasized), initialScale = 0.9f)) togetherWith
                        (fadeOut(tween(220)) + scaleOut(tween(300), targetScale = 1.06f))
                },
                modifier = Modifier.fillMaxSize(),
                label = "wrappedSlide",
            ) { i ->
                Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                    SlideContent(slides[i.coerceIn(0, slides.lastIndex)], data)
                }
            }
        }
    }
}

private val white = Color.White
private val soft = Color.White.copy(alpha = 0.78f)

@Composable
private fun Kicker(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = soft, letterSpacing = 2.sp, textAlign = TextAlign.Center, modifier = modifier)

@Composable
private fun Big(text: String, size: Int = 44, modifier: Modifier = Modifier, brush: Brush? = null) = Text(
    text,
    style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.08f).sp, fontWeight = FontWeight.Black, brush = brush),
    color = if (brush == null) white else Color.Unspecified,
    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

@Composable
private fun Line(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleMedium, color = soft, textAlign = TextAlign.Center, modifier = modifier)

@Composable
private fun CountUp(target: Long, modifier: Modifier = Modifier) {
    val n = remember { Animatable(0f) }
    LaunchedEffect(target) { n.animateTo(target.toFloat(), tween(2200, easing = Emphasized)) }
    Big("%,d".format(n.value.toLong()), size = 64, modifier = modifier)
}

@Composable
private fun SlideContent(slide: Slide, d: WrappedData) {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when (slide) {
            Slide.INTRO -> {
                val pulse = rememberInfiniteTransition(label = "intro").animateFloat(
                    1f, 1.06f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "introPulse",
                )
                Kicker("Encore Wrapped", Modifier.appear(0))
                Big(
                    "${d.year}", size = 120,
                    brush = Brush.linearGradient(listOf(Color(0xFF1DB954), Color(0xFFFFC107), Color(0xFFFF4F7B))),
                    modifier = Modifier.appear(1).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
                )
                Line("Your year in music, wrapped up.", Modifier.appear(2))
                Spacer(Modifier.height(40.dp))
                Text("Tap to start  →", color = soft, style = MaterialTheme.typography.labelLarge, modifier = Modifier.appear(4))
            }
            Slide.MINUTES -> {
                val minutes = d.totalMs / 60_000
                Kicker("This year you listened for", Modifier.appear(0))
                Spacer(Modifier.height(8.dp))
                CountUp(minutes, Modifier.appear(1))
                Big("minutes", size = 32, modifier = Modifier.appear(2))
                Spacer(Modifier.height(16.dp))
                val days = d.totalMs / 86_400_000.0
                Line(
                    if (days >= 1) "That's %.1f full days of music.".format(days) else "That's ${formatTotal(d.totalMs)} of music.",
                    Modifier.appear(3),
                )
                Line("${d.distinctSongs} songs from ${d.distinctArtists} artists.", Modifier.appear(4))
            }
            Slide.FIRST -> {
                val e = d.first!!
                Kicker("It all started with", Modifier.appear(0))
                Spacer(Modifier.height(20.dp))
                Artwork(e.artworkUrl, Modifier.size(220.dp).appear(1, 40.dp), RoundedCornerShape(20.dp), Icons.Rounded.MusicNote)
                Spacer(Modifier.height(20.dp))
                Big(e.title, size = 30, modifier = Modifier.appear(2))
                Line(e.artist, Modifier.appear(3))
                Spacer(Modifier.height(8.dp))
                Line("Your first song of ${d.year}.", Modifier.appear(4))
            }
            Slide.GENRE -> {
                Kicker("Your top genre was", Modifier.appear(0))
                Spacer(Modifier.height(12.dp))
                Big(
                    d.genre!!, size = 56,
                    brush = Brush.linearGradient(listOf(Color(0xFFFFC107), Color(0xFFFF4F7B), Color(0xFF9B6BFF))),
                    modifier = Modifier.appear(1, 40.dp),
                )
                Spacer(Modifier.height(16.dp))
                Line("${d.genreShare}% of what you played.", Modifier.appear(2))
                if (d.genreCount > 1) Line("You explored ${d.genreCount} genres in all.", Modifier.appear(3))
            }
            Slide.ARTIST -> {
                val (name, ms, art) = d.artists.first()
                val spin = rememberInfiniteTransition(label = "ring").animateFloat(
                    0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "ringSpin",
                )
                Kicker("Your number one artist", Modifier.appear(0))
                Spacer(Modifier.height(24.dp))
                Box(Modifier.size(240.dp).appear(1, 40.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer { rotationZ = spin.value }.clip(CircleShape)
                            .background(Brush.sweepGradient(listOf(Color(0xFF1DB954), Color(0xFF9B6BFF), Color(0xFFFF4F7B), Color(0xFF1DB954)))),
                    )
                    Artwork(art, Modifier.size(222.dp), CircleShape, Icons.Rounded.Person)
                }
                Spacer(Modifier.height(22.dp))
                Big(name, size = 40, modifier = Modifier.appear(2))
                Line("${formatTotal(ms)} together this year.", Modifier.appear(3))
            }
            Slide.ARTISTS -> {
                Kicker("Your top artists", Modifier.appear(0))
                Spacer(Modifier.height(20.dp))
                d.artists.forEachIndexed { i, (name, ms, art) ->
                    WrappedRank(i + 1, name, formatTotal(ms), art, circle = true, modifier = Modifier.appear(i + 1, 30.dp))
                }
            }
            Slide.SONG -> {
                val (e, plays) = d.songs.first()
                val pulse = rememberInfiniteTransition(label = "song").animateFloat(
                    1f, 1.04f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "songPulse",
                )
                Kicker("Your top song", Modifier.appear(0))
                Spacer(Modifier.height(20.dp))
                Artwork(
                    e.artworkUrl,
                    Modifier.size(240.dp).appear(1, 40.dp).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
                    RoundedCornerShape(22.dp), Icons.Rounded.MusicNote,
                )
                Spacer(Modifier.height(20.dp))
                Big(e.title, size = 32, modifier = Modifier.appear(2))
                Line(e.artist, Modifier.appear(3))
                Spacer(Modifier.height(8.dp))
                Line("You played it $plays times.", Modifier.appear(4))
            }
            Slide.SONGS -> {
                Kicker("Your top songs", Modifier.appear(0))
                Spacer(Modifier.height(20.dp))
                d.songs.forEachIndexed { i, (e, plays) ->
                    WrappedRank(i + 1, e.title, "${e.artist} · $plays plays", e.artworkUrl, circle = false, modifier = Modifier.appear(i + 1, 30.dp))
                }
            }
            Slide.PERSONA -> {
                val (title, body) = persona(d.byHour)
                Kicker("Your listening personality", Modifier.appear(0))
                Spacer(Modifier.height(12.dp))
                Big(title, size = 48, modifier = Modifier.appear(1, 40.dp))
                Spacer(Modifier.height(12.dp))
                Line(body, Modifier.appear(2))
                Spacer(Modifier.height(24.dp))
                HourBars(d.byHour, Modifier.fillMaxWidth().height(110.dp).appear(3))
                Row(Modifier.fillMaxWidth()) {
                    Text("12am", color = soft, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text("noon", color = soft, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    Text("11pm", color = soft, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                }
            }
            Slide.SPOKEN -> {
                Kicker("Between the songs", Modifier.appear(0))
                Spacer(Modifier.height(12.dp))
                Big(formatTotal(d.spokenMs), size = 52, modifier = Modifier.appear(1, 40.dp))
                Line("with podcasts and audiobooks.", Modifier.appear(2))
                d.topShow?.let {
                    Spacer(Modifier.height(16.dp))
                    Line("Most of it with", Modifier.appear(3))
                    Big(it, size = 28, modifier = Modifier.appear(4))
                }
            }
            Slide.SUMMARY -> {
                SummaryCard(d, Modifier.appear(0, 40.dp))
                Spacer(Modifier.height(20.dp))
                val tracks = d.topIds.mapNotNull { library.tracks[it] }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.appear(2)) {
                    Row(
                        Modifier.height(50.dp)
                            .bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(25.dp)) {
                                app.player.play(tracks, 0, "Your Top Songs ${d.year}", shuffle = false)
                                ui.openPlayer()
                            }
                            .background(Color.White).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = NIGHT)
                        Spacer(Modifier.width(6.dp))
                        Text("Play top songs", color = NIGHT, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        Modifier.height(50.dp)
                            .bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(25.dp)) {
                                app.library.createPlaylist("Your Top Songs ${d.year}", tracks, "Your most played songs of ${d.year}, by Encore Wrapped")
                                app.player.toast("Saved \"Your Top Songs ${d.year}\" to your library")
                            }
                            .border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(25.dp)).padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedRank(rank: Int, title: String, subtitle: String, art: String?, circle: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Black), color = white, modifier = Modifier.width(40.dp))
        Artwork(art, Modifier.size(56.dp), if (circle) CircleShape else RoundedCornerShape(10.dp), if (circle) Icons.Rounded.Person else Icons.Rounded.MusicNote)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = white, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = soft, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 24 bars, one per hour of the day, that grow in. */
@Composable
private fun HourBars(byHour: LongArray, modifier: Modifier = Modifier) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(1400, easing = Emphasized)) }
    val max = (byHour.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
    val peak = byHour.indices.maxByOrNull { byHour[it] } ?: -1
    Canvas(modifier) {
        val gap = 4.dp.toPx()
        val barW = (size.width - gap * 23) / 24f
        byHour.forEachIndexed { h, v ->
            val hgt = (size.height * (0.06f + 0.94f * v / max)) * grow.value
            drawRoundRect(
                color = if (h == peak) Color.White else Color.White.copy(alpha = 0.4f),
                topLeft = Offset(h * (barW + gap), size.height - hgt),
                size = Size(barW, hgt),
                cornerRadius = CornerRadius(barW / 2, barW / 2),
            )
        }
    }
}

@Composable
private fun SummaryCard(d: WrappedData, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1DB954), Color(0xFF7C4DFF), Color(0xFFFF4F7B))))
            .padding(22.dp),
    ) {
        Text("ENCORE WRAPPED ${d.year}", style = MaterialTheme.typography.labelLarge, color = white, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Text("Top artists", color = soft, style = MaterialTheme.typography.labelMedium)
                d.artists.forEachIndexed { i, a ->
                    Text("${i + 1}  ${a.first}", color = white, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Top songs", color = soft, style = MaterialTheme.typography.labelMedium)
                d.songs.forEachIndexed { i, s ->
                    Text("${i + 1}  ${s.first.title}", color = white, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Text("Minutes listened", color = soft, style = MaterialTheme.typography.labelMedium)
                Text("%,d".format(d.totalMs / 60_000), color = white, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
            }
            Column(Modifier.weight(1f)) {
                Text("Top genre", color = soft, style = MaterialTheme.typography.labelMedium)
                Text(d.genre ?: "—", color = white, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
