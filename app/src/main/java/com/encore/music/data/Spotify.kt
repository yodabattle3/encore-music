package com.encore.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.security.SecureRandom

data class SpotifyTrack(
    val id: String,
    val uri: String,
    val name: String,
    val artists: String,
    val album: String? = null,
    val imageUrl: String? = null,
    val durationMs: Long = 0,
) {
    /** A stand-in Encore track, used for lyrics lookup and for matching. */
    fun asLookupTrack() = Track(
        id = "spotify:$id", title = name, artist = artists.substringBefore(","), album = album,
        artworkUrl = imageUrl, streamUrl = "", durationMs = durationMs, source = Source.LOCAL,
    )
}

data class SpotifyPlaylist(
    val id: String,
    val name: String,
    val owner: String,
    val imageUrl: String? = null,
    val trackCount: Int = 0,
    val uri: String = "spotify:playlist:$id",
)

data class SpotifyNowPlaying(
    val track: SpotifyTrack?,
    val isPlaying: Boolean,
    val progressMs: Long,
    val deviceName: String?,
    val fetchedAt: Long = System.currentTimeMillis(),
)

class SpotifyException(message: String) : Exception(message)

/** Result of asking Spotify to play something. */
sealed interface SpotifyPlayResult {
    data object Ok : SpotifyPlayResult
    /** The Spotify app isn't running anywhere; open it and try again. */
    data object NoDevice : SpotifyPlayResult
    data class Failed(val message: String) : SpotifyPlayResult
}

/**
 * Spotify Web API client. Signs in with the Authorization Code + PKCE flow (no client secret on the
 * phone). Encore never streams Spotify audio itself: playback happens in the official Spotify app,
 * which Encore controls like a remote.
 */
class Spotify(context: Context, private val library: Library) {
    private val prefs = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)
    private val tokenLock = Mutex()
    private val _user = MutableStateFlow(prefs.getString(KEY_USER, null))
    /** Display name of the connected account, or null when not connected. */
    val user: StateFlow<String?> = _user.asStateFlow()

    val isConnected: Boolean get() = prefs.getString(KEY_REFRESH, null) != null

    private fun clientId() = library.settings.value.spotifyClientId.trim()

    /** Browser intent that starts sign-in, or null when no client ID is set yet. */
    fun authorizeIntent(): Intent? {
        val id = clientId()
        if (id.isBlank()) return null
        val verifier = randomString(64)
        val state = randomString(16)
        prefs.edit().putString(KEY_VERIFIER, verifier).putString(KEY_STATE, state).apply()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        val url = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", id)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build()
        return Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun isCallback(uri: Uri?) = uri != null && uri.scheme == CALLBACK_SCHEME && uri.host == CALLBACK_HOST

    /** Finishes sign-in after Spotify redirects back to the app. Returns the account name. */
    suspend fun handleCallback(uri: Uri): String {
        uri.getQueryParameter("error")?.let { throw SpotifyException("Spotify sign-in was cancelled ($it).") }
        val code = uri.getQueryParameter("code") ?: throw SpotifyException("Spotify didn't return a sign-in code.")
        if (uri.getQueryParameter("state") != prefs.getString(KEY_STATE, null)) {
            throw SpotifyException("Sign-in check failed. Please try connecting again.")
        }
        val verifier = prefs.getString(KEY_VERIFIER, null) ?: throw SpotifyException("Sign-in expired. Please try again.")
        val res = Net.request(
            "POST", TOKEN_URL,
            body = Net.form(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "client_id" to clientId(),
                "code_verifier" to verifier,
            ),
            contentType = FORM,
        )
        if (!res.ok) throw SpotifyException("Spotify refused the sign-in: ${errorText(res)}")
        saveTokens(res.body)
        prefs.edit().remove(KEY_VERIFIER).remove(KEY_STATE).apply()
        val me = getJson("/me")
        val name = me.str("display_name") ?: me.str("id") ?: "Spotify user"
        prefs.edit().putString(KEY_USER, name).putString(KEY_PRODUCT, me.str("product") ?: "").apply()
        _user.value = name
        return name
    }

    /** "premium", "free" or "" when unknown. */
    val product: String get() = prefs.getString(KEY_PRODUCT, "").orEmpty()

    fun disconnect() {
        prefs.edit().clear().apply()
        _user.value = null
    }

    private fun saveTokens(json: String) {
        val o = Net.json.parseToJsonElement(json).asObj() ?: throw SpotifyException("Unexpected reply from Spotify.")
        val access = o.str("access_token") ?: throw SpotifyException("Spotify didn't return a token.")
        val expiresIn = (o.num("expires_in") ?: 3600.0).toLong()
        prefs.edit()
            .putString(KEY_ACCESS, access)
            .putString(KEY_REFRESH, o.str("refresh_token") ?: prefs.getString(KEY_REFRESH, null))
            .putLong(KEY_EXPIRES, System.currentTimeMillis() + expiresIn * 1000 - 60_000)
            .apply()
    }

    private suspend fun accessToken(): String = tokenLock.withLock {
        val token = prefs.getString(KEY_ACCESS, null)
        if (token != null && System.currentTimeMillis() < prefs.getLong(KEY_EXPIRES, 0)) return@withLock token
        val refresh = prefs.getString(KEY_REFRESH, null) ?: throw SpotifyException("Not connected to Spotify.")
        val res = Net.request(
            "POST", TOKEN_URL,
            body = Net.form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId()),
            contentType = FORM,
        )
        if (!res.ok) {
            if (res.code == 400) disconnect()
            throw SpotifyException("Your Spotify sign-in expired. Connect again from the Spotify page.")
        }
        saveTokens(res.body)
        prefs.getString(KEY_ACCESS, null) ?: throw SpotifyException("Not connected to Spotify.")
    }

    private suspend fun call(method: String, path: String, body: String? = null): Net.Result {
        val url = if (path.startsWith("http")) path else "$API$path"
        var res = Net.request(method, url, mapOf("Authorization" to "Bearer ${accessToken()}"), body)
        if (res.code == 401) {
            prefs.edit().putLong(KEY_EXPIRES, 0).apply()
            res = Net.request(method, url, mapOf("Authorization" to "Bearer ${accessToken()}"), body)
        }
        return res
    }

    private suspend fun getJson(path: String): JsonObject {
        val res = call("GET", path)
        if (!res.ok) throw SpotifyException(errorText(res))
        return Net.json.parseToJsonElement(res.body.ifBlank { "{}" }).asObj() ?: JsonObject(emptyMap())
    }

    private fun errorText(res: Net.Result): String {
        val msg = runCatching {
            val o = Net.json.parseToJsonElement(res.body).asObj()
            o?.obj("error")?.str("message") ?: o?.str("error_description") ?: o?.str("error")
        }.getOrNull()
        return when (res.code) {
            403 -> msg?.let { "Spotify blocked this ($it). Playback control needs Spotify Premium, and your account must be added under User Management in your Spotify developer app." }
                ?: "Spotify blocked this request. Playback control needs Spotify Premium."
            404 -> "Spotify couldn't find that. Spotify doesn't let new apps read its own editorial playlists (like Today's Top Hits); your own playlists work."
            429 -> "Spotify is rate-limiting requests. Wait a minute and try again."
            else -> msg ?: "Spotify error ${res.code}"
        }
    }

    // ---- Parsing ----

    private fun parseTrack(o: JsonObject?): SpotifyTrack? {
        if (o == null) return null
        val type = o.str("type")
        if (type != null && type != "track") return null
        val id = o.str("id") ?: return null
        val album = o.obj("album")
        return SpotifyTrack(
            id = id,
            uri = o.str("uri") ?: "spotify:track:$id",
            name = o.str("name") ?: "Unknown",
            artists = o.arr("artists")?.mapNotNull { it.asObj()?.str("name") }?.joinToString(", ").orEmpty(),
            album = album?.str("name"),
            imageUrl = album?.arr("images")?.firstOrNull()?.asObj()?.str("url"),
            durationMs = o.num("duration_ms")?.toLong() ?: 0,
        )
    }

    private fun parsePlaylist(o: JsonObject?): SpotifyPlaylist? {
        if (o == null) return null
        val id = o.str("id") ?: return null
        return SpotifyPlaylist(
            id = id,
            name = o.str("name") ?: "Playlist",
            owner = o.obj("owner")?.str("display_name") ?: "",
            imageUrl = o.arr("images")?.firstOrNull()?.asObj()?.str("url"),
            trackCount = (o.obj("tracks") ?: o.obj("items"))?.num("total")?.toInt() ?: 0,
            uri = o.str("uri") ?: "spotify:playlist:$id",
        )
    }

    /** Playlist and library items wrap the track as "track" (or "item" in newer responses). */
    private fun itemTrack(item: JsonObject?): SpotifyTrack? =
        parseTrack(item?.obj("track")) ?: parseTrack(item?.obj("item"))

    /** Follows Spotify's "next" links up to [max] items. */
    private suspend fun <T> paged(firstPath: String, max: Int, parse: (JsonObject?) -> T?): List<T> {
        val out = ArrayList<T>()
        var next: String? = firstPath
        while (next != null && out.size < max) {
            val page = getJson(next)
            page.arr("items")?.forEach { el -> parse(el.asObj())?.let(out::add) }
            next = page.str("next")
        }
        return out.take(max)
    }

    // ---- Library & search ----

    suspend fun myPlaylists(): List<SpotifyPlaylist> = paged("/me/playlists?limit=50", 300, ::parsePlaylist)

    suspend fun likedTracks(max: Int = 500): List<SpotifyTrack> = paged("/me/tracks?limit=50", max, ::itemTrack)

    suspend fun playlist(id: String): SpotifyPlaylist? = runCatching { parsePlaylist(getJson("/playlists/$id")) }.getOrNull()

    suspend fun playlistTracks(id: String, max: Int = 1000): List<SpotifyTrack> =
        runCatching { paged("/playlists/$id/items?limit=100", max, ::itemTrack) }
            .recoverCatching { paged("/playlists/$id/tracks?limit=100", max, ::itemTrack) }
            .getOrThrow()

    suspend fun albumTracks(id: String): Pair<String, List<SpotifyTrack>> {
        val album = getJson("/albums/$id")
        val image = album.arr("images")?.firstOrNull()?.asObj()?.str("url")
        val name = album.str("name") ?: "Album"
        val tracks = album.obj("tracks")?.arr("items")?.mapNotNull { el ->
            parseTrack(el.asObj())?.copy(album = name, imageUrl = image)
        }.orEmpty()
        return name to tracks
    }

    suspend fun search(query: String): List<SpotifyTrack> =
        getJson("/search?type=track&limit=30&q=${Net.enc(query)}").obj("tracks")?.arr("items")
            ?.mapNotNull { parseTrack(it.asObj()) }.orEmpty()

    // ---- Playback (in the Spotify app) ----

    suspend fun nowPlaying(): SpotifyNowPlaying? {
        val res = call("GET", "/me/player")
        if (res.code == 204 || res.body.isBlank()) return null
        if (!res.ok) throw SpotifyException(errorText(res))
        val o = Net.json.parseToJsonElement(res.body).asObj() ?: return null
        return SpotifyNowPlaying(
            track = parseTrack(o.obj("item")),
            isPlaying = o.bool("is_playing") == true,
            progressMs = o.num("progress_ms")?.toLong() ?: 0,
            deviceName = o.obj("device")?.str("name"),
        )
    }

    private suspend fun deviceId(): String? {
        val devices = getJson("/me/player/devices").arr("devices")?.mapNotNull { it.asObj() }.orEmpty()
        return (devices.firstOrNull { it.bool("is_active") == true }
            ?: devices.firstOrNull { it.str("type").equals("Smartphone", true) }
            ?: devices.firstOrNull())?.str("id")
    }

    /** Plays [uris] starting at [offset], or a whole playlist/album via [contextUri]. */
    suspend fun play(uris: List<String>, offset: Int = 0, contextUri: String? = null): SpotifyPlayResult {
        val device = runCatching { deviceId() }.getOrElse { return SpotifyPlayResult.Failed(it.message ?: "Spotify error") }
            ?: return SpotifyPlayResult.NoDevice
        val start = offset.coerceAtLeast(0)
        val body = if (contextUri != null) {
            buildJsonObject {
                put("context_uri", contextUri)
                put("offset", buildJsonObject { put("position", start) })
            }
        } else {
            // The API accepts up to 100 URIs, so send a window around the chosen song.
            val from = (start - 20).coerceAtLeast(0)
            val window = uris.drop(from).take(100)
            buildJsonObject {
                put("uris", buildJsonArray { window.forEach { add(it) } })
                put("offset", buildJsonObject { put("position", start - from) })
            }
        }.toString()
        val res = call("PUT", "/me/player/play?device_id=${Net.enc(device)}", body)
        return when {
            res.ok -> SpotifyPlayResult.Ok
            res.code == 404 -> SpotifyPlayResult.NoDevice
            else -> SpotifyPlayResult.Failed(errorText(res))
        }
    }

    /** After opening the Spotify app, waits for it to register as a device, then plays. */
    suspend fun playWhenReady(uris: List<String>, offset: Int, contextUri: String?): SpotifyPlayResult {
        repeat(10) {
            delay(1_200)
            val r = play(uris, offset, contextUri)
            if (r != SpotifyPlayResult.NoDevice) return r
        }
        return SpotifyPlayResult.NoDevice
    }

    suspend fun pause() = call("PUT", "/me/player/pause").ok
    suspend fun resume() = call("PUT", "/me/player/play").ok
    suspend fun next() = call("POST", "/me/player/next").ok
    suspend fun previous() = call("POST", "/me/player/previous").ok
    suspend fun seek(ms: Long) = call("PUT", "/me/player/seek?position_ms=${ms.coerceAtLeast(0)}").ok

    /** Opens a track, playlist or album in the Spotify app. */
    fun openInSpotifyIntent(uri: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            .putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://com.encore.music"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun randomString(length: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val rnd = SecureRandom()
        return buildString(length) { repeat(length) { append(chars[rnd.nextInt(chars.length)]) } }
    }

    companion object {
        const val CALLBACK_SCHEME = "encore-music"
        const val CALLBACK_HOST = "spotify-callback"
        const val REDIRECT_URI = "$CALLBACK_SCHEME://$CALLBACK_HOST"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private const val API = "https://api.spotify.com/v1"
        private const val FORM = "application/x-www-form-urlencoded"
        private const val SCOPES = "user-read-private playlist-read-private playlist-read-collaborative " +
            "user-library-read user-read-playback-state user-modify-playback-state user-read-currently-playing"
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_EXPIRES = "expires"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_STATE = "state"
        private const val KEY_USER = "user"
        private const val KEY_PRODUCT = "product"
    }
}
