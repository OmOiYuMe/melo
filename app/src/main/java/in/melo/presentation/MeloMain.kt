/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation

import `in`.melo.presentation.components.MeloSnackbar
import `in`.melo.presentation.components.ambientBlobs
import `in`.melo.presentation.components.ambientTouchHold
import `in`.melo.ui.theme.MeloLayout
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import `in`.melo.ui.glass.backdrop.backdrops.layerBackdrop
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import `in`.melo.BottomNavItem
import `in`.melo.R
import `in`.melo.MeloModel
import `in`.melo.data.preferences.NavBarStyle
import `in`.melo.presentation.components.DismissUndoBar
import `in`.melo.presentation.components.MiniPlayerBottomSpacer
import `in`.melo.presentation.components.MiniPlayerHeight
import `in`.melo.presentation.components.FoldedTabGap
import `in`.melo.presentation.components.splitNavBarWidth
import androidx.compose.ui.input.nestedscroll.nestedScroll
import `in`.melo.presentation.components.resolveNavBarContentHeight
import `in`.melo.presentation.components.FoldedTabFootprint
import `in`.melo.presentation.components.NavBarSideInset
import `in`.melo.presentation.components.FloatingNavBarCornerRadius
import `in`.melo.presentation.components.PlayerInternalNavigationBar
import `in`.melo.presentation.components.UnifiedPlayerSheetV2
import `in`.melo.presentation.components.calculatePlayerSheetCollapsedTargetY
import `in`.melo.presentation.components.resolveNavBarOccupiedHeight
import `in`.melo.presentation.components.resolveNavBarSurfaceHeight
import `in`.melo.presentation.components.sanitizeNavigationBarBottomInset
import `in`.melo.presentation.navigation.AppNavigation
import `in`.melo.presentation.navigation.openMusic
import `in`.melo.presentation.navigation.Screen
import `in`.melo.presentation.navigation.navigateToTopLevelSafely
import `in`.melo.presentation.screens.AccountScreen
import `in`.melo.presentation.utils.AppHapticsConfig
import `in`.melo.presentation.utils.LocalAppHapticsConfig
import `in`.melo.presentation.utils.NoOpHapticFeedback
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import androidx.compose.runtime.SideEffect
import `in`.melo.data.preferences.AppSettings
import `in`.melo.data.preferences.navBarTabs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import kotlin.math.roundToInt

private data class DismissUndoBarSlice(val isVisible: Boolean = false, val durationMillis: Long = 4000L)

/** Main scaffold: floating bar, blurred content, unified player sheet. */
@Composable
fun MeloMain(model: MeloModel, pendingSharedLink: String? = null, onSharedLinkHandled: () -> Unit = {}) {
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val guest by model.guest.collectAsStateWithLifecycle()
    val online by model.online.collectAsStateWithLifecycle()
    // Signing in is optional: a guest uses local files, YouTube Music and multi-service playlists.
    if (!discovery.spotifyEnabled && !guest) {
        if (account.restoring) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        } else {
            AccountScreen(model, account)
        }
        return
    }
    var returnedFromBackground by remember { mutableStateOf(false) }
    var appInForeground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        appInForeground = false
        returnedFromBackground = true
        model.cancelNavigationWarmup()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        appInForeground = true
        if (returnedFromBackground) model.refreshLibrary()
        returnedFromBackground = false
    }
    val playerViewModel = model.ui
    val settings by playerViewModel.settings.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val message by model.message.collectAsStateWithLifecycle()
    val spotifyLinkUnavailable = stringResource(R.string.spotify_link_unavailable)
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); model.consumeMessage() }
    }
    LaunchedEffect(pendingSharedLink) {
        val link = pendingSharedLink ?: return@LaunchedEffect
        try {
            val item = model.resolveSpotifySharedLink(link)
            if (item == null) model.showMessage(spotifyLinkUnavailable)
            else navController.openMusic(playerViewModel, item)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            model.showMessage(spotifyLinkUnavailable)
        } finally {
            onSharedLinkHandled()
        }
    }

    // The bar's tabs as chosen in the settings: their order, the ones switched off, and the
    // spoken-word tab as Audiobooks alone when podcasts are off.
    val commonNavItems = remember(settings.navTabOrder, settings.hiddenNavTabs, settings.podcastsEnabled, settings.audiobooksEnabled) {
        settings.navBarTabs().map { tab ->
            when (tab) {
                AppSettings.TAB_EXPLORE -> BottomNavItem("Explore", R.string.nav_bar_explore, R.drawable.ic_explore_24, R.drawable.ic_explore_24, Screen.Explore)
                AppSettings.TAB_SEARCH -> BottomNavItem("Search", R.string.nav_bar_search, R.drawable.rounded_search_24, R.drawable.rounded_search_24, Screen.Search)
                AppSettings.TAB_LIBRARY -> BottomNavItem("Library", R.string.nav_bar_library, R.drawable.rounded_library_music_24, R.drawable.round_library_music_24, Screen.Library)
                AppSettings.TAB_PODCASTS -> if (settings.podcastsEnabled) {
                    BottomNavItem("Podcasts", R.string.nav_bar_podcasts, R.drawable.rounded_headphones_24, R.drawable.rounded_headphones_24, Screen.Podcasts)
                } else {
                    BottomNavItem("Audiobooks", R.string.audiobooks_title, R.drawable.rounded_headphones_24, R.drawable.rounded_headphones_24, Screen.Podcasts)
                }
                else -> BottomNavItem("Home", R.string.nav_bar_home, R.drawable.rounded_home_24, R.drawable.home_24_rounded_filled, Screen.Home)
            }
        }.toPersistentList()
    }
    SideEffect { `in`.melo.presentation.navigation.mainRootOrder = commonNavItems.map { it.screen.route } }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    LaunchedEffect(model, online, appInForeground, currentRoute) {
        model.cancelNavigationWarmup()
        if (online && appInForeground) {
            val onExplore = currentRoute == Screen.Explore.route
            model.scheduleNavigationWarmup(
                includeLastArtist = !onExplore,
                includeExploreArtwork = !onExplore,
            )
        }
    }
    var isSearchBarActive by remember { mutableStateOf(false) }
    val routesWithHiddenNavigationBar = remember {
        setOf(Screen.Settings.route, Screen.Equalizer.route, Screen.SettingsCategory.route, Screen.AudioCache.route, Screen.DownloadedSongs.route, Screen.PlaylistDetail.route, Screen.AlbumDetail.route,
            Screen.ArtistDetail.route, Screen.PodcastDetail.route, Screen.Convert.route, Screen.GoogleSignIn.route, Screen.DiscordLogin.route)
    }
    val shouldHideNavigationBar by remember(currentRoute, isSearchBarActive) {
        derivedStateOf {
            (currentRoute == Screen.Search.route && isSearchBarActive) || currentRoute in routesWithHiddenNavigationBar
        }
    }

    val playerConfig by playerViewModel.playerConfigSlice.collectAsStateWithLifecycle()
    val navBarStyle = playerConfig.navBarStyle
    // A wide window keeps the player open in a pane at its side, the pages in a lane beside it.
    val window = `in`.melo.sharedui.adaptive.currentWindowLayout
    val sidePane = if (settings.sidePlayer) `in`.melo.sharedui.adaptive.sidePaneWidth(window) else null
    val docked = sidePane != null
    // A window wider than tall leaves little height, so the bar there shows its icons alone.
    // The lane beside the side player is taller than wide, so it keeps the usual bar.
    val isLandscape = window.isWide && !docked
    // The side player opens on its own: the shared sheet stays closed, so the pages aren't
    // blurred or covered, and turning back to the sheet shows the mini player.
    val sharedSheetState by playerViewModel.sheetState.collectAsStateWithLifecycle()
    LaunchedEffect(docked, sharedSheetState) {
        if (!docked) return@LaunchedEffect
        if (sharedSheetState == `in`.melo.presentation.viewmodel.PlayerSheetState.EXPANDED) playerViewModel.collapsePlayerSheet()
        playerViewModel.playerContentExpansionFraction.snapTo(0f)
    }
    val navBarCompactSetting by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    val navBarCompactMode = navBarCompactSetting || isLandscape
    val floatingNavBarCornerRadius = FloatingNavBarCornerRadius
    val useSmoothCorners = playerConfig.useSmoothCorners
    val isMiniPlayerDismissing by playerViewModel.isMiniPlayerDismissing.collectAsStateWithLifecycle()
    val disableBlurAllOver by playerViewModel.disableBlurAllOver.collectAsStateWithLifecycle()
    val predictiveBackCollapseFraction by playerViewModel.predictiveBackCollapseFraction.collectAsStateWithLifecycle()

    val systemNavBarInset = sanitizeNavigationBarBottomInset(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    )
    val horizontalPadding = if (navBarStyle == NavBarStyle.DEFAULT) {
        if (systemNavBarInset > 30.dp) 16.dp else systemNavBarInset
    } else {
        0.dp
    }
    val animatedBottomBarPadding by animateDpAsState(
        targetValue = if (navBarStyle == NavBarStyle.FULL_WIDTH) 0.dp else systemNavBarInset,
        animationSpec = tween(400),
        label = "BottomBarPadding"
    )
    val bottomBarPadding = animatedBottomBarPadding
    val navBarHeight = resolveNavBarSurfaceHeight(navBarStyle, systemNavBarInset, navBarCompactMode)
    val navBarOccupiedHeight by remember(systemNavBarInset, navBarCompactMode) {
        derivedStateOf { resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode) }
    }
    val navBarVisibilityProgressState = animateFloatAsState(
        targetValue = if (shouldHideNavigationBar) 0f else 1f,
        animationSpec = tween(durationMillis = 220, easing = LinearOutSlowInEasing),
        label = "NavBarVisibilityProgress"
    )
    val navBarVisibilityProgress by navBarVisibilityProgressState
    val visibleNavBarOccupiedHeight by remember(navBarOccupiedHeight, navBarVisibilityProgress) {
        derivedStateOf { navBarOccupiedHeight * navBarVisibilityProgress }
    }
    // Scrolling a page down folds the tab bar to its current tab and docks the mini player in the
    // bar's row beside it; scrolling back up, a tap on the folded tab, or a move to another page
    // opens it out again. Only with something playing.
    val playingSongId by remember {
        playerViewModel.stablePlayerState.map { it.currentSong?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    var navFoldRequested by remember { mutableStateOf(false) }
    LaunchedEffect(currentRoute) { navFoldRequested = false }
    // In landscape the bar keeps its tabs, narrowed to the start, and the mini player sits beside
    // it in the same row for as long as something is playing, rather than in a row of its own.
    val navSplit = isLandscape && !shouldHideNavigationBar && playingSongId != null
    val navFolded = navSplit ||
        (!isLandscape && !docked && navFoldRequested && settings.foldMiniPlayer && !shouldHideNavigationBar && playingSongId != null)
    val navFoldState = animateFloatAsState(
        targetValue = if (navFolded) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 420f),
        label = "NavFold",
    )
    val navFoldProgress: () -> Float = remember(navFoldState) { { navFoldState.value } }
    val foldThresholdPx = with(LocalDensity.current) { NavFoldScrollThreshold.toPx() }
    val navFoldScroll = remember(foldThresholdPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var travelled = 0f
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                val dy = consumed.y + available.y
                if (dy == 0f) return androidx.compose.ui.geometry.Offset.Zero
                // A change of direction starts the count again.
                if ((dy < 0f) != (travelled < 0f)) travelled = 0f
                travelled += dy
                if (travelled <= -foldThresholdPx && !navFoldRequested) navFoldRequested = true
                else if (travelled >= foldThresholdPx && navFoldRequested) navFoldRequested = false
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val miniPlayerMarginAt: (Float) -> androidx.compose.ui.unit.Dp = remember(systemNavBarInset, visibleNavBarOccupiedHeight, navBarCompactMode) {
        { fold ->
            val open = if (visibleNavBarOccupiedHeight > systemNavBarInset) visibleNavBarOccupiedHeight else systemNavBarInset
            // Folded, the mini player sits on the bar's centre line.
            val docked = systemNavBarInset + resolveNavBarContentHeight(navBarCompactMode) / 2 -
                MiniPlayerHeight / 2 - MiniPlayerBottomSpacer
            lerp(open, docked, fold.coerceIn(0f, 1f))
        }
    }
    // The player sheet is anchored where the fold is going, so it moves its anchor once per fold;
    // the glide there is an offset read at layout. Fed the animated margin, the whole sheet
    // recomposed and re-anchored on every frame of the fold.
    val navFoldTarget = if (navFolded) 1f else 0f
    val miniPlayerBottomMargin = miniPlayerMarginAt(navFoldTarget)
    val shouldRenderNavigationBar by remember(shouldHideNavigationBar, navBarVisibilityProgress) {
        derivedStateOf { !shouldHideNavigationBar || navBarVisibilityProgress > 0.01f }
    }
    val isNavBarEffectivelyHidden by remember(shouldHideNavigationBar, navBarVisibilityProgress) {
        derivedStateOf { shouldHideNavigationBar && navBarVisibilityProgress <= 0.01f }
    }

    val hapticsEnabled = settings.hapticsEnabled
    val platformHaptics = LocalHapticFeedback.current
    val rootView = LocalView.current
    LaunchedEffect(hapticsEnabled, rootView) { rootView.rootView?.isHapticFeedbackEnabled = hapticsEnabled }
    // Every platform feedback type the app asks for plays as one of the rhythms in MeloHaptics.
    val hapticsContext = androidx.compose.ui.platform.LocalContext.current
    val meloHaptics = remember(hapticsContext, hapticsEnabled) { `in`.melo.presentation.utils.Haptics(hapticsContext, hapticsEnabled) }
    val scopedHaptics = remember(platformHaptics, meloHaptics) {
        if (hapticsEnabled) `in`.melo.presentation.utils.RhythmHapticFeedback(meloHaptics, platformHaptics) else NoOpHapticFeedback
    }
    CompositionLocalProvider(
        `in`.melo.presentation.utils.LocalMeloHaptics provides meloHaptics,
        LocalAppHapticsConfig provides remember(hapticsEnabled) { AppHapticsConfig(enabled = hapticsEnabled) },
        LocalHapticFeedback provides scopedHaptics,
    ) {
    // The pages, recorded with the window colour under them, for the glass bars and menus to sample.
    val windowBackground = MaterialTheme.colorScheme.background
    val paintBackdrop: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit = remember(windowBackground) {
        { drawRect(windowBackground); drawContent() }
    }
    val appBackdrop = `in`.melo.ui.glass.backdrop.backdrops.rememberLayerBackdrop(onDraw = paintBackdrop)
    // The whole screen as it shows (the pages, the bars and the player over them), for the menus
    // and sheets in windows of their own: one opened from Now Playing then has the player under
    // its glass, not the pages the player covers. Nothing in this window samples it.
    val screenBackdrop = `in`.melo.ui.glass.backdrop.backdrops.rememberLayerBackdrop(onDraw = paintBackdrop)
    val surfaceStyle = `in`.melo.ui.glass.LocalMeloSurface.current.style
    // A sign-in page is a WebView: recorded into the glass layers, its surface is drawn twice and
    // blinks every other frame. Nothing on those pages is glass, so the recording pauses there.
    val onWebPage = currentRoute == Screen.GoogleSignIn.route || currentRoute == Screen.DiscordLogin.route
    val recordBackdrop = surfaceStyle != `in`.melo.ui.glass.MeloSurfaceStyle.SOLID && `in`.melo.ui.glass.isGlassSupported() &&
        !onWebPage
    // The colour background: soft blobs in the playing song's colour (the colour of the chosen
    // app icon with nothing playing, first launch included) behind every page, inside the layer the glass bars sample,
    // so the bars pick the colour up too. The selected tab takes the same colour.
    val ambientOn = settings.ambientBackground
    val playingArt by remember {
        playerViewModel.stablePlayerState.map { it.currentSong?.albumArtUriString }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    // The playing song's one accent (its cover's most colourful swatch,
    // made readable) is what the app wears. It is the blobs' main colour, with the cover's most
    // common colour beside it, and the selected tab's and the mini player's. With nothing
    // playing the blobs take the app icon's colour and the chrome takes their accent.
    val ambientDark = `in`.melo.ui.theme.LocalMeloDarkTheme.current
    val nowPlayingTint = `in`.melo.ui.theme.rememberNowPlayingTint(playingArt, ambientDark)
    val ambientSongTint = nowPlayingTint.takeIf { ambientOn && playingArt != null }
    val ambientArtColors = if (ambientSongTint != null) {
        `in`.melo.presentation.components.player.rememberMeshPalette(playingArt).colors
    } else null
    val appIconContext = androidx.compose.ui.platform.LocalContext.current
    val appIcon by remember(appIconContext) { `in`.melo.data.AppIcon.live(appIconContext) }.collectAsStateWithLifecycle()
    val ambientPrimary = ambientSongTint ?: (appIcon ?: `in`.melo.data.AppIcon.Default).ambient
    val ambientSecondary = if (ambientSongTint != null && !ambientArtColors.isNullOrEmpty()) {
        ambientArtColors[0]
    } else `in`.melo.presentation.components.ambientCompanion(ambientPrimary)
    // The pages are hidden under the open player, so the blobs behind them hold still there.
    val playerCoversPages by remember {
        derivedStateOf { playerViewModel.playerContentExpansionFraction.value > 0.99f }
    }
    val ambientBlobs = if (ambientOn) {
        `in`.melo.presentation.components.rememberAmbientBlobs(
            primary = ambientPrimary,
            secondary = ambientSecondary,
            // Still behind a sign-in page: the WebView would otherwise redraw with every frame of the blobs.
            animate = !`in`.melo.presentation.utils.LocalReducedMotion.current && appInForeground && !onWebPage &&
                !playerCoversPages,
            dark = ambientDark,
        )
    } else null
    // The chrome's accent while the colour background is on in Melo's own colour; while the
    // blobs follow the song they already are its accent, so the chrome takes the song's tint.
    val brandAccent = `in`.melo.presentation.components.rememberAmbientAccent(
        ambientPrimary,
        on = ambientOn && ambientSongTint == null,
        dark = ambientDark,
    )
    CompositionLocalProvider(
        `in`.melo.ui.glass.LocalAppBackdrop provides if (recordBackdrop) appBackdrop else null,
        `in`.melo.ui.glass.LocalPopupBackdrop provides if (recordBackdrop) screenBackdrop else null,
        `in`.melo.presentation.components.LocalAmbientBackground provides ambientOn,
        `in`.melo.presentation.components.LocalAmbientAccent provides if (ambientOn) brandAccent ?: nowPlayingTint else null,
        `in`.melo.ui.theme.LocalNowPlayingTint provides nowPlayingTint,
    ) {
    Box(Modifier.fillMaxSize()) {
    // How far the side player has grown over the pages, 0 beside them to 1 in full screen.
    val sideGrow = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxHeight().width(window.width - (sidePane ?: 0.dp))
            .then(
                // As the side player grows over them, the pages sink back and dim.
                if (sidePane == null) Modifier else Modifier
                    .graphicsLayer {
                        val scale = 1f - SidePlayerPagesSink * sideGrow.floatValue
                        scaleX = scale
                        scaleY = scale
                    }
                    .drawWithContent {
                        drawContent()
                        val dim = SidePlayerPagesDim * sideGrow.floatValue
                        if (dim > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = dim))
                    }
            )
    ) {
    `in`.melo.sharedui.adaptive.ProvidePaneLayout {
    Scaffold(
        modifier = Modifier.fillMaxSize()
            .then(if (ambientBlobs != null) Modifier.ambientTouchHold() else Modifier)
            .then(if (recordBackdrop) Modifier.layerBackdrop(screenBackdrop) else Modifier),
        snackbarHost = { SnackbarHost(snackbar) { MeloSnackbar(it) } },
        bottomBar = {
            if (shouldRenderNavigationBar) {
                val currentSongId by remember {
                    playerViewModel.stablePlayerState.map { it.currentSong?.id }.distinctUntilChanged()
                }.collectAsStateWithLifecycle(initialValue = null)
                val showPlayerContentArea = currentSongId != null && !docked
                val navBarElevation = 0.dp
                val animatedNavBarCornerRadius = animateDpAsState(
                    targetValue = floatingNavBarCornerRadius,
                    animationSpec = tween(400),
                    label = "NavBarCornerRadius"
                )
                val animatedDefaultTopCornerRadius = animateDpAsState(
                    targetValue = if (showPlayerContentArea && !isMiniPlayerDismissing) 10.dp else floatingNavBarCornerRadius,
                    animationSpec = tween(400),
                    label = "NavBarDefaultTopCornerRadius"
                )
                var componentHeightPx by remember { mutableStateOf(0) }
                val density = LocalDensity.current
                val shadowOverflowPx = remember(navBarElevation, density) { with(density) { (navBarElevation * 8).toPx() } }
                val bottomBarPaddingPx = remember(bottomBarPadding, density) { with(density) { bottomBarPadding.toPx() } }
                val navBarElevationPx = remember(navBarElevation, density) { with(density) { navBarElevation.toPx() } }
                val navBarShapeCache = remember { NavBarShapeCache() }
                // Slid away under the open player (or by the route), the bar must not keep its
                // touch catcher: it would sit over the player's shuffle, repeat and like row.
                val navBarHidden by remember(showPlayerContentArea) {
                    derivedStateOf {
                        (showPlayerContentArea && playerViewModel.playerContentExpansionFraction.value > 0.01f) ||
                            navBarVisibilityProgressState.value < 0.99f
                    }
                }

                Box(
                    modifier = Modifier.fillMaxWidth().height(navBarOccupiedHeight).clipToBounds()
                ) {
                    // A plain box, not a Surface: a Surface takes every touch across the row, and a
                    // folded bar shares its row with the docked mini player. Unfolded it still keeps
                    // touches in the bar's margins from falling through to the page.
                    Box(
                        propagateMinConstraints = true,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = bottomBarPadding)
                            .then(if (navFolded || navBarHidden) Modifier else Modifier.pointerInput(Unit) {})
                            .onSizeChanged { componentHeightPx = it.height }
                            .graphicsLayer {
                                val expansionHide = if (showPlayerContentArea) {
                                    playerViewModel.playerContentExpansionFraction.value.coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                val routeHide = (1f - navBarVisibilityProgressState.value).coerceIn(0f, 1f)
                                val hideFraction = maxOf(expansionHide, routeHide)
                                translationY = (componentHeightPx + shadowOverflowPx + bottomBarPaddingPx) * hideFraction
                                alpha = 1f
                            }
                            .height(navBarHeight)
                            .padding(horizontal = horizontalPadding)
                            .graphicsLayer {
                                val fraction = playerViewModel.playerContentExpansionFraction.value
                                val safeFraction = fraction.coerceIn(0f, 1f)
                                val topDp = when {
                                    navBarStyle == NavBarStyle.DEFAULT -> animatedDefaultTopCornerRadius.value
                                    navBarStyle == NavBarStyle.FULL_WIDTH -> lerp(floatingNavBarCornerRadius, 26.dp, safeFraction)
                                    showPlayerContentArea -> if (fraction < 0.2f) {
                                        lerp(floatingNavBarCornerRadius, 26.dp, (fraction / 0.2f).coerceIn(0f, 1f))
                                    } else {
                                        26.dp
                                    }
                                    else -> floatingNavBarCornerRadius
                                }
                                val bottomDp = when (navBarStyle) {
                                    NavBarStyle.FULL_WIDTH -> 0.dp
                                    else -> animatedNavBarCornerRadius.value
                                }
                                shape = navBarShapeCache.get(this, topDp.toPx(), bottomDp.toPx(), useSmoothCorners)
                                clip = true
                                shadowElevation = navBarElevationPx
                            },
                    ) {
                        `in`.melo.sharedui.theme.PageChromeTheme {
                        PlayerInternalNavigationBar(
                            navController = navController,
                            navItems = commonNavItems,
                            currentRoute = currentRoute,
                            navBarStyle = navBarStyle,
                            compactMode = navBarCompactMode,
                            bottomBarPadding = bottomBarPadding,
                            onSearchIconDoubleTap = {},
                            foldProgress = navFoldProgress,
                            folded = navFolded,
                            split = isLandscape,
                            onUnfold = { navFoldRequested = false },
                            modifier = Modifier.fillMaxSize()
                        )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val containerHeight = this.maxHeight
            val screenHeightPx = remember(containerHeight, density) { with(density) { containerHeight.toPx() } }
            val showPlayerContentInitially by remember {
                playerViewModel.stablePlayerState.map { it.currentSong?.id != null }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = false)
            val miniPlayerH = with(density) { MiniPlayerHeight.toPx() }
            val totalSheetHeightWhenContentCollapsedPx = if (showPlayerContentInitially) miniPlayerH else 0f
            val bottomMargin = miniPlayerBottomMargin
            val spacerPx = with(density) { MiniPlayerBottomSpacer.toPx() }
            val bottomMarginPx = with(density) { bottomMargin.toPx() }
            val sheetCollapsedTargetY = calculatePlayerSheetCollapsedTargetY(
                containerHeightPx = screenHeightPx,
                collapsedContentHeightPx = totalSheetHeightWhenContentCollapsedPx,
                bottomMarginPx = bottomMarginPx,
                bottomSpacerPx = spacerPx
            )
            // The mini player's ends move in to the folded bar's: past its circle at the start, to
            // the bar's own edge at the end. The floating bar's capsule sits inside the mini
            // player's margin; the full-width bar's lines up with it already.
            val barEdgeInset = if (navBarStyle == NavBarStyle.FULL_WIDTH) 0.dp else NavBarSideInset
            val dockedBarFootprint = if (isLandscape) splitNavBarWidth(commonNavItems.size) + FoldedTabGap else FoldedTabFootprint
            val foldStartPx = with(density) { (barEdgeInset + dockedBarFootprint).toPx() }
            val foldEndPx = with(density) { barEdgeInset.toPx() }
            val foldExtraStartPx: () -> Float = remember(foldStartPx) { { foldStartPx * navFoldState.value } }
            val foldExtraEndPx: () -> Float = remember(foldEndPx) { { foldEndPx * navFoldState.value } }
            val foldExtraYPx: () -> Float = remember(miniPlayerMarginAt, navFoldTarget, density) {
                { with(density) { (miniPlayerMarginAt(navFoldTarget) - miniPlayerMarginAt(navFoldState.value)).toPx() } }
            }
            val expansionFractionProvider = remember(playerViewModel.playerContentExpansionFraction) {
                { playerViewModel.playerContentExpansionFraction.value }
            }
            val blurEffectCache = remember { BlurEffectCache() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            if (disableBlurAllOver) {
                                renderEffect = null
                            } else {
                                val expansion = expansionFractionProvider()
                                val fraction = (expansion * (1f - predictiveBackCollapseFraction)).coerceIn(0f, 1f)
                                val quantizedBlurPx = (fraction * 120f / 2f).roundToInt() * 2f
                                renderEffect = blurEffectCache.get(quantizedBlurPx)
                            }
                        }
                    }
                    .then(if (recordBackdrop) Modifier.layerBackdrop(appBackdrop) else Modifier)
                    .nestedScroll(navFoldScroll)
            ) {
                Box(Modifier.fillMaxSize().ambientBlobs(ambientBlobs))
                // Nothing inside the recorded pages samples them: a surface can't blur the layer it is drawn into.
                CompositionLocalProvider(
                    `in`.melo.ui.glass.LocalAppBackdrop provides null,
                ) {
                    AppNavigation(
                        model = model,
                        navController = navController,
                        paddingValues = innerPadding,
                        onSearchBarActiveChange = { isSearchBarActive = it },
                    )
                }
            }
            val isExpandedOrExpanding by remember {
                derivedStateOf { playerViewModel.playerContentExpansionFraction.value > 0.01f }
            }
            if (!docked) {
            AnimatedVisibility(
                visible = isExpandedOrExpanding,
                enter = fadeIn(animationSpec = tween(durationMillis = 350)),
                exit = fadeOut(animationSpec = tween(durationMillis = 350)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(
                                alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.35f else 0.6f
                            )
                        )
                        .pointerInput(Unit) {
                            detectTapGestures { playerViewModel.collapsePlayerSheet() }
                        }
                )
            }

            UnifiedPlayerSheetV2(
                playerViewModel = playerViewModel,
                sheetCollapsedTargetY = sheetCollapsedTargetY,
                collapsedStateHorizontalPadding = horizontalPadding,
                hideMiniPlayer = false,
                containerHeight = containerHeight,
                navController = navController,
                isNavBarHidden = isNavBarEffectivelyHidden,
                collapsedExtraStartPx = foldExtraStartPx,
                collapsedExtraEndPx = foldExtraEndPx,
                collapsedExtraYPx = foldExtraYPx,
            )
            }

            val dismissUndoBarSlice by remember {
                playerViewModel.playerUiState
                    .map { DismissUndoBarSlice(it.showDismissUndoBar, it.undoBarVisibleDuration) }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = DismissUndoBarSlice())
            AnimatedVisibility(
                visible = dismissUndoBarSlice.isVisible,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = innerPadding.calculateBottomPadding() + MiniPlayerBottomSpacer)
                    .padding(horizontal = horizontalPadding)
            ) {
                DismissUndoBar(
                    modifier = Modifier.fillMaxWidth().height(MiniPlayerHeight).padding(horizontal = MeloLayout.Space4),
                    onUndo = playerViewModel::undoDismissPlaylist,
                    onClose = playerViewModel::hideDismissUndoBar,
                    durationMillis = dismissUndoBarSlice.durationMillis
                )
            }
        }
    }
    }
    }
    if (sidePane != null) {
        SidePlayerPane(
            playerViewModel = playerViewModel,
            navController = navController,
            windowWidth = window.width,
            paneWidth = sidePane,
            fullScreenChosen = settings.sidePlayerFullScreen,
            onFullScreenChange = { full -> playerViewModel.updateSettings { it.copy(sidePlayerFullScreen = full) } },
            onGrow = { sideGrow.floatValue = it },
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
    }
    // The first-run screens, over the whole app; the tour's Library step shows the Library tab behind its card.
    `in`.melo.presentation.components.onboarding.OnboardingHost { library ->
        navController.navigateToTopLevelSafely(if (library) Screen.Library.route else Screen.Home.route)
    }
    // Melo Together, over everything: opened from the top bar or the player, or by a room link.
    `in`.melo.presentation.screens.TogetherHost(model)
    }
    }
}

/**
 * The player in a pane at the side of a wide window: always open, the pages usable beside it.
 * Its top-left button grows it over the pages and back; the grow is a clip edge sliding across
 * a player already laid out at full size, so nothing reflows on the way. With nothing playing,
 * after a moment's grace (a skip or a slow start shouldn't flash it), it says what to do.
 */
@Composable
private fun SidePlayerPane(
    playerViewModel: `in`.melo.presentation.viewmodel.PlayerViewModel,
    navController: androidx.navigation.NavHostController,
    windowWidth: androidx.compose.ui.unit.Dp,
    paneWidth: androidx.compose.ui.unit.Dp,
    fullScreenChosen: Boolean,
    onFullScreenChange: (Boolean) -> Unit,
    onGrow: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasSong by remember {
        playerViewModel.stablePlayerState.map { it.currentSong != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playerViewModel.stablePlayerState.value.currentSong != null)
    val fullScreen = fullScreenChosen && hasSong
    val laneWidth = windowWidth - paneWidth
    val reducedMotion = `in`.melo.presentation.utils.rememberReducedMotion()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // How far the pane has grown over the pages: 0 beside them, 1 in full screen.
    val grow = remember { androidx.compose.animation.core.Animatable(if (fullScreen) 1f else 0f) }
    LaunchedEffect(fullScreen) {
        grow.animateTo(if (fullScreen) 1f else 0f, `in`.melo.sharedui.theme.MeloMotion.emphasized(reducedMotion))
    }
    LaunchedEffect(grow) { androidx.compose.runtime.snapshotFlow { grow.value }.collect(onGrow) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onGrow(0f) } }
    // A back swipe in full screen draws the pane's edge in after the finger, as a preview of
    // going back beside the pages; let go and it finishes, or springs back if the swipe is undone.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        androidx.activity.compose.PredictiveBackHandler(enabled = fullScreen) { progress ->
            try {
                progress.collect { grow.snapTo(1f - SidePlayerBackPreview * it.progress) }
                onFullScreenChange(false)
            } catch (_: kotlin.coroutines.cancellation.CancellationException) {
                scope.launch { grow.animateTo(1f, `in`.melo.sharedui.theme.MeloMotion.decelerate(reducedMotion)) }
            }
        }
    } else {
        androidx.activity.compose.BackHandler(enabled = fullScreen) { onFullScreenChange(false) }
    }
    // Arriving beside the pages (a turn to landscape, a window made wider), the pane fades in.
    val appear = remember { androidx.compose.animation.core.Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, `in`.melo.sharedui.theme.MeloMotion.decelerate(reducedMotion)) }
    // Laid out at full size from the start of a grow to the end of a shrink.
    val wide by remember { androidx.compose.runtime.derivedStateOf { grow.value > 0.001f } }
    val contentWidth = if (fullScreen || wide) windowWidth else paneWidth
    var showEmpty by remember { mutableStateOf(false) }
    LaunchedEffect(hasSong) {
        showEmpty = false
        if (!hasSong) {
            kotlinx.coroutines.delay(SidePlayerEmptyGraceMillis)
            showEmpty = true
        }
    }
    val divider = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    val emptyBackground = MaterialTheme.colorScheme.surfaceContainerLowest
    Box(
        modifier
            .fillMaxHeight()
            .width(contentWidth)
            .graphicsLayer {
                val a = appear.value
                alpha = a
                translationX = (1f - a) * SidePlayerArriveShift.toPx()
            }
            .drawWithContent {
                val edge = laneWidth * (1f - grow.value)
                val left = (edge - (windowWidth - contentWidth)).toPx().coerceAtLeast(0f)
                clipRect(left = left) { this@drawWithContent.drawContent() }
                drawRect(
                    divider,
                    topLeft = androidx.compose.ui.geometry.Offset(left, 0f),
                    size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height),
                )
            }
            // Touches in the pane stay in it, never reaching the pages under a full-screen player.
            .pointerInput(Unit) {}
            .background(emptyBackground)
    ) {
        AnimatedVisibility(
            visible = showEmpty && !hasSong,
            enter = fadeIn(tween(`in`.melo.sharedui.theme.MeloMotion.DecelerateMillis)),
            exit = fadeOut(tween(`in`.melo.sharedui.theme.MeloMotion.ExitMillis)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Icon(
                    `in`.melo.presentation.icons.meloPainter(R.drawable.ic_melo_mark), null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(56.dp),
                )
                androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                androidx.compose.material3.Text(
                    stringResource(R.string.docked_player_empty),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        `in`.melo.sharedui.adaptive.ProvidePaneLayout {
            val docked = remember(fullScreen) {
                `in`.melo.presentation.components.DockedPlayer(fullScreen) { onFullScreenChange(!fullScreen) }
            }
            CompositionLocalProvider(`in`.melo.presentation.components.LocalDockedPlayer provides docked) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val height = maxHeight
                    UnifiedPlayerSheetV2(
                        playerViewModel = playerViewModel,
                        sheetCollapsedTargetY = with(LocalDensity.current) { height.toPx() },
                        containerHeight = height,
                        collapsedStateHorizontalPadding = 0.dp,
                        navController = navController,
                        docked = true,
                    )
                }
            }
        }
    }
}

/** How long the side player waits with nothing playing before it says so. */
private const val SidePlayerEmptyGraceMillis = 1500L

/** How much smaller the pages get with the side player grown over them. */
private const val SidePlayerPagesSink = 0.03f

/** How dark the pages get with the side player grown over them. */
private const val SidePlayerPagesDim = 0.25f

/** How much of the way back beside the pages a full back swipe previews. */
private const val SidePlayerBackPreview = 0.2f

/** How far in from the right the side player slides as it arrives. */
private val SidePlayerArriveShift = 24.dp

/** How far a page has to scroll one way before the tab bar folds, or opens back out. */
private val NavFoldScrollThreshold = 48.dp

private class BlurEffectCache {
    private var lastRadiusPx: Float = Float.NaN
    private var cached: androidx.compose.ui.graphics.RenderEffect? = null

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    fun get(radiusPx: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (radiusPx <= 0f) {
            lastRadiusPx = 0f
            cached = null
            return null
        }
        if (radiusPx != lastRadiusPx) {
            lastRadiusPx = radiusPx
            cached = AndroidRenderEffect
                .createBlurEffect(radiusPx, radiusPx, AndroidShader.TileMode.CLAMP)
                .asComposeRenderEffect()
        }
        return cached
    }
}

/**
 * Returns a cached Shape instance for a quantized (top, bottom) radius pair.
 * Because the instance identity is stable while the radii don't move past a
 * sub-pixel threshold, the graphics layer reuses its cached Outline between
 * frames and only re-clips when the radius actually changes.
 */
private class NavBarShapeCache {
    private var lastTopPx: Float = Float.NaN
    private var lastBottomPx: Float = Float.NaN
    private var lastSmooth: Boolean = true
    private var cached: androidx.compose.ui.graphics.Shape = RectangleShape

    fun get(
        density: androidx.compose.ui.unit.Density,
        topPx: Float,
        bottomPx: Float,
        smooth: Boolean
    ): androidx.compose.ui.graphics.Shape {
        if (smooth == lastSmooth &&
            !lastTopPx.isNaN() &&
            kotlin.math.abs(topPx - lastTopPx) < 0.5f &&
            kotlin.math.abs(bottomPx - lastBottomPx) < 0.5f
        ) {
            return cached
        }
        lastTopPx = topPx
        lastBottomPx = bottomPx
        lastSmooth = smooth
        cached = with(density) {
            DynamicSmoothCornerShape(
                useSmoothCorners = smooth,
                topRadius = topPx.toDp(),
                bottomRadius = bottomPx.toDp()
            )
        }
        return cached
    }
}

/**
 * Fixed-radius corner shape. Swaps AbsoluteSmoothCornerShape for a plain
 * RoundedCornerShape when smooth corners are disabled in settings. The radius
 * values are identical in both branches, so the animated radius behavior is
 * unchanged regardless of which delegate is active. The resulting Outline is
 * cached per (size, layoutDirection) so repeated draws are cheap.
 */
private class DynamicSmoothCornerShape(
    private val useSmoothCorners: Boolean,
    private val topRadius: androidx.compose.ui.unit.Dp,
    private val bottomRadius: androidx.compose.ui.unit.Dp
) : androidx.compose.ui.graphics.Shape {

    private var cachedSize: androidx.compose.ui.geometry.Size =
        androidx.compose.ui.geometry.Size.Unspecified
    private var cachedLayoutDirection: androidx.compose.ui.unit.LayoutDirection? = null
    private var cachedOutline: androidx.compose.ui.graphics.Outline? = null

    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        cachedOutline?.let {
            if (cachedSize == size && cachedLayoutDirection == layoutDirection) return it
        }

        val delegate: androidx.compose.ui.graphics.Shape = if (useSmoothCorners) {
            AbsoluteSmoothCornerShape(
                cornerRadiusTL = topRadius,
                smoothnessAsPercentTL = 60,
                cornerRadiusTR = topRadius,
                smoothnessAsPercentTR = 60,
                cornerRadiusBL = bottomRadius,
                smoothnessAsPercentBL = 60,
                cornerRadiusBR = bottomRadius,
                smoothnessAsPercentBR = 60
            )
        } else {
            RoundedCornerShape(
                topStart = topRadius,
                topEnd = topRadius,
                bottomEnd = bottomRadius,
                bottomStart = bottomRadius
            )
        }

        return delegate.createOutline(size, layoutDirection, density).also {
            cachedSize = size
            cachedLayoutDirection = layoutDirection
            cachedOutline = it
        }
    }
}
