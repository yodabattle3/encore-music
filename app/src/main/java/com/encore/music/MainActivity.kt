package com.encore.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.encore.music.ui.EncoreRoot
import com.encore.music.ui.theme.EncoreTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as EncoreApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by app.library.settings.collectAsStateWithLifecycle()
            EncoreTheme(settings) {
                EncoreRoot(app)
            }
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
