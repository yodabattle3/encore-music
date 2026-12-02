package com.encore.music.playback

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.encore.music.EncoreApp
import com.encore.music.R
import com.encore.music.data.Audius
import com.encore.music.data.LocalMusic
import com.encore.music.data.Source
import com.encore.music.data.Track

/**
 * The library as Android Auto (and other media browsers) see it.
 *
 * Folder ids are fixed names or "playlist:<id>" / "search:<query>". A song inside a folder is
 * "track:<folder>::<trackId>", so tapping it can queue the whole folder starting at that song.
 */
class BrowseTree(private val app: EncoreApp) {
    data class Selection(val tracks: List<Track>, val startIndex: Int, val title: String?)

    private val searchCache = object : LinkedHashMap<String, List<Track>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Track>>?) = size > 8
    }

    fun root(): MediaItem = folder(ROOT, "Encore", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    /** Children of a folder, or null if the id isn't a folder. */
    suspend fun children(parentId: String): List<MediaItem>? {
        val s = app.library.state.value
        return when (parentId) {
            // Android Auto shows the root's folders as tabs, so keep it to four.
            ROOT -> listOf(
                folder(RECENT, "Recent", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, R.drawable.ic_auto_recent),
                folder(LIKED, "Liked", null, MediaMetadata.MEDIA_TYPE_PLAYLIST, R.drawable.ic_auto_liked),
                folder(PLAYLISTS, "Playlists", null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, R.drawable.ic_auto_playlists),
                folder(MORE, "More", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, R.drawable.ic_auto_more),
            )
            PLAYLISTS -> s.playlists.map {
                folder(PLAYLIST_PREFIX + it.id, it.name, songs(it.trackIds.size), MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            MORE -> buildList {
                add(folder(MOST_PLAYED, "Most played", null, MediaMetadata.MEDIA_TYPE_PLAYLIST))
                add(folder(DOWNLOADS, "Downloads", songs(s.downloads.size), MediaMetadata.MEDIA_TYPE_PLAYLIST))
                add(folder(STATIONS, "Radio stations", "${s.favoriteStations.size} saved", MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS))
                if (LocalMusic.hasPermission(app)) add(folder(DEVICE, "On this phone", null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED))
            }
            else -> tracksIn(parentId)?.map { song(parentId, it) }
        }
    }

    /** Looks up a single folder or song by id. */
    suspend fun item(mediaId: String): MediaItem? {
        if (mediaId == ROOT) return root()
        trackRef(mediaId)?.let { (parent, trackId) ->
            val track = tracksIn(parent)?.firstOrNull { it.id == trackId } ?: app.library.track(trackId) ?: return null
            return song(parent, track)
        }
        return children(ROOT).orEmpty().plus(children(MORE).orEmpty()).plus(children(PLAYLISTS).orEmpty())
            .firstOrNull { it.mediaId == mediaId }
    }

    /** Songs matching [query]: your own library first, then Audius. */
    suspend fun search(query: String): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        synchronized(searchCache) { searchCache[q.lowercase()] }?.let { return it }
        val s = app.library.state.value
        fun matches(t: Track) = t.title.contains(q, true) || t.artist.contains(q, true) || t.album?.contains(q, true) == true
        val mine = s.tracks.values.filter { it.source != Source.RADIO && matches(it) }
        val device = runCatching { app.localLibrary() }.getOrDefault(emptyList()).filter(::matches)
        val online = runCatching { Audius.searchTracks(q, limit = 30) }.getOrDefault(emptyList())
        val results = (mine + device + online).distinctBy { it.id }.take(60)
        synchronized(searchCache) { searchCache[q.lowercase()] = results }
        return results
    }

    fun searchResultItems(query: String, results: List<Track>): List<MediaItem> =
        results.map { song(SEARCH_PREFIX + query.trim(), it) }

    /** What to queue when a song is picked from a folder: the whole folder, starting at that song. */
    suspend fun selection(mediaId: String): Selection? {
        val (parent, trackId) = trackRef(mediaId) ?: return null
        val list = tracksIn(parent).orEmpty()
        val index = list.indexOfFirst { it.id == trackId }
        if (index >= 0) return Selection(list, index, titleOf(parent))
        val single = app.library.track(trackId) ?: return null
        return Selection(listOf(single), 0, null)
    }

    /** "Play <something> on Encore" from the car or Assistant. A blank request plays liked songs. */
    suspend fun voice(query: String): Selection? {
        if (query.isBlank()) {
            val s = app.library.state.value
            val liked = app.library.tracks(s.liked)
            val tracks = liked.ifEmpty { app.library.recentTracks(100) }
            if (tracks.isEmpty()) return null
            return Selection(tracks.shuffled(), 0, if (liked.isNotEmpty()) "Liked songs" else "Recently played")
        }
        val results = search(query)
        return if (results.isEmpty()) null else Selection(results, 0, "\"${query.trim()}\"")
    }

    fun isBrowseId(mediaId: String) = mediaId.startsWith(TRACK_PREFIX)

    private suspend fun tracksIn(parentId: String): List<Track>? {
        val s = app.library.state.value
        return when {
            parentId == LIKED -> app.library.tracks(s.liked)
            parentId == RECENT -> app.library.recentTracks(100)
            parentId == MOST_PLAYED -> app.library.mostPlayed(100).map { it.first }
            parentId == DOWNLOADS -> s.downloads.keys.filter(app.downloads::isDownloaded).mapNotNull(app.library::track)
            parentId == STATIONS -> s.favoriteStations.map { it.toTrack() }
            parentId == DEVICE -> runCatching { app.localLibrary() }.getOrDefault(emptyList())
            parentId.startsWith(PLAYLIST_PREFIX) ->
                s.playlists.firstOrNull { it.id == parentId.removePrefix(PLAYLIST_PREFIX) }?.let { app.library.tracks(it.trackIds) }
            parentId.startsWith(SEARCH_PREFIX) -> search(parentId.removePrefix(SEARCH_PREFIX))
            else -> null
        }
    }

    private fun titleOf(parentId: String): String? {
        val s = app.library.state.value
        return when {
            parentId == LIKED -> "Liked songs"
            parentId == RECENT -> "Recently played"
            parentId == MOST_PLAYED -> "Most played"
            parentId == DOWNLOADS -> "Downloads"
            parentId == STATIONS -> "Radio stations"
            parentId == DEVICE -> "On this phone"
            parentId.startsWith(PLAYLIST_PREFIX) -> s.playlists.firstOrNull { it.id == parentId.removePrefix(PLAYLIST_PREFIX) }?.name
            parentId.startsWith(SEARCH_PREFIX) -> "\"${parentId.removePrefix(SEARCH_PREFIX)}\""
            else -> null
        }
    }

    /** Splits "track:<folder>::<trackId>". Track ids never contain "::", so the last one is the separator. */
    private fun trackRef(mediaId: String): Pair<String, String>? {
        if (!mediaId.startsWith(TRACK_PREFIX)) return null
        val body = mediaId.removePrefix(TRACK_PREFIX)
        val cut = body.lastIndexOf(SEP)
        if (cut <= 0) return null
        return body.substring(0, cut) to body.substring(cut + SEP.length)
    }

    private fun songs(n: Int) = if (n == 1) "1 song" else "$n songs"

    private fun folder(id: String, title: String, subtitle: String?, type: Int, @DrawableRes icon: Int? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .setArtworkUri(icon?.let(::resourceUri))
                    .build(),
            )
            .build()

    private fun song(parentId: String, t: Track): MediaItem =
        MediaItem.Builder()
            .setMediaId(TRACK_PREFIX + parentId + SEP + t.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artist)
                    .setAlbumTitle(t.album)
                    .setArtworkUri(t.artworkUrl?.let(Uri::parse))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(if (t.isLive) MediaMetadata.MEDIA_TYPE_RADIO_STATION else MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()

    private fun resourceUri(@DrawableRes id: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(app.packageName)
        .appendPath(app.resources.getResourceTypeName(id))
        .appendPath(app.resources.getResourceEntryName(id))
        .build()

    companion object {
        const val ROOT = "root"
        const val RECENT = "recent"
        const val LIKED = "liked"
        const val PLAYLISTS = "playlists"
        const val MORE = "more"
        const val MOST_PLAYED = "most_played"
        const val DOWNLOADS = "downloads"
        const val STATIONS = "stations"
        const val DEVICE = "device"
        private const val PLAYLIST_PREFIX = "playlist:"
        private const val SEARCH_PREFIX = "search:"
        private const val TRACK_PREFIX = "track:"
        private const val SEP = "::"
    }
}
