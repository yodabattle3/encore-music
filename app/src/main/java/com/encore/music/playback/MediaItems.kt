package com.encore.music.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.encore.music.data.Net
import com.encore.music.data.Source
import com.encore.music.data.Track
import java.util.concurrent.atomic.AtomicLong

/** Converts between app tracks and Media3 media items. */
object MediaItems {
    private const val EXTRA_TRACK = "encore.track"
    private val uid = AtomicLong(System.currentTimeMillis())
    private val cache = object : LinkedHashMap<String, Track>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>?) = size > 3000
    }

    /** Queue entries get a unique suffix so the same song can appear in the queue twice. */
    fun trackId(mediaId: String): String = mediaId.substringBefore('|')

    fun build(track: Track, uri: String): MediaItem {
        val extras = Bundle().apply { putString(EXTRA_TRACK, Net.json.encodeToString(Track.serializer(), track)) }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setGenre(track.genre)
            .setArtworkUri(track.hiResArtwork?.let(Uri::parse))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .build()
        val parsed = Uri.parse(uri)
        val mediaId = "${track.id}|${uid.incrementAndGet()}"
        synchronized(cache) { cache[mediaId] = track }
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(parsed)
            .setMediaMetadata(metadata)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(parsed).build())
            .build()
    }

    fun track(item: MediaItem): Track {
        synchronized(cache) { cache[item.mediaId]?.let { return it } }
        val md = item.mediaMetadata
        val decoded = md.extras?.getString(EXTRA_TRACK)?.let {
            runCatching { Net.json.decodeFromString(Track.serializer(), it) }.getOrNull()
        }
        val id = trackId(item.mediaId)
        val track = decoded ?: Track(
            id = id,
            title = md.title?.toString() ?: "Unknown",
            artist = md.artist?.toString() ?: "",
            album = md.albumTitle?.toString(),
            artworkUrl = md.artworkUri?.toString(),
            streamUrl = (item.requestMetadata.mediaUri ?: item.localConfiguration?.uri)?.toString() ?: "",
            source = when {
                id.startsWith("local:") -> Source.LOCAL
                id.startsWith("radio:") -> Source.RADIO
                id.startsWith("pod:") -> Source.PODCAST
                else -> Source.AUDIUS
            },
            genre = md.genre?.toString(),
        )
        synchronized(cache) { cache[item.mediaId] = track }
        return track
    }
}
