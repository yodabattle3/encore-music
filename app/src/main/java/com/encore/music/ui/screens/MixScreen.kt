package com.encore.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.encore.music.data.Mix
import com.encore.music.data.Mixes
import com.encore.music.ui.LocalActions
import com.encore.music.ui.components.Collage
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.bouncyClick
import com.encore.music.ui.formatTotal

/** A mix cover: the songs' artwork under a colour wash, with the mix name in big letters. */
@Composable
fun MixCover(mix: Mix, modifier: Modifier = Modifier, big: Boolean = false) {
    val a = Color(mix.colors[0])
    val b = Color(mix.colors.getOrElse(1) { mix.colors[0] })
    Box(modifier.clip(RoundedCornerShape(if (big) 20.dp else 14.dp))) {
        Collage(mix.tracks.map { it.artworkUrl }, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a.copy(alpha = 0.55f), b.copy(alpha = 0.85f)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)))))
        Box(
            Modifier.padding(if (big) 14.dp else 10.dp).size(if (big) 10.dp else 7.dp).clip(RoundedCornerShape(50))
                .background(Color.White),
        )
        Text(
            mix.title,
            style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(if (big) 16.dp else 10.dp),
        )
    }
}

@Composable
fun MixCard(mix: Mix, modifier: Modifier = Modifier, size: Dp = 156.dp) {
    val ui = LocalActions.current
    Column(modifier.width(size).bouncyClick(pressed = 0.93f, shape = RoundedCornerShape(16.dp)) { ui.openMix(mix.id) }.padding(4.dp)) {
        MixCover(mix, Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(6.dp))
        Text(
            mix.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun MixScreen(id: String) {
    val app = LocalActions.current.app
    val cached by app.mixes.collectAsState()
    // After the app was closed the mixes are rebuilt; the same day gives the same mixes.
    val mix by produceState(cached.firstOrNull { it.id == id }, id) {
        if (value == null) {
            val built = runCatching { Mixes.build(app.library.state.value, app.localTracks.value.orEmpty()) }.getOrDefault(emptyList())
            if (built.isNotEmpty()) app.mixes.value = built
            value = built.firstOrNull { it.id == id }
        }
    }
    val m = mix
    if (m == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            LoadingState()
            MessageState(Icons.Rounded.AutoAwesome, "Making your mix…")
        }
        return
    }
    TrackListScaffold(
        title = m.title,
        subtitle = "${m.subtitle}\n${m.tracks.size} songs · ${formatTotal(m.tracks.sumOf { it.durationMs })}",
        tracks = m.tracks,
        queueTitle = m.title,
        art = { MixCover(m, Modifier.fillMaxSize(), big = true) },
    )
}
