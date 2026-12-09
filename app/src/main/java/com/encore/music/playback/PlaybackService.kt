package com.encore.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.encore.music.EncoreApp
import com.encore.music.MainActivity
import com.encore.music.data.Net
import com.encore.music.data.Recommender
import com.encore.music.data.SavedQueue
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.encore.music.widget.WidgetUpdater
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Owns the player. Runs in the background with a media notification and lock-screen controls,
 * and handles fades, the sleep timer, autoplay, listening history and queue restore.
 * It is also a media library, so Android Auto can browse, search and play the user's music.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private lateinit var app: EncoreApp
    private lateinit var browse: BrowseTree
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var currentTrack: Track? = null
    private var listenedMs = 0L
    private var consecutiveErrors = 0
    private var fetchingAutoplay = false
    private var queueDirty = false

    override fun onCreate() {
        super.onCreate()
        app = application as EncoreApp
        browse = BrowseTree(app)
        val settings = app.library.settings.value

        // Shared OkHttp client: falls back to secure DNS when the phone's DNS fails.
        val http = OkHttpDataSource.Factory(Net.client).setUserAgent(Net.USER_AGENT)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(settings.pauseOnDisconnect)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val audioSessionId = (getSystemService(AUDIO_SERVICE) as AudioManager).generateAudioSessionId()
        player.audioSessionId = audioSessionId
        app.effects.attach(audioSessionId, settings)

        restoreQueue()
        player.addListener(listener)

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            .build()
        updateLikeButton()

        observeSettings()
        observeLikes()
        startTicker()
        updateWidget()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 || p.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        flushListen()
        saveQueue()
        updateWidget(paused = true)
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        app.effects.release()
        super.onDestroy()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                )
            ) updateWidget()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // An episode or chapter that played to its end counts as finished.
            currentTrack?.takeIf { it.isSpoken && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO }
                ?.let { app.positions.markFinished(it) }
            flushListen()
            currentTrack = mediaItem?.let(MediaItems::track)
            // Podcasts and audiobooks carry on where you left off.
            currentTrack?.takeIf { it.isSpoken && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT }?.let { t ->
                val at = app.positions.resumeAt(t.id)
                if (at > 0) player.seekTo(at)
            }
            applySpeed()
            updateLikeButton()
            queueDirty = true
            maybeAutoplay()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) currentTrack?.takeIf { it.isSpoken }?.let { app.positions.markFinished(it) }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                queueDirty = true
                maybeAutoplay()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) consecutiveErrors = 0 else {
                saveQueue()
                saveSpokenPosition()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                SleepTimer.state.value == SleepTimer.State.EndOfTrack
            ) {
                SleepTimer.cancel()
                player.pauseAtEndOfMediaItems = false
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Skip past broken streams, but stop after a few in a row (e.g. when offline).
            consecutiveErrors++
            if (consecutiveErrors < 4 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    private fun observeSettings() {
        scope.launch {
            app.library.settings.collect { s ->
                player.skipSilenceEnabled = s.skipSilence
                player.setHandleAudioBecomingNoisy(s.pauseOnDisconnect)
                applySpeed()
                app.effects.apply(s)
            }
        }
    }

    /** Music uses the speed and pitch settings; podcasts and audiobooks have their own speed. */
    private fun applySpeed() {
        val s = app.library.settings.value
        val spoken = player.currentMediaItem?.let(MediaItems::track)?.isSpoken == true
        val params = if (spoken) PlaybackParameters(s.spokenSpeed.coerceIn(0.5f, 3f), 1f)
        else PlaybackParameters(s.speed.coerceIn(0.25f, 3f), s.pitch.coerceIn(0.25f, 3f))
        if (player.playbackParameters != params) player.playbackParameters = params
    }

    private fun saveSpokenPosition() {
        if (!::player.isInitialized) return
        val track = player.currentMediaItem?.let(MediaItems::track)?.takeIf { it.isSpoken } ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        app.positions.save(track, player.currentPosition, duration)
    }

    // ---- Like button on the lock screen, notification and in the car ----

    private val likeCommand = SessionCommand(CMD_TOGGLE_LIKE, Bundle.EMPTY)
    private val back10Command = SessionCommand(CMD_BACK_10, Bundle.EMPTY)
    private val forward30Command = SessionCommand(CMD_FORWARD_30, Bundle.EMPTY)

    private fun observeLikes() {
        scope.launch {
            app.library.state.map { it.liked }.distinctUntilChanged().collect { updateLikeButton() }
        }
    }

    /**
     * Shows a heart next to the media controls, filled when the current song is liked. Podcasts and
     * audiobooks get 10-second back and 30-second forward buttons instead.
     */
    private fun updateLikeButton() {
        val s = session ?: return
        val track = player.currentMediaItem?.let(MediaItems::track)
        val buttons: ImmutableList<CommandButton> = if (track != null && track.isSpoken) {
            ImmutableList.of(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
                    .setDisplayName("Back 10 seconds")
                    .setSessionCommand(back10Command)
                    .build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
                    .setDisplayName("Forward 30 seconds")
                    .setSessionCommand(forward30Command)
                    .build(),
            )
        } else if (track == null || track.isLive) {
            ImmutableList.of()
        } else {
            val liked = app.library.isLiked(track.id)
            ImmutableList.of(
                CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                    .setDisplayName(if (liked) "Unlike" else "Like")
                    .setSessionCommand(likeCommand)
                    .build(),
            )
        }
        @Suppress("DEPRECATION")
        s.setCustomLayout(buttons)
    }

    private fun startTicker() {
        scope.launch {
            var lastSave = SystemClock.elapsedRealtime()
            var lastPosition = lastSave
            while (isActive) {
                delay(TICK_MS)
                if (player.isPlaying) listenedMs += TICK_MS
                if (player.isPlaying && SystemClock.elapsedRealtime() - lastPosition > 5_000) {
                    lastPosition = SystemClock.elapsedRealtime()
                    saveSpokenPosition()
                }
                applyVolume()
                checkSleepTimer()
                val now = SystemClock.elapsedRealtime()
                if (queueDirty || (player.isPlaying && now - lastSave > 15_000)) {
                    if (now - lastSave > 1_000) {
                        lastSave = now
                        saveQueue()
                    }
                }
            }
        }
    }

    /** Fades in/out around track changes and fades out before the sleep timer ends. */
    private fun applyVolume() {
        var v = 1f
        val fadeMs = app.library.settings.value.fadeSeconds * 1000L
        if (fadeMs > 0 && player.isPlaying && !player.isCurrentMediaItemLive) {
            val duration = player.duration
            val position = player.currentPosition
            if (duration != C.TIME_UNSET && duration > fadeMs * 3) {
                val remaining = duration - position
                if (remaining < fadeMs && player.hasNextMediaItem()) v = min(v, remaining.toFloat() / fadeMs)
                if (position < fadeMs) v = min(v, 0.1f + 0.9f * position.toFloat() / fadeMs)
            }
        }
        val timer = SleepTimer.state.value
        if (timer is SleepTimer.State.At) {
            val left = timer.endAt - System.currentTimeMillis()
            if (left < SLEEP_FADE_MS) v = min(v, max(0f, left.toFloat() / SLEEP_FADE_MS))
        }
        v = v.coerceIn(0f, 1f)
        if (abs(player.volume - v) > 0.005f) player.volume = v
    }

    private fun checkSleepTimer() {
        when (val timer = SleepTimer.state.value) {
            is SleepTimer.State.At -> if (System.currentTimeMillis() >= timer.endAt) {
                player.pause()
                SleepTimer.cancel()
                player.volume = 1f
            }
            SleepTimer.State.EndOfTrack -> if (!player.pauseAtEndOfMediaItems) player.pauseAtEndOfMediaItems = true
            SleepTimer.State.Off -> if (player.pauseAtEndOfMediaItems) player.pauseAtEndOfMediaItems = false
        }
    }

    private fun flushListen() {
        val track = currentTrack ?: return
        val ms = listenedMs
        listenedMs = 0
        val threshold = if (track.isLive) 60_000L else min(30_000L, max(10_000L, track.durationMs / 2))
        if (ms >= threshold) {
            app.library.recordPlay(track, ms)
            if (app.library.settings.value.autoDownloadPlayed && track.source == Source.AUDIUS) app.downloads.download(track)
        }
    }

    /** Keeps the music going with similar songs when the queue is about to run out. */
    private fun maybeAutoplay() {
        if (!app.library.settings.value.autoplay || fetchingAutoplay) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF) return
        val count = player.mediaItemCount
        val index = player.currentMediaItemIndex
        if (count == 0 || index < count - 2) return
        val seed = player.currentMediaItem?.let(MediaItems::track) ?: return
        if (seed.isLive || seed.isSpoken) return
        fetchingAutoplay = true
        scope.launch {
            try {
                val existing = (0 until player.mediaItemCount)
                    .map { MediaItems.trackId(player.getMediaItemAt(it).mediaId) }.toSet()
                val local = if (seed.source == Source.LOCAL) app.localLibrary() else emptyList()
                val more = runCatching { Recommender.radioFor(seed, local, existing, 20) }.getOrDefault(emptyList())
                if (more.isNotEmpty()) player.addMediaItems(more.map(app::mediaItemFor))
            } finally {
                delay(3_000)
                fetchingAutoplay = false
            }
        }
    }

    private fun restoreQueue() {
        val q = app.library.loadQueue() ?: return
        if (q.tracks.isEmpty()) return
        val index = q.index.coerceIn(0, q.tracks.lastIndex)
        val live = q.tracks[index].isLive
        player.setMediaItems(q.tracks.map(app::mediaItemFor), index, if (live) C.TIME_UNSET else q.positionMs)
        q.title?.let { player.playlistMetadata = MediaMetadata.Builder().setTitle(it).build() }
        currentTrack = q.tracks[index]
        // Deliberately not prepared: nothing streams until the user presses play.
    }

    private fun saveQueue() {
        if (!::player.isInitialized) return
        queueDirty = false
        val count = player.mediaItemCount
        val tracks = (0 until count).map { MediaItems.track(player.getMediaItemAt(it)) }
        app.library.saveQueue(
            SavedQueue(
                tracks = tracks,
                index = player.currentMediaItemIndex,
                positionMs = player.currentPosition,
                title = player.playlistMetadata.title?.toString(),
            ),
        )
    }

    /** Pushes the current song and play state to the home-screen widgets. */
    private fun updateWidget(paused: Boolean = false) {
        if (!::player.isInitialized) return
        val track = player.currentMediaItem?.let(MediaItems::track)
        val playing = !paused && player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED
        WidgetUpdater.update(
            this,
            WidgetUpdater.State(track?.title, track?.artist, track?.artworkUrl, playing, hasQueue = track != null),
            if (paused) null else scope,
        )
    }

    /** Runs [block] in the service scope and hands Media3 a future for its result. */
    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        scope.launch {
            try {
                result.set(block())
            } catch (e: CancellationException) {
                result.cancel(false)
                throw e
            } catch (e: Throwable) {
                result.setException(e)
            }
        }
        return result
    }

    private fun pageOf(items: List<MediaItem>, page: Int, pageSize: Int): List<MediaItem> {
        val from = page.toLong() * pageSize
        if (from >= items.size) return emptyList()
        return items.subList(from.toInt(), minOf(items.size.toLong(), from + pageSize).toInt())
    }

    /** Turns requested items into playable ones: browse ids become real songs, UI items get their URI back. */
    private suspend fun resolve(items: List<MediaItem>): MutableList<MediaItem> = items.mapNotNull { item ->
        val uri = item.requestMetadata.mediaUri
        when {
            item.localConfiguration == null && uri != null -> item.buildUpon().setUri(uri).build()
            browse.isBrowseId(item.mediaId) -> browse.selection(item.mediaId)?.let { sel ->
                app.mediaItemFor(sel.tracks[sel.startIndex])
            }
            // Anything without a stream can't be played, and would crash the player if queued.
            else -> item.takeIf { it.localConfiguration != null }
        }
    }.toMutableList()

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(likeCommand)
                .add(back10Command)
                .add(forward30Command)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_TOGGLE_LIKE) {
                player.currentMediaItem?.let(MediaItems::track)?.takeIf { !it.isLive }?.let { app.library.toggleLike(it) }
                updateLikeButton()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == CMD_BACK_10) {
                player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == CMD_FORWARD_30) {
                val target = player.currentPosition + 30_000
                val length = player.duration
                player.seekTo(if (length != C.TIME_UNSET && length > 0) target.coerceAtMost(length - 1_000) else target)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val extras = Bundle().apply {
                putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            }
            val rootParams = LibraryParams.Builder().setExtras(extras).build()
            return Futures.immediateFuture(LibraryResult.ofItem(browse.root(), rootParams))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = future {
            browse.item(mediaId)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val children = browse.children(parentId)
            if (children == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            else LibraryResult.ofItemList(pageOf(children, page, pageSize), params)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            scope.launch {
                val count = runCatching { browse.search(query).size }.getOrDefault(0)
                session.notifySearchResultChanged(browser, query, count, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val items = browse.searchResultItems(query, browse.search(query))
            LibraryResult.ofItemList(pageOf(items, page, pageSize), params)
        }

        /** Items from controllers can arrive without their URI, so restore it from the request metadata. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = future { resolve(mediaItems) }

        /**
         * Picking a song in Android Auto queues its whole folder from that song; a voice request
         * ("play … on Encore") searches and plays the results. Everything else plays as sent.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            val single = mediaItems.singleOrNull()
            val query = single?.requestMetadata?.searchQuery
            val isVoice = single != null && query != null && single.localConfiguration == null && single.requestMetadata.mediaUri == null
            val picked = when {
                single == null -> null
                // A failed future leaves the current queue alone instead of clearing it.
                isVoice -> browse.voice(query.orEmpty()) ?: throw IllegalStateException("Nothing found for \"$query\"")
                browse.isBrowseId(single.mediaId) -> browse.selection(single.mediaId)
                else -> null
            }
            if (picked != null) {
                player.playlistMetadata = MediaMetadata.Builder().setTitle(picked.title).build()
                MediaSession.MediaItemsWithStartPosition(picked.tracks.map(app::mediaItemFor), picked.startIndex, C.TIME_UNSET)
            } else {
                val items = resolve(mediaItems)
                if (items.isEmpty()) {
                    MediaSession.MediaItemsWithStartPosition(items, C.INDEX_UNSET, C.TIME_UNSET)
                } else {
                    val index = if (startIndex == C.INDEX_UNSET) C.INDEX_UNSET else startIndex.coerceIn(0, items.lastIndex)
                    MediaSession.MediaItemsWithStartPosition(items, index, startPositionMs)
                }
            }
        }
    }

    private companion object {
        const val CMD_TOGGLE_LIKE = "com.encore.music.TOGGLE_LIKE"
        const val CMD_BACK_10 = "com.encore.music.BACK_10"
        const val CMD_FORWARD_30 = "com.encore.music.FORWARD_30"
        const val TICK_MS = 200L
        const val SLEEP_FADE_MS = 20_000L
    }
}
