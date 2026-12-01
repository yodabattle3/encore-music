package com.encore.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.InetAddress

data class HostCheck(
    val label: String,
    val host: String,
    val phoneDns: Boolean,
    val secureDns: Boolean,
    val result: String,
    val reachable: Boolean,
)

/** Checks which online services Encore can reach, to explain connection problems. */
object Diagnostics {
    private val HOSTS = listOf(
        "Music streaming (Audius)" to "api.audius.co",
        "Google sign-in" to "oauth2.googleapis.com",
        "Google sign-in (backup)" to "accounts.google.com",
        "YouTube API" to "www.googleapis.com",
        "Spotify" to "api.spotify.com",
        "Lyrics" to "lrclib.net",
        "Radio directory" to "de1.api.radio-browser.info",
        "App updates" to "api.github.com",
    )

    suspend fun run(): List<HostCheck> = withContext(Dispatchers.IO) {
        coroutineScope { HOSTS.map { (label, host) -> async { check(label, host) } }.awaitAll() }
    }

    private fun check(label: String, host: String): HostCheck {
        val phone = runCatching { InetAddress.getAllByName(host).isNotEmpty() }.getOrDefault(false)
        val secure = runCatching { Net.secureLookup(host).isNotEmpty() }.getOrDefault(false)
        val result = runCatching {
            Net.client.newCall(Request.Builder().url("https://$host/").build()).execute().use { "Connected (HTTP ${it.code})" }
        }
        return HostCheck(
            label = label,
            host = host,
            phoneDns = phone,
            secureDns = secure,
            result = result.getOrElse { e -> "${e.javaClass.simpleName}: ${e.message ?: "failed"}" },
            reachable = result.isSuccess,
        )
    }
}
