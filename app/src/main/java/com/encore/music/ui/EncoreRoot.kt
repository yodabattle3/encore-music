package com.encore.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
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
import com.encore.music.ui.components.Emphasized
import com.encore.music.ui.components.pressScale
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
import com.encore.music.ui.screens.MixScreen
import com.encore.music.ui.screens.PodcastsScreen
import com.encore.music.ui.screens.ShowScreen
import com.encore.music.ui.screens.WrappedScreen
import com.encore.music.ui.screens.PlaylistScreen
import com.encore.music.ui.screens.RadioScreen
import com.encore.music.ui.screens.RemotePlaylistScreen
import com.encore.music.ui.screens.SearchScreen
import com.encore.music.ui.screens.SettingsScreen
import com.encore.music.ui.screens.SpotifyPlaylistScreen
import com.encore.music.ui.screens.SpotifyScreen
import com.encore.music.ui.screens.StatsScreen
import com.encore.music.ui.screens.YouTubePlayerScreen
import com.encore.music.ui.screens.LocalYtPlayer
import com.encore.music.ui.screens.YtDock
import com.encore.music.ui.screens.YtPlayerHost
import com.encore.music.ui.screens.YtPlayerState
import com.encore.music.ui.screens.YouTubePlaylistScreen
import com.encore.music.ui.screens.YouTubeScreen
import com.encore.music.ui.theme.BrandGradient
import kotlinx.coroutines.delay

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", Icons.Rounded.Home),
    Tab("search", "Search", Icons.Rounded.Search),
    Tab("podcasts", "Podcasts", Icons.Rounded.Podcasts),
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
    val yt = remember { YtPlayerState() }
    val ytQueue by app.youtubeQueue.state.collectAsStateWithLifecycle()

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

    // Home-screen shortcuts (long-press the Encore icon).
    LaunchedEffect(Unit) {
        app.pendingShortcut.collect { target ->
            if (target == null) return@collect
            app.pendingShortcut.value = null
            when (target) {
                "liked" -> {
                    val lib = app.library.state.value
                    val tracks = lib.liked.mapNotNull { lib.tracks[it] }
                    if (tracks.isEmpty()) {
                        app.player.toast("Like a few songs first, then this shuffles them")
                    } else {
                        app.player.play(tracks, 0, "Liked songs", shuffle = true, randomStart = true)
                        playerOpen = true
                    }
                }
                "resume" -> {
                    app.player.resume()
                    playerOpen = true
                }
                "search" -> nav.navigate("search") {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                "youtube" -> actions.openYouTube()
                "podcasts" -> actions.openPodcasts()
                else -> if (target.startsWith("show:")) actions.openShow(target.removePrefix("show:"))
            }
        }
    }

    // When the screen went off mid-YouTube and Encore's player took over, show that player on return.
    LaunchedEffect(Unit) {
        app.ytHandoff.handedOff.collect { handed ->
            if (!handed) return@collect
            app.ytHandoff.consume()
            if (nav.currentDestination?.route == "ytplayer") nav.popBackStack()
            playerOpen = true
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
        LocalYtPlayer provides yt,
    ) {
        // Registered first so the player's own back handlers (e.g. closing the lyrics panel) win.
        BackHandler(enabled = playerOpen) { playerOpen = false }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    // The YouTube player and Wrapped are full screen: no mini player or tabs over them.
                    val immersive = route == "ytplayer" || route == "wrapped"
                    AnimatedVisibility(
                        visible = !immersive,
                        enter = expandVertically(tween(320, easing = Emphasized)) + fadeIn(),
                        exit = shrinkVertically(tween(260)) + fadeOut(),
                    ) {
                        Column(Modifier.navigationBarsPadding()) {
                            // YouTube keeps playing in this dock while you browse.
                            AnimatedVisibility(
                                visible = ytQueue != null,
                                enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
                                exit = slideOutVertically { it } + fadeOut(),
                            ) {
                                YtDock(onExpand = { actions.openYtPlayer() })
                            }
                            AnimatedVisibility(
                                visible = playerState.track != null && ytQueue == null,
                                enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(),
                                exit = slideOutVertically { it } + fadeOut(),
                            ) {
                                MiniPlayer(playerState, onOpen = { playerOpen = true })
                            }
                            EncoreNavBar(
                                selected = TABS.indexOfFirst { it.route == lastTab }.coerceAtLeast(0),
                                onSelect = { tab ->
                                    if (route == tab.route) return@EncoreNavBar
                                    nav.navigate(tab.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                            )
                        }
                    }
                },
            ) { padding ->
                NavHost(
                    navController = nav,
                    startDestination = "home",
                    modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
                    enterTransition = { screenEnter() },
                    exitTransition = { screenExit() },
                    popEnterTransition = { screenPopEnter() },
                    popExitTransition = { screenPopExit() },
                ) {
                    composable("home") { HomeScreen() }
                    composable("search") { SearchScreen() }
                    composable("radio") { RadioScreen() }
                    composable("podcasts") { PodcastsScreen() }
                    composable("show/{id}") { ShowScreen(it.arguments?.getString("id").orEmpty()) }
                    composable("mix/{id}") { MixScreen(it.arguments?.getString("id").orEmpty()) }
                    composable(
                        "wrapped",
                        enterTransition = { slideInVertically(tween(420, easing = Emphasized)) { it / 3 } + fadeIn(tween(300)) },
                        popExitTransition = { slideOutVertically(tween(320)) { it / 3 } + fadeOut(tween(250)) },
                    ) { WrappedScreen() }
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
                    composable(
                        "ytplayer",
                        enterTransition = { slideInVertically(tween(420, easing = Emphasized)) { it / 3 } + fadeIn(tween(300)) },
                        popExitTransition = { slideOutVertically(tween(320)) { it / 3 } + fadeOut(tween(250)) },
                    ) { YouTubePlayerScreen() }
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

            // YouTube's video, drawn over the player screen or the dock, whichever is showing.
            YtPlayerHost(expanded = route == "ytplayer", covered = playerOpen && playerState.track != null)

            AnimatedVisibility(
                visible = playerOpen && playerState.track != null,
                enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) { it } +
                    fadeIn(tween(220)) +
                    scaleIn(tween(380, easing = Emphasized), initialScale = 0.92f, transformOrigin = TransformOrigin(0.5f, 1f)),
                exit = slideOutVertically(tween(300, easing = Emphasized)) { it } + fadeOut(tween(260)),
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

// ---- Screen transitions ----

private val TAB_ROUTES = TABS.map { it.route }.toSet()

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.destination.route in TAB_ROUTES && targetState.destination.route in TAB_ROUTES

/** Tabs cross-fade with a gentle zoom; deeper screens slide in from the side. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.screenEnter(): EnterTransition =
    if (isTabSwitch()) {
        fadeIn(tween(280, delayMillis = 60)) + scaleIn(tween(340, easing = Emphasized), initialScale = 0.97f)
    } else {
        slideInHorizontally(tween(380, easing = Emphasized)) { it / 5 } + fadeIn(tween(260, delayMillis = 40))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.screenExit(): ExitTransition =
    if (isTabSwitch()) {
        fadeOut(tween(140))
    } else {
        slideOutHorizontally(tween(380, easing = Emphasized)) { -it / 8 } + fadeOut(tween(200))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.screenPopEnter(): EnterTransition =
    if (isTabSwitch()) {
        fadeIn(tween(280, delayMillis = 60))
    } else {
        slideInHorizontally(tween(380, easing = Emphasized)) { -it / 8 } + fadeIn(tween(260))
    }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.screenPopExit(): ExitTransition =
    if (isTabSwitch()) {
        fadeOut(tween(140))
    } else {
        slideOutHorizontally(tween(320, easing = Emphasized)) { it / 5 } + fadeOut(tween(220)) +
            scaleOut(tween(320), targetScale = 0.96f)
    }

// ---- Navigation bar ----

/** A floating pill with a highlight that glides to the selected tab. */
@Composable
private fun EncoreNavBar(selected: Int, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)
            .height(64.dp)
            .graphicsLayer {
                shape = RoundedCornerShape(32.dp)
                clip = true
                shadowElevation = 18f
            }
            .background(colors.surfaceContainerHigh.copy(alpha = 0.97f))
            .border(1.dp, colors.onSurface.copy(alpha = 0.06f), RoundedCornerShape(32.dp)),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
            val itemWidth = maxWidth / TABS.size
            val indicatorX by animateDpAsState(
                itemWidth * selected,
                spring(dampingRatio = 0.72f, stiffness = 380f),
                label = "navIndicator",
            )
            Box(
                Modifier
                    .offset(x = indicatorX)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        shape = RoundedCornerShape(26.dp)
                        clip = true
                    }
                    .background(Brush.linearGradient(BrandGradient.take(2))),
            )
            Row(Modifier.fillMaxSize()) {
                TABS.forEachIndexed { i, tab ->
                    NavItem(tab, i == selected, Modifier.weight(1f)) { onSelect(tab) }
                }
            }
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val tint by animateColorAsState(
        if (selected) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        tween(250),
        label = "navTint",
    )
    val lift by animateFloatAsState(if (selected) 1.12f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "navLift")
    Column(
        modifier
            .fillMaxHeight()
            .pressScale(interaction, 0.88f)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interaction,
                indication = null,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Icon(
            tab.icon, null, tint = tint,
            modifier = Modifier.size(24.dp).graphicsLayer {
                scaleX = lift
                scaleY = lift
            },
        )
        Text(
            tab.label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
