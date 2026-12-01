package com.encore.music.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Community-run internet radio directory (radio-browser.info). No key required. */
object RadioApi {
    private val servers = listOf(
        "https://de1.api.radio-browser.info",
        "https://de2.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
    )
    @Volatile private var serverIndex = 0

    val TAGS = listOf(
        "pop", "rock", "lofi", "jazz", "hiphop", "electronic", "chillout", "classical",
        "dance", "80s", "90s", "country", "rnb", "metal", "ambient", "reggae", "latin", "news", "talk",
    )

    private suspend fun call(path: String): JsonElement {
        var lastError: Exception? = null
        repeat(servers.size) { attempt ->
            val server = servers[(serverIndex + attempt) % servers.size]
            try {
                val result = Net.getJson("$server/json$path")
                serverIndex = (serverIndex + attempt) % servers.size
                return result
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Radio directory unavailable")
    }

    private fun parse(o: JsonObject): Station? {
        val id = o.str("stationuuid") ?: return null
        val url = o.str("url_resolved") ?: o.str("url") ?: return null
        return Station(
            id = id,
            name = o.str("name") ?: "Station",
            url = url,
            favicon = o.str("favicon")?.takeIf { it.startsWith("http") },
            tags = o.str("tags") ?: "",
            country = o.str("country") ?: "",
            codec = o.str("codec") ?: "",
            bitrate = o.num("bitrate")?.toInt() ?: 0,
        )
    }

    private fun JsonElement.stations() = asArr()?.mapNotNull { it.asObj()?.let(::parse) }
        ?.distinctBy { it.name.lowercase().trim() } ?: emptyList()

    private const val COMMON = "hidebroken=true&order=clickcount&reverse=true"

    suspend fun top(limit: Int = 60): List<Station> = call("/stations/topclick/$limit?hidebroken=true").stations()

    suspend fun byTag(tag: String, limit: Int = 60): List<Station> =
        call("/stations/bytagexact/${Net.enc(tag)}?$COMMON&limit=$limit").stations()

    suspend fun byCountry(code: String, limit: Int = 40): List<Station> =
        call("/stations/bycountrycodeexact/${Net.enc(code)}?$COMMON&limit=$limit").stations()

    suspend fun search(name: String, limit: Int = 60): List<Station> =
        call("/stations/search?name=${Net.enc(name)}&$COMMON&limit=$limit").stations()
}
