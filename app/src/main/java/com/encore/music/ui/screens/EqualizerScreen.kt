package com.encore.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.components.MessageState
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val s = LocalLibrary.current.settings
    val info by app.effects.info.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { ui.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Equalizer", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Switch(checked = s.eqEnabled, onCheckedChange = { v -> app.library.updateSettings { it.copy(eqEnabled = v) } }, modifier = Modifier.padding(end = 12.dp))
            }
        }
        val eq = info
        if (eq == null) {
            item {
                MessageState(
                    Icons.Rounded.GraphicEq, "Equalizer starts with playback",
                    body = "Play a song, then come back here. Some phones don't offer an equalizer to apps.",
                )
            }
            return@LazyColumn
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = s.eqPreset == -1, onClick = { app.library.updateSettings { it.copy(eqPreset = -1) } }, label = { Text("Custom") })
                }
                itemsIndexed(eq.presets) { i, name ->
                    FilterChip(
                        selected = s.eqPreset == i,
                        onClick = {
                            val levels = app.effects.presetLevels(i).orEmpty()
                            app.library.updateSettings { it.copy(eqPreset = i, eqBands = levels, eqEnabled = true) }
                        },
                        label = { Text(name) },
                    )
                }
            }
        }
        item {
            val levels = remember(s.eqBands, eq) {
                mutableStateListOf<Float>().apply {
                    eq.bandFreqs.indices.forEach { add(s.eqBands.getOrNull(it)?.toFloat() ?: 0f) }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                eq.bandFreqs.forEachIndexed { i, hz ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (hz >= 1000) "${"%.1f".format(hz / 1000f).removeSuffix(".0")}k" else "$hz", Modifier.width(48.dp), style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = levels[i],
                            onValueChange = { levels[i] = it },
                            onValueChangeFinished = {
                                app.library.updateSettings { st ->
                                    st.copy(eqBands = levels.map { it.roundToInt() }, eqPreset = -1, eqEnabled = true)
                                }
                            },
                            valueRange = eq.minLevel.toFloat()..eq.maxLevel.toFloat(),
                            modifier = Modifier.weight(1f),
                        )
                        Text("${"%+.0f".format(levels[i] / 100f)} dB", Modifier.width(56.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (eq.bassSupported) {
            item {
                var bass by remember(s.bassBoost) { mutableFloatStateOf(s.bassBoost.toFloat()) }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("Bass boost", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = bass, onValueChange = { bass = it }, valueRange = 0f..1000f,
                        onValueChangeFinished = { app.library.updateSettings { it.copy(bassBoost = bass.roundToInt(), eqEnabled = true) } },
                    )
                }
            }
        }
        item {
            TextButton(
                onClick = { app.library.updateSettings { it.copy(eqBands = List(eq.bandFreqs.size) { 0 }, eqPreset = -1, bassBoost = 0) } },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text("Reset to flat") }
        }
    }
}
