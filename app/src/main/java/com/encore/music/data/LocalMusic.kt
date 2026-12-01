package com.encore.music.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the music files stored on the phone through MediaStore. */
object LocalMusic {
    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    private val albumArtBase: Uri = Uri.parse("content://media/external/audio/albumart")

    suspend fun scan(ctx: Context): List<Track> = withContext(Dispatchers.IO) {
        if (!hasPermission(ctx)) return@withContext emptyList()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
        val out = mutableListOf<Track>()
        runCatching {
            ctx.contentResolver.query(collection, projection, selection, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")
                ?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                    while (c.moveToNext()) {
                        val id = c.getLong(idCol)
                        val artist = c.getString(artistCol)?.takeUnless { it == MediaStore.UNKNOWN_STRING || it.isBlank() }
                        out += Track(
                            id = "local:$id",
                            title = c.getString(titleCol) ?: "Unknown",
                            artist = artist ?: "Unknown artist",
                            album = c.getString(albumCol),
                            artworkUrl = ContentUris.withAppendedId(albumArtBase, c.getLong(albumIdCol)).toString(),
                            streamUrl = ContentUris.withAppendedId(collection, id).toString(),
                            durationMs = c.getLong(durCol),
                            source = Source.LOCAL,
                            artistId = artist?.let { "local:$it" },
                            addedAt = c.getLong(addedCol) * 1000,
                        )
                    }
                }
        }
        out
    }
}
