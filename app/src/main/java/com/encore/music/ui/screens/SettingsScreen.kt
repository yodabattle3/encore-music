package com.encore.music.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.encore.music.data.AppSettings
import com.encore.music.data.Backup
import com.encore.music.data.EpisodeCheck
import com.encore.music.ui.components.rememberNotificationAsk
import com.encore.music.data.LibraryState
import com.encore.music.data.Support
import com.encore.music.ui.components.ConnectionCheckDialog
import com.encore.music.ui.components.SupportDialog
import com.encore.music.ui.components.UpdateDialog
import kotlinx.coroutines.launch
import com.encore.music.data.ThemeMode
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import kotlin.math.roundToInt

@Composable
fun SettingsScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val s = library.settings
    fun set(block: (AppSettings) -> AppSettings) = app.library.updateSettings(block)
    var confirm by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val updateInfo by app.updater.available.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askNotify = rememberNotificationAsk()
    var pendingRestore by remember { mutableStateOf<LibraryState?>(null) }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching { Backup.write(context, uri, app.library, app.updater.currentBuild) }.fold(
                onSuccess = { app.player.toast("Backed up ${it.describe()}") },
                onFailure = { app.player.toast(it.message ?: "Backup failed") },
            )
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { Backup.read(context, uri) }.fold(
                onSuccess = { pendingRestore = it },
                onFailure = { app.player.toast(it.message ?: "Couldn't read that file") },
            )
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Settings", style = MaterialTheme.typography.titleLarge)
            }
        }

        item { Group("Appearance") }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Theme", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(8.dp))
                val modes = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark", ThemeMode.BLACK to "Black")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    modes.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = s.theme == mode,
                            onClick = { set { it.copy(theme = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        ) { Text(label) }
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            item { Toggle("Material You colours", "Match the app to your wallpaper", s.dynamicColor) { v -> set { it.copy(dynamicColor = v) } } }
        }
        item { Toggle("Colour from album art", "Tint the player with each song's artwork", s.artworkColors) { v -> set { it.copy(artworkColors = v) } } }

        item { Group("Playback") }
        item { Toggle("Autoplay", "Keep playing similar songs when your queue ends", s.autoplay) { v -> set { it.copy(autoplay = v) } } }
        item {
            Toggle("Download liked songs", "Save songs you like for offline listening (songs from Encore's free catalog)", s.autoDownloadLiked) { v ->
                set { it.copy(autoDownloadLiked = v) }
                if (v) {
                    val lib = app.library.state.value
                    app.downloads.downloadAll(lib.liked.mapNotNull { lib.tracks[it] }.filter { app.downloads.canDownload(it) })
                }
            }
        }
        item {
            Toggle(
                "Download songs I play",
                "After you listen to a song from Encore's free catalog, it's saved to your phone so it plays offline next time",
                s.autoDownloadPlayed,
            ) { v -> set { it.copy(autoDownloadPlayed = v) } }
        }
        item {
            Toggle(
                "Keep YouTube songs going with the screen off",
                "When the screen turns off or you leave Encore, it carries on with the same songs from Audius or your phone. Nothing is downloaded.",
                s.screenOffSwitch,
            ) { v -> set { it.copy(screenOffSwitch = v) } }
        }
        item {
            var fade by remember(s.fadeSeconds) { mutableFloatStateOf(s.fadeSeconds.toFloat()) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Fade between songs", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (fade.roundToInt() == 0) "Off" else "${fade.roundToInt()} seconds fade out and in",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = fade, onValueChange = { fade = it }, valueRange = 0f..12f, steps = 11,
                    onValueChangeFinished = { set { it.copy(fadeSeconds = fade.roundToInt()) } },
                )
            }
        }
        item { Toggle("Skip silence", "Trim silent gaps at the start, end and middle of tracks", s.skipSilence) { v -> set { it.copy(skipSilence = v) } } }
        item { Toggle("Loudness boost", "Make quiet tracks louder", s.loudnessBoost) { v -> set { it.copy(loudnessBoost = v) } } }
        item { Toggle("Pause when headphones disconnect", null, s.pauseOnDisconnect) { v -> set { it.copy(pauseOnDisconnect = v) } } }
        item { Link("Equalizer", if (s.eqEnabled) "On" else "Off", Icons.Rounded.GraphicEq) { ui.openEqualizer() } }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Playback speed", style = MaterialTheme.typography.bodyLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp)) {
                    itemsIndexed(listOf(0.75f, 1f, 1.25f, 1.5f, 2f)) { _, sp ->
                        FilterChip(selected = s.speed == sp, onClick = { app.player.setSpeed(sp, s.pitch) }, label = { Text("${sp}x") })
                    }
                }
            }
        }

        item { Group("Podcasts") }
        item {
            Toggle("New episode alerts", "Get a notification when podcasts you follow post a new episode", s.episodeAlerts) { v ->
                set { it.copy(episodeAlerts = v) }
                EpisodeCheck.schedule(context, app.library.settings.value)
                if (v) askNotify()
            }
        }
        item {
            Toggle("Download new episodes", "Save new episodes of podcasts you follow, so they play offline", s.autoDownloadEpisodes) { v ->
                set { it.copy(autoDownloadEpisodes = v) }
                EpisodeCheck.schedule(context, app.library.settings.value)
            }
        }

        item { Group("Connected services") }
        item {
            val spotifyUser by app.spotify.user.collectAsState()
            Link("Spotify", spotifyUser?.let { "Connected as $it" } ?: "Not connected", Icons.Rounded.Cloud) { ui.openSpotify() }
        }
        item {
            val ytUser by app.youtube.user.collectAsState()
            Link("YouTube Music", ytUser?.let { "Connected as $it" } ?: "Not connected", Icons.Rounded.PlayCircle) { ui.openYouTube() }
        }
        if (app.youtube.isConnected) {
            item { Link("Disconnect YouTube Music", "Removes the sign-in token from this phone", Icons.Rounded.LinkOff) { confirm = "ytdisconnect" } }
        }
        if (app.spotify.isConnected) {
            item { Link("Disconnect Spotify", "Removes the sign-in token from this phone", Icons.Rounded.LinkOff) { confirm = "spotify" } }
        }
        item {
            Link(
                "YouTube API key",
                if (s.youtubeApiKey.isBlank()) "Optional: import public playlists without signing in" else "Added ✓",
                Icons.Rounded.Key,
            ) { confirm = "youtube" }
        }
        item { Link("Import a playlist", "From Spotify, YouTube Music or a song list", Icons.Rounded.Link) { ui.openImport() } }

        item { Group("Library & privacy") }
        item {
            Link("Back up your library", "Save playlists, likes, history and settings to a file", Icons.Rounded.Backup) {
                backupLauncher.launch(Backup.fileName())
            }
        }
        item {
            Link("Restore from a backup", "Add a backup's playlists, likes and history to this phone", Icons.Rounded.Restore) {
                restoreLauncher.launch(arrayOf("*/*"))
            }
        }
        item { Toggle("Save listening history", "Powers Quick picks, Recap and recommendations. Stays on this phone.", s.saveHistory) { v -> set { it.copy(saveHistory = v) } } }
        item { Link("Clear listening history", "${library.history.size} plays recorded", Icons.Rounded.Refresh) { confirm = "history" } }
        item { Link("Clear search history", null, Icons.Rounded.Refresh) { app.library.clearSearchHistory() } }
        item {
            val mb = library.downloads.values.sumOf { it.bytes } / 1_048_576.0
            Link("Remove all downloads", "${library.downloads.size} songs • ${"%.1f".format(mb)} MB", Icons.Rounded.Refresh) { confirm = "downloads" }
        }

        item { Group("Updates") }
        item { Toggle("Check for updates automatically", "Looks for a new Encore build when the app opens", s.autoUpdate) { v -> set { it.copy(autoUpdate = v) } } }
        item {
            Link("Check for updates now", "You have build ${app.updater.currentBuild}", Icons.Rounded.SystemUpdate) {
                scope.launch {
                    runCatching { app.updater.check(force = true) }.fold(
                        onSuccess = { info ->
                            if (info != null) confirm = "update"
                            else app.player.toast("You're on the latest version (build ${app.updater.currentBuild}).")
                        },
                        onFailure = { app.player.toast(it.message ?: "Couldn't check for updates") },
                    )
                }
            }
        }

        if (Support.LINKS.isNotEmpty()) {
            item { Group("Support Encore") }
            item { Link("Support the developer", "Encore is free. Donations help keep it going.", Icons.Rounded.Favorite) { confirm = "support" } }
            item { Toggle("Show support reminders", "An occasional popup, at most once a month", s.supportPrompts) { v -> set { it.copy(supportPrompts = v) } } }
        }

        item { Group("Help") }
        item { Link("Connection check", "See which services Encore can reach on this network", Icons.Rounded.NetworkCheck) { confirm = "netcheck" } }

        item { Group("About") }
        item {
            Column(Modifier.padding(16.dp)) {
                Text("Encore build ${app.updater.currentBuild}", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Streaming: Audius (free music published by independent artists)\n" +
                        "Lyrics: LRCLIB\nRadio: radio-browser.info community directory\n" +
                        "No account, no ads, no tracking. Your library is stored only on this device.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    pendingRestore?.let { backup ->
        ConfirmDialog(
            "Restore this backup?",
            "It has ${Backup.summary(backup).describe()}. They'll be added to your library; nothing on this phone is removed.\n\n" +
                "Your settings will switch to the backup's. Sign-ins and API keys aren't in backups, so they stay as they are.",
            onDismiss = { pendingRestore = null },
            confirmLabel = "Restore",
        ) {
            val added = app.library.restore(backup)
            app.player.toast("Restored: ${added.describe()} added")
        }
    }

    when (confirm) {
        "history" -> ConfirmDialog("Clear listening history?", "Your Recap, Quick picks and Most played will start fresh.", onDismiss = { confirm = null }) {
            app.library.clearHistory()
        }
        "spotify" -> ConfirmDialog("Disconnect Spotify?", "You can connect again any time.", onDismiss = { confirm = null }, confirmLabel = "Disconnect") {
            app.spotify.disconnect()
        }
        "update" -> updateInfo?.let { UpdateDialog(it, onDismiss = { confirm = null }) }
        "netcheck" -> ConnectionCheckDialog(onDismiss = { confirm = null })
        "support" -> SupportDialog(onDismiss = { confirm = null }, fromSettings = true)
        "ytdisconnect" -> ConfirmDialog("Disconnect YouTube Music?", "You can connect again any time.", onDismiss = { confirm = null }, confirmLabel = "Disconnect") {
            app.youtube.disconnect()
        }
        "youtube" -> YouTubeKeyDialog(s.youtubeApiKey, onDismiss = { confirm = null }) { key ->
            set { it.copy(youtubeApiKey = key.trim()) }
        }
        "downloads" -> ConfirmDialog("Remove all downloads?", "The songs stay in your library but will stream again.", onDismiss = { confirm = null }) {
            app.downloads.removeAll()
        }
    }
}

@Composable
private fun YouTubeKeyDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var key by remember { mutableStateOf(current) }
    val context = androidx.compose.ui.platform.LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("YouTube API key") },
        text = {
            Column {
                Text(
                    "Lets Encore read the song list of a YouTube or YouTube Music playlist (it never plays YouTube audio).\n\n" +
                        "1. Open the Google Cloud console and create a project.\n" +
                        "2. Enable \"YouTube Data API v3\".\n" +
                        "3. Go to Credentials → Create credentials → API key, and paste it here.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://console.cloud.google.com/apis/library/youtube.googleapis.com")),
                        )
                    }
                }) { Text("Open Google Cloud console") }
                OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(key); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmDialog(title: String, body: String, onDismiss: () -> Unit, confirmLabel: String = "Clear", onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Group(title: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
    }
}

@Composable
private fun Toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Link(title: String, subtitle: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
