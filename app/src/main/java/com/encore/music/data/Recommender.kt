package com.encore.music.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Builds "song radio" queues and autoplay continuations. */
object Recommender {

    /** Genre strings such as "Electronic - Techno" are narrowed to their last part. */
    fun baseGenre(genre: String?): String? = genre?.substringAfterLast(" - ")?.trim()?.takeIf { it.isNotEmpty() }

    suspend fun radioFor(
        seed: Track,
        localLibrary: List<Track>,
        exclude: Set<String> = emptySet(),
        size: Int = 30,
    ): List<Track> = when (seed.source) {
        Source.AUDIUS -> audiusRadio(seed, exclude, size)
        Source.LOCAL -> localRadio(seed, localLibrary, exclude, size)
        Source.RADIO, Source.PODCAST -> emptyList()
    }

    private suspend fun audiusRadio(seed: Track, exclude: Set<String>, size: Int): List<Track> = coroutineScope {
        val genre = baseGenre(seed.genre)
        val byArtist = async { seed.artistId?.let { runCatching { Audius.artistTracks(it, 20) }.getOrNull() }.orEmpty() }
        val byGenre = async {
            genre?.let { g ->
                runCatching { Audius.trending(genre = g, time = "month", limit = 50) }.getOrNull()
                    ?.ifEmpty { null }
                    ?: runCatching { Audius.trending(genre = seed.genre, time = "month", limit = 50) }.getOrNull()
            }.orEmpty()
        }
        val byMood = async {
            seed.mood?.let { runCatching { Audius.searchTracks("", mood = it, genre = genre, limit = 30) }.getOrNull() }.orEmpty()
        }
        val artist = byArtist.await().filter { it.id != seed.id }.shuffled().take(size / 5)
        val similar = (byGenre.await() + byMood.await()).filter { it.artistId != seed.artistId }.shuffled()
        val pool = (artist + similar).distinctBy { it.id }.filter { it.id != seed.id && it.id !in exclude }
        // Interleave so the same artist does not repeat back to back.
        interleaveArtists(pool).take(size).ifEmpty {
            runCatching { Audius.trending(limit = size) }.getOrNull().orEmpty().filter { it.id != seed.id && it.id !in exclude }
        }
    }

    private fun localRadio(seed: Track, library: List<Track>, exclude: Set<String>, size: Int): List<Track> {
        val candidates = library.filter { it.id != seed.id && it.id !in exclude }
        val sameArtist = candidates.filter { it.artist.equals(seed.artist, true) }.shuffled().take(size / 3)
        val sameAlbum = candidates.filter { seed.album != null && it.album == seed.album }.shuffled().take(size / 4)
        val rest = candidates.shuffled()
        return interleaveArtists((sameArtist + sameAlbum + rest).distinctBy { it.id }).take(size)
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

    /** Mood shortcuts shown on the home screen. */
    data class Mood(val label: String, val mood: String?, val genre: String?, val query: String = "")

    val MOODS = listOf(
        Mood("Chill", "Peaceful", null),
        Mood("Energize", "Energizing", null),
        Mood("Workout", "Aggressive", null),
        Mood("Focus", null, "Lo-Fi"),
        Mood("Party", "Excited", null),
        Mood("Feel good", "Upbeat", null),
        Mood("Romance", "Romantic", null),
        Mood("Sad", "Melancholy", null),
        Mood("Sleep", null, "Ambient"),
    )

    suspend fun moodTracks(m: Mood): List<Track> =
        if (m.mood == null && m.genre != null) Audius.trending(genre = m.genre, time = "month", limit = 50)
        else Audius.searchTracks(m.query, mood = m.mood, genre = m.genre, limit = 50).ifEmpty {
            Audius.searchTracks(m.label, limit = 50)
        }
}
