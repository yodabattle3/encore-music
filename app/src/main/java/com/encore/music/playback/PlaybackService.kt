package com.encore.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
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
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.encore.music.EncoreApp
import com.encore.music.MainActivity
import com.encore.music.data.Net
import com.encore.music.data.Recommender
import com.encore.music.data.SavedQueue
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Owns the player. Runs in the background with a media notification and lock-screen controls,
 * and handles fades, the sleep timer, autoplay, listening history and queue restore.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var app: EncoreApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var currentTrack: Track? = null
    private var listenedMs = 0L
    private var consecutiveErrors = 0
    private var fetchingAutoplay = false
    private var queueDirty = false

    override fun onCreate() {
        super.onCreate()
        app = application as EncoreApp
        val settings = app.library.settings.value

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Net.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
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
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        observeSettings()
        startTicker()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 || p.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        flushListen()
        saveQueue()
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
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            flushListen()
            currentTrack = mediaItem?.let(MediaItems::track)
            queueDirty = true
            maybeAutoplay()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                queueDirty = true
                maybeAutoplay()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) consecutiveErrors = 0 else saveQueue()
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
                val params = PlaybackParameters(s.speed.coerceIn(0.25f, 3f), s.pitch.coerceIn(0.25f, 3f))
                if (player.playbackParameters != params) player.playbackParameters = params
                app.effects.apply(s)
            }
        }
    }

    private fun startTicker() {
        scope.launch {
            var lastSave = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(TICK_MS)
                if (player.isPlaying) listenedMs += TICK_MS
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
        if (ms >= threshold) app.library.recordPlay(track, ms)
    }

    /** Keeps the music going with similar songs when the queue is about to run out. */
    private fun maybeAutoplay() {
        if (!app.library.settings.value.autoplay || fetchingAutoplay) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF) return
        val count = player.mediaItemCount
        val index = player.currentMediaItemIndex
        if (count == 0 || index < count - 2) return
        val seed = player.currentMediaItem?.let(MediaItems::track) ?: return
        if (seed.isLive) return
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

    private inner class SessionCallback : MediaSession.Callback {
        /** Items from controllers can arrive without their URI, so restore it from the request metadata. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val uri = item.requestMetadata.mediaUri
                if (item.localConfiguration == null && uri != null) item.buildUpon().setUri(uri).build() else item
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    private companion object {
        const val TICK_MS = 200L
        const val SLEEP_FADE_MS = 20_000L
    }
}
