package com.encore.music.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Saves streamable tracks to app storage so they play offline. */
class Downloads(context: Context, private val library: Library, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "downloads").apply { mkdirs() }
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** trackId -> 0..1 for downloads in flight. */
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()
    private val jobs = HashMap<String, Job>()
    private val limiter = Semaphore(3)

    fun canDownload(track: Track) =
        (track.source == Source.AUDIUS || track.source == Source.PODCAST) && track.streamUrl.startsWith("http")

    fun isDownloaded(trackId: String) = library.state.value.downloads[trackId]?.let { File(it.path).exists() } == true

    /** The local file for a downloaded track, or null. */
    fun localUri(trackId: String): String? =
        library.state.value.downloads[trackId]?.path?.let(::File)?.takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }

    fun download(track: Track) {
        if (!canDownload(track) || isDownloaded(track.id)) return
        synchronized(jobs) { if (jobs.containsKey(track.id)) return }
        _progress.update { it + (track.id to 0f) }
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            limiter.withPermit {
                val target = File(dir, track.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".mp3")
                val tmp = File(dir, target.name + ".part")
                val ok = runCatching {
                    Net.client.newCall(Request.Builder().url(track.streamUrl).build()).execute().use { res ->
                        if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                        val body = res.body ?: throw IOException("Empty response")
                        val total = body.contentLength()
                        body.byteStream().use { input ->
                            tmp.outputStream().use { output ->
                                val buf = ByteArray(64 * 1024)
                                var done = 0L
                                var lastReport = 0L
                                while (isActive) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    done += n
                                    if (total > 0 && done - lastReport > 128 * 1024) {
                                        lastReport = done
                                        val p = (done.toFloat() / total).coerceIn(0f, 1f)
                                        _progress.update { it + (track.id to p) }
                                    }
                                }
                            }
                        }
                    }
                    isActive && tmp.length() > 0 && tmp.renameTo(target)
                }.getOrDefault(false)
                if (ok) library.setDownload(track, DownloadInfo(track.id, target.absolutePath, target.length()))
                else tmp.delete()
            }
            _progress.update { it - track.id }
            synchronized(jobs) { jobs.remove(track.id) }
        }
        synchronized(jobs) { jobs[track.id] = job }
        job.start()
    }

    fun downloadAll(tracks: List<Track>) = tracks.forEach(::download)

    fun cancel(trackId: String) {
        synchronized(jobs) { jobs.remove(trackId) }?.cancel()
        _progress.update { it - trackId }
    }

    fun remove(trackId: String) {
        cancel(trackId)
        library.state.value.downloads[trackId]?.let { File(it.path).delete() }
        library.removeDownload(trackId)
    }

    fun removeAll() = library.state.value.downloads.keys.toList().forEach(::remove)

    fun totalBytes(): Long = library.state.value.downloads.values.sumOf { it.bytes }
}
