package com.encore.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.EncoreApp
import com.encore.music.data.ImportSource
import com.encore.music.data.Importer
import com.encore.music.data.SongRef
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.friendlyError
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ImportPhase {
    data object Idle : ImportPhase
    data class Reading(val what: String) : ImportPhase
    data class Matching(val name: String, val done: Int, val total: Int) : ImportPhase
    data class Done(val name: String, val found: Int, val total: Int, val missing: List<SongRef>, val playlistId: String?) : ImportPhase
    data class Failed(val message: String) : ImportPhase
}

class ImportViewModel(private val app: EncoreApp) : ViewModel() {
    private val _phase = MutableStateFlow<ImportPhase>(ImportPhase.Idle)
    val phase: StateFlow<ImportPhase> = _phase.asStateFlow()
    private var job: Job? = null

    val busy: Boolean get() = _phase.value is ImportPhase.Reading || _phase.value is ImportPhase.Matching

    fun importLink(link: String) {
        val source = Importer.parseLink(link)
        if (source == null) {
            _phase.value = ImportPhase.Failed("That doesn't look like a Spotify or YouTube Music playlist link.")
            return
        }
        launchImport {
            when (source) {
                is ImportSource.YouTubePlaylist -> {
                    _phase.value = ImportPhase.Reading("Reading the YouTube playlist…")
                    val (name, refs) = Importer.fromYouTube(app.youtube, app.library.settings.value.youtubeApiKey, source.id)
                    matchAndSave(name, refs, "YouTube Music")
                }
                ImportSource.YouTubeLiked -> {
                    _phase.value = ImportPhase.Reading("Reading your liked songs on YouTube Music…")
                    val (name, refs) = Importer.fromYouTubeLiked(app.youtube)
                    matchAndSave(name, refs, "YouTube Music")
                }
                else -> {
                    _phase.value = ImportPhase.Reading("Reading from Spotify…")
                    val (name, refs) = Importer.fromSpotify(app.spotify, source)
                    matchAndSave(name, refs, "Spotify")
                }
            }
        }
    }

    fun importText(name: String, text: String) = launchImport {
        matchAndSave(name.trim().ifBlank { "Imported playlist" }, Importer.fromText(text), "a pasted list")
    }

    fun reset() {
        job?.cancel()
        _phase.value = ImportPhase.Idle
    }

    private fun launchImport(block: suspend () -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _phase.value = ImportPhase.Failed(
                    if (e is IllegalStateException || e is com.encore.music.data.SpotifyException || e is com.encore.music.data.YouTubeException) {
                        e.message ?: "Import failed"
                    } else {
                        friendlyError(e)
                    },
                )
            }
        }
    }

    private suspend fun matchAndSave(name: String, refs: List<SongRef>, from: String) {
        if (refs.isEmpty()) {
            _phase.value = ImportPhase.Failed("No songs found to import.")
            return
        }
        _phase.value = ImportPhase.Matching(name, 0, refs.size)
        val local = app.localLibrary()
        val (matched, missing) = Importer.match(refs, local) { done, total ->
            _phase.value = ImportPhase.Matching(name, done, total)
        }
        val playlistId = if (matched.isNotEmpty()) {
            app.library.createPlaylist(name, matched, "Imported from $from • ${matched.size} of ${refs.size} songs found")
        } else null
        _phase.value = ImportPhase.Done(name, matched.size, refs.size, missing, playlistId)
    }
}

@Composable
fun ImportScreen(initialLink: String) {
    val ui = LocalActions.current
    val app = ui.app
    val settings = LocalLibrary.current.settings
    val vm: ImportViewModel = viewModel { ImportViewModel(app) }
    val phase by vm.phase.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var link by rememberSaveable { mutableStateOf(initialLink) }
    var listName by rememberSaveable { mutableStateOf("") }
    var listText by rememberSaveable { mutableStateOf("") }
    var autoStarted by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(initialLink) {
        if (initialLink.isNotBlank() && !autoStarted) {
            autoStarted = true
            vm.importLink(initialLink)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Import a playlist", style = MaterialTheme.typography.titleLarge)
            }
        }
        item {
            Text(
                "Encore reads the song names, then finds each one in your phone's music or on Audius and builds a playlist you can play here. " +
                    "Songs that aren't available on either are listed at the end.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        when (val p = phase) {
            is ImportPhase.Reading -> item { Progress(p.what, null) }
            is ImportPhase.Matching -> item { Progress("Finding songs for \"${p.name}\": ${p.done} of ${p.total}", p.done.toFloat() / p.total.coerceAtLeast(1)) }
            is ImportPhase.Failed -> item {
                Banner(Icons.Rounded.ErrorOutline, p.message, MaterialTheme.colorScheme.errorContainer) {
                    TextButton(onClick = { vm.reset() }) { Text("OK") }
                }
            }
            is ImportPhase.Done -> {
                item {
                    Banner(
                        Icons.Rounded.CheckCircle,
                        if (p.found == 0) "None of the ${p.total} songs in \"${p.name}\" were found on your phone or Audius."
                        else "Found ${p.found} of ${p.total} songs. Saved as the playlist \"${p.name}\".",
                        MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        p.playlistId?.let { id -> Button(onClick = { ui.openPlaylist(id) }) { Text("Open playlist") } }
                        TextButton(onClick = { vm.reset() }) { Text("Import another") }
                    }
                }
                if (p.missing.isNotEmpty()) {
                    item {
                        Text(
                            "Not available (${p.missing.size})", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                        )
                    }
                    items(p.missing.take(200)) { ref ->
                        Text(
                            ref.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            ImportPhase.Idle -> Unit
        }

        item {
            Section(Icons.Rounded.Link, "From a link") {
                OutlinedTextField(
                    value = link, onValueChange = { link = it }, singleLine = true,
                    placeholder = { Text("Spotify or YouTube Music playlist link") },
                    trailingIcon = {
                        IconButton(onClick = { clipboard.getText()?.text?.let { link = it.trim() } }) { Icon(Icons.Rounded.ContentPaste, "Paste") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    buildString {
                        append("Spotify: ")
                        append(if (app.spotify.isConnected) "connected ✓" else "connect it first from Library → Spotify")
                        append("\nYouTube Music: ")
                        append(
                            when {
                                app.youtube.isConnected -> "signed in ✓ (private playlists work too)"
                                settings.youtubeApiKey.isNotBlank() -> "API key added ✓ (public playlists only)"
                                else -> "sign in from Library → YouTube Music"
                            },
                        )
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Button(onClick = { vm.importLink(link) }, enabled = link.isNotBlank() && !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Import")
                }
            }
        }
        item {
            Section(Icons.AutoMirrored.Rounded.Notes, "From a song list") {
                Text(
                    "Works with anything: paste one song per line, like \"The Weeknd - Blinding Lights\" or \"Blinding Lights by The Weeknd\".",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = listName, onValueChange = { listName = it }, singleLine = true,
                    label = { Text("Playlist name") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = listText, onValueChange = { listText = it }, minLines = 5,
                    label = { Text("Songs") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                FilledTonalButton(
                    onClick = { vm.importText(listName, listText) },
                    enabled = listText.isNotBlank() && !vm.busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text("Find these songs") }
            }
        }
    }
}

@Composable
private fun Progress(text: String, fraction: Float?) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Banner(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color, actions: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = color, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null)
                Spacer(Modifier.width(12.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

@Composable
private fun Section(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}
