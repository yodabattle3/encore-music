package com.encore.music.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Calendar
import kotlin.random.Random

/** A personal playlist made from your listening, like the big streaming apps' daily mixes. */
data class Mix(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    /** Two ARGB colours for the cover. */
    val colors: List<Long>,
)

object Mixes {
    private const val DAY = 86_400_000L

    private val COVER_COLORS = listOf(
        listOf(0xFFFF4F7B, 0xFF9B6BFF), listOf(0xFF00B4D8, 0xFF3A0CA3), listOf(0xFFFF9A5A, 0xFFE91E63),
        listOf(0xFF43A047, 0xFF00897B), listOf(0xFFFFC107, 0xFFF4511E), listOf(0xFF7C4DFF, 0xFF00ACC1),
        listOf(0xFFD81B60, 0xFF5E35B1), listOf(0xFF1E88E5, 0xFF43A047),
    )

    private fun isMusicId(id: String) = id.startsWith("audius:") || id.startsWith("local:")

    /** Builds every mix the listening history supports. Same day, same mixes (shuffles are seeded by the date). */
    suspend fun build(lib: LibraryState, local: List<Track>): List<Mix> = coroutineScope {
        val now = System.currentTimeMillis()
        val today = now / DAY
        val cal = Calendar.getInstance()
        val week = cal.get(Calendar.YEAR) * 100 + cal.get(Calendar.WEEK_OF_YEAR)
        val events = lib.history.filter { isMusicId(it.trackId) }
        val played = events.map { it.trackId }.toHashSet()
        val known = lib.tracks

        val topGenres = events.filter { it.at > now - 90 * DAY }.take(1500)
            .mapNotNull { Recommender.baseGenre(it.genre) }.filter { it in Audius.GENRES }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(3)
        val discoverGenres = topGenres.ifEmpty { listOf("Pop", "Hip-Hop/Rap", "Electronic") }

        // Fetch everything that needs the network at once.
        val trendingByGenre = discoverGenres.map { g ->
            async { g to runCatching { Audius.trending(genre = g, time = "month", limit = 50) }.getOrDefault(emptyList()) }
        }
        val underground = async { runCatching { Audius.underground(40) }.getOrDefault(emptyList()) }
        val radar = lib.followedArtists.filter { !it.id.startsWith("local:") }.take(12).map { a ->
            async { runCatching { Audius.artistTracks(a.id, 6) }.getOrDefault(emptyList()).take(3) }
        }
        val fresh = trendingByGenre.awaitAll().toMap()

        val mixes = ArrayList<Mix>()

        // Daily mixes: a genre you love, half songs you know and half new ones.
        topGenres.forEachIndexed { i, genre ->
            val rnd = Random(today * 31 + i)
            val familiar = events.asSequence().map { it.trackId }.distinct().mapNotNull { known[it] }
                .filter { Recommender.baseGenre(it.genre) == genre }.toList().shuffled(rnd).take(12)
            val new = fresh[genre].orEmpty().filter { it.id !in played }.shuffled(rnd).take(18)
            val tracks = interleave(familiar, new).distinctBy { it.id }
            if (tracks.size >= 8) {
                mixes += Mix(
                    "daily$i", "Daily Mix ${i + 1}", artistsLine(tracks, genre), tracks, COVER_COLORS[i % COVER_COLORS.size],
                )
            }
        }

        // On repeat: what you've played most this month.
        val repeat = events.filter { it.at > now - 30 * DAY }.groupingBy { it.trackId }.eachCount()
            .filter { it.value >= 2 }.entries.sortedByDescending { it.value }.mapNotNull { known[it.key] }.take(30)
        if (repeat.size >= 5) mixes += Mix("repeat", "On Repeat", "Songs you can't stop playing", repeat, COVER_COLORS[3])

        // Discover weekly: new to you, from the genres you like. Changes every week.
        val weekRnd = Random(week.toLong())
        val discover = (discoverGenres.flatMap { fresh[it].orEmpty() } + underground.await())
            .filter { it.id !in played && it.id !in lib.liked }.distinctBy { it.id }.shuffled(weekRnd)
            .let { interleaveArtists(it) }.take(30)
        if (discover.size >= 8) mixes += Mix("discover", "Discover Weekly", "New music picked for you, fresh every week", discover, COVER_COLORS[5])

        // Release radar: latest songs from artists you follow.
        val newReleases = radar.awaitAll().flatten().distinctBy { it.id }.let { interleaveArtists(it) }.take(30)
        if (newReleases.size >= 3) mixes += Mix("radar", "Release Radar", "The latest from artists you follow", newReleases, COVER_COLORS[4])

        // Rewind: old favourites you haven't played in a while.
        val recent = events.filter { it.at > now - 30 * DAY }.map { it.trackId }.toHashSet()
        val rewind = events.groupingBy { it.trackId }.eachCount().filter { it.value >= 3 && it.key !in recent }
            .entries.sortedByDescending { it.value }.mapNotNull { known[it.key] }.take(30)
        if (rewind.size >= 5) mixes += Mix("rewind", "Rewind", "Favourites you haven't played lately", rewind.shuffled(Random(today)), COVER_COLORS[6])

        // Device mix: your own music files, reshuffled daily.
        if (local.size >= 10) {
            val counts = events.groupingBy { it.trackId }.eachCount()
            val rnd = Random(today * 7)
            val picks = local.sortedByDescending { (counts[it.id] ?: 0) + rnd.nextInt(4) }.take(60).shuffled(rnd).take(30)
            mixes += Mix("device", "Device Mix", "Music on your phone, shuffled fresh every day", interleaveArtists(picks), COVER_COLORS[7])
        }
        mixes
    }

    private fun artistsLine(tracks: List<Track>, genre: String): String {
        val artists = tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().take(3)
        return if (artists.isEmpty()) genre else "$genre · ${artists.joinToString(", ")} and more"
    }

    /** One song you know, then two new ones, and so on. */
    private fun interleave(familiar: List<Track>, new: List<Track>): List<Track> {
        val out = ArrayList<Track>()
        val f = familiar.iterator()
        val n = new.iterator()
        while (f.hasNext() || n.hasNext()) {
            if (f.hasNext()) out += f.next()
            repeat(2) { if (n.hasNext()) out += n.next() }
        }
        return interleaveArtists(out)
    }

    private fun interleaveArtists(tracks: List<Track>): List<Track> {
        val remaining = tracks.toMutableList()
        val out = ArrayList<Track>(tracks.size)
        while (remaining.isNotEmpty()) {
            val last = out.lastOrNull()?.artist
            val idx = remaining.indexOfFirst { it.artist != last }.takeIf { it >= 0 } ?: 0
            out += remaining.removeAt(idx)
        }
        return out
    }
}
