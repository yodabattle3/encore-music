package com.encore.music.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The file written by "Back up your library". [format] and [library] have no defaults, so other JSON is rejected. */
@Serializable
data class BackupFile(
    val format: String,
    val version: Int = 1,
    val createdAt: Long = 0,
    val appBuild: Int = 0,
    val library: LibraryState,
)

data class BackupSummary(val playlists: Int = 0, val liked: Int = 0, val plays: Int = 0) {
    fun describe(): String {
        fun n(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"
        return "${n(playlists, "playlist", "playlists")}, ${n(liked, "liked song", "liked songs")} and ${n(plays, "play", "plays")}"
    }
}

/** Sign-in details belong to this phone and aren't copied into backups. */
fun AppSettings.withoutCredentials() = copy(spotifyClientId = "", youtubeApiKey = "", ytClientId = "", ytClientSecret = "")

object Backup {
    private const val FORMAT = "encore-backup"
    private const val MAX_BYTES = 64L * 1024 * 1024

    fun fileName(): String = "encore-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json"

    fun summary(s: LibraryState) = BackupSummary(s.playlists.size, s.liked.size, s.history.size)

    suspend fun write(context: Context, uri: Uri, library: Library, appBuild: Int): BackupSummary = withContext(Dispatchers.IO) {
        val state = library.backupState()
        val file = BackupFile(FORMAT, createdAt = System.currentTimeMillis(), appBuild = appBuild, library = state)
        val bytes = Net.json.encodeToString(BackupFile.serializer(), file).toByteArray()
        val resolver = context.contentResolver
        val out: OutputStream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: resolver.openOutputStream(uri)
            ?: throw IOException("Couldn't open that file for writing")
        out.use { it.write(bytes) }
        summary(state)
    }

    suspend fun read(context: Context, uri: Uri): LibraryState = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open that file")
        val text = input.use { stream ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = stream.read(chunk)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) throw IOException("That file is too big to be an Encore backup")
                buffer.write(chunk, 0, n)
            }
            buffer.toString(Charsets.UTF_8.name())
        }
        parse(text)
    }

    /** Accepts a backup file, or a raw library.json copied off a phone. */
    fun parse(text: String): LibraryState {
        val root = runCatching { Net.json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw IOException("That isn't an Encore backup file")
        if ((root["format"] as? JsonPrimitive)?.content == FORMAT) {
            return runCatching { Net.json.decodeFromJsonElement(BackupFile.serializer(), root).library }
                .getOrElse { throw IOException("That backup file is damaged") }
        }
        val looksLikeLibrary = listOf("playlists", "liked", "history", "tracks").any { it in root }
        if (!looksLikeLibrary) throw IOException("That isn't an Encore backup file")
        return runCatching { Net.json.decodeFromJsonElement(LibraryState.serializer(), root) }
            .getOrElse { throw IOException("That backup file is damaged") }
    }
}
