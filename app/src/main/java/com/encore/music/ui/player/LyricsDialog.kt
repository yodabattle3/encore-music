package com.encore.music.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.encore.music.data.Lyrics
import com.encore.music.data.LyricsApi
import com.encore.music.data.Track
import com.encore.music.ui.Load
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.friendlyError

/** Full-screen synced lyrics for a song playing in another app (Spotify, YouTube Music…). */
@Composable
fun LyricsDialog(track: Track, positionMs: Long, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    val lyrics by produceState<Load<Lyrics?>>(Load.Loading, track.id, track.title) {
        value = Load.Loading
        value = runCatching { LyricsApi.find(track) }.fold({ Load.Ok(it) }, { Load.Err(friendlyError(it)) })
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.KeyboardArrowDown, "Close lyrics") }
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                when (val l = lyrics) {
                    Load.Loading -> LoadingState()
                    is Load.Err -> MessageState(Icons.Rounded.MusicOff, "Couldn't load lyrics", body = l.message)
                    is Load.Ok -> {
                        val v = l.value
                        when {
                            v == null -> MessageState(Icons.Rounded.Lyrics, "No lyrics found for this song")
                            v.instrumental -> MessageState(Icons.Rounded.MusicOff, "♪ Instrumental ♪")
                            v.synced != null -> LyricsLines(v.synced, positionMs, onSeek)
                            else -> Text(
                                v.plain.orEmpty(), style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
