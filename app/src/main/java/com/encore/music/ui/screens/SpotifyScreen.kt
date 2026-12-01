package com.encore.music.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.EncoreApp
import com.encore.music.data.Importer
import com.encore.music.data.LyricsApi
import com.encore.music.data.SongRef
import com.encore.music.data.Spotify
import com.encore.music.data.SpotifyNowPlaying
import com.encore.music.data.SpotifyPlayResult
import com.encore.music.data.SpotifyPlaylist
import com.encore.music.data.SpotifyTrack
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.formatDuration
import com.encore.music.ui.friendlyError
import com.encore.music.ui.player.LyricsLines
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Starts playback in the Spotify app, opening it first if it isn't running. */
fun playOnSpotify(app: EncoreApp, context: Context, uris: List<String>, offset: Int, contextUri: String? = null) {
    app.player.pause()
    app.appScope.launch {
        when (val result = app.spotify.play(uris, offset, contextUri)) {
            SpotifyPlayResult.Ok -> app.player.toast("Playing on Spotify")
            is SpotifyPlayResult.Failed -> app.player.toast(result.message)
            SpotifyPlayResult.NoDevice -> {
                val target = contextUri ?: uris.getOrNull(offset) ?: return@launch
                try {
                    context.startActivity(app.spotify.openInSpotifyIntent(target))
                } catch (e: ActivityNotFoundException) {
                    app.player.toast("Install the Spotify app to play Spotify songs.")
                    return@launch
                }
                val retry = app.spotify.playWhenReady(uris, offset, contextUri)
                if (retry is SpotifyPlayResult.Failed) app.player.toast(retry.message)
            }
        }
    }
}

/** Plays the closest free/local match of a Spotify song inside Encore. */
private fun playMatchInEncore(app: EncoreApp, track: SpotifyTrack) {
    app.appScope.launch {
        val ref = SongRef(track.name, track.artists.substringBefore(","), track.durationMs)
        val match = Importer.findLocal(ref, app.localLibrary()) ?: Importer.findAudius(ref)
        if (match != null) app.player.play(listOf(match), 0, "Matched from Spotify")
        else app.player.toast("\"${track.name}\" isn't on your phone or on Audius.")
    }
}

private val SP_TABS = listOf("Playlists", "Liked songs", "Search")

@Composable
fun SpotifyScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val user by app.spotify.user.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Spotify", style = MaterialTheme.typography.titleLarge)
                if (user != null) Text("Signed in as $user", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (user == null) SpotifySetup() else SpotifyConnected(app.spotify)
    }
}

@Composable
private fun SpotifySetup() {
    val ui = LocalActions.current
    val app = ui.app
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val saved = LocalLibrary.current.settings.spotifyClientId
    var clientId by rememberSaveable { mutableStateOf(saved) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
        Text("Connect your Spotify account", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Browse your Spotify playlists, liked songs and search inside Encore, see synced lyrics for what's playing, " +
                "and import playlists. Songs play through the official Spotify app, which Encore controls like a remote. " +
                "Playback control needs Spotify Premium; browsing and importing work on any account.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Text("One-time setup (about 2 minutes)", style = MaterialTheme.typography.titleMedium)
        Step(1, "Open the Spotify developer dashboard, log in, and tap \"Create app\".")
        FilledTonalButton(
            onClick = { openUrl(context, "https://developer.spotify.com/dashboard") },
            modifier = Modifier.padding(start = 36.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Open dashboard")
        }
        Step(2, "Give it any name and description. Under \"Redirect URIs\" add exactly:")
        Surface(
            shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(start = 36.dp, top = 4.dp).fillMaxWidth(),
        ) {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Spotify.REDIRECT_URI, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString(Spotify.REDIRECT_URI))
                    app.player.toast("Copied")
                }) { Icon(Icons.Rounded.ContentCopy, "Copy") }
            }
        }
        Step(3, "Tick \"Web API\", agree to the terms, and save. Then open the app's Settings and copy its Client ID.")
        Step(4, "Paste the Client ID here and connect. Spotify will ask you to approve access.")
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it.trim() },
            label = { Text("Client ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Button(
            onClick = {
                app.library.updateSettings { it.copy(spotifyClientId = clientId.trim()) }
                val intent = app.spotify.authorizeIntent()
                if (intent == null) app.player.toast("Paste your Client ID first") else openIntent(context, intent)
            },
            enabled = clientId.length >= 16,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        ) { Text("Connect Spotify") }
        Text(
            "Encore only stores a sign-in token on this phone. You can disconnect any time, or remove access at spotify.com/account.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(top = 14.dp)) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) {
            Box(contentAlignment = Alignment.Center) { Text("$n", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge) }
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SpotifyConnected(spotify: Spotify) {
    val ui = LocalActions.current
    val app = ui.app
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showLyrics by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val nowPlaying by produceState<SpotifyNowPlaying?>(null, refresh) {
        while (true) {
            value = runCatching { spotify.nowPlaying() }.getOrElse { value }
            delay(3_000)
        }
    }
    val position by produceState(0L, nowPlaying) {
        while (true) {
            val np = nowPlaying
            value = when {
                np == null -> 0L
                np.isPlaying -> np.progressMs + (System.currentTimeMillis() - np.fetchedAt)
                else -> np.progressMs
            }
            delay(250)
        }
    }

    val playlistsVm: LoadViewModel<List<SpotifyPlaylist>> = viewModel(key = "sp:playlists") { LoadViewModel { spotify.myPlaylists() } }
    val likedVm: LoadViewModel<List<SpotifyTrack>> = viewModel(key = "sp:liked") { LoadViewModel { spotify.likedTracks() } }

    Column(Modifier.fillMaxSize()) {
        nowPlaying?.track?.let { t ->
            NowPlayingCard(
                t, nowPlaying?.isPlaying == true, position, nowPlaying?.deviceName,
                onToggle = { scope.launch { if (nowPlaying?.isPlaying == true) spotify.pause() else spotify.resume(); delay(400); refresh++ } },
                onNext = { scope.launch { spotify.next(); delay(600); refresh++ } },
                onPrevious = { scope.launch { spotify.previous(); delay(600); refresh++ } },
                onLyrics = { showLyrics = true },
            )
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(SP_TABS) { i, label -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) }) }
        }
        when (tab) {
            0 -> {
                val state by playlistsVm.state.collectAsStateWithLifecycle()
                when (val s = state) {
                    Load.Loading -> LoadingState()
                    is Load.Err -> ErrorState(s.message, onRetry = { playlistsVm.reload() })
                    is Load.Ok -> if (s.value.isEmpty()) MessageState(Icons.Rounded.MusicNote, "No playlists on this Spotify account") else
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            itemsIndexed(s.value, key = { _, p -> p.id }) { _, p ->
                                ListRow(p.name, "Playlist • ${p.owner} • ${p.trackCount} songs", p.imageUrl, trailing = {
                                    IconButton(onClick = { ui.openImport("https://open.spotify.com/playlist/${p.id}") }) {
                                        Icon(Icons.Rounded.Download, "Import to Encore")
                                    }
                                }) { ui.openSpotifyPlaylist(p.id) }
                            }
                        }
                }
            }
            1 -> {
                val state by likedVm.state.collectAsStateWithLifecycle()
                when (val s = state) {
                    Load.Loading -> LoadingState()
                    is Load.Err -> ErrorState(s.message, onRetry = { likedVm.reload() })
                    is Load.Ok -> SpotifyTrackList(s.value, header = {
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { playOnSpotify(app, context, s.value.map { it.uri }, 0) }, enabled = s.value.isNotEmpty()) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Play on Spotify")
                            }
                        }
                    })
                }
            }
            else -> SpotifySearch(spotify)
        }
    }

    if (showLyrics) {
        nowPlaying?.track?.let { t ->
            SpotifyLyricsDialog(t, position, onSeek = { ms -> scope.launch { spotify.seek(ms); delay(300); refresh++ } }, onDismiss = { showLyrics = false })
        }
    }
}

@Composable
private fun NowPlayingCard(
    track: SpotifyTrack,
    playing: Boolean,
    positionMs: Long,
    device: String?,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onLyrics: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(track.imageUrl, Modifier.size(56.dp), RoundedCornerShape(8.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (playing) "PLAYING ON SPOTIFY" + (device?.let { " • $it" } ?: "") else "PAUSED ON SPOTIFY",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                    )
                    Text(track.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artists, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onLyrics) { Icon(Icons.Rounded.Lyrics, "Lyrics") }
            }
            LinearProgressIndicator(
                progress = { if (track.durationMs > 0) (positionMs.toFloat() / track.durationMs).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDuration(positionMs), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onPrevious) { Icon(Icons.Rounded.SkipPrevious, "Previous") }
                IconButton(onClick = onToggle) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play") }
                IconButton(onClick = onNext) { Icon(Icons.Rounded.SkipNext, "Next") }
                Spacer(Modifier.weight(1f))
                Text(formatDuration(track.durationMs), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun SpotifyLyricsDialog(track: SpotifyTrack, positionMs: Long, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    val lyrics by produceState<Load<com.encore.music.data.Lyrics?>>(Load.Loading, track.id) {
        value = Load.Loading
        value = runCatching { LyricsApi.find(track.asLookupTrack()) }.fold({ Load.Ok(it) }, { Load.Err(friendlyError(it)) })
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.KeyboardArrowDown, "Close lyrics") }
                    Column(Modifier.weight(1f)) {
                        Text(track.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artists, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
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

@Composable
private fun SpotifyTrackList(tracks: List<SpotifyTrack>, header: (@Composable () -> Unit)? = null) {
    val app = LocalActions.current.app
    val context = LocalContext.current
    if (tracks.isEmpty()) {
        MessageState(Icons.Rounded.MusicNote, "Nothing here")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (header != null) item { header() }
        itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
            SpotifyTrackRow(t, onClick = { playOnSpotify(app, context, tracks.map { it.uri }, i) })
        }
    }
}

@Composable
private fun SpotifyTrackRow(track: SpotifyTrack, onClick: () -> Unit) {
    val app = LocalActions.current.app
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.imageUrl, Modifier.size(52.dp), RoundedCornerShape(6.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${track.artists} • ${formatDuration(track.durationMs)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Play on Spotify") }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }, onClick = { menu = false; onClick() })
                DropdownMenuItem(
                    text = { Text("Find & play in Encore") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    onClick = { menu = false; playMatchInEncore(app, track) },
                )
                DropdownMenuItem(
                    text = { Text("Open in Spotify app") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                    onClick = { menu = false; openIntent(context, app.spotify.openInSpotifyIntent(track.uri)) },
                )
            }
        }
    }
}

@Composable
private fun SpotifySearch(spotify: Spotify) {
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val results by produceState<Load<List<SpotifyTrack>>?>(null, submitted) {
        if (submitted.isBlank()) {
            value = null
            return@produceState
        }
        value = Load.Loading
        value = runCatching { spotify.search(submitted) }.fold({ Load.Ok(it) }, { Load.Err(it.message ?: friendlyError(it)) })
    }
    LaunchedEffect(query) {
        delay(450)
        if (query.trim().length >= 2) submitted = query.trim()
    }
    Column {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text("Search Spotify") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = ""; submitted = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
            singleLine = true, shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitted = query.trim(); focus.clearFocus() }),
        )
        when (val r = results) {
            null -> MessageState(Icons.Rounded.Search, "Search millions of songs on Spotify", body = "Tap a result to play it in the Spotify app.")
            Load.Loading -> LoadingState()
            is Load.Err -> MessageState(Icons.Rounded.MusicOff, "Search failed", body = r.message)
            is Load.Ok -> SpotifyTrackList(r.value)
        }
    }
}

private data class SpPlaylistData(val playlist: SpotifyPlaylist?, val tracks: List<SpotifyTrack>)

@Composable
fun SpotifyPlaylistScreen(id: String) {
    val ui = LocalActions.current
    val app = ui.app
    val context = LocalContext.current
    val vm: LoadViewModel<SpPlaylistData> = viewModel(key = "sp:pl:$id") {
        LoadViewModel { SpPlaylistData(app.spotify.playlist(id), app.spotify.playlistTracks(id)) }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.reload() }) { Icon(Icons.Rounded.Refresh, "Reload") }
        }
        when (val s = state) {
            Load.Loading -> LoadingState()
            is Load.Err -> ErrorState(s.message, onRetry = { vm.reload() })
            is Load.Ok -> {
                val p = s.value.playlist
                val tracks = s.value.tracks
                SpotifyTrackList(tracks, header = {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Artwork(p?.imageUrl ?: tracks.firstOrNull()?.imageUrl, Modifier.size(180.dp), RoundedCornerShape(12.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(p?.name ?: "Playlist", style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${p?.owner ?: ""} • ${tracks.size} songs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { playOnSpotify(app, context, tracks.map { it.uri }, 0, p?.uri) }) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Play on Spotify")
                            }
                            FilledTonalButton(onClick = { ui.openImport("https://open.spotify.com/playlist/$id") }) {
                                Icon(Icons.Rounded.Download, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Import")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                })
            }
        }
    }
}

private fun openUrl(context: Context, url: String) = openIntent(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

private fun openIntent(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        (context.applicationContext as EncoreApp).player.toast("No app can open this")
    }
}
