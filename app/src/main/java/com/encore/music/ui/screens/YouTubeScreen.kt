package com.encore.music.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.EncoreApp
import com.encore.music.data.DeviceCode
import com.encore.music.data.Importer
import com.encore.music.data.Source
import com.encore.music.data.Track
import com.encore.music.data.YtPlaylist
import com.encore.music.data.YtVideo
import com.encore.music.playback.ExternalPlayback
import com.encore.music.playback.ExternalPlayers
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.Artwork
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.appear
import com.encore.music.ui.formatDuration
import com.encore.music.ui.player.LyricsDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private fun startSafely(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        (context.applicationContext as EncoreApp).player.toast("No app can open this")
    }
}

private fun openWeb(context: Context, url: String) = startSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

/** Plays the closest free/local copy of a YouTube song inside Encore. */
private fun playMatchInEncore(app: EncoreApp, video: YtVideo) {
    app.appScope.launch {
        val ref = video.song
        val match = Importer.findLocal(ref, app.localLibrary()) ?: Importer.findAudius(ref)
        if (match != null) app.player.play(listOf(match), 0, "Matched from YouTube Music")
        else app.player.toast("\"${ref.title}\" isn't on your phone or on Audius.")
    }
}

/** Keeps the Google sign-in polling alive while the user approves in the browser. */
class YouTubeSignInViewModel(private val app: EncoreApp) : ViewModel() {
    private val _code = MutableStateFlow<DeviceCode?>(null)
    val code: StateFlow<DeviceCode?> = _code.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private var job: Job? = null

    fun start() {
        job?.cancel()
        _error.value = null
        job = viewModelScope.launch {
            try {
                val c = app.youtube.startSignIn()
                _code.value = c
                val name = app.youtube.finishSignIn(c)
                app.player.toast("Connected to YouTube as $name")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                _error.value = "Couldn't reach Google from Encore (${e.message ?: "network error"}). " +
                    "Open Settings → Connection check to see what's blocked."
            } catch (e: Exception) {
                _error.value = e.message ?: "Sign-in failed"
            } finally {
                _code.value = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _code.value = null
    }
}

@Composable
fun YouTubeScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val user by app.youtube.user.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("YouTube Music", style = MaterialTheme.typography.titleLarge)
                if (user != null) Text("Signed in as $user", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (user == null) YouTubeSetup() else YouTubeConnected()
    }
}

@Composable
private fun YouTubeSetup() {
    val app = LocalActions.current.app
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val settings = LocalLibrary.current.settings
    var clientId by rememberSaveable { mutableStateOf(settings.ytClientId) }
    var secret by rememberSaveable { mutableStateOf(settings.ytClientSecret) }
    val vm: YouTubeSignInViewModel = viewModel { YouTubeSignInViewModel(app) }
    val code by vm.code.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
        val pending = code
        if (pending != null) {
            Text("Approve Encore on Google", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Open ${pending.verificationUrl.removePrefix("https://")} on this phone or any computer, sign in with the Google account " +
                    "you use for YouTube Music, and enter this code:",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp),
            )
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(pending.userCode, fontFamily = FontFamily.Monospace, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { clipboard.setText(AnnotatedString(pending.userCode)); app.player.toast("Code copied") }) {
                        Icon(Icons.Rounded.ContentCopy, "Copy code")
                    }
                }
            }
            Button(onClick = { openWeb(context, pending.verificationUrl) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Google sign-in")
            }
            Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Waiting for you to approve… then come back here.", style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = { vm.cancel() }) { Text("Cancel") }
            return@Column
        }

        Text("Connect your YouTube Music account", style = MaterialTheme.typography.headlineSmall)
        Text(
            "See your YouTube Music playlists and liked songs in Encore, play them right here, and import them into " +
                "Encore playlists. Uses Google's official YouTube API with read-only access.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text("One-time setup (about 5 minutes, free)", style = MaterialTheme.typography.titleMedium)
        SetupStep(1, "Create a Google Cloud project (any name).", "Create project") { openWeb(context, "https://console.cloud.google.com/projectcreate") }
        SetupStep(2, "Enable \"YouTube Data API v3\" for that project.", "Open API page") { openWeb(context, "https://console.cloud.google.com/apis/library/youtube.googleapis.com") }
        SetupStep(
            3,
            "Open Google Auth Platform → Get started. Enter an app name and your email, choose \"External\", then under Audience add your own Google account as a Test user.",
            "Open Auth Platform",
        ) { openWeb(context, "https://console.cloud.google.com/auth/overview") }
        SetupStep(
            4,
            "Go to Clients → Create client → Application type \"TVs and Limited Input devices\". Copy the Client ID and Client secret it shows.",
            "Open Clients",
        ) { openWeb(context, "https://console.cloud.google.com/auth/clients") }
        SetupStep(5, "Paste both below and tap Connect.", null, null)
        OutlinedTextField(clientId, { clientId = it.trim() }, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        OutlinedTextField(secret, { secret = it.trim() }, label = { Text("Client secret") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
        Button(
            onClick = {
                app.library.updateSettings { it.copy(ytClientId = clientId.trim(), ytClientSecret = secret.trim()) }
                vm.start()
            },
            enabled = clientId.contains(".apps.googleusercontent.com") && secret.length >= 10,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        ) { Text("Connect YouTube Music") }
        Text(
            "If Google says \"Access blocked\", add the Google account you sign in with under Audience → Test users. " +
                "While the app is in \"Testing\", Google asks you to reconnect every 7 days.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SetupStep(n: Int, text: String, button: String?, onClick: (() -> Unit)?) {
    Row(Modifier.padding(top = 14.dp)) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) {
            Box(contentAlignment = Alignment.Center) { Text("$n", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge) }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (button != null && onClick != null) {
                FilledTonalButton(onClick = onClick, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(button)
                }
            }
        }
    }
}

private val YT_TABS = listOf("Playlists", "Liked songs", "Search")

@Composable
private fun YouTubeConnected() {
    val ui = LocalActions.current
    val app = ui.app
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var musicOnly by rememberSaveable { mutableStateOf(true) }
    val playlistsVm: LoadViewModel<List<YtPlaylist>> = viewModel(key = "yt:playlists") { LoadViewModel { app.youtube.myPlaylists() } }
    val likedVm: LoadViewModel<List<YtVideo>> = viewModel(key = "yt:liked") { LoadViewModel { app.youtube.likedVideos() } }

    Column(Modifier.fillMaxSize()) {
        // Songs now play inside Encore, so only show the YouTube Music app's controls if access was already given.
        ExternalNowPlayingSection(ExternalPlayers.YOUTUBE_MUSIC, promptForAccess = false)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(YT_TABS) { i, label -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) }) }
        }
        when (tab) {
            0 -> {
                val state by playlistsVm.state.collectAsStateWithLifecycle()
                when (val s = state) {
                    Load.Loading -> LoadingState()
                    is Load.Err -> ErrorState(s.message, onRetry = { playlistsVm.reload() })
                    is Load.Ok -> if (s.value.isEmpty()) {
                        MessageState(Icons.Rounded.MusicNote, "No playlists on this account", body = "Playlists you create in YouTube or YouTube Music show up here.")
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            itemsIndexed(s.value, key = { _, p -> p.id }) { _, p ->
                                ListRow(p.title, "Playlist • ${p.count} songs", p.thumbnail, trailing = {
                                    IconButton(onClick = { ui.openImport("https://music.youtube.com/playlist?list=${p.id}") }) {
                                        Icon(Icons.Rounded.Download, "Import to Encore")
                                    }
                                }) { ui.openYouTubePlaylist(p.id) }
                            }
                        }
                    }
                }
            }
            1 -> {
                val state by likedVm.state.collectAsStateWithLifecycle()
                when (val s = state) {
                    Load.Loading -> LoadingState()
                    is Load.Err -> ErrorState(s.message, onRetry = { likedVm.reload() })
                    is Load.Ok -> {
                        val list = if (musicOnly) s.value.filter { it.isMusic } else s.value
                        YtVideoList(list, playlistId = null, title = "Liked on YouTube Music", header = {
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(onClick = { ui.playYouTube(list, 0, "Liked on YouTube Music") }, enabled = list.isNotEmpty()) {
                                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play")
                                    }
                                    FilledTonalButton(onClick = { ui.playYouTube(list, 0, "Liked on YouTube Music", shuffle = true) }, enabled = list.isNotEmpty()) {
                                        Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shuffle")
                                    }
                                }
                                ScreenOffButton(list, "Liked on YouTube Music")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    FilterChip(selected = musicOnly, onClick = { musicOnly = !musicOnly }, label = { Text("Music only") })
                                    TextButton(onClick = { ui.openImport("youtube:liked") }, enabled = list.isNotEmpty()) {
                                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Import to Encore")
                                    }
                                }
                            }
                        })
                    }
                }
            }
            else -> YtSearch()
        }
    }
}

/** Lyrics and controls for whatever YouTube Music (or another app) is playing. */
@Composable
fun ExternalNowPlayingSection(preferredPackage: String?, promptForAccess: Boolean = true) {
    val context = LocalContext.current
    val access by produceState(ExternalPlayers.hasAccess(context)) {
        while (true) {
            value = ExternalPlayers.hasAccess(context)
            delay(2_000)
        }
    }
    if (!access) {
        if (!promptForAccess) return
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Lyrics & controls for YouTube Music", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Let Encore see what the YouTube Music app is playing to show synced lyrics and play/skip buttons here. " +
                        "Android calls this \"notification access\"; Encore only reads the now-playing info.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { startSafely(context, ExternalPlayers.accessSettingsIntent()) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Allow access")
                }
            }
        }
        return
    }
    var tick by remember { mutableIntStateOf(0) }
    val playback by produceState<ExternalPlayback?>(null, tick) {
        while (true) {
            value = ExternalPlayers.current(context, preferredPackage)
            delay(1_000)
        }
    }
    val p = playback ?: return
    val position by produceState(p.positionMs(), p) {
        while (true) {
            value = p.positionMs()
            delay(250)
        }
    }
    var showLyrics by remember { mutableStateOf(false) }

    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val art = p.art
                if (art != null) {
                    Image(art.asImageBitmap(), null, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                } else {
                    Artwork(null, Modifier.size(56.dp), RoundedCornerShape(8.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (p.playing) "PLAYING IN " else "PAUSED IN ") + p.appName.uppercase(),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                    )
                    Text(p.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { showLyrics = true }) { Icon(Icons.Rounded.Lyrics, "Lyrics") }
            }
            if (p.durationMs > 0) {
                LinearProgressIndicator(
                    progress = { (position.toFloat() / p.durationMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDuration(position), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { ExternalPlayers.previous(context, p); tick++ }) { Icon(Icons.Rounded.SkipPrevious, "Previous") }
                IconButton(onClick = { ExternalPlayers.togglePlay(context, p); tick++ }) {
                    Icon(if (p.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (p.playing) "Pause" else "Play")
                }
                IconButton(onClick = { ExternalPlayers.next(context, p); tick++ }) { Icon(Icons.Rounded.SkipNext, "Next") }
                Spacer(Modifier.weight(1f))
                Text(formatDuration(p.durationMs), style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    if (showLyrics) {
        val lookup = Track(
            id = "ext:${p.packageName}:${p.title}:${p.artist}", title = p.title, artist = p.artist, album = p.album,
            streamUrl = "", durationMs = p.durationMs, source = Source.LOCAL,
        )
        LyricsDialog(lookup, position, onSeek = { ExternalPlayers.seek(context, p, it); tick++ }, onDismiss = { showLyrics = false })
    }
}

@Composable
private fun YtVideoList(videos: List<YtVideo>, playlistId: String?, title: String?, header: (@Composable () -> Unit)? = null) {
    val ui = LocalActions.current
    if (videos.isEmpty() && header == null) {
        MessageState(Icons.Rounded.MusicNote, "Nothing here")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (header != null) item { header() }
        itemsIndexed(videos, key = { i, v -> "$i:${v.id}" }) { i, v ->
            YtVideoRow(v, playlistId, Modifier.animateItem().appear(i)) { ui.playYouTube(videos, i, title) }
        }
    }
}

@Composable
private fun YtVideoRow(video: YtVideo, playlistId: String?, modifier: Modifier = Modifier, onPlay: () -> Unit) {
    val app = LocalActions.current.app
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val song = video.song
    Row(
        modifier.fillMaxWidth().clickable(onClick = onPlay)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(video.thumbnail, Modifier.size(52.dp), RoundedCornerShape(10.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(song.artist, if (video.durationMs > 0) formatDuration(video.durationMs) else "").filter { it.isNotBlank() }.joinToString(" • "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Play in Encore") }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                    onClick = { menu = false; onPlay() },
                )
                DropdownMenuItem(
                    text = { Text("Find a copy for offline / background play") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    onClick = { menu = false; playMatchInEncore(app, video) },
                )
                DropdownMenuItem(
                    text = { Text("Open in YouTube Music") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                    onClick = { menu = false; startSafely(context, app.youtube.openIntent(video.id, playlistId)) },
                )
            }
        }
    }
}

@Composable
private fun YtSearch() {
    val app = LocalActions.current.app
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val results by produceState<Load<List<YtVideo>>?>(null, submitted) {
        if (submitted.isBlank()) {
            value = null
            return@produceState
        }
        value = Load.Loading
        value = runCatching { app.youtube.searchMusic(submitted) }.fold({ Load.Ok(it) }, { Load.Err(it.message ?: "Search failed") })
    }
    Column {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text("Search YouTube Music") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = ""; submitted = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
            singleLine = true, shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitted = query.trim(); focus.clearFocus() }),
        )
        when (val r = results) {
            null -> MessageState(
                Icons.Rounded.Search, "Search YouTube Music",
                body = "Press search on the keyboard. Tap a result to play it right here in Encore. (Google allows about 100 searches a day per API project.)",
            )
            Load.Loading -> LoadingState()
            is Load.Err -> MessageState(Icons.Rounded.MusicOff, "Search failed", body = r.message)
            is Load.Ok -> YtVideoList(r.value, playlistId = null, title = "Search: $submitted")
        }
    }
}

private data class YtPlaylistData(val title: String, val videos: List<YtVideo>)

@Composable
fun YouTubePlaylistScreen(id: String) {
    val ui = LocalActions.current
    val app = ui.app
    val context = LocalContext.current
    val vm: LoadViewModel<YtPlaylistData> = viewModel(key = "yt:pl:$id") {
        LoadViewModel { YtPlaylistData(runCatching { app.youtube.playlistTitle(id) }.getOrNull() ?: "Playlist", app.youtube.playlistVideos(id)) }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp)) {
            IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { startSafely(context, app.youtube.openPlaylistIntent(id)) }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in YouTube Music")
            }
        }
        when (val s = state) {
            Load.Loading -> LoadingState()
            is Load.Err -> ErrorState(s.message, onRetry = { vm.reload() })
            is Load.Ok -> YtVideoList(s.value.videos, playlistId = id, title = s.value.title, header = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Artwork(s.value.videos.firstOrNull()?.thumbnail, Modifier.size(180.dp), RoundedCornerShape(12.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(s.value.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${s.value.videos.size} songs", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    val videos = s.value.videos
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { ui.playYouTube(videos, 0, s.value.title) }, enabled = videos.isNotEmpty()) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play")
                        }
                        FilledTonalButton(onClick = { ui.playYouTube(videos, 0, s.value.title, shuffle = true) }, enabled = videos.isNotEmpty()) {
                            Icon(Icons.Rounded.Shuffle, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle")
                        }
                    }
                    ScreenOffButton(videos, s.value.title)
                    TextButton(onClick = { ui.openImport("https://music.youtube.com/playlist?list=$id") }) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import into an Encore playlist")
                    }
                    Spacer(Modifier.height(8.dp))
                }
            })
        }
    }
}

/** Finds copies of these songs that Encore can play with the screen off. */
@Composable
private fun ScreenOffButton(videos: List<YtVideo>, title: String?) {
    val ui = LocalActions.current
    var open by remember { mutableStateOf(false) }
    FilledTonalButton(onClick = { open = true }, enabled = videos.isNotEmpty(), modifier = Modifier.padding(top = 4.dp)) {
        Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Play with screen off")
    }
    if (open) ScreenOffPlayDialog(videos, title, onDismiss = { open = false }, onPlaying = { ui.openPlayer() })
}
