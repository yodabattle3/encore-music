package com.encore.music.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.encore.music.EncoreApp
import com.encore.music.data.Artist
import com.encore.music.data.LibraryState
import com.encore.music.data.RemotePlaylist
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.encore.music.data.YtVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.UnknownHostException

/** Extra context for the song options sheet. */
data class MenuContext(val playlistId: String? = null, val queueIndex: Int? = null)

/** Navigation and shared UI actions available to every screen. */
class UiActions(
    val app: EncoreApp,
    private val nav: NavHostController,
    val showTrackMenu: (Track, MenuContext?) -> Unit,
    val showAddToPlaylist: (List<Track>) -> Unit,
    val openPlayer: () -> Unit,
    val closePlayer: () -> Unit,
) {
    private fun go(route: String) {
        closePlayer()
        nav.navigate(route) { launchSingleTop = true }
    }

    fun back() = nav.popBackStack()

    fun openArtist(track: Track) {
        when (track.source) {
            Source.AUDIUS -> track.artistId?.let { go("artist/${Uri.encode(it)}") }
            Source.LOCAL -> go("local/artist/${Uri.encode(track.artist)}")
            Source.RADIO -> Unit
            Source.PODCAST -> track.artistId?.let { openShow(it) }
        }
    }

    fun openShow(id: String) = go("show/${Uri.encode(id)}")
    fun openPodcasts() = go("podcasts")
    fun openMix(id: String) = go("mix/${Uri.encode(id)}")
    fun openWrapped() = go("wrapped")

    fun openArtist(artist: Artist) {
        if (artist.id.startsWith("local:")) go("local/artist/${Uri.encode(artist.name)}")
        else go("artist/${Uri.encode(artist.id)}")
    }

    fun openPlaylist(id: String) = go("playlist/${Uri.encode(id)}")
    fun openRemotePlaylist(p: RemotePlaylist) = go("remote/${Uri.encode(p.id)}")
    fun openGenre(genre: String) = go("browse/genre/${Uri.encode(genre)}")
    fun openMood(label: String) = go("browse/mood/${Uri.encode(label)}")
    fun openCollection(kind: String) = go("collection/$kind")
    fun openAlbum(name: String) = go("local/album/${Uri.encode(name)}")
    fun openStats() = go("stats")
    fun openSettings() = go("settings")
    fun openEqualizer() = go("equalizer")
    fun openSearch() = go("search")
    fun openSpotify() = go("spotify")
    fun openSpotifyPlaylist(id: String) = go("spotify/playlist/${Uri.encode(id)}")
    fun openYouTube() = go("youtube")
    fun openYouTubePlaylist(id: String) = go("youtube/playlist/${Uri.encode(id)}")

    /** Plays YouTube songs inside Encore, on the YouTube player screen. */
    fun playYouTube(videos: List<YtVideo>, index: Int, title: String?, shuffle: Boolean = false) {
        if (videos.isEmpty()) return
        app.youtubeQueue.start(videos, index, title, shuffle)
        go("ytplayer")
    }

    /** Opens the full YouTube player from the docked one. */
    fun openYtPlayer() = go("ytplayer")
    fun openImport(link: String = "") = go("import?link=${Uri.encode(link)}")
}

val LocalActions = staticCompositionLocalOf<UiActions> { error("UiActions not provided") }
val LocalLibrary = compositionLocalOf { LibraryState() }
val LocalNowPlayingId = compositionLocalOf<String?> { null }
val LocalDownloadProgress = compositionLocalOf<Map<String, Float>> { emptyMap() }

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

@Suppress("UNCHECKED_CAST")
fun <T> Load<T>.valueOrNull(): T? = (this as? Load.Ok<T>)?.value

fun friendlyError(e: Throwable): String = when (e) {
    is UnknownHostException -> "You're offline, or the music service can't be reached."
    is IOException -> "Connection problem. Pull down or tap retry."
    else -> e.message ?: "Something went wrong."
}

/** Loads data once per screen instance and keeps it across recomposition and navigation. */
class LoadViewModel<T>(private val loader: suspend () -> T) : ViewModel() {
    private val _state = MutableStateFlow<Load<T>>(Load.Loading)
    val state: StateFlow<Load<T>> = _state.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    init {
        reload(initial = true)
    }

    fun reload(initial: Boolean = false) {
        viewModelScope.launch {
            if (initial || _state.value !is Load.Ok) _state.value = Load.Loading else _refreshing.value = true
            val previous = _state.value
            val result = runCatching { loader() }
            val next: Load<T> = result.fold(
                onSuccess = { Load.Ok(it) },
                onFailure = { e -> if (!initial && previous is Load.Ok<T>) previous else Load.Err(friendlyError(e)) },
            )
            _state.value = next
            _refreshing.value = false
        }
    }
}

fun shareTrack(context: Context, track: Track) {
    val text = buildString {
        append(track.title)
        if (track.artist.isNotBlank()) append(" — ").append(track.artist)
        when {
            track.permalink != null -> append("\n").append(track.permalink)
            track.isLive -> append("\n").append(track.streamUrl)
        }
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatTotal(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}

fun formatCount(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> "%.1fK".format(n / 1_000.0).replace(".0K", "K")
    else -> n.toString()
}
