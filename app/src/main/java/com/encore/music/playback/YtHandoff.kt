package com.encore.music.playback

import android.os.SystemClock
import com.encore.music.EncoreApp
import com.encore.music.data.Importer
import com.encore.music.data.Track
import com.encore.music.data.YtVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * YouTube's player can't play with the screen off. While YouTube songs play, this quietly looks for
 * the same songs on the phone and on Audius. When the screen turns off or you leave Encore, Encore's
 * own player carries on with those copies. They stream, so nothing has to be downloaded.
 */
class YtHandoff(private val app: EncoreApp) {
    /** How many of the coming songs have a copy that plays with the screen off. */
    data class Coverage(
        val checked: Int = 0,
        val found: Int = 0,
        val total: Int = 0,
        /** Whether the song playing now has a copy; null while still looking. */
        val current: Boolean? = null,
    ) {
        val searching: Boolean get() = checked < total
    }

    private val matches = ConcurrentHashMap<String, Track>()
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val limiter = Semaphore(2)

    private val _coverage = MutableStateFlow(Coverage())
    val coverage: StateFlow<Coverage> = _coverage.asStateFlow()

    /** True once Encore's player has taken over, so the YouTube screen can step aside. */
    private val _handedOff = MutableStateFlow(false)
    val handedOff: StateFlow<Boolean> = _handedOff.asStateFlow()

    @Volatile private var playing = false
    @Volatile private var stoppedAt = 0L
    @Volatile private var positionSec = 0f
    @Volatile private var skipUntil = 0L

    fun onYouTubeState(isPlaying: Boolean) {
        if (playing && !isPlaying) stoppedAt = SystemClock.elapsedRealtime()
        playing = isPlaying
    }

    fun onPosition(seconds: Float) {
        positionSec = seconds
    }

    /** Don't take over for the next few seconds, e.g. when the user opens the song in another app. */
    fun skipNext() {
        skipUntil = SystemClock.elapsedRealtime() + 4_000
    }

    fun consume() {
        _handedOff.value = false
    }

    /** Looks ahead in the YouTube queue: the song playing now and the next ones. */
    fun prepare(q: YtQueue?) {
        if (q == null) {
            _coverage.value = Coverage()
            return
        }
        if (!app.library.settings.value.screenOffSwitch) return
        if (matches.size + missing.size > 2_000) {
            matches.clear()
            missing.clear()
        }
        val upcoming = upcoming(q)
        updateCoverage(q)
        for (v in upcoming) {
            if (matches.containsKey(v.id) || v.id in missing || !inFlight.add(v.id)) continue
            app.appScope.launch {
                limiter.withPermit {
                    val local = runCatching { app.localLibrary() }.getOrDefault(emptyList())
                    val ref = v.song
                    val found = Importer.findLocal(ref, local) ?: runCatching { Importer.findAudius(ref) }.getOrNull()
                    if (found != null) matches[v.id] = found else missing += v.id
                    inFlight -= v.id
                    updateCoverage(app.youtubeQueue.state.value)
                }
            }
        }
    }

    fun copyOf(videoId: String): Track? = matches[videoId]

    private fun upcoming(q: YtQueue): List<YtVideo> =
        q.videos.drop(q.index).filter { it.id !in q.blocked }.take(LOOKAHEAD)

    private fun updateCoverage(q: YtQueue?) {
        if (q == null) {
            _coverage.value = Coverage()
            return
        }
        val up = upcoming(q)
        val current = q.current
        _coverage.value = Coverage(
            checked = up.count { matches.containsKey(it.id) || it.id in missing },
            found = up.count { matches.containsKey(it.id) },
            total = up.size,
            current = current?.let {
                when {
                    matches.containsKey(it.id) -> true
                    it.id in missing -> false
                    else -> null
                }
            },
        )
    }

    /**
     * Called as Encore leaves the screen. If YouTube was playing, Encore's own player takes over with
     * the copies found so far. Returns true when it did.
     */
    fun leaveApp(): Boolean {
        if (SystemClock.elapsedRealtime() < skipUntil) return false
        if (!app.library.settings.value.screenOffSwitch) return false
        // YouTube's player is told to pause just before this runs, so "only just stopped" counts too.
        val wasPlaying = playing || SystemClock.elapsedRealtime() - stoppedAt < 1_000
        if (!wasPlaying) return false
        return takeOver(automatic = true)
    }

    /** Moves the rest of the YouTube queue to Encore's player. Returns false if no copies were found. */
    fun takeOver(automatic: Boolean = false): Boolean {
        val q = app.youtubeQueue.state.value ?: return false
        val current = q.current
        var startMs = 0L
        val tracks = ArrayList<Track>()
        for (v in q.videos.drop(q.index)) {
            if (v.id in q.blocked) continue
            val t = matches[v.id] ?: continue
            // Carry on mid-song only when it's clearly the same recording.
            if (tracks.isEmpty() && v.id == current?.id && sameLength(t.durationMs, v.durationMs)) {
                startMs = (positionSec * 1000).toLong()
            }
            tracks += t
        }
        val unique = tracks.distinctBy { it.id }
        if (unique.isEmpty()) {
            if (!automatic) app.player.toast("None of these songs are on Audius or your phone yet")
            return false
        }
        app.player.play(unique, 0, "${q.title ?: "YouTube"} · screen off", shuffle = false, startPositionMs = startMs)
        playing = false
        app.youtubeQueue.clear()
        _handedOff.value = true
        return true
    }

    private fun sameLength(a: Long, b: Long) = a > 0 && b > 0 && abs(a - b) <= 3_000

    private companion object {
        /** About four hours of music. */
        const val LOOKAHEAD = 60
    }
}
