package com.encore.music.data

import kotlinx.serialization.Serializable

@Serializable
enum class Source { AUDIUS, LOCAL, RADIO, PODCAST }

/** A podcast (id "feed:<rss url>") or an audiobook (id "book:<archive.org identifier>"). */
@Serializable
data class Show(
    val id: String,
    val title: String,
    val author: String = "",
    val artworkUrl: String? = null,
    val description: String = "",
    val book: Boolean = false,
)

@Serializable
data class Track(
    /** Globally unique: "audius:<id>", "local:<mediaStoreId>", "radio:<stationUuid>" or "pod:<hash>" (podcast episode or audiobook chapter). */
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val streamUrl: String,
    val durationMs: Long = 0,
    val source: Source,
    val artistId: String? = null,
    val genre: String? = null,
    val mood: String? = null,
    val permalink: String? = null,
    val playCount: Long = 0,
    /** Release time; for audiobook chapters, the chapter number. */
    val addedAt: Long = 0,
    /** Show notes for podcast episodes. */
    val notes: String? = null,
) {
    val isLive: Boolean get() = source == Source.RADIO

    /** Podcast episodes and audiobook chapters: they remember where you stopped. */
    val isSpoken: Boolean get() = source == Source.PODCAST

    val isMusic: Boolean get() = source == Source.AUDIUS || source == Source.LOCAL

    /** Larger artwork for the full-screen player when the source offers it. */
    val hiResArtwork: String? get() = artworkUrl?.replace("480x480", "1000x1000")
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class Artist(
    val id: String,
    val name: String,
    val handle: String = "",
    val pictureUrl: String? = null,
    val followers: Long = 0,
    val trackCount: Int = 0,
    val verified: Boolean = false,
    val bio: String? = null,
)

@Serializable
data class RemotePlaylist(
    val id: String,
    val name: String,
    val owner: String,
    val artworkUrl: String? = null,
    val trackCount: Int = 0,
    val isAlbum: Boolean = false,
)

@Serializable
data class Station(
    val id: String,
    val name: String,
    val url: String,
    val favicon: String? = null,
    val tags: String = "",
    val country: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
) {
    val subtitle: String
        get() = listOf(
            country,
            tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(2).joinToString(", "),
        ).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Live radio" }

    fun toTrack() = Track(
        id = "radio:$id",
        title = name.trim(),
        artist = subtitle,
        artworkUrl = favicon?.takeIf { it.isNotBlank() },
        streamUrl = url,
        source = Source.RADIO,
        genre = tags.split(',').firstOrNull()?.trim()?.takeIf { it.isNotEmpty() },
    )
}

@Serializable
data class PlayEvent(
    val trackId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val at: Long,
    val listenedMs: Long,
    val source: Source,
    val genre: String? = null,
)

@Serializable
data class DownloadInfo(val trackId: String, val path: String, val bytes: Long)

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val artworkColors: Boolean = true,
    val skipSilence: Boolean = false,
    val loudnessBoost: Boolean = false,
    val fadeSeconds: Int = 0,
    val pauseOnDisconnect: Boolean = true,
    val autoplay: Boolean = true,
    /** Save newly liked songs for offline listening (Audius songs only). */
    val autoDownloadLiked: Boolean = false,
    /** Save Audius songs after you listen to them, so they play offline next time. */
    val autoDownloadPlayed: Boolean = false,
    /** When the screen turns off during YouTube songs, carry on with copies from Audius or the phone. */
    val screenOffSwitch: Boolean = true,
    /** Notify when followed podcasts post new episodes. */
    val episodeAlerts: Boolean = true,
    /** Save new episodes of followed podcasts to the phone. */
    val autoDownloadEpisodes: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPreset: Int = -1,
    val eqBands: List<Int> = emptyList(),
    val bassBoost: Int = 0,
    val speed: Float = 1f,
    val pitch: Float = 1f,
    /** Playback speed for podcasts and audiobooks. */
    val spokenSpeed: Float = 1f,
    val saveHistory: Boolean = true,
    /** Client ID of the user's own Spotify developer app (public value, PKCE flow). */
    val spotifyClientId: String = "",
    /** User's own YouTube Data API key, used only for importing playlists. */
    val youtubeApiKey: String = "",
    /** OAuth client ("TVs and Limited Input devices") from the user's own Google Cloud project. */
    val ytClientId: String = "",
    val ytClientSecret: String = "",
    val autoUpdate: Boolean = true,
    val supportPrompts: Boolean = true,
)

@Serializable
data class LibraryState(
    /** Every track referenced by likes, playlists, downloads or history. */
    val tracks: Map<String, Track> = emptyMap(),
    /** Liked track ids, most recent first. */
    val liked: List<String> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val followedArtists: List<Artist> = emptyList(),
    val favoriteStations: List<Station> = emptyList(),
    val savedPlaylists: List<RemotePlaylist> = emptyList(),
    val history: List<PlayEvent> = emptyList(),
    val downloads: Map<String, DownloadInfo> = emptyMap(),
    val searchHistory: List<String> = emptyList(),
    val settings: AppSettings = AppSettings(),
    /** Podcasts and audiobooks you follow, most recent first. */
    val shows: List<Show> = emptyList(),
)

@Serializable
data class SavedQueue(
    val tracks: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val title: String? = null,
)
