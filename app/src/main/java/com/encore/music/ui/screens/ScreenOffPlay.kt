package com.encore.music.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.encore.music.data.Importer
import com.encore.music.data.SongRef
import com.encore.music.data.Track
import com.encore.music.data.YtVideo
import com.encore.music.ui.LocalActions

/** Big playlists are matched in full up to this many songs, to go easy on Audius. */
private const val MAX_MATCH = 300

/**
 * YouTube only plays while its player is on screen. This finds copies of the same songs on the
 * phone or on Audius, which Encore's own player can play with the screen off and from the lock screen.
 */
@Composable
fun ScreenOffPlayDialog(videos: List<YtVideo>, title: String?, onDismiss: () -> Unit, onPlaying: () -> Unit = {}) {
    val app = LocalActions.current.app
    val wanted = remember(videos) { videos.take(MAX_MATCH) }
    var done by remember { mutableIntStateOf(0) }
    val result by produceState<Pair<List<Track>, List<SongRef>>?>(null, wanted) {
        val local = runCatching { app.localLibrary() }.getOrDefault(emptyList())
        value = Importer.match(wanted.map { it.song }, local) { d, _ -> done = d }
    }
    val found = result?.first.orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Headphones, null) },
        title = { Text("Play with the screen off") },
        text = {
            Column {
                val r = result
                when {
                    r == null -> {
                        Text("YouTube songs only play while YouTube's player is on screen. Encore is looking for the same songs on your phone and on Audius, which can keep playing with the screen off.")
                        LinearProgressIndicator(
                            progress = { if (wanted.isEmpty()) 0f else done / wanted.size.toFloat() },
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp),
                        )
                        Text("Checked $done of ${wanted.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    found.isEmpty() -> Text(
                        "None of these songs are on your phone or on Audius, so they can only play on the YouTube player screen. " +
                            "Songs you have as music files on your phone always work with the screen off.",
                    )
                    else -> {
                        Text("Found ${found.size} of ${wanted.size} songs. They'll keep playing with the screen off, from the lock screen and in the car.")
                        val missing = r?.second.orEmpty()
                        if (missing.isNotEmpty()) {
                            Text(
                                "${missing.size} are only on YouTube and will be left out.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (found.isNotEmpty()) {
                TextButton(onClick = {
                    app.player.play(found, 0, "${title ?: "YouTube"} (screen-off)")
                    onPlaying()
                    onDismiss()
                }) { Text("Play ${found.size} songs") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (result == null) "Cancel" else "Close") } },
    )
}
