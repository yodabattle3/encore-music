package com.encore.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val build: Int,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
)

class UpdateException(message: String) : Exception(message)

/**
 * Checks this app's GitHub Releases for a newer build, downloads it and hands it to Android's
 * installer. Android always asks the user to confirm installs of apps from outside the Play Store.
 */
class Updater(private val context: Context) {
    private val prefs = context.getSharedPreferences("updater", Context.MODE_PRIVATE)
    private val _available = MutableStateFlow<UpdateInfo?>(null)
    /** A newer build that hasn't been skipped, or null. */
    val available: StateFlow<UpdateInfo?> = _available.asStateFlow()
    private val _progress = MutableStateFlow<Float?>(null)
    /** Download progress 0..1 while downloading. */
    val progress: StateFlow<Float?> = _progress.asStateFlow()

    val currentBuild: Int = runCatching {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()
    }.getOrDefault(1)

    /** Checks GitHub at most every few hours unless [force]d. Returns the update, if any. */
    suspend fun check(force: Boolean): UpdateInfo? {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST_CHECK, 0) < CHECK_INTERVAL_MS) return _available.value
        val res = Net.request("GET", "https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json"))
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        if (res.code == 404) {
            throw UpdateException("No updates found. (The GitHub repo must be public for Encore to see new releases.)")
        }
        if (!res.ok) throw UpdateException("Couldn't reach GitHub (error ${res.code}).")
        val o = Net.json.parseToJsonElement(res.body).asObj() ?: throw UpdateException("Unexpected reply from GitHub.")
        val build = o.str("tag_name")?.substringAfterLast('-')?.toIntOrNull() ?: return null.also { _available.value = null }
        val asset = o.arr("assets")?.mapNotNull { it.asObj() }?.firstOrNull { it.str("name")?.endsWith(".apk") == true }
            ?: return null.also { _available.value = null }
        val info = UpdateInfo(
            build = build,
            title = o.str("name") ?: "Encore build $build",
            notes = o.str("body").orEmpty().trim(),
            apkUrl = asset.str("browser_download_url") ?: return null,
            sizeBytes = asset.num("size")?.toLong() ?: 0,
        )
        val newer = info.build > currentBuild && (force || info.build != prefs.getInt(KEY_SKIPPED, -1))
        _available.value = if (newer) info else null
        return _available.value
    }

    fun skip(info: UpdateInfo) {
        prefs.edit().putInt(KEY_SKIPPED, info.build).apply()
        _available.value = null
    }

    /** Android 8+ needs the user to allow Encore to install apps once. */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun allowInstallsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    suspend fun download(info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "encore-${info.build}.apk")
        _progress.value = 0f
        try {
            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", Net.USER_AGENT)
            }
            try {
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
                conn.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) _progress.value = (done.toFloat() / total).coerceIn(0f, 1f)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            target
        } catch (e: Exception) {
            target.delete()
            throw UpdateException("Download failed: ${e.message ?: "connection problem"}")
        } finally {
            _progress.value = null
        }
    }

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        /** GitHub repository whose releases hold new builds. */
        const val REPO = "yodabattle3/encore-music"
        private const val KEY_LAST_CHECK = "lastCheck"
        private const val KEY_SKIPPED = "skipped"
        private const val CHECK_INTERVAL_MS = 4L * 60 * 60 * 1000
    }
}
