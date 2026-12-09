package com.encore.music.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.encore.music.data.PlayEvent
import com.encore.music.data.Recommender
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.SectionHeader
import com.encore.music.ui.formatTotal
import java.util.Calendar

private val RANGES = listOf("7 days", "30 days", "This year", "All time")

private data class Recap(
    val events: List<PlayEvent>,
    val totalMs: Long,
    val topTracks: List<Pair<PlayEvent, Int>>,
    val topArtists: List<Pair<String, Long>>,
    val topGenres: List<Pair<String, Int>>,
    val byHour: LongArray,
    val byWeekday: LongArray,
    val streak: Int,
    val distinctArtists: Int,
)

private fun since(range: Int): Long {
    val now = System.currentTimeMillis()
    return when (range) {
        0 -> now - 7L * 86_400_000
        1 -> now - 30L * 86_400_000
        2 -> Calendar.getInstance().apply {
            set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
        }.timeInMillis
        else -> 0L
    }
}

private fun buildRecap(all: List<PlayEvent>, from: Long): Recap {
    val events = all.filter { it.at >= from && !it.trackId.startsWith("pod:") }
    val cal = Calendar.getInstance()
    val byHour = LongArray(24)
    val byWeekday = LongArray(7)
    val days = HashSet<Long>()
    events.forEach { e ->
        cal.timeInMillis = e.at
        byHour[cal.get(Calendar.HOUR_OF_DAY)] += e.listenedMs
        byWeekday[(cal.get(Calendar.DAY_OF_WEEK) + 5) % 7] += e.listenedMs // Monday = 0
        days += e.at / 86_400_000
    }
    // Streak: consecutive days ending today (or yesterday) with listening.
    val allDays = all.map { it.at / 86_400_000 }.toHashSet()
    var day = System.currentTimeMillis() / 86_400_000
    if (day !in allDays) day -= 1
    var streak = 0
    while (day in allDays) { streak++; day-- }

    return Recap(
        events = events,
        totalMs = events.sumOf { it.listenedMs },
        topTracks = events.groupBy { it.trackId }.map { (_, ev) -> ev.first() to ev.size }.sortedByDescending { it.second }.take(5),
        topArtists = events.filter { it.artist.isNotBlank() && !it.trackId.startsWith("radio:") }
            .groupBy { it.artist }.map { (a, ev) -> a to ev.sumOf { it.listenedMs } }.sortedByDescending { it.second }.take(5),
        topGenres = events.mapNotNull { Recommender.baseGenre(it.genre) }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(6).map { it.key to it.value },
        byHour = byHour,
        byWeekday = byWeekday,
        streak = streak,
        distinctArtists = events.map { it.artist }.distinct().size,
    )
}

internal fun persona(byHour: LongArray): Pair<String, String> {
    val peak = byHour.indices.maxByOrNull { byHour[it] } ?: 12
    return when (peak) {
        in 5..9 -> "Early bird" to "Your music starts the day — most listening happens before 10am."
        in 10..16 -> "Daytime groover" to "You soundtrack your day, with a peak around ${hourLabel(peak)}."
        in 17..21 -> "Evening unwinder" to "Evenings are for music — your peak is around ${hourLabel(peak)}."
        else -> "Night owl" to "The world sleeps, you press play. Peak listening: ${hourLabel(peak)}."
    }
}

internal fun hourLabel(h: Int) = when {
    h == 0 -> "midnight"
    h < 12 -> "${h}am"
    h == 12 -> "noon"
    else -> "${h - 12}pm"
}

@Composable
fun StatsScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    var range by rememberSaveable { mutableIntStateOf(1) }
    val recap = remember(library.history.size, range) { buildRecap(library.history, since(range)) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Your Recap", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { ui.openWrapped() }) {
                    Icon(Icons.Rounded.Insights, null, Modifier.padding(end = 6.dp))
                    Text("Wrapped")
                }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(RANGES) { i, r -> FilterChip(selected = range == i, onClick = { range = i }, label = { Text(r) }) }
            }
        }
        if (recap.events.isEmpty()) {
            item {
                MessageState(
                    Icons.Rounded.Insights, "No listening data yet",
                    body = "Songs count once you've listened for 30 seconds. Come back after a few plays!",
                )
            }
            return@LazyColumn
        }
        item {
            Box(
                Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)))
                    .padding(24.dp),
            ) {
                Column {
                    Text("YOU LISTENED FOR", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
                    Text(formatTotal(recap.totalMs), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${recap.events.size} plays • ${recap.distinctArtists} artists" + if (recap.streak > 1) " • ${recap.streak}-day streak 🔥" else "",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
        item {
            val (title, body) = persona(recap.byHour)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(Modifier.padding(20.dp)) {
                    Text("YOUR LISTENING PERSONALITY", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    Text(body, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    BarChart(recap.byHour, Modifier.fillMaxWidth().height(90.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("12am", "6am", "12pm", "6pm", "11pm").forEach {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item { SectionHeader("Top songs") }
        itemsIndexed(recap.topTracks, key = { _, p -> "t:${p.first.trackId}" }) { i, (e, count) ->
            RankRow(i + 1, e.title, "${e.artist} • $count plays", e.artworkUrl, circle = false)
        }
        item {
            Button(
                onClick = {
                    val tracks = recap.topTracks.mapNotNull { library.tracks[it.first.trackId] } +
                        app.library.mostPlayed(50, since(range)).map { it.first }
                    app.player.play(tracks.distinctBy { it.id }, 0, "Your top songs", shuffle = false)
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text("Play your top songs")
            }
        }
        if (recap.topArtists.isNotEmpty()) {
            item { SectionHeader("Top artists") }
            itemsIndexed(recap.topArtists, key = { _, p -> "a:${p.first}" }) { i, (artist, ms) ->
                val art = recap.events.firstOrNull { it.artist == artist }?.artworkUrl
                RankRow(i + 1, artist, formatTotal(ms), art, circle = true)
            }
        }
        if (recap.topGenres.isNotEmpty()) {
            item { SectionHeader("Top genres") }
            item {
                val max = recap.topGenres.maxOf { it.second }.toFloat()
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recap.topGenres.forEach { (g, c) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(g, Modifier.width(110.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(
                                Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(7.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(c / max).height(14.dp).clip(RoundedCornerShape(7.dp))
                                        .background(MaterialTheme.colorScheme.secondary),
                                )
                            }
                            Text("  $c", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        item { SectionHeader("By day of week") }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                BarChart(recap.byWeekday, Modifier.fillMaxWidth().height(90.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun RankRow(rank: Int, title: String, subtitle: String, art: String?, circle: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.width(32.dp), color = MaterialTheme.colorScheme.primary)
        Artwork(art, Modifier.size(52.dp), if (circle) CircleShape else RoundedCornerShape(6.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun BarChart(values: LongArray, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
        val gap = 3.dp.toPx()
        val barW = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, v ->
            val x = i * (barW + gap)
            drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), CornerRadius(barW / 3))
            val h = size.height * (v / max)
            if (h > 0) drawRoundRect(color, Offset(x, size.height - h), Size(barW, h), CornerRadius(barW / 3))
        }
    }
}
