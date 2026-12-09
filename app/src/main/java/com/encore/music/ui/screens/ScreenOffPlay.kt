package com.encore.music.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.encore.music.data.Importer
import com.encore.music.data.SongRef
import com.encore.music.data.Track
import com.encore.music.data.YtVideo
import com.encore.music.ui.LocalActions

/** Big playlists are matched in full up to this many songs, to go easy on Audius. */
private const val MAX_MATCH = 300

/** Audius streams are about 320 kbps, which is 40 KB per second. */
private const val BYTES_PER_SECOND = 40_000L

/**
 * YouTube only plays while its player is on screen. This finds copies of the same songs on the
 * phone or on Audius, which Encore's own player can play with the screen off and from the lock screen.
 * Audius copies can be saved to the phone, and songs that are only on YouTube get links to buy them.
 */
@Composable
fun ScreenOffPlayDialog(videos: List<YtVideo>, title: String?, onDismiss: () -> Unit, onPlaying: () -> Unit = {}) {
    val app = LocalActions.current.app
    val context = LocalContext.current
    val wanted = remember(videos) { videos.take(MAX_MATCH) }
    var done by remember { mutableIntStateOf(0) }
    val result by produceState<Pair<List<Track>, List<SongRef>>?>(null, wanted) {
        // Scan again so songs bought or copied onto the phone since the app opened are found.
        val local = runCatching { app.rescanLocal() }.getOrDefault(emptyList())
        value = Importer.match(wanted.map { it.song }, local) { d, _ -> done = d }
    }
    val found = result?.first.orEmpty()
    val missing = result?.second.orEmpty()
    val toSave = remember(found) { found.filter { app.downloads.canDownload(it) && !app.downloads.isDownloaded(it.id) } }
    var save by rememberSaveable { mutableStateOf(false) }
    var showMissing by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Headphones, null) },
        title = { Text("Play with the screen off") },
        text = {
            Column {
                when {
                    result == null -> {
                        Text("YouTube songs only play while YouTube's player is on screen. Encore is looking for the same songs on your phone and on Audius, which can keep playing with the screen off.")
                        LinearProgressIndicator(
                            progress = { if (wanted.isEmpty()) 0f else done / wanted.size.toFloat() },
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp),
                        )
                        Text("Checked $done of ${wanted.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    found.isEmpty() -> Text("None of these songs are on your phone or on Audius, so they can only play on the YouTube player screen.")
                    else -> Text("Found ${found.size} of ${wanted.size} songs. They stream with the screen off, from the lock screen and in the car. Nothing needs downloading.")
                }

                if (toSave.isNotEmpty()) {
                    val bytes = toSave.sumOf { it.durationMs / 1000 * BYTES_PER_SECOND }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clickable { save = !save },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = save, onCheckedChange = { save = it })
                        Column {
                            Text("Also save ${toSave.size} songs to my phone (optional)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Only needed to play without internet" + if (bytes > 0) " · about ${Formatter.formatShortFileSize(context, bytes)}" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (missing.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp).clickable { showMissing = !showMissing }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${missing.size} only on YouTube",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(if (showMissing) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    if (showMissing) {
                        Text(
                            "Buy a song as a download and it plays with the screen off too. Encore finds it on your phone next time.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        LazyColumn(Modifier.heightIn(max = 220.dp)) {
                            items(missing) { song -> MissingSongRow(song) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (found.isNotEmpty()) {
                TextButton(onClick = {
                    app.player.play(found, 0, "${title ?: "YouTube"} (screen-off)")
                    if (save) app.downloads.downloadAll(toSave)
                    onPlaying()
                    onDismiss()
                }) { Text("Play ${found.size} songs") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (result == null) "Cancel" else "Close") } },
    )
}

@Composable
private fun MissingSongRow(song: SongRef) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val query = if (song.artist.isBlank()) song.title else "${song.artist} ${song.title}"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (song.artist.isNotBlank()) {
                Text(
                    song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = { menu = true }) {
            Icon(Icons.Rounded.ShoppingCart, "Buy ${song.title}")
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Buy on Amazon Music") },
                    onClick = { menu = false; openStore(context, "https://www.amazon.com/s?i=digital-music&k=" + Uri.encode(query)) },
                )
                DropdownMenuItem(
                    text = { Text("Find on Bandcamp") },
                    onClick = { menu = false; openStore(context, "https://bandcamp.com/search?item_type=t&q=" + Uri.encode(query)) },
                )
            }
        }
    }
}

private fun openStore(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
