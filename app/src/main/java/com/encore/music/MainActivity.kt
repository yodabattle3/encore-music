package com.encore.music

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.encore.music.ui.EncoreRoot
import com.encore.music.ui.theme.EncoreTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as EncoreApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) app.support.recordOpen()
        setContent {
            val settings by app.library.settings.collectAsStateWithLifecycle()
            EncoreTheme(settings) {
                EncoreRoot(app)
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Finishes Spotify sign-in when the browser redirects back to Encore. */
    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (!app.spotify.isCallback(data)) return
        intent.data = null
        app.appScope.launch {
            val message = runCatching { "Connected to Spotify as ${app.spotify.handleCallback(data)}" }
                .getOrElse { it.message ?: "Spotify sign-in failed" }
            app.player.toast(message)
        }
    }

    override fun onStart() {
        super.onStart()
        app.player.connect()
    }

    override fun onStop() {
        app.player.disconnect()
        super.onStop()
    }
}
