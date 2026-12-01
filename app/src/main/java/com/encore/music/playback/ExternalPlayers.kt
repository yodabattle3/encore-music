package com.encore.music.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * Exists only so the user can grant "notification access", which Android requires before an app may
 * see other apps' media sessions. Encore doesn't read or store any notifications.
 */
class MediaListener : NotificationListenerService()

/** What another music app (YouTube Music, Spotify…) is playing right now. */
data class ExternalPlayback(
    val packageName: String,
    val appName: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val playing: Boolean,
    val art: Bitmap?,
    private val basePosition: Long,
    private val baseTime: Long,
    private val speed: Float,
) {
    fun positionMs(): Long =
        if (playing) basePosition + ((SystemClock.elapsedRealtime() - baseTime) * speed).toLong() else basePosition
}

object ExternalPlayers {
    const val YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"
    private const val SPOTIFY = "com.spotify.music"
    private const val YOUTUBE = "com.google.android.youtube"

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun accessSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun controllers(context: Context): List<MediaController> {
        if (!hasAccess(context)) return emptyList()
        val manager = context.getSystemService(MediaSessionManager::class.java) ?: return emptyList()
        return try {
            manager.getActiveSessions(ComponentName(context, MediaListener::class.java))
                .filter { it.packageName != context.packageName }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    /** Picks the playing session, preferring [preferred] (YouTube Music by default). */
    private fun pick(context: Context, preferred: String?): MediaController? {
        val all = controllers(context)
        fun playing(c: MediaController) = c.playbackState?.state == PlaybackState.STATE_PLAYING
        return all.firstOrNull { it.packageName == preferred && playing(it) }
            ?: all.firstOrNull { playing(it) && it.packageName in listOf(YOUTUBE_MUSIC, SPOTIFY, YOUTUBE) }
            ?: all.firstOrNull { playing(it) }
            ?: all.firstOrNull { it.packageName == preferred }
    }

    fun current(context: Context, preferred: String? = YOUTUBE_MUSIC): ExternalPlayback? {
        val c = pick(context, preferred) ?: return null
        val md = c.metadata ?: return null
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return null
        val state = c.playbackState
        val appName = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        return ExternalPlayback(
            packageName = c.packageName,
            appName = appName,
            title = title,
            artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
            album = md.getString(MediaMetadata.METADATA_KEY_ALBUM),
            durationMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION),
            playing = state?.state == PlaybackState.STATE_PLAYING,
            art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART),
            basePosition = state?.position ?: 0L,
            baseTime = state?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime(),
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
        )
    }

    private fun controls(context: Context, packageName: String) =
        controllers(context).firstOrNull { it.packageName == packageName }?.transportControls

    fun togglePlay(context: Context, p: ExternalPlayback) {
        controls(context, p.packageName)?.let { if (p.playing) it.pause() else it.play() }
    }

    fun next(context: Context, p: ExternalPlayback) = controls(context, p.packageName)?.skipToNext()
    fun previous(context: Context, p: ExternalPlayback) = controls(context, p.packageName)?.skipToPrevious()
    fun seek(context: Context, p: ExternalPlayback, ms: Long) = controls(context, p.packageName)?.seekTo(ms)
}
