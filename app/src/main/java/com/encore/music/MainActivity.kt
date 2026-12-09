package com.encore.music

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
        // Only on a fresh start, so rotating the phone doesn't repeat a shortcut.
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Finishes Spotify sign-in when the browser redirects back to Encore. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action == SHORTCUT_ACTION) {
            app.pendingShortcut.value = intent.getStringExtra("target")
            return
        }
        val data = intent?.data ?: return
        if (!app.spotify.isCallback(data)) return
        intent.data = null
        app.appScope.launch {
            val message = runCatching { "Connected to Spotify as ${app.spotify.handleCallback(data)}" }
                .getOrElse { it.message ?: "Spotify sign-in failed" }
            app.player.toast(message)
        }
    }

    companion object {
        /** Sent by the home-screen shortcuts in res/xml/shortcuts.xml. */
        const val SHORTCUT_ACTION = "com.encore.music.SHORTCUT"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val disconnectLater = Runnable { app.player.disconnect() }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(disconnectLater)
        app.player.connect()
    }

    override fun onStop() {
        // YouTube's player has to stop now. If it was playing, Encore's own player carries on with
        // copies of the same songs, so the music keeps going with the screen off.
        val tookOver = !isChangingConfigurations && app.ytHandoff.leaveApp()
        if (tookOver) {
            // Give the player a moment to start before letting go of it.
            handler.postDelayed(disconnectLater, 4_000)
        } else {
            app.player.disconnect()
        }
        super.onStop()
    }
}
