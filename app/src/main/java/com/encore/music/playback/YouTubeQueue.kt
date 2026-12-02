package com.encore.music.playback

import com.encore.music.data.YtVideo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What Encore's built-in YouTube player is working through. */
data class YtQueue(
    val videos: List<YtVideo>,
    val index: Int,
    val title: String?,
    val shuffle: Boolean = false,
    /** Songs YouTube won't play outside its own apps, so the player skips them. */
    val blocked: Set<String> = emptySet(),
) {
    val current: YtVideo? get() = videos.getOrNull(index)
    val hasNext: Boolean get() = index < videos.lastIndex
    val hasPrevious: Boolean get() = index > 0
}

/**
 * The queue for YouTube songs. They play through YouTube's official embedded player (shown on the
 * YouTube player screen) rather than Encore's audio engine, so they keep their own queue.
 */
class YouTubeQueue {
    private val _state = MutableStateFlow<YtQueue?>(null)
    val state: StateFlow<YtQueue?> = _state.asStateFlow()

    fun start(videos: List<YtVideo>, index: Int, title: String?, shuffle: Boolean = false) {
        if (videos.isEmpty()) return
        val start = index.coerceIn(0, videos.lastIndex)
        val ordered = if (shuffle) {
            val first = videos[start]
            listOf(first) + (videos - first).shuffled()
        } else {
            videos
        }
        _state.value = YtQueue(ordered, if (shuffle) 0 else start, title, shuffle)
    }

    fun next(): Boolean {
        val q = _state.value ?: return false
        val target = (q.index + 1 until q.videos.size).firstOrNull { q.videos[it].id !in q.blocked } ?: return false
        _state.value = q.copy(index = target)
        return true
    }

    fun previous() {
        _state.update { q -> q?.copy(index = (q.index - 1).coerceAtLeast(0)) }
    }

    fun skipTo(index: Int) {
        _state.update { q -> q?.copy(index = index.coerceIn(0, q.videos.lastIndex)) }
    }

    fun toggleShuffle() {
        val q = _state.value ?: return
        val current = q.current ?: return
        val rest = q.videos.filterIndexed { i, _ -> i != q.index }
        _state.value = if (q.shuffle) {
            q.copy(shuffle = false)
        } else {
            q.copy(videos = q.videos.take(q.index) + current + rest.drop(q.index).shuffled(), shuffle = true)
        }
    }

    @Volatile private var lastPosition: Pair<String, Float>? = null

    /** Remembers where a song got to, so reopening the player (or rotating) carries on from there. */
    fun rememberPosition(id: String, seconds: Float) {
        lastPosition = id to seconds
    }

    fun resumePosition(id: String): Float =
        lastPosition?.takeIf { it.first == id }?.second?.let { (it - 1f).coerceAtLeast(0f) } ?: 0f

    fun markBlocked(id: String) {
        _state.update { q -> q?.copy(blocked = q.blocked + id) }
    }

    fun clear() {
        _state.value = null
    }
}
