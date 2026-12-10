/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import `in`.melo.ui.glass.backdrop.backdrops.LayerBackdrop
import `in`.melo.ui.glass.backdrop.backdrops.layerBackdrop
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import `in`.melo.ui.glass.pressShade
import `in`.melo.ui.glass.pressSink
import `in`.melo.ui.glass.rememberPressDent
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.ui.theme.MeloAlpha
import `in`.melo.data.source
import `in`.melo.presentation.components.MusicOptionsHost
import `in`.melo.presentation.components.MeloIconButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import androidx.compose.ui.res.stringResource
import `in`.melo.ui.theme.MeloStatusBarStyle
import androidx.navigation.NavHostController
import `in`.melo.MeloModel
import `in`.melo.data.Music
import `in`.melo.data.MusicKind
import `in`.melo.data.model.toAlbum
import `in`.melo.data.model.toArtist
import `in`.melo.data.model.toSong
import `in`.melo.presentation.components.ExpressiveScrollBar
import `in`.melo.presentation.components.MiniPlayerHeight
import `in`.melo.presentation.components.SmartImage
import `in`.melo.presentation.components.SongOptionsHost
import `in`.melo.presentation.components.subcomps.EnhancedSongListItem
import `in`.melo.presentation.components.subcomps.AutoSizingTextToFill
import `in`.melo.presentation.navigation.openMusic
import `in`.melo.ui.theme.LocalMeloDarkTheme
import `in`.melo.ui.theme.LocalShowScrollbar
import `in`.melo.ui.theme.GoogleSansRounded
import `in`.melo.R
import `in`.melo.data.model.Song
import `in`.melo.data.model.Album
import `in`.melo.data.model.Artist
import `in`.melo.data.model.Playlist
import `in`.melo.presentation.viewmodel.ColorSchemePair
import `in`.melo.presentation.viewmodel.PlayerViewModel
import `in`.melo.sharedui.components.ShimmerBox
import `in`.melo.presentation.components.AutoScrollingTextOnDemand
import `in`.melo.presentation.components.subcomps.TightWrapText
import `in`.melo.utils.formatDuration
import `in`.melo.ui.theme.ExpTitleTypography
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.LaunchedEffect
import `in`.melo.presentation.components.AlbumListItem
import `in`.melo.presentation.components.ArtistListItem
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.presentation.components.MeloSpinner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import `in`.melo.data.ArtistProfile
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import `in`.melo.presentation.components.MeloCard
import `in`.melo.presentation.components.MeloShelfCard
import `in`.melo.sharedui.components.ShelfRow
import `in`.melo.presentation.components.MeloSectionHeader
import `in`.melo.presentation.utils.shareMusic
import `in`.melo.presentation.utils.spotifyShareUrl
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.saveable.rememberSaveable






@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistDetailScreen(
    model: MeloModel,
    navController: NavHostController,
    artistId: Long,
) {
    val ui = model.ui
    val item = remember(artistId) { ui.entity(artistId) }
    if (item == null) {
        LaunchedEffect(Unit) { navController.popBackStack() }
        return
    }
    val details by model.details.collectAsStateWithLifecycle()
    val pins by model.pins.collectAsStateWithLifecycle()
    val saved by model.favorites.collectAsStateWithLifecycle()
    val stablePlayerState by ui.stablePlayerState.collectAsStateWithLifecycle()
    LaunchedEffect(item.id) { model.loadDetail(item) }
    val detail = details[item.id]
    val current = detail?.content?.item ?: item
    val lazyListState = rememberLazyListState()
    var selectedSong by remember { mutableStateOf<Song?>(null) }
    var optionsFor by remember { mutableStateOf<Music?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val window = `in`.melo.sharedui.adaptive.currentWindowLayout
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val isDarkTheme = LocalMeloDarkTheme.current
    val pageSettings by ui.settings.collectAsStateWithLifecycle()
    val pagePalette = rememberPagePalette(current.imageUrl?.takeIf { pageSettings.detailPageTint && it.isNotBlank() }, isDarkTheme)
    val baseColorScheme = if (pageSettings.detailPageTint) MaterialTheme.colorScheme.tintedBy(pagePalette) else MaterialTheme.colorScheme
    ProvidePageChrome(pagePalette, pageSettings.detailPageTint)
    LaunchedEffect(Unit) {
        ui.collapsePlayerSheet()
    }

    // The picture sits behind the list and the list scrolls over it: the picture rises a
    // fraction of the scroll and fades while the name climbs, then holds under the bar.
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    // As tall as the screen is wide on a phone; a turned or wide screen keeps the name and
    // the buttons in view under it.
    val artHeight = minOf(window.width, window.height * `in`.melo.ui.theme.MeloLayout.ArtMaxScreenShare)
        .coerceAtLeast(240.dp)
    val artHeightPx = with(density) { artHeight.toPx() }
    val stopPx = (artHeightPx - with(density) { minTopBarHeight.toPx() }).coerceAtLeast(1f)
    val headerImageRequestSize = remember(window.width, density.density, artHeightPx) {
        Size(with(density) { window.width.roundToPx() }, artHeightPx.roundToInt())
    }
    val scrolledPx by remember(stopPx) {
        derivedStateOf {
            if (lazyListState.firstVisibleItemIndex == 0) lazyListState.firstVisibleItemScrollOffset.toFloat() else stopPx
        }
    }
    val collapseFraction by remember(stopPx) { derivedStateOf { (scrolledPx / stopPx).coerceIn(0f, 1f) } }

    // The page in the artist picture's colours (Settings → Album and playlist pages).
    MaterialTheme(
        colorScheme = baseColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes
    ) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val artist = current.toArtist()
            val songs = remember(detail?.content?.tracks, saved) {
                detail?.content?.tracks.orEmpty().map { it.toSong(it.id in saved) }
            }
            val related = detail?.content?.related.orEmpty().filter { it.id != current.id }
            val albums = related.filter { it.kind == MusicKind.Album }
            val artists = related.filter { it.kind == MusicKind.Artist }
            val profile = detail?.content?.artist
            val exact = remember { java.text.NumberFormat.getIntegerInstance() }
            val short = remember { android.icu.text.CompactDecimalFormat.getInstance(java.util.Locale.getDefault(), android.icu.text.CompactDecimalFormat.CompactStyle.SHORT) }
            val numbers = remember(profile?.approximate) { { value: Long -> if (profile?.approximate == true) short.format(value) else exact.format(value) } }
            // Release groups as the official page shows them; pages stored before profiles keep one list.
            val albumsById = remember(albums) { albums.associateBy(Music::id) }
            val sections = remember(profile, albums) {
                if (profile == null) listOf(R.string.albums to albums)
                else listOf(
                    R.string.artist_popular_releases to profile.popularReleases,
                    R.string.albums to profile.albums,
                    R.string.artist_singles to profile.singles,
                    R.string.artist_compilations to profile.compilations,
                    R.string.artist_appears_on to profile.appearsOn,
                ).map { (title, ids) -> title to ids.mapNotNull(albumsById::get) }
            }.filter { it.second.isNotEmpty() }
            val expanded = remember(item.id) { androidx.compose.runtime.mutableStateMapOf<Int, Boolean>() }
            // The newest release by the year its card gives; ties keep the page's own order.
            val newest = remember(sections) {
                val yearOf = Regex("""\b(19|20)\d{2}\b""")
                sections.withIndex()
                    .flatMap { (i, sec) -> sec.second.map { i to it } }
                    .filter { (i, _) -> sections[i].first != R.string.artist_appears_on }
                    .withIndex()
                    .maxWithOrNull(compareBy<IndexedValue<Pair<Int, Music>>> { yearOf.find(it.value.second.subtitle)?.value?.toIntOrNull() ?: 0 }.thenByDescending { it.index })
                    ?.value?.let { (i, album) ->
                        val kind = album.subtitle.lowercase()
                        album to when {
                            kind.contains("single") || sections[i].first == R.string.artist_singles -> if (Regex("""\bep\b""").containsMatchIn(kind)) R.string.artist_recent_ep else R.string.artist_recent_single
                            else -> R.string.artist_recent_album
                        }
                    }
            }
            val showScrollBar = LocalShowScrollbar.current && collapseFraction > 0.95f &&
                (lazyListState.canScrollForward || lazyListState.canScrollBackward)
            val listBackdrop = rememberPageBackdrop(blurAllowed = !pageSettings.disableBlur)
            val entrance = rememberEntranceRun(lazyListState)
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (listBackdrop != null) Modifier.layerBackdrop(listBackdrop) else Modifier),
            ) {
            ArtistArtLayer(
                url = artist.effectiveImageUrl,
                artHeight = artHeight,
                requestSize = headerImageRequestSize,
                scrolled = { scrolledPx },
                stop = stopPx,
                wash = MaterialTheme.colorScheme.background,
                soften = !pageSettings.disableBlur && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
            )
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 0.dp,
                    // Rows carry their own 16dp inset so artwork lines up with the title.
                    start = 0.dp,
                    end = if (showScrollBar) 8.dp else 0.dp,
                    bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 8.dp
                ),
            ) {
                item(key = "artist_header") {
                    Box(Modifier.fillMaxWidth().height(artHeight), contentAlignment = Alignment.BottomCenter) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.displayLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                item(key = "artist_actions") {
                  Column(Modifier.pageEntrance(0, entrance)) {
                    DetailPlayRow(
                        onPlay = { songs.firstOrNull()?.let { first ->
                            ui.playSongs(songs, first, artist.name)
                            model.extendArtistQueue(current)
                        } },
                        onShuffle = { ui.playSongsShuffled(songs, artist.name) },
                        enabled = songs.isNotEmpty(),
                        search = if (songs.size > 1) PlayRowSearch(query) { query = it } else null,
                        trailing = if (current.source == `in`.melo.data.MusicSource.Spotify || current.id.startsWith(`in`.melo.data.youtube.YTM_ARTIST_PREFIX)) ({
                            val starred = current.id in saved
                            GlassCircleButton(
                                icon = if (starred) MeloIcons.Star else MeloIcons.StarBorder,
                                contentDescription = stringResource(if (starred) R.string.saved_remove else R.string.saved_add),
                                onClick = { model.toggleFavorite(current) },
                                size = 50.dp,
                                iconSize = 24.dp,
                            )
                        }) else null,
                    )
                  }
                }
                item(key = "artist_listeners") {
                    val (subscriberStat, listenerStat) = rememberArtistStats(
                        current = current,
                        profile = profile,
                        pageLoading = detail?.loading != false,
                        shortCount = { short.format(it) },
                        listenerCount = numbers,
                    )
                    ArtistStatBadges(
                        subscribers = subscriberStat,
                        listeners = listenerStat,
                        rank = profile?.worldRank,
                        modifier = Modifier.pageEntrance(1, entrance),
                    )
                }
                if (newest != null) item(key = "artist_newest") {
                    RecentReleaseCard(
                        album = newest.first,
                        labelRes = newest.second,
                        onClick = { navController.openMusic(ui, newest.first) },
                    )
                }
                if (songs.isNotEmpty()) item(key = "artist_popular_header") { ArtistSectionTitle(stringResource(R.string.artist_popular)) }
                if (songs.isEmpty() && detail?.loading != false) item(key = "artist_loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        MeloSpinner()
                    }
                }
                detail?.error?.let { message ->
                    if (detail.content == null) item(key = "artist_error") {
                        Text(message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (songs.isNotEmpty()) item(key = "artist_top_songs") {
                    val wanted = query.trim()
                    val shownSongs = if (wanted.isEmpty()) songs else songs.filter {
                        it.title.contains(wanted, ignoreCase = true) || it.displayArtist.contains(wanted, ignoreCase = true)
                    }
                    val pages = shownSongs.chunked(4)
                    val pagerState = rememberLazyListState()
                    val pageWidth = `in`.melo.ui.theme.MeloLayout.shelfPageWidth(window.width - 32.dp, gap = 8.dp, peek = 16.dp)
                    ShelfRow(
                        state = pagerState,
                        modifier = Modifier.pageEntrance(2, entrance),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(pages, key = { index, _ -> "artist_page_$index" }) { _, page ->
                            Column(Modifier.width(pageWidth)) {
                                page.forEachIndexed { row, song ->
                                    val isCurrent = stablePlayerState.currentSong?.id == song.id
                                    ArtistAlbumSectionSongItem(
                                        song = song,
                                        songIndex = row,
                                        songCount = page.size,
                                        isCurrentSong = isCurrent,
                                        isPlaying = isCurrent && stablePlayerState.isPlaying,
                                        onSongClick = { ui.playSongs(songs, song, artist.name) },
                                        onMoreOptionsClick = { selectedSong = song },
                                        supportingText = profile?.playCounts?.get(song.id)?.let(numbers),
                                    )
                                }
                            }
                        }
                    }
                }
                sections.forEach { (title, list) ->
                    val open = expanded[title] == true
                    item(key = "artist_section_$title") {
                        MeloSectionHeader(
                            stringResource(title),
                            Modifier.padding(top = MeloLayout.Space2),
                            onOpen = if (list.size > 2) ({ expanded[title] = !open }) else null,
                            trailing = {
                                if (list.size > 2) Text(
                                    stringResource(if (open) R.string.artist_show_less else R.string.artist_show_all_short),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                        )
                        if (open) ShelfGrid(list, { navController.openMusic(ui, it) }, { optionsFor = it })
                        else ShelfRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(list, key = { "artist_section_${title}_" + it.id }) { album ->
                                ShelfCard(album, round = false, Modifier.width(SHELF_CARD_WIDTH), { navController.openMusic(ui, album) }, { optionsFor = album })
                            }
                        }
                    }
                }
                if (artists.isNotEmpty()) {
                    val similarOpen = expanded[R.string.similar_artists] == true
                    item(key = "artist_related") {
                        MeloSectionHeader(
                            stringResource(R.string.similar_artists),
                            Modifier.padding(top = MeloLayout.Space2),
                            onOpen = if (artists.size > 2) ({ expanded[R.string.similar_artists] = !similarOpen }) else null,
                            trailing = {
                                if (artists.size > 2) Text(
                                    stringResource(if (similarOpen) R.string.artist_show_less else R.string.artist_show_all_short),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                        )
                        if (similarOpen) ShelfGrid(artists, { navController.openMusic(ui, it) }, { optionsFor = it }, round = true)
                        else ShelfRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(artists, key = { "artist_related_" + it.id }) { other ->
                                ShelfCard(other, round = true, Modifier.width(SHELF_CARD_WIDTH), { navController.openMusic(ui, other) }, { optionsFor = other })
                            }
                        }
                    }
                }
                val biography = profile?.biography?.takeIf(String::isNotBlank)
                if (biography != null || profile?.worldRank != null) item(key = "artist_about") {
                    ArtistAbout(biography, profile?.monthlyListeners?.let(numbers), profile?.worldRank, profile?.headerImageUrl)
                }
            }
            }
            if (showScrollBar) {
                ExpressiveScrollBar(
                    listState = lazyListState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = minTopBarHeight + 12.dp, bottom = MiniPlayerHeight + 16.dp)
                )
            }
            CustomCollapsingTopBar(
                title = artist.name,
                collapseFraction = collapseFraction,
                height = minTopBarHeight,
                artTopLuminance = pagePalette.topLuminance,
                listBackdrop = listBackdrop,
                onBackPressed = { navController.popBackStack() },
                trailing = {
                    val context = LocalContext.current
                    val pinned = pins.any { it.id == current.id }
                    val spotify = current.source == `in`.melo.data.MusicSource.Spotify
                    Box {
                        GlassCircleButton(
                            icon = MeloIcons.MoreVert,
                            contentDescription = stringResource(R.string.player_cd_more_options),
                            onClick = { menuOpen = true },
                        )
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            ArtistMenuItem(
                                if (pinned) MeloIcons.PushPinFill else MeloIcons.PushPin,
                                stringResource(if (pinned) R.string.pin_remove else R.string.pin_add_home),
                            ) { menuOpen = false; ui.togglePin(current) }
                            val download = downloadAction(ui, current)
                            ArtistMenuItem(download.icon, download.label) { menuOpen = false; download.onClick() }
                            if (spotify) ArtistMenuItem(MeloIcons.Radio, stringResource(R.string.radio_related)) {
                                menuOpen = false
                                ui.startRadio(current) { navController.openMusic(ui, it) }
                            }
                            if (spotify || current.id.startsWith(`in`.melo.data.youtube.YTM_ARTIST_PREFIX)) {
                                val isSaved = current.id in saved
                                ArtistMenuItem(
                                    if (isSaved) MeloIcons.Favorite else MeloIcons.FavoriteBorder,
                                    stringResource(if (isSaved) R.string.saved_remove else R.string.saved_add),
                                ) { menuOpen = false; model.toggleFavorite(current) }
                            }
                            if (current.spotifyShareUrl() != null) ArtistMenuItem(
                                MeloIcons.Share, stringResource(R.string.share_item, current.title),
                            ) { menuOpen = false; context.shareMusic(current) }
                        }
                    }
                },
            )
        }
    }
    }
    SongOptionsHost(ui, navController, selectedSong, detail?.content?.tracks.orEmpty().map { it.toSong() }, current.title) { selectedSong = null }
    MusicOptionsHost(ui, navController, optionsFor) { optionsFor = null }
}


private val SHELF_CARD_WIDTH = 148.dp

@Composable
private fun ArtistSectionTitle(text: String) {
    `in`.melo.presentation.components.MeloSectionHeader(
        text,
        Modifier.padding(top = `in`.melo.ui.theme.MeloLayout.Space2),
    )
}

/** The "About" block: a heading, the biography folded to a few lines with a More toggle, then the stats. */
@Composable
private fun ArtistAbout(biography: String?, listeners: String?, rank: Int?, image: String?) {
    var expanded by remember(biography) { mutableStateOf(false) }
    var clipped by remember(biography) { mutableStateOf(false) }
    val gutter = MeloLayout.PageGutter
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            stringResource(R.string.artist_about),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = gutter, end = gutter, top = 2.dp, bottom = 6.dp),
        )
        if (biography != null) Text(
            biography,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) clipped = it.hasVisualOverflow },
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(horizontal = gutter)
                .let { m -> if (clipped || expanded) m.clickable { expanded = !expanded } else m },
        )
        if (clipped || expanded) Text(
            stringResource(if (expanded) R.string.audiobooks_show_less else R.string.audiobooks_show_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = gutter, vertical = 4.dp).clickable { expanded = !expanded },
        )
        if (rank != null || listeners != null) Column(Modifier.padding(start = gutter, end = gutter, top = 12.dp)) {
            if (rank != null) Text(stringResource(R.string.artist_world_rank, rank), style = MaterialTheme.typography.titleSmall)
            if (listeners != null) Text(stringResource(R.string.artist_monthly_listeners, listeners),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ArtistAlbumSectionSongItem(
    modifier: Modifier = Modifier,
    song: Song,
    songIndex: Int,
    songCount: Int,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    onSongClick: () -> Unit,
    onMoreOptionsClick: () -> Unit,
    supportingText: String? = null,
) {
    val isLastSong = songIndex == songCount - 1

    val songItemShape = when {
        songCount == 1 -> MeloLayout.PanelShape
        songIndex == 0 -> RoundedCornerShape(
            topStart = 16.dp,
            topEnd = 16.dp,
            bottomStart = 4.dp,
            bottomEnd = 4.dp
        )
        isLastSong -> RoundedCornerShape(
            topStart = 4.dp,
            topEnd = 4.dp,
            bottomStart = 16.dp,
            bottomEnd = 16.dp
        )
        else -> MeloLayout.ArtworkShape
    }

    val containerShape = if (isLastSong) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = 0.dp, smoothnessAsPercentTR = 0,
            cornerRadiusTL = 0.dp, smoothnessAsPercentTL = 0,
            cornerRadiusBR = 24.dp, smoothnessAsPercentBR = 60,
            cornerRadiusBL = 24.dp, smoothnessAsPercentBL = 60
        )
    } else {
        RectangleShape
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // A plain list like the albums below it, so both line up on the page gutter.
            .clip(containerShape)
    ) {
        Column {
            if (songIndex > 0) {
                Spacer(modifier = Modifier.height(MeloLayout.Space1))
            }

            EnhancedSongListItem(
                modifier = Modifier.fillMaxWidth(),
                song = song,
                isCurrentSong = isCurrentSong,
                isPlaying = isPlaying,
                showAlbumArt = true,
                customShape = songItemShape,
                supportingText = supportingText,
                onMoreOptionsClick = { onMoreOptionsClick() },
                onClick = onSongClick
            )

            if (isLastSong) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

private const val ART_PARALLAX = 0.3f
private const val ART_HELD_ALPHA = 0.45f

/** How far down the picture the blurred copy starts to show and where it has fully taken over. */
private val SOFT_FOOT_MASK = Brush.verticalGradient(
    0.35f to Color.Transparent,
    0.75f to Color.Black,
)

/**
 * The artist's picture, behind the list. It rises a fraction of the scroll and fades while the
 * name climbs over it, its foot loses its detail first and then its colour, and it ends on the
 * page colour so there is no edge where it stops.
 */
@Composable
internal fun ArtistArtLayer(
    url: String?,
    artHeight: Dp,
    requestSize: Size,
    scrolled: () -> Float,
    stop: Float,
    wash: Color,
    soften: Boolean,
    /**
     * A square cover shown whole: it starts below [cover]'s top inset and only its last strip
     * runs into the page colour. Null keeps the artist picture's full-height fade.
     */
    cover: CoverFrame? = null,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(artHeight)
            .graphicsLayer {
                val done = scrolled().coerceAtMost(stop)
                translationY = -done * ART_PARALLAX
                alpha = 1f - (1f - ART_HELD_ALPHA) * (done / stop).coerceIn(0f, 1f)
            }
            .clipToBounds(),
    ) {
        val image = url?.takeIf { it.isNotBlank() }
        if (image != null) {
            val context = LocalContext.current
            val request = remember(image, requestSize) {
                ImageRequest.Builder(context).data(image).size(requestSize).crossfade(true).build()
            }
            val frame = when {
                cover == null -> Modifier.fillMaxSize()
                cover.narrow -> Modifier.align(Alignment.TopCenter).padding(top = cover.top).size(cover.size)
                else -> Modifier.padding(top = cover.top).fillMaxWidth().height(cover.size)
            }
            // A cover narrower than the screen: its own picture, blurred, fills the sides.
            if (cover?.narrow == true && soften) AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = NARROW_COVER_BACKDROP_ALPHA }
                    .blur(64.dp, BlurredEdgeTreatment.Rectangle),
            )
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = frame,
            )
            if (soften && cover == null) AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(SOFT_FOOT_MASK, blendMode = BlendMode.DstIn)
                    }
                    .blur(48.dp, BlurredEdgeTreatment.Rectangle),
            )
        } else {
            MusicIconPattern(Modifier.fillMaxSize())
        }
        // Eased rather than run straight: a gradient that changes slope at a stop shows a line there.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (cover != null) {
                        // Clear over the cover; only its last strip and the tail under it run into the page.
                        val clearTo = ((cover.top + cover.size - CoverFadeIn) / artHeight).coerceIn(0f, 0.99f)
                        Brush.verticalGradient(
                            clearTo to Color.Transparent,
                            (clearTo + (1f - clearTo) * 0.5f) to wash.copy(alpha = 0.55f),
                            1.00f to wash,
                        )
                    } else Brush.verticalGradient(
                        0.45f to Color.Transparent,
                        0.65f to wash.copy(alpha = 0.30f),
                        0.82f to wash.copy(alpha = 0.72f),
                        0.94f to wash.copy(alpha = 0.95f),
                        1.00f to wash,
                    ),
                ),
        )
    }
}

/**
 * Where a square cover sits in [ArtistArtLayer]: below [top], [size] tall. A [narrow] cover is
 * narrower than the screen and sits centred, its own picture blurred out to the sides.
 */
internal data class CoverFrame(val top: Dp, val size: Dp, val narrow: Boolean = false)


/** How strongly a narrow cover's blurred picture shows at its sides. */
private const val NARROW_COVER_BACKDROP_ALPHA = 0.55f

/** How much of a cover's foot runs into the page colour. */
private val CoverFadeIn = 28.dp

/** The bar over the page: back and menu always, its frost and the docked name once the header has held. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CustomCollapsingTopBar(
    title: String,
    collapseFraction: Float, // 0.0 = open, 1.0 = held under the bar
    height: Dp,
    /** How bright the picture's top band is, for the back button's tone; null until read. */
    artTopLuminance: Float?,
    listBackdrop: LayerBackdrop?,
    onBackPressed: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    // Over the picture its top band decides the glyph tone; once the bar is frosted, the page does.
    val barAlpha = ((collapseFraction - 0.7f) / 0.3f).coerceIn(0f, 1f)
    val pageDark = LocalMeloDarkTheme.current
    val chromeDark = if (barAlpha < 0.5f && artTopLuminance != null) artTopLuminance < 0.4f else pageDark
    val statusBarColor = if (chromeDark) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.30f)
    val statusBarBrush = remember(statusBarColor) {
        Brush.verticalGradient(colors = listOf(statusBarColor, Color.Transparent))
    }
    val fallbackStatusBarColor = remember(statusBarColor, surfaceColor, barAlpha) {
        lerpColor(statusBarColor.compositeOver(surfaceColor), surfaceColor, barAlpha)
    }

    Box(Modifier.fillMaxWidth().height(height)) {
        MeloStatusBarStyle(color = fallbackStatusBarColor, useDarkIcons = !chromeDark)
        // Its own layer: the frost fades in with the fold without fading the buttons with it.
        Box(Modifier.matchParentSize().foldedBar(listBackdrop, surfaceColor, barAlpha))
        Box(
            Modifier
                .fillMaxWidth()
                .height(80.dp)
                .background(statusBarBrush)
                .align(Alignment.TopCenter)
        )
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            ChromeTheme(dark = chromeDark) {
                GlassCircleButton(
                    icon = MeloIcons.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBackPressed,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 6.dp),
                )
            }
            Box(Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 6.dp)) {
                ChromeTheme(dark = chromeDark) { trailing() }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 72.dp)
                    .padding(top = 6.dp)
                    .height(50.dp)
                    .wrapContentHeight(Alignment.CenterVertically)
                    .graphicsLayer { alpha = barAlpha },
            )
        }
    }
}

@Composable
private fun MusicIconPattern(modifier: Modifier = Modifier) {
    val color1 = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = MeloAlpha.Divider)
    val color2 = MaterialTheme.colorScheme.primary.copy(alpha = MeloAlpha.Divider)

    Box(modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer)) {
        Icon(
            imageVector = MeloIcons.MusicNote,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = 76.dp, y = 72.dp)
                .size(60.dp)
                .graphicsLayer { rotationZ = -12f }
        )
        Icon(
            imageVector = MeloIcons.GraphicEq,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 4.dp, y = 78.dp)
                .size(50.dp)
                .graphicsLayer { rotationZ = 18f }
        )
        Icon(
            imageVector = MeloIcons.Album,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 4.dp, y = (-70).dp)
                .size(70.dp)
                .graphicsLayer { rotationZ = 12f }
        )
        Icon(
            imageVector = MeloIcons.Mic,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(x = 14.dp, y = (-6).dp)
                .size(60.dp)
                .graphicsLayer { rotationZ = 14f }
        )
        Icon(
            imageVector = MeloIcons.SurroundSound,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = (-24).dp, y = 32.dp)
                .size(80.dp)
                .graphicsLayer { rotationZ = 10f }
        )
        Icon(
            imageVector = MeloIcons.MusicNote,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-18).dp, y = (-138).dp)
                .size(45.dp)
                .graphicsLayer { rotationZ = -18f }
        )
        Icon(
            imageVector = MeloIcons.Headphones,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 72.dp, y = 34.dp)
                .size(45.dp)
                .graphicsLayer { rotationZ = -8f }
        )
    }
}

@Composable
internal fun ArtistMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
    )
}

/** What one count on the page is doing: showing its number, still being fetched, failed, or not offered. */
private enum class StatState { NUMBER, LOADING, FAILED, GONE }

/** One count as its badge draws it; [retry] looks for it again. */
private class ArtistStat(val value: String?, val state: StatState, val retry: () -> Unit)

/** How long a count's lookup is given before its badge says it failed. A late answer still shows. */
private const val STAT_LOOKUP_TIMEOUT_MS = 10_000L

/** The least time a retry shows its placeholder, however quick the answer. */
private const val STAT_RETRY_MIN_MS = 700L

/** How many times the page asks on its own for a count it lacks, and the pause between asks. */
private const val STAT_AUTO_TRIES = 3
private const val STAT_AUTO_RETRY_GAP_MS = 1_500L

/**
 * The subscribers and monthly listeners of an artist, each with its state. The page's own profile
 * answers first; for what it lacks (an artist from Spotify has no subscribers) YouTube Music's
 * channel header is asked, once the page has settled, and again on a tap of a failed badge.
 */
@Composable
private fun rememberArtistStats(
    current: Music,
    profile: ArtistProfile?,
    pageLoading: Boolean,
    shortCount: (Long) -> String,
    listenerCount: (Long) -> String,
): Pair<ArtistStat, ArtistStat> {
    val scope = rememberCoroutineScope()
    var found by remember(current.id) { mutableStateOf<Pair<Long?, Long?>?>(null) }
    var running by remember(current.id) { mutableStateOf(false) }
    var attempted by remember(current.id) { mutableStateOf(false) }
    var autoTrying by remember(current.id) { mutableStateOf(false) }
    val browseId = remember(current.id) {
        current.id.takeIf { it.startsWith(`in`.melo.data.youtube.YTM_ARTIST_PREFIX) }?.removePrefix(`in`.melo.data.youtube.YTM_ARTIST_PREFIX)
    }

    suspend fun look() {
        running = true
        val started = System.currentTimeMillis()
        try {
            val answer = kotlinx.coroutines.withTimeoutOrNull(STAT_LOOKUP_TIMEOUT_MS) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { `in`.melo.data.youtube.YouTubePages.artistHeaderStats(current.title, browseId) }.getOrNull()
                }
            }
            if (answer != null) found = answer
            kotlinx.coroutines.delay((STAT_RETRY_MIN_MS - (System.currentTimeMillis() - started)).coerceAtLeast(0L))
        } finally {
            attempted = true
            running = false
        }
    }

    val ownSubscribers = profile?.subscribers
    // The page can give one count and not the other (a page read before listeners were kept, or
    // a header without them): the channel header is asked for whichever is missing.
    val missingOwn = ownSubscribers == null || profile?.monthlyListeners == null
    LaunchedEffect(current.id, pageLoading, missingOwn) {
        if (pageLoading || !missingOwn || attempted || running) return@LaunchedEffect
        // A lookup that came back empty is tried again twice, so a slow or refused first answer
        // does not leave the badge failed until a tap.
        autoTrying = true
        try {
            repeat(STAT_AUTO_TRIES) { attempt ->
                if (attempt > 0) kotlinx.coroutines.delay(STAT_AUTO_RETRY_GAP_MS)
                look()
                if (found?.first != null && found?.second != null) return@LaunchedEffect
            }
        } finally { autoTrying = false }
    }

    val subscribers = (ownSubscribers ?: found?.first)?.let(shortCount)
    val listeners = profile?.monthlyListeners?.let(listenerCount) ?: found?.second?.let(shortCount)
    val looking = pageLoading || running || autoTrying || !attempted && missingOwn
    fun stateOf(value: String?) = when {
        value != null -> StatState.NUMBER
        looking -> StatState.LOADING
        else -> StatState.FAILED
    }
    val retry: () -> Unit = { if (!running) scope.launch { look() } }
    return ArtistStat(subscribers, stateOf(subscribers), retry) to ArtistStat(listeners, stateOf(listeners), retry)
}

/** The artist's counts under Play, as centred pills; a failed one looks again on a tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistStatBadges(
    subscribers: ArtistStat,
    listeners: ArtistStat,
    rank: Int?,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StatBadge(subscribers, R.string.artist_subscribers, MeloIcons.Person)
        StatBadge(listeners, R.string.artist_monthly_listeners, MeloIcons.GraphicEq)
        if (rank != null) StatBadge(ArtistStat(stringResource(R.string.artist_world_rank, rank), StatState.NUMBER) {}, null, MeloIcons.Star)
    }
}

/**
 * One count's badge: its words with a placeholder bar for the number while that is looked for, the
 * number when it comes, or "failed" in their place with a tap to look again. A [words] of null
 * shows [ArtistStat.value] as the whole text.
 */
@Composable
private fun StatBadge(stat: ArtistStat, @androidx.annotation.StringRes words: Int?, icon: ImageVector) {
    if (stat.state == StatState.GONE) return
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val failed = stat.state == StatState.FAILED
    Row(
        Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .then(if (failed) Modifier.clickable(onClick = stat.retry) else Modifier)
            .animateContentSize()
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (failed) MeloIcons.Refresh else icon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        val style = MaterialTheme.typography.labelMedium
        when {
            failed -> Text(stringResource(R.string.artist_stats_failed), style = style, color = ink, maxLines = 1)
            words == null -> Text(stat.value.orEmpty(), style = style, color = ink, maxLines = 1)
            stat.state == StatState.NUMBER -> Text(stringResource(words, stat.value.orEmpty()), style = style, color = ink, maxLines = 1)
            else -> {
                // The words either side of the number, whichever side the language puts it.
                val mark = "\u0000"
                val template = stringResource(words, mark)
                Text(template.substringBefore(mark), style = style, color = ink)
                Box(Modifier.size(width = 36.dp, height = 8.dp).clip(CircleShape).background(ink.copy(alpha = 0.25f)))
                Text(template.substringAfter(mark, ""), style = style, color = ink)
            }
        }
    }
}

/** The newest release: its sleeve, the kind and when, and its title, on the shared card. */
@Composable
private fun RecentReleaseCard(album: Music, labelRes: Int, onClick: () -> Unit) {
    MeloCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
        shape = RoundedCornerShape(28.dp),
        onClick = onClick,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            SmartImage(
                model = album.imageUrl,
                contentDescription = null,
                shape = MeloLayout.ArtworkShape,
                modifier = Modifier.size(88.dp),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(album.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(album.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** One release or artist on a shelf, in the app's shared shelf card. */
@Composable
private fun ShelfCard(item: Music, round: Boolean, modifier: Modifier, onClick: () -> Unit, onLongPress: () -> Unit) {
    val shape = if (round) MeloLayout.ArtistShape else MeloLayout.ArtworkShape
    MeloShelfCard(
        title = item.title,
        subtitle = if (round) null else item.subtitle,
        onClick = onClick,
        onLongClick = onLongPress,
        modifier = modifier,
        shape = shape,
        centered = round,
    ) {
        SmartImage(model = item.imageUrl, contentDescription = null, shape = shape, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** A shelf opened out into a grid, two to a row. */
@Composable
private fun ShelfGrid(items: List<Music>, onClick: (Music) -> Unit, onLongPress: (Music) -> Unit, round: Boolean = false) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { ShelfCard(it, round, Modifier.weight(1f), { onClick(it) }, { onLongPress(it) }) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
