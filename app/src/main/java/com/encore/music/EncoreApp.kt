package com.encore.music

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.encore.music.data.Net
import androidx.media3.common.MediaItem
import com.encore.music.data.Downloads
import com.encore.music.data.Library
import com.encore.music.data.ListenPositions
import com.encore.music.data.LocalMusic
import com.encore.music.data.Spotify
import com.encore.music.data.Support
import com.encore.music.data.Updater
import com.encore.music.data.YouTube
import com.encore.music.data.Track
import com.encore.music.playback.AudioEffects
import com.encore.music.playback.MediaItems
import com.encore.music.playback.PlayerConnection
import com.encore.music.playback.YouTubeQueue
import com.encore.music.playback.YtHandoff
import com.encore.music.data.EpisodeCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class EncoreApp : Application(), ImageLoaderFactory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var library: Library
        private set
    lateinit var downloads: Downloads
        private set
    /** Where you stopped in podcast episodes and audiobook chapters. */
    lateinit var positions: ListenPositions
        private set
    /** Mixes shown on the home screen, so opening one shows the same songs. */
    val mixes = MutableStateFlow<List<com.encore.music.data.Mix>>(emptyList())
    lateinit var player: PlayerConnection
        private set
    lateinit var spotify: Spotify
        private set
    lateinit var youtube: YouTube
        private set
    lateinit var updater: Updater
        private set
    lateinit var support: Support
        private set
    val effects = AudioEffects()
    /** A home-screen shortcut the user tapped, waiting for the UI to act on it. */
    val pendingShortcut = MutableStateFlow<String?>(null)
    /** Songs waiting for the built-in YouTube player. */
    val youtubeQueue = YouTubeQueue()
    /** Carries YouTube songs on in Encore's own player when the screen turns off. */
    lateinit var ytHandoff: YtHandoff
        private set

    private val _localTracks = MutableStateFlow<List<Track>?>(null)
    /** Music files on the device; null until scanned. */
    val localTracks: StateFlow<List<Track>?> = _localTracks.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        library = Library(this, appScope)
        downloads = Downloads(this, library, appScope)
        positions = ListenPositions(this, appScope)
        player = PlayerConnection(this)
        spotify = Spotify(this, library)
        youtube = YouTube(this, library)
        updater = Updater(this)
        support = Support(this, library)
        ytHandoff = YtHandoff(this)
        refreshLocal()
        autoDownloadLikes()
        appScope.launch { youtubeQueue.state.collect { ytHandoff.prepare(it) } }
        EpisodeCheck.schedule(this, library.settings.value)
    }

    /** When the setting is on, songs you like are saved for offline listening. */
    private fun autoDownloadLikes() {
        appScope.launch {
            var previous: Set<String>? = null
            library.state.map { it.liked }.distinctUntilChanged().collect { liked ->
                val before = previous
                previous = liked.toSet()
                if (before == null || !library.settings.value.autoDownloadLiked) return@collect
                val tracks = library.state.value.tracks
                liked.filter { it !in before }.mapNotNull { tracks[it] }.forEach(downloads::download)
            }
        }
    }

    /** Images load through the same client, so they also get the DNS fallback. */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this).okHttpClient(Net.client).crossfade(true).build()

    fun refreshLocal() {
        if (!LocalMusic.hasPermission(this)) return
        appScope.launch { _localTracks.value = LocalMusic.scan(this@EncoreApp) }
    }

    suspend fun localLibrary(): List<Track> =
        _localTracks.value ?: LocalMusic.scan(this).also { _localTracks.value = it }

    /** Scans again, so music files added since the app opened are found. */
    suspend fun rescanLocal(): List<Track> =
        if (LocalMusic.hasPermission(this)) LocalMusic.scan(this).also { _localTracks.value = it } else emptyList()

    /** Plays a downloaded copy when one exists, otherwise streams. */
    fun mediaItemFor(track: Track): MediaItem =
        MediaItems.build(track, downloads.localUri(track.id) ?: track.streamUrl)
}
