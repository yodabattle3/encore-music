package com.encore.music.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.encore.music.EncoreApp
import com.encore.music.MainActivity
import com.encore.music.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Checks podcasts you follow for new episodes every few hours, even when Encore is closed.
 * New episodes can be announced with a notification and saved to the phone.
 */
object EpisodeCheck {
    private const val WORK = "episode-check"
    private const val CHANNEL = "episodes"
    private const val PREFS = "episodes"
    private const val SEEN = "seen"

    fun schedule(context: Context, settings: AppSettings) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (!settings.episodeAlerts && !settings.autoDownloadEpisodes) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<EpisodeWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Finds episodes posted since the last check. The first check only takes note of what's there. */
    internal suspend fun check(app: EncoreApp) {
        val lib = app.library.state.value
        val shows = lib.shows.filter { !it.book }
        if (shows.isEmpty()) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val firstRun = !prefs.contains(SEEN)
        val seen = prefs.getString(SEEN, "").orEmpty().split('\n').filter { it.isNotBlank() }
        val episodes = Spoken.newEpisodes(shows, perShow = 3, maxAgeDays = 7)
        if (episodes.isEmpty() && !firstRun) return
        val seenSet = seen.toHashSet()
        val fresh = episodes.filter { it.id !in seenSet }
        val remembered = (seen + fresh.map { it.id }).takeLast(500)
        prefs.edit().putString(SEEN, remembered.joinToString("\n")).apply()
        if (firstRun || fresh.isEmpty()) return

        val settings = lib.settings
        if (settings.episodeAlerts) notify(app, fresh)
        if (settings.autoDownloadEpisodes) {
            val wanted = fresh.filter { app.downloads.canDownload(it) }
            app.downloads.downloadAll(wanted)
            // Stay awake until the downloads finish, so Android doesn't cut them off.
            withTimeoutOrNull(20 * 60_000L) {
                app.downloads.progress.first { running -> wanted.none { it.id in running } }
            }
        }
    }

    private fun notify(context: Context, episodes: List<Track>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "New episodes", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val shows = episodes.mapNotNull { it.album }.distinct()
        val single = episodes.size == 1
        val first = episodes.first()
        val target = if (shows.size == 1) first.artistId?.let { "show:$it" } ?: "podcasts" else "podcasts"
        val open = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.SHORTCUT_ACTION)
            .putExtra("target", target)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, target.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when {
            single -> first.album ?: "New episode"
            shows.size == 1 -> "${episodes.size} new episodes of ${shows.first()}"
            else -> "${episodes.size} new episodes"
        }
        val text = when {
            single -> first.title
            shows.size == 1 -> episodes.joinToString(" · ") { it.title }
            else -> shows.take(4).joinToString(", ") + if (shows.size > 4) " and more" else ""
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_episode)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(4_201, notification) }
    }
}

class EpisodeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? EncoreApp ?: return Result.success()
        runCatching { EpisodeCheck.check(app) }
        return Result.success()
    }
}
