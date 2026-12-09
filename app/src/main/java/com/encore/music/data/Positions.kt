package com.encore.music.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/** Where you stopped in a podcast episode or audiobook chapter. */
@Serializable
data class Position(
    val track: Track,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val finished: Boolean = false,
) {
    val fraction: Float
        get() = when {
            finished -> 1f
            durationMs <= 0 -> 0f
            else -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        }

    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0)
}

/** Kept in its own small file because it changes every few seconds while something plays. */
class ListenPositions(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "positions.json")
    private val serializer = MapSerializer(String.serializer(), Position.serializer())
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Map<String, Position>> = _state.asStateFlow()
    private var saveJob: Job? = null

    private fun load(): Map<String, Position> =
        runCatching { Net.json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyMap())

    operator fun get(trackId: String): Position? = _state.value[trackId]

    /** Where to start this track, or 0 to start from the beginning. */
    fun resumeAt(trackId: String): Long {
        val p = _state.value[trackId] ?: return 0
        if (p.finished || p.positionMs < 15_000) return 0
        if (p.durationMs > 0 && p.durationMs - p.positionMs < 20_000) return 0
        return (p.positionMs - 3_000).coerceAtLeast(0) // a few seconds back, to pick up the thread
    }

    fun save(track: Track, positionMs: Long, durationMs: Long) {
        if (!track.isSpoken) return
        val duration = durationMs.takeIf { it > 0 } ?: track.durationMs
        val nearEnd = duration > 0 && duration - positionMs < 30_000 && positionMs > 60_000
        put(Position(track, positionMs, duration, System.currentTimeMillis(), finished = nearEnd || this[track.id]?.finished == true && positionMs < 15_000))
    }

    fun markFinished(track: Track, finished: Boolean = true) {
        val old = this[track.id]
        put(Position(track, if (finished) old?.positionMs ?: 0 else 0, old?.durationMs ?: track.durationMs, System.currentTimeMillis(), finished))
    }

    fun clear(trackId: String) = edit { it - trackId }

    /** Started but not finished, most recent first. */
    fun inProgress(): List<Position> =
        _state.value.values.filter { !it.finished && it.positionMs >= 15_000 }.sortedByDescending { it.updatedAt }

    private fun put(p: Position) = edit { it + (p.track.id to p) }

    private fun edit(block: (Map<String, Position>) -> Map<String, Position>) {
        _state.update { old ->
            val next = block(old)
            // Keep the file small: forget the oldest entries.
            if (next.size > 600) next.entries.sortedByDescending { it.value.updatedAt }.take(500).associate { it.key to it.value } else next
        }
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(1_500)
            runCatching {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(Net.json.encodeToString(serializer, _state.value))
                if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
            }
        }
    }
}
