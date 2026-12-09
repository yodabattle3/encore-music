package com.encore.music.playback

import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.encore.music.EncoreApp
import com.encore.music.data.Recommender
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlayerState(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    val index: Int = -1,
    val count: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queueTitle: String? = null,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
)

data class QueueEntry(val index: Int, val mediaId: String, val track: Track)

/** The UI's handle on the playback service. */
class PlayerConnection(private val app: EncoreApp) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    val queue: StateFlow<List<QueueEntry>> = _queue.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Shuffle is done by reordering the real queue, so the queue view and drag-reorder stay truthful. */
    private var shuffleOn = false
    private var originalOrder: List<String>? = null

    fun connect() {
        if (future != null) return
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val f = MediaController.Builder(app, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null) {
                future = null
                return@addListener
            }
            controller = c
            c.addListener(listener)
            sync()
            while (pending.isNotEmpty()) pending.removeFirst().invoke(c)
        }, ContextCompat.getMainExecutor(app))
    }

    fun disconnect() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync()

        override fun onPlayerError(error: PlaybackException) {
            val msg = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                -> "Can't reach the stream. Check your connection."
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                -> "This track isn't available right now."
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                -> "This stream format isn't supported."
                else -> "Couldn't play this track."
            }
            _messages.tryEmit(msg)
        }
    }

    fun toast(message: String) {
        _messages.tryEmit(message)
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else {
            pending.addLast(block)
            connect()
        }
    }

    private fun sync() {
        val c = controller ?: return
        val count = c.mediaItemCount
        val entries = (0 until count).map { i ->
            val item = c.getMediaItemAt(i)
            QueueEntry(i, item.mediaId, MediaItems.track(item))
        }
        _queue.value = entries
        val index = c.currentMediaItemIndex
        _state.value = PlayerState(
            track = entries.getOrNull(index)?.track,
            isPlaying = c.isPlaying,
            playWhenReady = c.playWhenReady,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            index = index,
            count = count,
            shuffle = shuffleOn,
            repeat = c.repeatMode,
            queueTitle = c.playlistMetadata.title?.toString(),
            hasNext = c.hasNextMediaItem(),
            hasPrevious = c.hasPreviousMediaItem(),
        )
    }

    fun positionMs(): Long = controller?.currentPosition ?: 0L
    fun bufferedMs(): Long = controller?.bufferedPosition ?: 0L
    fun durationMs(): Long {
        val d = controller?.duration ?: C.TIME_UNSET
        return if (d == C.TIME_UNSET || d <= 0) _state.value.track?.durationMs ?: 0L else d
    }

    // ---- Starting playback ----

    /**
     * Replaces the queue. [shuffle] = null keeps the current shuffle mode; [randomStart] picks a
     * random first song (used by "Shuffle play" buttons).
     */
    fun play(
        tracks: List<Track>,
        startIndex: Int = 0,
        title: String? = null,
        shuffle: Boolean? = null,
        randomStart: Boolean = false,
        startPositionMs: Long = 0L,
    ) {
        if (tracks.isEmpty()) return
        withController { c ->
            var items: List<MediaItem> = tracks.map(app::mediaItemFor)
            var start = startIndex.coerceIn(0, items.lastIndex)
            shuffleOn = shuffle ?: shuffleOn
            originalOrder = null
            if (shuffleOn && items.size > 1) {
                originalOrder = items.map { it.mediaId }
                val first = if (randomStart) items.random() else items[start]
                items = listOf(first) + items.filter { it.mediaId != first.mediaId }.shuffled()
                start = 0
            }
            val position = if (originalOrder == null && startPositionMs > 0) startPositionMs else C.TIME_UNSET
            c.setMediaItems(items, start, position)
            c.playlistMetadata = MediaMetadata.Builder().setTitle(title).build()
            c.prepare()
            c.play()
            sync()
        }
    }

    fun playNext(tracks: List<Track>) = withController { c ->
        if (c.mediaItemCount == 0) {
            play(tracks)
        } else {
            c.addMediaItems((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), tracks.map(app::mediaItemFor))
            _messages.tryEmit(if (tracks.size == 1) "Playing next" else "${tracks.size} songs will play next")
        }
    }

    fun addToQueue(tracks: List<Track>, quiet: Boolean = false) = withController { c ->
        if (c.mediaItemCount == 0) {
            play(tracks)
        } else {
            c.addMediaItems(tracks.map(app::mediaItemFor))
            if (!quiet) _messages.tryEmit(if (tracks.size == 1) "Added to queue" else "Added ${tracks.size} songs to queue")
        }
    }

    /** Song radio: plays the seed now and fills the queue with similar music. */
    fun startRadio(seed: Track) {
        play(listOf(seed), title = "${seed.title} radio", shuffle = false)
        app.appScope.launch {
            val local = if (seed.source == Source.LOCAL) app.localLibrary() else emptyList()
            val more = runCatching { Recommender.radioFor(seed, local, setOf(seed.id), 40) }.getOrDefault(emptyList())
            if (more.isNotEmpty()) addToQueue(more, quiet = true)
            else _messages.tryEmit("Couldn't find similar songs right now")
        }
    }

    // ---- Transport ----

    fun togglePlay() = withController { c ->
        val active = c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED
        if (active) {
            c.pause()
        } else {
            when (c.playbackState) {
                Player.STATE_IDLE -> c.prepare()
                Player.STATE_ENDED -> c.seekToDefaultPosition(0)
                else -> Unit
            }
            c.play()
        }
    }

    fun pause() {
        controller?.pause()
    }

    /** Starts playing whatever is queued, without pausing if it's already playing. */
    fun resume() = withController { c ->
        if (c.mediaItemCount == 0 || c.isPlaying) return@withController
        when (c.playbackState) {
            Player.STATE_IDLE -> c.prepare()
            Player.STATE_ENDED -> c.seekToDefaultPosition(0)
            else -> Unit
        }
        c.play()
    }

    fun next() = withController { c ->
        if (c.hasNextMediaItem()) c.seekToNextMediaItem()
    }

    fun previous() = withController { it.seekToPrevious() }

    fun seekTo(ms: Long) = withController { it.seekTo(ms) }

    /** Jumps back or forward within the current episode (e.g. -15 s / +30 s). */
    fun seekBy(deltaMs: Long) = withController { c ->
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        c.seekTo((c.currentPosition + deltaMs).coerceIn(0L, (duration - 1_000).coerceAtLeast(0L)))
    }

    /** Podcasts and audiobooks always play in order, whatever the shuffle setting. */
    fun playSpoken(tracks: List<Track>, startIndex: Int, title: String?) = play(tracks, startIndex, title, shuffle = false)

    fun setSpokenSpeed(speed: Float) = app.library.updateSettings { it.copy(spokenSpeed = speed) }

    fun skipTo(index: Int) = withController { c ->
        if (index !in 0 until c.mediaItemCount) return@withController
        c.seekToDefaultPosition(index)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() = withController { c ->
        shuffleOn = !shuffleOn
        val count = c.mediaItemCount
        if (count < 2) {
            originalOrder = null
            sync()
            return@withController
        }
        val current = c.currentMediaItemIndex
        val items = (0 until count).map { c.getMediaItemAt(it) }
        if (shuffleOn) {
            originalOrder = items.map { it.mediaId }
            val others = items.filterIndexed { i, _ -> i != current }.shuffled()
            replaceAround(c, current, emptyList(), others)
        } else {
            val order = originalOrder
            originalOrder = null
            if (order != null) {
                val byId = items.associateBy { it.mediaId }
                val known = order.toHashSet()
                val ordered = order.mapNotNull { byId[it] } + items.filter { it.mediaId !in known }
                val currentId = items[current].mediaId
                val ci = ordered.indexOfFirst { it.mediaId == currentId }.coerceAtLeast(0)
                replaceAround(c, current, ordered.subList(0, ci), ordered.subList(ci + 1, ordered.size))
            }
        }
        sync()
    }

    /** Rebuilds the queue around the playing item without interrupting it. */
    private fun replaceAround(c: MediaController, current: Int, before: List<MediaItem>, after: List<MediaItem>) {
        if (current + 1 < c.mediaItemCount) c.removeMediaItems(current + 1, c.mediaItemCount)
        if (current > 0) c.removeMediaItems(0, current)
        if (before.isNotEmpty()) c.addMediaItems(0, before)
        if (after.isNotEmpty()) c.addMediaItems(after)
    }

    // ---- Queue editing ----

    fun removeAt(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    fun move(from: Int, to: Int) = withController { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
    }

    fun clearUpNext() = withController { c ->
        val i = c.currentMediaItemIndex
        if (i + 1 < c.mediaItemCount) c.removeMediaItems(i + 1, c.mediaItemCount)
    }

    // ---- Sound ----

    fun setSpeed(speed: Float, pitch: Float) = app.library.updateSettings { it.copy(speed = speed, pitch = pitch) }
}
