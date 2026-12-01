package com.encore.music.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import com.encore.music.data.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqInfo(
    /** Centre frequency of each band in Hz. */
    val bandFreqs: List<Int>,
    val minLevel: Int,
    val maxLevel: Int,
    val presets: List<String>,
    val bassSupported: Boolean,
)

/** Equalizer, bass boost and loudness boost attached to the player's audio session. */
class AudioEffects {
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null
    private val _info = MutableStateFlow<EqInfo?>(null)
    /** Null when the device has no equalizer or nothing is attached yet. */
    val info: StateFlow<EqInfo?> = _info.asStateFlow()

    @Synchronized
    fun attach(sessionId: Int, settings: AppSettings) {
        release()
        eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        bass = runCatching { BassBoost(0, sessionId) }.getOrNull()
        loudness = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
        _info.value = eq?.let { e ->
            runCatching {
                val range = e.bandLevelRange
                EqInfo(
                    bandFreqs = (0 until e.numberOfBands).map { e.getCenterFreq(it.toShort()) / 1000 },
                    minLevel = range[0].toInt(),
                    maxLevel = range[1].toInt(),
                    presets = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) },
                    bassSupported = bass?.strengthSupported == true,
                )
            }.getOrNull()
        }
        apply(settings)
    }

    @Synchronized
    fun apply(s: AppSettings) {
        eq?.let { e ->
            runCatching {
                if (s.eqEnabled) {
                    if (s.eqBands.isNotEmpty()) {
                        s.eqBands.forEachIndexed { i, level ->
                            if (i < e.numberOfBands) e.setBandLevel(i.toShort(), level.toShort())
                        }
                    } else if (s.eqPreset in 0 until e.numberOfPresets) {
                        e.usePreset(s.eqPreset.toShort())
                    }
                }
                e.enabled = s.eqEnabled
            }
        }
        bass?.let { b ->
            runCatching {
                val on = s.eqEnabled && s.bassBoost > 0
                if (on && b.strengthSupported) b.setStrength(s.bassBoost.coerceIn(0, 1000).toShort())
                b.enabled = on
            }
        }
        loudness?.let { l ->
            runCatching {
                l.setTargetGain(if (s.loudnessBoost) 700 else 0)
                l.enabled = s.loudnessBoost
            }
        }
    }

    /** Band levels (millibels) a device preset would use, so the sliders can show it. */
    @Synchronized
    fun presetLevels(index: Int): List<Int>? = eq?.let { e ->
        runCatching {
            e.usePreset(index.toShort())
            (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() }
        }.getOrNull()
    }

    @Synchronized
    fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        runCatching { loudness?.release() }
        eq = null; bass = null; loudness = null
    }
}
