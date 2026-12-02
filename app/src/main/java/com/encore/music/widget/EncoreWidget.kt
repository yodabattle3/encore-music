package com.encore.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.transform.RoundedCornersTransformation
import com.encore.music.EncoreApp
import com.encore.music.MainActivity
import com.encore.music.R
import com.encore.music.playback.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Home-screen player: artwork, song, and previous / play-pause / next buttons. */
class EncoreWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as EncoreApp
        val job = WidgetUpdater.update(context, WidgetUpdater.load(context), app.appScope) ?: return
        val pending = goAsync()
        job.invokeOnCompletion { pending.finish() }
    }
}

/** Keeps every Encore widget in step with the player. The playback service calls [update] on each change. */
object WidgetUpdater {
    data class State(
        val title: String? = null,
        val artist: String? = null,
        val artworkUrl: String? = null,
        val playing: Boolean = false,
        val hasQueue: Boolean = false,
    )

    private const val PREFS = "widget"
    private var artUrl: String? = null
    private var art: Bitmap? = null
    private var loadingUrl: String? = null

    fun load(context: Context): State {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return State(
            title = p.getString("title", null),
            artist = p.getString("artist", null),
            artworkUrl = p.getString("art", null),
            playing = p.getBoolean("playing", false),
            hasQueue = p.getBoolean("queue", false),
        )
    }

    private fun save(context: Context, s: State) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("title", s.title)
            putString("artist", s.artist)
            putString("art", s.artworkUrl)
            putBoolean("playing", s.playing)
            putBoolean("queue", s.hasQueue)
        }
    }

    /**
     * Saves [state] and redraws the widgets. Artwork loads in [scope]; the returned job (if any) finishes
     * once it has been drawn. Pass a null scope to redraw with whatever artwork is already loaded.
     */
    fun update(context: Context, state: State, scope: CoroutineScope?): Job? {
        save(context, state)
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, EncoreWidget::class.java))
        if (ids.isEmpty()) return null
        manager.updateAppWidget(ids, views(context, state))
        val url = state.artworkUrl
        if (scope == null || url == null || url == artUrl || url == loadingUrl) return null
        loadingUrl = url
        return scope.launch {
            try {
                val bitmap = loadArt(context, url) ?: return@launch
                artUrl = url
                art = bitmap
                manager.updateAppWidget(ids, views(context, load(context)))
            } finally {
                if (loadingUrl == url) loadingUrl = null
            }
        }
    }

    private suspend fun loadArt(context: Context, url: String): Bitmap? = withTimeoutOrNull(10_000) {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(288)
            .allowHardware(false)
            .transformations(RoundedCornersTransformation(32f))
            .build()
        (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
    }

    private fun views(context: Context, s: State): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_player)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.widget_root, open)
        v.setTextViewText(R.id.widget_title, if (s.hasQueue) s.title ?: "Unknown song" else "Encore")
        v.setTextViewText(R.id.widget_artist, if (s.hasQueue) s.artist.orEmpty() else "Tap to start listening")

        val bitmap = art.takeIf { s.artworkUrl != null && s.artworkUrl == artUrl }
        if (bitmap != null) v.setImageViewBitmap(R.id.widget_art, bitmap)
        else v.setImageViewResource(R.id.widget_art, R.drawable.widget_art_placeholder)

        v.setImageViewResource(R.id.widget_play, if (s.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        v.setContentDescription(R.id.widget_play, if (s.playing) "Pause" else "Play")
        if (s.hasQueue) {
            // Play has to start the service in the foreground; the others only reach a service that's already running.
            v.setOnClickPendingIntent(
                R.id.widget_play,
                if (s.playing) mediaButton(context, KeyEvent.KEYCODE_MEDIA_PAUSE, foreground = false)
                else mediaButton(context, KeyEvent.KEYCODE_MEDIA_PLAY, foreground = true),
            )
            v.setOnClickPendingIntent(R.id.widget_next, mediaButton(context, KeyEvent.KEYCODE_MEDIA_NEXT, foreground = false))
            v.setOnClickPendingIntent(R.id.widget_prev, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS, foreground = false))
        } else {
            // Nothing queued yet: every button just opens the app.
            v.setOnClickPendingIntent(R.id.widget_play, open)
            v.setOnClickPendingIntent(R.id.widget_next, open)
            v.setOnClickPendingIntent(R.id.widget_prev, open)
        }
        return v
    }

    /** A media-button press delivered straight to the playback service, the same way its notification does it. */
    private fun mediaButton(context: Context, keyCode: Int, foreground: Boolean): PendingIntent {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
            .setComponent(ComponentName(context, PlaybackService::class.java))
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val requestCode = 100 + keyCode
        return if (foreground) PendingIntent.getForegroundService(context, requestCode, intent, flags)
        else PendingIntent.getService(context, requestCode, intent, flags)
    }
}
