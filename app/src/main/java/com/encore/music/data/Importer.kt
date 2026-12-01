package com.encore.music.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** A song identified only by name, from another service or a pasted list. */
data class SongRef(val title: String, val artist: String, val durationMs: Long = 0) {
    val label: String get() = if (artist.isBlank()) title else "$artist – $title"
}

sealed interface ImportSource {
    data class SpotifyPlaylist(val id: String) : ImportSource
    data class SpotifyAlbum(val id: String) : ImportSource
    data class YouTubePlaylist(val id: String) : ImportSource
    data object YouTubeLiked : ImportSource
    data object SpotifyLiked : ImportSource
}

/**
 * Brings playlists in from Spotify, YouTube Music or a pasted list. Only song names are read; each
 * song is then matched to a file on the phone or a free track on Audius that Encore can actually play.
 */
object Importer {
    private val spotifyRegex = Regex("""(?:open\.spotify\.com/(?:intl-[a-z-]+/)?|spotify:)(playlist|album)[/:]([A-Za-z0-9]+)""")
    private val youtubeListRegex = Regex("""[?&]list=([A-Za-z0-9_-]+)""")

    fun parseLink(text: String): ImportSource? {
        val t = text.trim()
        if (t == "youtube:liked") return ImportSource.YouTubeLiked
        if (t == "spotify:liked") return ImportSource.SpotifyLiked
        spotifyRegex.find(t)?.let { m ->
            val id = m.groupValues[2]
            return if (m.groupValues[1] == "album") ImportSource.SpotifyAlbum(id) else ImportSource.SpotifyPlaylist(id)
        }
        if (t.contains("youtube.com") || t.contains("youtu.be")) {
            youtubeListRegex.find(t)?.let { return ImportSource.YouTubePlaylist(it.groupValues[1]) }
        }
        return null
    }

    suspend fun fromSpotify(spotify: Spotify, source: ImportSource): Pair<String, List<SongRef>> {
        if (!spotify.isConnected) throw SpotifyException("Connect Spotify first (Library → Spotify) so Encore can read the playlist.")
        return when (source) {
            is ImportSource.SpotifyAlbum -> {
                val (name, tracks) = spotify.albumTracks(source.id)
                name to tracks.map { SongRef(it.name, it.artists.substringBefore(","), it.durationMs) }
            }
            is ImportSource.SpotifyPlaylist -> {
                val name = spotify.playlist(source.id)?.name ?: "Spotify playlist"
                name to spotify.playlistTracks(source.id).map { SongRef(it.name, it.artists.substringBefore(","), it.durationMs) }
            }
            ImportSource.SpotifyLiked ->
                "Liked on Spotify" to spotify.likedTracks().map { SongRef(it.name, it.artists.substringBefore(","), it.durationMs) }
            else -> throw IllegalArgumentException("Not a Spotify link")
        }
    }

    /** Liked music from the signed-in YouTube / YouTube Music account. */
    suspend fun fromYouTubeLiked(youtube: YouTube): Pair<String, List<SongRef>> {
        if (!youtube.isConnected) throw IllegalStateException("Sign in to YouTube Music first (Library → YouTube Music).")
        return "Liked on YouTube Music" to youtube.likedVideos().filter { it.isMusic }.map { it.song }
    }

    /**
     * Reads a YouTube / YouTube Music playlist with the official YouTube Data API: through the
     * signed-in account when available (private playlists work), otherwise with an API key.
     */
    suspend fun fromYouTube(youtube: YouTube, apiKey: String, listId: String): Pair<String, List<SongRef>> {
        if (youtube.isConnected) {
            val name = runCatching { youtube.playlistTitle(listId) }.getOrNull() ?: "YouTube playlist"
            return name to youtube.playlistVideos(listId).map { it.song }
        }
        if (apiKey.isBlank()) throw IllegalStateException("Sign in to YouTube Music (Library → YouTube Music) or add a YouTube API key in Settings.")
        val key = Net.enc(apiKey.trim())
        val base = "https://www.googleapis.com/youtube/v3"
        val title = runCatching {
            Net.getJson("$base/playlists?part=snippet&id=${Net.enc(listId)}&key=$key").asObj()
                ?.arr("items")?.firstOrNull()?.asObj()?.obj("snippet")?.str("title")
        }.getOrNull() ?: "YouTube playlist"
        val refs = ArrayList<SongRef>()
        var pageToken: String? = null
        do {
            val url = "$base/playlistItems?part=snippet&maxResults=50&playlistId=${Net.enc(listId)}&key=$key" +
                (pageToken?.let { "&pageToken=${Net.enc(it)}" } ?: "")
            val page = runCatching { Net.getJson(url).asObj() }.getOrElse {
                throw IllegalStateException("YouTube refused the request. Check the API key and that the playlist is public or unlisted.")
            } ?: break
            page.arr("items")?.forEach { el ->
                val snip = el.asObj()?.obj("snippet") ?: return@forEach
                val videoTitle = snip.str("title") ?: return@forEach
                if (videoTitle == "Deleted video" || videoTitle == "Private video") return@forEach
                refs += youtubeRef(videoTitle, snip.str("videoOwnerChannelTitle").orEmpty())
            }
            pageToken = page.str("nextPageToken")
        } while (pageToken != null && refs.size < 1000)
        return title to refs
    }

    fun youtubeRef(videoTitle: String, channel: String): SongRef = when {
        // YouTube Music's auto-generated uploads come from "<Artist> - Topic" channels.
        channel.endsWith(" - Topic") -> SongRef(videoTitle, channel.removeSuffix(" - Topic"))
        videoTitle.contains(" - ") -> SongRef(videoTitle.substringAfter(" - "), videoTitle.substringBefore(" - "))
        else -> SongRef(videoTitle, channel.removeSuffix("VEVO").trim())
    }

    /** One song per line: "Artist - Title", "Title by Artist", or just "Title". */
    fun fromText(text: String): List<SongRef> = text.lines()
        .map { it.trim().replace(Regex("""^\d+[.)]\s*"""), "") }
        .filter { it.isNotEmpty() }
        .map { line ->
            when {
                line.contains(" - ") -> SongRef(line.substringAfter(" - ").trim(), line.substringBefore(" - ").trim())
                line.contains(" – ") -> SongRef(line.substringAfter(" – ").trim(), line.substringBefore(" – ").trim())
                line.contains(" by ", ignoreCase = true) -> {
                    val i = line.lastIndexOf(" by ", ignoreCase = true)
                    SongRef(line.substring(0, i).trim(), line.substring(i + 4).trim())
                }
                else -> SongRef(line, "")
            }
        }

    // ---- Matching ----

    private val noise = Regex(
        """\((?:feat|ft|with|prod|official|lyric|audio|video|visualizer|remaster|explicit|clean)[^)]*\)|\[[^\]]*\]|- (?:remaster|single|radio edit)[^-]*$""",
        RegexOption.IGNORE_CASE,
    )

    fun normalize(s: String): String = s.lowercase()
        .replace(noise, " ")
        .replace(Regex("""\b(?:feat|ft)\.?\s.*$"""), " ")
        .replace("&", " and ")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()

    private fun titleMatches(candidate: String, wanted: String): Boolean {
        val c = normalize(candidate)
        val w = normalize(wanted)
        if (w.isEmpty() || c.isEmpty()) return false
        return c == w || c.contains(w) || (w.contains(c) && c.length >= 4)
    }

    private fun artistMatches(candidateArtist: String, candidateTitle: String, wanted: String): Boolean {
        if (wanted.isBlank()) return true
        val w = normalize(wanted)
        val ca = normalize(candidateArtist)
        if (ca.contains(w) || (w.contains(ca) && ca.length >= 3)) return true
        // Uploads are often titled "Artist - Song".
        if (normalize(candidateTitle).contains(w)) return true
        val words = w.split(' ').filter { it.length >= 3 }
        return words.isNotEmpty() && words.all { ca.contains(it) }
    }

    private fun durationOk(a: Long, b: Long) = a <= 0 || b <= 0 || abs(a - b) <= 15_000

    fun findLocal(ref: SongRef, local: List<Track>): Track? = local
        .filter { titleMatches(it.title, ref.title) && artistMatches(it.artist, it.title, ref.artist) && durationOk(it.durationMs, ref.durationMs) }
        .minByOrNull { abs(it.durationMs - ref.durationMs) }

    suspend fun findAudius(ref: SongRef): Track? {
        val query = listOf(ref.artist, ref.title).filter { it.isNotBlank() }.joinToString(" ")
        val results = runCatching { Audius.searchTracks(normalize(query), limit = 10) }.getOrDefault(emptyList())
        return results.firstOrNull {
            titleMatches(it.title, ref.title) && artistMatches(it.artist, it.title, ref.artist) && durationOk(it.durationMs, ref.durationMs)
        }
    }

    /** Matches songs in order, four at a time. Returns playable tracks plus the songs not found. */
    suspend fun match(
        refs: List<SongRef>,
        local: List<Track>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Pair<List<Track>, List<SongRef>> = coroutineScope {
        val limiter = Semaphore(4)
        val done = AtomicInteger(0)
        val results = refs.map { ref ->
            async {
                limiter.withPermit {
                    val found = findLocal(ref, local) ?: findAudius(ref)
                    onProgress(done.incrementAndGet(), refs.size)
                    ref to found
                }
            }
        }.awaitAll()
        results.mapNotNull { it.second }.distinctBy { it.id } to results.filter { it.second == null }.map { it.first }
    }
}
