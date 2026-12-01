package com.encore.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.encore.music.EncoreApp
import com.encore.music.data.Track
import com.encore.music.ui.components.AddToPlaylistDialog
import com.encore.music.ui.components.SupportDialog
import com.encore.music.ui.components.UpdateDialog
import com.encore.music.ui.components.TrackMenuSheet
import com.encore.music.ui.player.MiniPlayer
import com.encore.music.ui.player.NowPlayingScreen
import com.encore.music.ui.screens.ArtistScreen
import com.encore.music.ui.screens.BrowseScreen
import com.encore.music.ui.screens.CollectionScreen
import com.encore.music.ui.screens.EqualizerScreen
import com.encore.music.ui.screens.HomeScreen
import com.encore.music.ui.screens.ImportScreen
import com.encore.music.ui.screens.LibraryScreen
import com.encore.music.ui.screens.LocalGroupScreen
import com.encore.music.ui.screens.PlaylistScreen
import com.encore.music.ui.screens.RadioScreen
import com.encore.music.ui.screens.RemotePlaylistScreen
import com.encore.music.ui.screens.SearchScreen
import com.encore.music.ui.screens.SettingsScreen
import com.encore.music.ui.screens.SpotifyPlaylistScreen
import com.encore.music.ui.screens.SpotifyScreen
import com.encore.music.ui.screens.StatsScreen
import com.encore.music.ui.screens.YouTubePlaylistScreen
import com.encore.music.ui.screens.YouTubeScreen
import kotlinx.coroutines.delay

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", Icons.Rounded.Home),
    Tab("search", "Search", Icons.Rounded.Search),
    Tab("radio", "Radio", Icons.Rounded.Radio),
    Tab("library", "Library", Icons.Rounded.LibraryMusic),
)

@Composable
fun EncoreRoot(app: EncoreApp) {
    val nav = rememberNavController()
    val library by app.library.state.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val downloads by app.downloads.progress.collectAsStateWithLifecycle()
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Pair<Track, MenuContext?>?>(null) }
    var addToPlaylist by remember { mutableStateOf<List<Track>?>(null) }
    val snackbar = remember { SnackbarHostState() }

    val actions = remember(nav) {
        UiActions(
            app = app,
            nav = nav,
            showTrackMenu = { t, c -> menu = t to c },
            showAddToPlaylist = { addToPlaylist = it },
            openPlayer = { playerOpen = true },
            closePlayer = { playerOpen = false },
        )
    }

    var showUpdate by remember { mutableStateOf(false) }
    var showSupport by remember { mutableStateOf(false) }
    val update by app.updater.available.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        if (app.library.settings.value.autoUpdate) {
            runCatching { app.updater.check(force = false) }
            if (app.updater.available.value != null) {
                showUpdate = true
                return@LaunchedEffect
            }
        }
        delay(5_000)
        if (app.support.shouldPrompt()) {
            app.support.markPrompted()
            showSupport = true
        }
    }

    LaunchedEffect(Unit) {
        app.player.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    var lastTab by rememberSaveable { mutableStateOf("home") }
    val route = backStack?.destination?.route
    LaunchedEffect(route) { if (route != null && TABS.any { it.route == route }) lastTab = route }

    CompositionLocalProvider(
        LocalActions provides actions,
        LocalLibrary provides library,
        LocalNowPlayingId provides playerState.track?.id,
        LocalDownloadProgress provides downloads,
    ) {
        // Registered first so the player's own back handlers (e.g. closing the lyrics panel) win.
        BackHandler(enabled = playerOpen) { playerOpen = false }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    Column {
                        AnimatedVisibility(
                            visible = playerState.track != null,
                            enter = slideInVertically { it } + fadeIn(),
                            exit = slideOutVertically { it } + fadeOut(),
                        ) {
                            MiniPlayer(playerState, onOpen = { playerOpen = true })
                        }
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            TABS.forEach { tab ->
                                NavigationBarItem(
                                    selected = lastTab == tab.route,
                                    onClick = {
                                        if (route == tab.route) return@NavigationBarItem
                                        nav.navigate(tab.route) {
                                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, null) },
                                    label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                NavHost(
                    navController = nav,
                    startDestination = "home",
                    modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
                ) {
                    composable("home") { HomeScreen() }
                    composable("search") { SearchScreen() }
                    composable("radio") { RadioScreen() }
                    composable("library") { LibraryScreen() }
                    composable("stats") { StatsScreen() }
                    composable("settings") { SettingsScreen() }
                    composable("equalizer") { EqualizerScreen() }
                    composable("collection/{kind}") { CollectionScreen(it.arguments?.getString("kind") ?: "liked") }
                    composable("playlist/{id}") { PlaylistScreen(it.arguments?.getString("id").orEmpty()) }
                    composable("remote/{id}") { RemotePlaylistScreen(it.arguments?.getString("id").orEmpty()) }
                    composable("artist/{id}") { ArtistScreen(it.arguments?.getString("id").orEmpty()) }
                    composable("local/artist/{name}") { LocalGroupScreen(artist = it.arguments?.getString("name").orEmpty()) }
                    composable("local/album/{name}") { LocalGroupScreen(album = it.arguments?.getString("name").orEmpty()) }
                    composable("spotify") { SpotifyScreen() }
                    composable("youtube") { YouTubeScreen() }
                    composable("youtube/playlist/{id}") { YouTubePlaylistScreen(it.arguments?.getString("id").orEmpty()) }
                    composable("spotify/playlist/{id}") { SpotifyPlaylistScreen(it.arguments?.getString("id").orEmpty()) }
                    composable(
                        "import?link={link}",
                        arguments = listOf(navArgument("link") { type = NavType.StringType; defaultValue = "" }),
                    ) { ImportScreen(it.arguments?.getString("link").orEmpty()) }
                    composable("browse/{type}/{value}") {
                        BrowseScreen(it.arguments?.getString("type") ?: "genre", it.arguments?.getString("value").orEmpty())
                    }
                }
            }

            AnimatedVisibility(
                visible = playerOpen && playerState.track != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NowPlayingScreen(playerState, onCollapse = { playerOpen = false })
            }
        }

        menu?.let { (track, context) -> TrackMenuSheet(track, context, onDismiss = { menu = null }) }
        if (showUpdate) update?.let { UpdateDialog(it, onDismiss = { showUpdate = false }) }
        if (showSupport) SupportDialog(onDismiss = { showSupport = false })
        addToPlaylist?.let { tracks -> AddToPlaylistDialog(tracks, onDismiss = { addToPlaylist = null }) }
    }
}
