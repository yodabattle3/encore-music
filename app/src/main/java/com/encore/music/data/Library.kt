package com.encore.music.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Everything the user saves: likes, playlists, follows, history, downloads and settings. Stored as JSON. */
class Library(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "library.json")
    private val queueFile = File(context.filesDir, "queue.json")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<LibraryState> = _state.asStateFlow()
    val settings: StateFlow<AppSettings> =
        _state.map { it.settings }.stateIn(scope, SharingStarted.Eagerly, _state.value.settings)

    private var saveJob: Job? = null

    private fun load(): LibraryState {
        val loaded = runCatching { Net.json.decodeFromString(LibraryState.serializer(), file.readText()) }.getOrNull() ?: return LibraryState()
        return prune(loaded)
    }

    /** Drops cached track entries nothing refers to any more. */
    private fun prune(s: LibraryState): LibraryState {
        val referenced = HashSet<String>()
        referenced += s.liked
        s.playlists.forEach { referenced += it.trackIds }
        referenced += s.downloads.keys
        s.history.forEach { referenced += it.trackId }
        return s.copy(tracks = s.tracks.filterKeys { it in referenced })
    }

    private fun update(block: (LibraryState) -> LibraryState) {
        _state.update(block)
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(500)
            writeAtomic(file, Net.json.encodeToString(LibraryState.serializer(), _state.value))
        }
    }

    private fun writeAtomic(target: File, text: String) {
        runCatching {
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                target.writeText(text)
                tmp.delete()
            }
        }
    }

    fun track(id: String): Track? = _state.value.tracks[id]
    fun tracks(ids: List<String>): List<Track> = ids.mapNotNull { _state.value.tracks[it] }

    // ---- Likes ----
    fun isLiked(id: String) = id in _state.value.liked

    fun toggleLike(track: Track): Boolean {
        val nowLiked = !isLiked(track.id)
        update { s ->
            if (nowLiked) s.copy(liked = listOf(track.id) + s.liked, tracks = s.tracks + (track.id to track))
            else s.copy(liked = s.liked - track.id)
        }
        return nowLiked
    }

    // ---- Playlists ----
    fun createPlaylist(name: String, tracks: List<Track> = emptyList(), description: String = ""): String {
        val id = UUID.randomUUID().toString()
        update { s ->
            s.copy(
                playlists = listOf(Playlist(id, name.trim().ifBlank { "My playlist" }, description, tracks.map { it.id }.distinct())) + s.playlists,
                tracks = s.tracks + tracks.associateBy { it.id },
            )
        }
        return id
    }

    fun renamePlaylist(id: String, name: String, description: String) = update { s ->
        s.copy(playlists = s.playlists.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }, description = description, updatedAt = now()) else it })
    }

    fun deletePlaylist(id: String) = update { s -> s.copy(playlists = s.playlists.filterNot { it.id == id }) }

    /** Returns how many tracks were actually added (duplicates are skipped). */
    fun addToPlaylist(id: String, tracks: List<Track>): Int {
        var added = 0
        update { s ->
            s.copy(
                playlists = s.playlists.map { p ->
                    if (p.id != id) p else {
                        val fresh = tracks.map { it.id }.distinct().filterNot { it in p.trackIds }
                        added = fresh.size
                        p.copy(trackIds = p.trackIds + fresh, updatedAt = now())
                    }
                },
                tracks = s.tracks + tracks.associateBy { it.id },
            )
        }
        return added
    }

    fun removeFromPlaylist(id: String, trackId: String) = update { s ->
        s.copy(playlists = s.playlists.map { if (it.id == id) it.copy(trackIds = it.trackIds - trackId, updatedAt = now()) else it })
    }

    fun movePlaylistTrack(id: String, from: Int, to: Int) = update { s ->
        s.copy(playlists = s.playlists.map { p ->
            if (p.id != id || from !in p.trackIds.indices || to !in p.trackIds.indices) p
            else p.copy(trackIds = p.trackIds.toMutableList().apply { add(to, removeAt(from)) }, updatedAt = now())
        })
    }

    // ---- Artists / stations / saved playlists ----
    fun isFollowing(artistId: String) = _state.value.followedArtists.any { it.id == artistId }

    fun toggleFollow(artist: Artist) = update { s ->
        if (s.followedArtists.any { it.id == artist.id }) s.copy(followedArtists = s.followedArtists.filterNot { it.id == artist.id })
        else s.copy(followedArtists = listOf(artist) + s.followedArtists)
    }

    fun isFavoriteStation(id: String) = _state.value.favoriteStations.any { it.id == id }

    fun toggleFavoriteStation(station: Station) = update { s ->
        if (s.favoriteStations.any { it.id == station.id }) s.copy(favoriteStations = s.favoriteStations.filterNot { it.id == station.id })
        else s.copy(favoriteStations = listOf(station) + s.favoriteStations)
    }

    fun isSavedPlaylist(id: String) = _state.value.savedPlaylists.any { it.id == id }

    fun toggleSavedPlaylist(p: RemotePlaylist) = update { s ->
        if (s.savedPlaylists.any { it.id == p.id }) s.copy(savedPlaylists = s.savedPlaylists.filterNot { it.id == p.id })
        else s.copy(savedPlaylists = listOf(p) + s.savedPlaylists)
    }

    // ---- Podcasts and audiobooks ----
    fun isFollowingShow(id: String) = _state.value.shows.any { it.id == id }

    fun toggleShow(show: Show): Boolean {
        val following = !isFollowingShow(show.id)
        update { s ->
            if (following) s.copy(shows = listOf(show.copy(description = show.description.take(600))) + s.shows)
            else s.copy(shows = s.shows.filterNot { it.id == show.id })
        }
        return following
    }

    // ---- History ----
    fun recordPlay(track: Track, listenedMs: Long) {
        if (!_state.value.settings.saveHistory) return
        val event = PlayEvent(track.id, track.title, track.artist, track.artworkUrl, now(), listenedMs, track.source, track.genre)
        update { s -> s.copy(history = (listOf(event) + s.history).take(MAX_HISTORY), tracks = s.tracks + (track.id to track)) }
    }

    fun clearHistory() = update { s -> s.copy(history = emptyList()) }

    /** Distinct tracks, most recently played first. */
    fun recentTracks(limit: Int = 50): List<Track> {
        val s = _state.value
        return s.history.asSequence().map { it.trackId }.distinct().mapNotNull { s.tracks[it] }.take(limit).toList()
    }

    fun mostPlayed(limit: Int = 50, sinceMs: Long = 0): List<Pair<Track, Int>> {
        val s = _state.value
        return s.history.filter { it.at >= sinceMs }.groupingBy { it.trackId }.eachCount()
            .entries.sortedByDescending { it.value }
            .mapNotNull { (id, count) -> s.tracks[id]?.let { it to count } }
            .take(limit)
    }

    // ---- Search history ----
    fun addSearch(q: String) {
        val query = q.trim()
        if (query.length < 2) return
        update { s -> s.copy(searchHistory = (listOf(query) + s.searchHistory.filterNot { it.equals(query, true) }).take(20)) }
    }

    fun removeSearch(q: String) = update { s -> s.copy(searchHistory = s.searchHistory - q) }
    fun clearSearchHistory() = update { s -> s.copy(searchHistory = emptyList()) }

    // ---- Downloads ----
    fun setDownload(track: Track, info: DownloadInfo) = update { s ->
        s.copy(downloads = s.downloads + (track.id to info), tracks = s.tracks + (track.id to track))
    }

    fun removeDownload(trackId: String) = update { s -> s.copy(downloads = s.downloads - trackId) }

    // ---- Settings ----
    fun updateSettings(block: (AppSettings) -> AppSettings) = update { s -> s.copy(settings = block(s.settings)) }

    // ---- Backup & restore ----

    /** Everything worth backing up. Sign-ins, API keys and downloaded files (which can't move phones) stay out. */
    fun backupState(): LibraryState {
        val s = _state.value
        return prune(
            s.copy(
                downloads = emptyMap(),
                settings = s.settings.withoutCredentials(),
            ),
        )
    }

    /**
     * Adds a backup to the library without removing anything already here. Settings are taken from
     * the backup, except this phone's sign-in details. Returns what was new.
     */
    fun restore(b: LibraryState): BackupSummary {
        var added = BackupSummary()
        update { s ->
            val backupPlaylists = b.playlists.associateBy { it.id }
            val myIds = s.playlists.map { it.id }.toHashSet()
            // Same playlist in both: keep whichever was edited last.
            val playlists = s.playlists.map { p -> backupPlaylists[p.id]?.takeIf { it.updatedAt > p.updatedAt } ?: p } +
                b.playlists.filter { it.id !in myIds }
            val history = (s.history + b.history)
                .distinctBy { it.trackId to it.at }
                .sortedByDescending { it.at }
                .take(MAX_HISTORY)
            added = BackupSummary(
                playlists = b.playlists.count { it.id !in myIds },
                liked = b.liked.count { it !in s.liked },
                plays = history.size - s.history.size.coerceAtMost(history.size),
            )
            val mine = s.settings
            prune(
                s.copy(
                    tracks = b.tracks + s.tracks,
                    liked = (s.liked + b.liked).distinct(),
                    playlists = playlists,
                    followedArtists = (s.followedArtists + b.followedArtists).distinctBy { it.id },
                    favoriteStations = (s.favoriteStations + b.favoriteStations).distinctBy { it.id },
                    savedPlaylists = (s.savedPlaylists + b.savedPlaylists).distinctBy { it.id },
                    shows = (s.shows + b.shows).distinctBy { it.id },
                    history = history,
                    searchHistory = (s.searchHistory + b.searchHistory).distinctBy { it.lowercase() }.take(20),
                    settings = b.settings.copy(
                        spotifyClientId = mine.spotifyClientId,
                        youtubeApiKey = mine.youtubeApiKey,
                        ytClientId = mine.ytClientId,
                        ytClientSecret = mine.ytClientSecret,
                    ),
                ),
            )
        }
        return added
    }

    // ---- Queue persistence (used by the playback service) ----
    fun saveQueue(q: SavedQueue) {
        scope.launch(Dispatchers.IO) { writeAtomic(queueFile, Net.json.encodeToString(SavedQueue.serializer(), q)) }
    }

    fun loadQueue(): SavedQueue? =
        runCatching { Net.json.decodeFromString(SavedQueue.serializer(), queueFile.readText()) }.getOrNull()

    private fun now() = System.currentTimeMillis()

    companion object {
        const val MAX_HISTORY = 4000
    }
}
