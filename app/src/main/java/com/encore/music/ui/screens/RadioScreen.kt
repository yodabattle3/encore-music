package com.encore.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.encore.music.data.RadioApi
import com.encore.music.data.Station
import com.encore.music.ui.components.appear
import com.encore.music.ui.Load
import com.encore.music.ui.LoadViewModel
import com.encore.music.ui.valueOrNull
import com.encore.music.ui.LocalActions
import com.encore.music.ui.LocalLibrary
import com.encore.music.ui.LocalNowPlayingId
import com.encore.music.ui.components.ErrorState
import com.encore.music.ui.components.LoadingState
import com.encore.music.ui.components.MessageState
import com.encore.music.ui.components.PlayingBars
import java.util.Locale

@Composable
fun RadioScreen() {
    val ui = LocalActions.current
    val app = ui.app
    val library = LocalLibrary.current
    val nowPlaying = LocalNowPlayingId.current
    val focus = LocalFocusManager.current
    val country = remember { Locale.getDefault().country.takeIf { it.length == 2 } }
    val categories = buildList {
        add("popular" to "Popular")
        if (country != null) add("near" to "Near you")
        add("favorites" to "Favourites")
        RadioApi.TAGS.forEach { add("tag:$it" to it.replaceFirstChar { c -> c.uppercase() }) }
    }
    var selected by rememberSaveable { mutableStateOf("popular") }
    var input by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    val key = if (submitted.isNotBlank()) "search:$submitted" else selected

    val vm: LoadViewModel<List<Station>> = viewModel(key = "radio:$key") {
        LoadViewModel {
            when {
                key.startsWith("search:") -> RadioApi.search(key.removePrefix("search:"))
                key == "near" && country != null -> RadioApi.byCountry(country)
                key.startsWith("tag:") -> RadioApi.byTag(key.removePrefix("tag:"))
                key == "favorites" -> emptyList()
                else -> RadioApi.top(60)
            }
        }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val stations = if (key == "favorites") library.favoriteStations else state.valueOrNull().orEmpty()

    Column(Modifier.fillMaxSize()) {
        Text("Radio", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 8.dp).appear())
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                if (it.isBlank()) submitted = ""
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Search 40,000+ live stations") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (input.isNotEmpty()) IconButton(onClick = { input = ""; submitted = "" }) { Icon(Icons.Rounded.Close, "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submitted = input.trim(); focus.clearFocus() }),
        )
        if (submitted.isBlank()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(categories) { _, (k, label) ->
                    FilterChip(selected = selected == k, onClick = { selected = k }, label = { Text(label) })
                }
            }
        }
        when {
            key == "favorites" && stations.isEmpty() ->
                MessageState(Icons.Rounded.FavoriteBorder, "No favourite stations yet", body = "Tap the heart on a station to keep it here.")
            key != "favorites" && state is Load.Loading -> LoadingState()
            key != "favorites" && state is Load.Err -> ErrorState((state as Load.Err).message, onRetry = { vm.reload() })
            stations.isEmpty() -> MessageState(Icons.Rounded.Radio, "No stations found")
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(stations, key = { it.id }) { st ->
                    val fav = library.favoriteStations.any { it.id == st.id }
                    val playing = nowPlaying == "radio:${st.id}"
                    ListRow(
                        title = st.name,
                        subtitle = listOf(st.subtitle, listOf(st.codec, if (st.bitrate > 0) "${st.bitrate} kbps" else "").filter { it.isNotBlank() }.joinToString(" "))
                            .filter { it.isNotBlank() }.joinToString(" • "),
                        artworkUrl = st.favicon,
                        icon = Icons.Rounded.Radio,
                        trailing = {
                            if (playing) PlayingBars(Modifier.padding(end = 4.dp))
                            IconButton(onClick = { app.library.toggleFavoriteStation(st) }) {
                                Icon(
                                    if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    if (fav) "Remove favourite" else "Add favourite",
                                    tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    ) { app.player.play(listOf(st.toTrack()), 0, "Radio • ${st.name}") }
                }
            }
        }
    }
}
