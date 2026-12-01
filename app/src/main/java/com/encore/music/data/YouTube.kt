package com.encore.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.io.IOException

data class YtPlaylist(
    val id: String,
    val title: String,
    val owner: String,
    val thumbnail: String? = null,
    val count: Int = 0,
)

data class YtVideo(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnail: String? = null,
    val durationMs: Long = 0,
    val isMusic: Boolean = true,
) {
    /** Song name and artist, worked out the way YouTube Music labels its uploads. */
    val song: SongRef get() = Importer.youtubeRef(title, channel).copy(durationMs = durationMs)

    fun asLookupTrack() = Track(
        id = "youtube:$id", title = song.title, artist = song.artist, artworkUrl = thumbnail,
        streamUrl = "", durationMs = durationMs, source = Source.LOCAL,
    )
}

/** Code the user types at google.com/device to approve Encore. */
data class DeviceCode(
    val userCode: String,
    val verificationUrl: String,
    val deviceCode: String,
    val intervalSec: Int,
    val expiresAt: Long,
)

class YouTubeException(message: String) : Exception(message)

/**
 * Reads the signed-in user's YouTube / YouTube Music library through the official YouTube Data API.
 * Sign-in uses Google's OAuth device flow ("TVs and Limited Input devices" client), so it needs no
 * app-signing fingerprint. Encore never streams YouTube audio; songs open in the YouTube Music app.
 */
class YouTube(context: Context, private val library: Library) {
    private val prefs = context.getSharedPreferences("youtube", Context.MODE_PRIVATE)
    private val tokenLock = Mutex()
    private val _user = MutableStateFlow(prefs.getString(KEY_USER, null))
    /** Channel name of the connected account, or null. */
    val user: StateFlow<String?> = _user.asStateFlow()

    val isConnected: Boolean get() = prefs.getString(KEY_REFRESH, null) != null

    private val clientId get() = library.settings.value.ytClientId.trim()
    private val clientSecret get() = library.settings.value.ytClientSecret.trim()

    suspend fun startSignIn(): DeviceCode {
        if (clientId.isBlank() || clientSecret.isBlank()) throw YouTubeException("Paste your Client ID and Client secret first.")
        val res = postForm(DEVICE_URLS, Net.form("client_id" to clientId, "scope" to SCOPE))
        val o = parse(res.body)
        if (!res.ok || o == null) throw YouTubeException(googleError(o, res.code))
        return DeviceCode(
            userCode = o.str("user_code") ?: throw YouTubeException("Google didn't return a code."),
            verificationUrl = o.str("verification_url") ?: o.str("verification_uri") ?: "https://www.google.com/device",
            deviceCode = o.str("device_code") ?: throw YouTubeException("Google didn't return a code."),
            intervalSec = o.num("interval")?.toInt() ?: 5,
            expiresAt = System.currentTimeMillis() + ((o.num("expires_in") ?: 1800.0) * 1000).toLong(),
        )
    }

    /** Waits until the user approves the code. Returns the channel name. */
    suspend fun finishSignIn(code: DeviceCode): String {
        var interval = code.intervalSec.coerceAtLeast(5)
        while (System.currentTimeMillis() < code.expiresAt) {
            delay(interval * 1000L)
            val res = try {
                postForm(
                    TOKEN_URLS,
                    Net.form(
                        "client_id" to clientId,
                        "client_secret" to clientSecret,
                        "device_code" to code.deviceCode,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    ),
                )
            } catch (e: IOException) {
                continue // Brief network drop while the user approves; try again next round.
            }
            val o = parse(res.body)
            if (res.ok && o != null) {
                saveTokens(o)
                val name = runCatching { channelName() }.getOrNull() ?: "YouTube account"
                prefs.edit().putString(KEY_USER, name).apply()
                _user.value = name
                return name
            }
            when (o?.str("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "access_denied" -> throw YouTubeException(
                    "Google blocked the sign-in. If it said the app is being tested, open Google Cloud → Google Auth Platform → " +
                        "Audience → Test users and add the Google account you sign in with. Then tap Connect again.",
                )
                "expired_token" -> throw YouTubeException("The code expired. Try connecting again.")
                else -> throw YouTubeException(googleError(o, res.code))
            }
        }
        throw YouTubeException("The code expired. Try connecting again.")
    }

    fun disconnect() {
        prefs.edit().clear().apply()
        _user.value = null
    }

    /** Posts to Google's main sign-in server, falling back to its older accounts.google.com address. */
    private suspend fun postForm(urls: List<String>, body: String): Net.Result {
        var last: IOException? = null
        for (url in urls) {
            try {
                return Net.request("POST", url, body = body, contentType = FORM)
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("Network error")
    }

    private fun parse(body: String): JsonObject? = runCatching { Net.json.parseToJsonElement(body).asObj() }.getOrNull()

    private fun googleError(o: JsonObject?, code: Int): String {
        val err = o?.str("error") ?: o?.obj("error")?.str("status")
        val desc = o?.str("error_description") ?: o?.obj("error")?.str("message")
        return when {
            err == "invalid_client" -> "Google didn't accept the Client ID / secret. Make sure the client type is \"TVs and Limited Input devices\"."
            err == "unauthorized_client" -> "This client can't use code sign-in. Create a \"TVs and Limited Input devices\" client."
            code == 403 && desc?.contains("quota", true) == true -> "YouTube's daily API quota is used up. It resets at midnight Pacific time."
            code == 403 -> "YouTube refused this (${desc ?: "access denied"}). Check the YouTube Data API v3 is enabled and your account is a test user."
            desc != null -> desc
            else -> "Google error $code"
        }
    }

    private fun saveTokens(o: JsonObject) {
        val access = o.str("access_token") ?: throw YouTubeException("Google didn't return a token.")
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
        val refresh = prefs.getString(KEY_REFRESH, null) ?: throw YouTubeException("Not signed in to YouTube.")
        val res = postForm(
            TOKEN_URLS,
            Net.form("client_id" to clientId, "client_secret" to clientSecret, "refresh_token" to refresh, "grant_type" to "refresh_token"),
        )
        val o = parse(res.body)
        if (!res.ok || o == null) {
            if (o?.str("error") == "invalid_grant") disconnect()
            throw YouTubeException(
                "Your YouTube sign-in expired. Connect again from Library → YouTube Music. " +
                    "(Google ends sign-ins after 7 days while your Google Cloud app is in \"Testing\".)",
            )
        }
        saveTokens(o)
        prefs.getString(KEY_ACCESS, null) ?: throw YouTubeException("Not signed in to YouTube.")
    }

    private suspend fun get(path: String): JsonObject {
        val url = "$API$path"
        var res = Net.request("GET", url, mapOf("Authorization" to "Bearer ${accessToken()}"))
        if (res.code == 401) {
            prefs.edit().putLong(KEY_EXPIRES, 0).apply()
            res = Net.request("GET", url, mapOf("Authorization" to "Bearer ${accessToken()}"))
        }
        val o = parse(res.body)
        if (!res.ok) throw YouTubeException(googleError(o, res.code))
        return o ?: JsonObject(emptyMap())
    }

    private suspend fun channelName(): String? =
        get("/channels?part=snippet&mine=true").arr("items")?.firstOrNull()?.asObj()?.obj("snippet")?.str("title")

    private fun thumb(snippet: JsonObject?): String? {
        val t = snippet?.obj("thumbnails") ?: return null
        return (t.obj("high") ?: t.obj("medium") ?: t.obj("default"))?.str("url")
    }

    /** Follows pageTokens up to [max] items. */
    private suspend fun <T> paged(path: String, max: Int, parse: (JsonObject) -> T?): List<T> {
        val out = ArrayList<T>()
        var token: String? = null
        do {
            val page = get(path + (token?.let { "&pageToken=${Net.enc(it)}" } ?: ""))
            page.arr("items")?.forEach { el -> el.asObj()?.let(parse)?.let(out::add) }
            token = page.str("nextPageToken")
        } while (token != null && out.size < max)
        return out.take(max)
    }

    // ---- Library ----

    suspend fun myPlaylists(): List<YtPlaylist> = paged("/playlists?part=snippet,contentDetails&mine=true&maxResults=50", 500) { o ->
        val id = o.str("id") ?: return@paged null
        val sn = o.obj("snippet")
        YtPlaylist(
            id = id,
            title = sn?.str("title") ?: "Playlist",
            owner = sn?.str("channelTitle") ?: "",
            thumbnail = thumb(sn),
            count = o.obj("contentDetails")?.num("itemCount")?.toInt() ?: 0,
        )
    }

    suspend fun playlistTitle(id: String): String? =
        get("/playlists?part=snippet&id=${Net.enc(id)}").arr("items")?.firstOrNull()?.asObj()?.obj("snippet")?.str("title")

    suspend fun playlistVideos(id: String, max: Int = 1000): List<YtVideo> {
        val items = paged("/playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=${Net.enc(id)}", max) { o ->
            val sn = o.obj("snippet") ?: return@paged null
            val videoId = o.obj("contentDetails")?.str("videoId") ?: sn.obj("resourceId")?.str("videoId") ?: return@paged null
            val title = sn.str("title") ?: return@paged null
            if (title == "Deleted video" || title == "Private video") return@paged null
            YtVideo(videoId, title, sn.str("videoOwnerChannelTitle").orEmpty().removeSuffix("VEVO").trim(), thumb(sn))
        }
        return withDurations(items)
    }

    /** Liked songs and videos (YouTube Music likes are shared with YouTube). */
    suspend fun likedVideos(max: Int = 500): List<YtVideo> =
        paged("/videos?part=snippet,contentDetails&myRating=like&maxResults=50", max) { o -> parseVideo(o) }

    /** Searches music videos. Note: each search uses 100 of the default 10,000 daily quota units. */
    suspend fun searchMusic(query: String): List<YtVideo> {
        val ids = get("/search?part=snippet&type=video&videoCategoryId=10&maxResults=25&q=${Net.enc(query)}")
            .arr("items")?.mapNotNull { it.asObj()?.obj("id")?.str("videoId") }.orEmpty()
        if (ids.isEmpty()) return emptyList()
        return get("/videos?part=snippet,contentDetails&id=${ids.joinToString(",")}")
            .arr("items")?.mapNotNull { it.asObj()?.let(::parseVideo) }.orEmpty()
    }

    private fun parseVideo(o: JsonObject): YtVideo? {
        val id = o.str("id") ?: return null
        val sn = o.obj("snippet") ?: return null
        return YtVideo(
            id = id,
            title = sn.str("title") ?: return null,
            channel = sn.str("channelTitle").orEmpty().removeSuffix("VEVO").trim(),
            thumbnail = thumb(sn),
            durationMs = isoDuration(o.obj("contentDetails")?.str("duration")),
            isMusic = sn.str("categoryId") == "10",
        )
    }

    private suspend fun withDurations(videos: List<YtVideo>): List<YtVideo> {
        if (videos.isEmpty()) return videos
        val durations = HashMap<String, Long>()
        videos.map { it.id }.distinct().chunked(50).forEach { chunk ->
            runCatching {
                get("/videos?part=contentDetails&id=${chunk.joinToString(",")}").arr("items")?.forEach { el ->
                    val o = el.asObj() ?: return@forEach
                    val id = o.str("id") ?: return@forEach
                    durations[id] = isoDuration(o.obj("contentDetails")?.str("duration"))
                }
            }
        }
        return videos.map { v -> durations[v.id]?.let { v.copy(durationMs = it) } ?: v }
    }

    private val isoRegex = Regex("""P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""")

    private fun isoDuration(s: String?): Long {
        val m = s?.let(isoRegex::matchEntire) ?: return 0
        val (d, h, min, sec) = m.destructured
        return (((d.toLongOrNull() ?: 0) * 24 + (h.toLongOrNull() ?: 0)) * 3600 +
            (min.toLongOrNull() ?: 0) * 60 + (sec.toLongOrNull() ?: 0)) * 1000
    }

    /** Opens a song (optionally inside its playlist) in the YouTube Music app, or the browser. */
    fun openIntent(videoId: String, playlistId: String? = null): Intent {
        val url = "https://music.youtube.com/watch?v=$videoId" + (playlistId?.let { "&list=$it" } ?: "")
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun openPlaylistIntent(playlistId: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/playlist?list=$playlistId")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        private const val SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
        private val DEVICE_URLS = listOf("https://oauth2.googleapis.com/device/code", "https://accounts.google.com/o/oauth2/device/code")
        private val TOKEN_URLS = listOf("https://oauth2.googleapis.com/token", "https://accounts.google.com/o/oauth2/token")
        private const val API = "https://www.googleapis.com/youtube/v3"
        private const val FORM = "application/x-www-form-urlencoded"
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_EXPIRES = "expires"
        private const val KEY_USER = "user"
    }
}
