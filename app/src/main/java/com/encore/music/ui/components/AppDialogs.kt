package com.encore.music.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.encore.music.data.Support
import com.encore.music.data.UpdateInfo
import com.encore.music.ui.LocalActions
import kotlinx.coroutines.launch

@Composable
fun UpdateDialog(info: UpdateInfo, onDismiss: () -> Unit) {
    val app = LocalActions.current.app
    val context = LocalContext.current
    val progress by app.updater.progress.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val downloading = progress != null

    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        icon = { Icon(Icons.Rounded.SystemUpdate, null) },
        title = { Text("Update available") },
        text = {
            Column {
                Text(
                    "${info.title} is ready. You have build ${app.updater.currentBuild}." +
                        if (info.sizeBytes > 0) " Download size: ${"%.1f".format(info.sizeBytes / 1_048_576.0)} MB." else "",
                )
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text("What's new", style = MaterialTheme.typography.titleSmall)
                    Text(
                        info.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                    )
                }
                progress?.let { p ->
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Text("Downloading… ${(p * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Android will ask you to confirm the install. Your library and settings are kept.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !downloading,
                onClick = {
                    error = null
                    if (!app.updater.canInstall()) {
                        runCatching { context.startActivity(app.updater.allowInstallsIntent()) }
                        app.player.toast("Turn on \"Allow from this source\" for Encore, then come back and tap Update again.")
                    } else {
                        scope.launch {
                            try {
                                val apk = app.updater.download(info)
                                context.startActivity(app.updater.installIntent(apk))
                                onDismiss()
                            } catch (e: Exception) {
                                error = e.message ?: "Update failed"
                            }
                        }
                    }
                },
            ) { Text(if (downloading) "Downloading…" else "Update") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = !downloading, onClick = { app.updater.skip(info); onDismiss() }) { Text("Skip this one") }
                TextButton(enabled = !downloading, onClick = onDismiss) { Text("Later") }
            }
        },
    )
}

/** Asks whether the user wants to support development. [fromSettings] hides "Don't ask again". */
@Composable
fun SupportDialog(onDismiss: () -> Unit, fromSettings: Boolean = false) {
    val app = LocalActions.current.app
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Enjoying Encore?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Encore is free, with no ads and no tracking. If it's made your music better, you can support its " +
                        "development with a small donation. It's completely optional, and everything keeps working either way.",
                )
                Support.LINKS.forEach { link ->
                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (e: ActivityNotFoundException) {
                                app.player.toast("No browser found to open ${link.label}")
                            }
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(link.label) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (fromSettings) "Close" else "Maybe later") } },
        dismissButton = {
            if (!fromSettings) {
                TextButton(onClick = {
                    app.support.disablePrompts()
                    app.player.toast("You won't be asked again. You can turn this back on in Settings.")
                    onDismiss()
                }) { Text("Don't ask again") }
            }
        },
    )
}

/** Shows which services Encore can reach, with a plain-language summary. */
@Composable
fun ConnectionCheckDialog(onDismiss: () -> Unit) {
    var run by remember { mutableStateOf(0) }
    val results by androidx.compose.runtime.produceState<List<com.encore.music.data.HostCheck>?>(null, run) {
        value = null
        value = com.encore.music.data.Diagnostics.run()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connection check") },
        text = {
            val list = results
            if (list == null) {
                Column {
                    Text("Testing Encore's connection to each service…")
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val ok = list.count { it.reachable }
                    Text(
                        when {
                            ok == list.size -> "Everything is reachable. If something still fails, try again in a minute."
                            ok == 0 -> "Encore can't reach the internet at all. Check Settings → Apps → Encore → Mobile data / Wi-Fi " +
                                "(allow both), and turn off any VPN, ad-blocker or parental-control app for a moment."
                            else -> "Some services are blocked on this connection. That's usually a school, work or carrier filter, " +
                                "or a DNS / ad-blocker setting. Try another Wi-Fi or mobile data."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    list.forEach { c ->
                        Column {
                            Text(
                                (if (c.reachable) "✓ " else "✗ ") + c.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (c.reachable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                            Text(
                                "${c.host} • phone DNS ${if (c.phoneDns) "✓" else "✗"} • backup DNS ${if (c.secureDns) "✓" else "✗"}\n${c.result}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(enabled = results != null, onClick = { run++ }) { Text("Run again") } },
    )
}
