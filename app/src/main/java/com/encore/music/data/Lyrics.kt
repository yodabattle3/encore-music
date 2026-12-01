package com.encore.music.data

import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(
    val synced: List<LyricLine>?,
    val plain: String?,
    val instrumental: Boolean,
)

/** Free synced lyrics from LRCLIB (lrclib.net). */
object LyricsApi {
    private const val BASE = "https://lrclib.net/api"
    private val cache = HashMap<String, Lyrics?>()
    private val lrcTag = Regex("""\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)]""")

    suspend fun find(track: Track): Lyrics? {
        if (track.isLive) return null
        synchronized(cache) { if (cache.containsKey(track.id)) return cache[track.id] }
        val result = runCatching { lookup(track) }.getOrNull()
        synchronized(cache) { cache[track.id] = result }
        return result
    }

    private suspend fun lookup(track: Track): Lyrics? {
        val candidates = mutableListOf<Pair<String, String>>() // artist to title
        val title = cleanTitle(track.title)
        candidates += track.artist to title
        // Independent uploads are often titled "Artist - Song".
        if (title.contains(" - ")) {
            val (a, t) = title.split(" - ", limit = 2)
            candidates += a.trim() to cleanTitle(t)
        }
        val durationSec = track.durationMs / 1000.0

        for ((artist, t) in candidates) {
            val results = runCatching {
                Net.getJson("$BASE/search?track_name=${Net.enc(t)}&artist_name=${Net.enc(artist)}")
                    .asArr()?.mapNotNull { it.asObj() }
            }.getOrNull().orEmpty()
            pickBest(results, durationSec)?.let { return it }
        }
        val results = runCatching {
            Net.getJson("$BASE/search?q=${Net.enc("$title ${track.artist}")}").asArr()?.mapNotNull { it.asObj() }
        }.getOrNull().orEmpty()
        return pickBest(results, durationSec)
    }

    private fun pickBest(results: List<JsonObject>, durationSec: Double): Lyrics? {
        if (results.isEmpty()) return null
        val scored = results.filter { r ->
            val d = r.num("duration") ?: return@filter true
            durationSec <= 0 || abs(d - durationSec) < 8
        }.ifEmpty { if (durationSec <= 0) results else emptyList() }
        val best = scored.firstOrNull { it.str("syncedLyrics") != null }
            ?: scored.firstOrNull { it.str("plainLyrics") != null }
            ?: scored.firstOrNull()
            ?: return null
        val synced = best.str("syncedLyrics")?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
        return Lyrics(
            synced = synced,
            plain = best.str("plainLyrics"),
            instrumental = best.bool("instrumental") == true,
        )
    }

    fun parseLrc(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        lrc.lineSequence().forEach { line ->
            val tags = lrcTag.findAll(line).toList()
            if (tags.isEmpty()) return@forEach
            val text = line.substring(tags.last().range.last + 1).trim()
            tags.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: return@forEach
                val sec = m.groupValues[2].replace(':', '.').toDoubleOrNull() ?: return@forEach
                out += LyricLine(min * 60_000 + (sec * 1000).toLong(), text)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun cleanTitle(t: String): String = t
        .replace(Regex("""\s*[(\[](official|lyric|audio|video|visualizer|prod\.?|free download|out now)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*\|.*$"""), "")
        .trim()
}
