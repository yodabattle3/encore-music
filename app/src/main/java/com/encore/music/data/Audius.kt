package com.encore.music.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Audius is an open music platform whose public API allows full-length streaming
 * of tracks that artists have published for free. No API key is required.
 */
object Audius {
    private const val APP_NAME = "EncoreMusic"
    private const val DEFAULT_HOST = "https://api.audius.co"

    @Volatile private var host: String = DEFAULT_HOST
    @Volatile private var hostResolved = false

    val GENRES = listOf(
        "Pop", "Hip-Hop/Rap", "Electronic", "Lo-Fi", "R&B/Soul", "Rock", "House", "Alternative",
        "Jazz", "Ambient", "Latin", "Techno", "Drum & Bass", "Dubstep", "Trap", "Classical",
        "Country", "Metal", "Reggae", "Folk", "Acoustic", "Soundtrack", "Funk", "Blues", "World",
        "Experimental", "Punk", "Hyperpop", "Trance", "Future Bass", "Deep House", "Disco",
    )

    private suspend fun base(): String {
        if (!hostResolved) {
            runCatching {
                Net.getJson(DEFAULT_HOST).asObj()?.arr("data")
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    ?.filter { it.startsWith("https://") }
                    ?.randomOrNull()
                    ?.let { host = it.trimEnd('/') }
            }
            hostResolved = true
        }
        return "$host/v1"
    }

    private suspend fun call(path: String, params: Map<String, String?> = emptyMap()): JsonElement? {
        val query = (params + ("app_name" to APP_NAME))
            .filterValues { it != null }
            .entries.joinToString("&") { "${it.key}=${Net.enc(it.value!!)}" }
        return try {
            Net.getJson("${base()}$path?$query").asObj()?.get("data")
        } catch (e: Exception) {
            if (host != DEFAULT_HOST) {
                host = DEFAULT_HOST
                Net.getJson("$DEFAULT_HOST/v1$path?$query").asObj()?.get("data")
            } else {
                throw e
            }
        }
    }

    fun streamUrl(rawId: String) = "$DEFAULT_HOST/v1/tracks/$rawId/stream?app_name=$APP_NAME"

    private fun parseTrack(o: JsonObject): Track? {
        val id = o.str("id") ?: return null
        if (o.bool("is_streamable") == false) return null
        if (o.bool("is_stream_gated") == true) return null
        if (o.bool("is_delete") == true) return null
        val user = o.obj("user")
        val art = o.obj("artwork")
        return Track(
            id = "audius:$id",
            title = o.str("title")?.trim() ?: "Untitled",
            artist = user?.str("name")?.trim() ?: "Unknown artist",
            artworkUrl = art?.str("480x480") ?: art?.str("150x150"),
            streamUrl = streamUrl(id),
            durationMs = ((o.num("duration") ?: 0.0) * 1000).toLong(),
            source = Source.AUDIUS,
            artistId = user?.str("id"),
            genre = o.str("genre"),
            mood = o.str("mood"),
            permalink = o.str("permalink")?.let { "https://audius.co$it" },
            playCount = o.num("play_count")?.toLong() ?: 0,
        )
    }

    private fun parseArtist(o: JsonObject): Artist? {
        val id = o.str("id") ?: return null
        val pic = o.obj("profile_picture")
        return Artist(
            id = id,
            name = o.str("name") ?: o.str("handle") ?: "Unknown",
            handle = o.str("handle") ?: "",
            pictureUrl = pic?.str("480x480") ?: pic?.str("150x150"),
            followers = o.num("follower_count")?.toLong() ?: 0,
            trackCount = o.num("track_count")?.toInt() ?: 0,
            verified = o.bool("is_verified") == true,
            bio = o.str("bio"),
        )
    }

    private fun parsePlaylist(o: JsonObject): RemotePlaylist? {
        val id = o.str("id") ?: return null
        val art = o.obj("artwork")
        return RemotePlaylist(
            id = id,
            name = o.str("playlist_name") ?: "Playlist",
            owner = o.obj("user")?.str("name") ?: "",
            artworkUrl = art?.str("480x480") ?: art?.str("150x150"),
            trackCount = o.num("track_count")?.toInt() ?: 0,
            isAlbum = o.bool("is_album") == true,
        )
    }

    private fun JsonElement?.tracks() = asArr()?.mapNotNull { it.asObj()?.let(::parseTrack) } ?: emptyList()

    /** time = "week" | "month" | "year" | "allTime" */
    suspend fun trending(genre: String? = null, time: String = "week", limit: Int = 40): List<Track> =
        call("/tracks/trending", mapOf("genre" to genre, "time" to time, "limit" to "$limit")).tracks()

    suspend fun underground(limit: Int = 30): List<Track> =
        call("/tracks/trending/underground", mapOf("limit" to "$limit")).tracks()

    suspend fun searchTracks(query: String, mood: String? = null, genre: String? = null, limit: Int = 40): List<Track> =
        call("/tracks/search", mapOf("query" to query, "mood" to mood, "genre" to genre, "limit" to "$limit")).tracks()

    suspend fun searchArtists(query: String, limit: Int = 20): List<Artist> =
        call("/users/search", mapOf("query" to query, "limit" to "$limit"))
            .asArr()?.mapNotNull { it.asObj()?.let(::parseArtist) } ?: emptyList()

    suspend fun searchPlaylists(query: String, limit: Int = 20): List<RemotePlaylist> =
        call("/playlists/search", mapOf("query" to query, "limit" to "$limit"))
            .asArr()?.mapNotNull { it.asObj()?.let(::parsePlaylist) } ?: emptyList()

    suspend fun trendingPlaylists(limit: Int = 20): List<RemotePlaylist> =
        call("/playlists/trending", mapOf("limit" to "$limit"))
            .asArr()?.mapNotNull { it.asObj()?.let(::parsePlaylist) } ?: emptyList()

    suspend fun artist(id: String): Artist? = call("/users/$id").asObj()?.let(::parseArtist)

    suspend fun artistTracks(id: String, limit: Int = 50): List<Track> =
        call("/users/$id/tracks", mapOf("limit" to "$limit")).tracks()

    suspend fun playlist(id: String): RemotePlaylist? =
        call("/playlists/$id").let { it.asArr()?.firstOrNull()?.asObj() ?: it.asObj() }?.let(::parsePlaylist)

    suspend fun playlistTracks(id: String): List<Track> = call("/playlists/$id/tracks").tracks()
}
