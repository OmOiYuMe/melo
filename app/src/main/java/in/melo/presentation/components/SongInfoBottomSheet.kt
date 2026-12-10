/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.components

import `in`.melo.ui.theme.controlFill
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.ui.theme.artworkOutline
import `in`.melo.data.Music
import `in`.melo.data.MusicKind
import `in`.melo.presentation.utils.shareMusic
import `in`.melo.presentation.utils.spotifyShareUrl
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import `in`.melo.data.isLocalPlaylist
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import `in`.melo.data.model.toMusic
import `in`.melo.R
import `in`.melo.ui.glass.MeloAlertDialog
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.data.model.Song
import `in`.melo.data.model.Album
import `in`.melo.data.model.Artist
import `in`.melo.data.model.Playlist
import `in`.melo.ui.theme.GoogleSansRounded
import `in`.melo.ui.theme.LocalMeloDarkTheme
import `in`.melo.presentation.viewmodel.ColorSchemePair
import `in`.melo.presentation.viewmodel.PlayerViewModel
import `in`.melo.presentation.components.subcomps.AutoSizingTextToFill
import `in`.melo.presentation.components.subcomps.TightWrapText
import `in`.melo.utils.formatDuration
import `in`.melo.ui.theme.ExpTitleTypography
import `in`.melo.presentation.screens.TabAnimation


@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SongInfoBottomSheet(
    song: Song,
    isFavorite: Boolean,
    playerViewModel: PlayerViewModel,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    onPlaySong: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddNextToQueue: () -> Unit,
    onNavigateToAlbum: () -> Unit,
    onNavigateToArtist: () -> Unit,
    onStartRadio: () -> Unit,
    removeFromListTrigger: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromDial: (() -> Unit)? = null,
    onAutomixOverview: (() -> Unit)? = null,
    /** The preferred canvas ([AppSettings.CANVAS_APPLE] or [AppSettings.CANVAS_SPOTIFY]) for the playing track, else null. */
    preferredCanvas: String? = null,
    onPreferredCanvasChange: (String) -> Unit = {},
    /** The sleep timer, with its running value, from the player. */
    sleepTimerPage: (@Composable (close: () -> Unit) -> Unit)? = null,
    sleepTimerValue: String? = null,
    onAudioEffects: (() -> Unit)? = null,
    /** The lyrics offset controls, shown in place of the rows; null off the playing track. */
    lyricsOffsetPage: (@Composable () -> Unit)? = null,
    onResetLyrics: (() -> Unit)? = null,
    /** AutoMix on or off, for the playing track; null elsewhere. */
    automixEnabled: Boolean? = null,
    onToggleAutomix: () -> Unit = {},
    /** Drawn as the popover hung off the player's button, with Like, Artist and Album as tiles, not a sheet. */
    asMenu: Boolean = false,
    /** The tile that was held, when the menu lifts it off the page and hangs under it. */
    held: `in`.melo.sharedui.components.HeldItem? = null,
) {
    val context = LocalContext.current
    // Both the player's popover and a held tile draw the rows as a menu.
    val menu = asMenu || held != null
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val infoShape = MeloLayout.PanelShape
    val discovery by playerViewModel.model.discovery.collectAsStateWithLifecycle()
    // Likes and radios are Spotify features: they need a Spotify track and an account.
    val spotifyPages = song.source == `in`.melo.data.MusicSource.Spotify && discovery.spotifyEnabled
    // Albums and artists open on Spotify with an account, on YouTube Music otherwise (issue #8).
    val catalogPages = !song.isLocal
    // Song info, Song fixes and the lyrics offset swap in for the rows, in the same panel: 0 is the rows.
    var page by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(PAGE_ROWS) }
    val menuRows: @Composable ColumnScope.() -> Unit = {
            val disliked by playerViewModel.dislikedIds.collectAsStateWithLifecycle()
            val dislikedNow = song.id in disliked
            val dislikeRow: @Composable () -> Unit = {
                ActionRow(
                    icon = MeloIcons.Block,
                    label = stringResource(if (dislikedNow) R.string.song_menu_dislike_undo else R.string.song_menu_dislike),
                    tint = if (dislikedNow) MaterialTheme.colorScheme.primary else null,
                ) { playerViewModel.toggleDislike(song); if (!dislikedNow) onDismiss() }
            }
            val canFavorite = spotifyPages || song.source == `in`.melo.data.MusicSource.YouTubeMusic
            if (menu) {
                MenuQuickTiles {
                    if (canFavorite) {
                        MenuQuickTile(
                            icon = if (isFavorite) MeloIcons.Favorite else MeloIcons.FavoriteBorder,
                            label = stringResource(if (isFavorite) R.string.song_menu_tile_unlike else R.string.song_menu_tile_like),
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else null,
                            onClick = onToggleFavorite,
                        )
                    }
                    MenuQuickTile(MeloIcons.Person, stringResource(R.string.song_menu_tile_artist), dimmed = !catalogPages) { if (catalogPages) onNavigateToArtist() }
                    MenuQuickTile(MeloIcons.Album, stringResource(R.string.song_menu_tile_album), dimmed = !catalogPages) { if (catalogPages) onNavigateToAlbum() }
                }
                ActionGroupSeparator()
            } else SheetTrackHeader(
                artwork = song.albumArtUriString,
                title = song.title,
                subtitle = listOf(song.displayArtist, formatDuration(song.duration)).filter { it.isNotBlank() }.joinToString(" · "),
            )
            val item = song.toMusic()
            val offerable by `in`.melo.playback.LosslessUpgrade.offerable.collectAsStateWithLifecycle()
            val searching by `in`.melo.playback.LosslessUpgrade.searching.collectAsStateWithLifecycle()
            if (offerable == song.id) {
                val looking = searching == song.id
                ActionRow(
                    icon = MeloIcons.Quality,
                    label = stringResource(if (looking) R.string.upgrade_searching else R.string.upgrade_quality),
                    enabled = !looking,
                ) { `in`.melo.playback.LosslessUpgrade.askByHand(song.id); onDismiss() }
                ActionGroupSeparator()
            }
            var addingToPlaylist by remember { mutableStateOf(false) }
            if (addingToPlaylist) AddToLocalPlaylistSheet(item, playerViewModel) { addingToPlaylist = false }
            // The account actions lead, as what the menu is opened for; the queue rows follow.
            if (!menu && canFavorite) {
                ActionRow(
                    icon = if (isFavorite) MeloIcons.Favorite else MeloIcons.FavoriteBorder,
                    label = stringResource(if (isFavorite) R.string.song_info_cd_remove_from_favorites else R.string.song_info_cd_add_to_favorites),
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else null,
                ) { onToggleFavorite() }
            }
            if (!menu) dislikeRow()
            ActionRow(MeloIcons.PlaylistAdd, stringResource(if (menu) R.string.menu_add_to_playlist else R.string.playlist_add_to)) { addingToPlaylist = true }
            onRemoveFromPlaylist?.let { remove ->
                ActionRow(MeloIcons.Delete, stringResource(R.string.playlist_remove_track)) { remove(); onDismiss() }
            }
            ActionGroupSeparator()
            val downloadRows: @Composable () -> Unit = {
                if (!song.isLocal) {
                    val downloads by playerViewModel.downloadCollections.collectAsStateWithLifecycle()
                    val preparations by playerViewModel.downloadPreparations.collectAsStateWithLifecycle()
                    val entry = downloads[item.id]
                    ActionRow(
                        icon = if (entry?.isComplete == true) MeloIcons.DownloadDone else MeloIcons.Download,
                        label = when {
                            item.id in preparations -> stringResource(R.string.download_cancel)
                            entry == null -> stringResource(R.string.download_action)
                            entry.failed -> stringResource(R.string.download_cancel)
                            entry.isComplete -> stringResource(R.string.download_remove)
                            else -> stringResource(R.string.download_progress, entry.percent.toInt().coerceAtLeast(0))
                        },
                    ) { playerViewModel.toggleDownloadItem(item) }
                    androidx.compose.runtime.LaunchedEffect(song.id) { playerViewModel.refreshCachedAudio() }
                    val cached by playerViewModel.cachedAudioIds.collectAsStateWithLifecycle()
                    if (song.id in cached) {
                        ActionRow(MeloIcons.Storage, stringResource(R.string.song_menu_remove_cache)) { playerViewModel.removeSongFromCache(song) }
                    }
                }
            }
            val radioRow: @Composable () -> Unit = {
                if (!song.isLocal) ActionRow(MeloIcons.Radio, stringResource(if (menu) R.string.menu_start_radio else R.string.radio), onClick = onStartRadio)
            }
            // As a menu, keeping it offline and a radio from it come first, then the queue.
            if (menu) {
                downloadRows()
                radioRow()
            }
            // The player's own popover is on the track already playing, so it has nothing to play.
            if (!asMenu) ActionRow(MeloIcons.PlayArrow, stringResource(R.string.song_info_action_play)) { onPlaySong(); onDismiss() }
            ActionRow(MeloIcons.PlaylistPlay, stringResource(if (menu) R.string.swipe_action_next else R.string.song_info_cd_queue_next)) { onAddNextToQueue() }
            ActionRow(MeloIcons.QueueMusic, stringResource(R.string.song_info_cd_add_to_queue)) { onAddToQueue() }
            if (!menu) radioRow()
            val pins by playerViewModel.model.pins.collectAsStateWithLifecycle()
            val isPinned = pins.any { it.id == item.id }
            ActionRow(
                icon = if (isPinned) MeloIcons.PushPinFill else MeloIcons.PushPin,
                label = stringResource(
                    when {
                        menu && isPinned -> R.string.menu_remove_speed_dial
                        menu -> R.string.menu_add_speed_dial
                        isPinned -> R.string.pin_remove
                        else -> R.string.pin_add
                    },
                ),
            ) { playerViewModel.togglePin(item) }
            removeFromListTrigger?.let { ActionRow(MeloIcons.Delete, stringResource(R.string.remove_from_queue), onClick = it) }
            onRemoveFromDial?.let { remove -> ActionRow(MeloIcons.Delete, stringResource(R.string.home_dial_remove)) { remove(); onDismiss() } }
            if (!menu) downloadRows()
            ActionGroupSeparator()
            if (catalogPages && !menu) {
                ActionRow(MeloIcons.Album, stringResource(R.string.open_album), value = song.album.takeIf { it.isNotBlank() }, onClick = onNavigateToAlbum)
                ActionRow(MeloIcons.Person, stringResource(R.string.open_artist), onClick = onNavigateToArtist)
            }
            if (menu) dislikeRow()
            if (!song.isLocal) ActionRow(MeloIcons.Share, stringResource(if (menu) R.string.detail_share else R.string.song_info_cd_share_song_file)) { context.shareMusic(item) }
            onAutomixOverview?.let { open -> ActionRow(MeloIcons.GraphicEq, stringResource(R.string.automix_overview)) { onDismiss(); open() } }
            automixEnabled?.let { on ->
                ActionRow(
                    icon = MeloIcons.GraphicEq,
                    label = stringResource(R.string.settings_automix_title),
                    tint = if (on) MaterialTheme.colorScheme.primary else null,
                    onClick = onToggleAutomix,
                )
            }
            ActionRow(MeloIcons.Tag, stringResource(R.string.song_menu_info)) { page = PAGE_INFO }
            sleepTimerPage?.let { ActionRow(MeloIcons.Timer, stringResource(R.string.sleep_timer_title), value = sleepTimerValue) { page = PAGE_TIMER } }
            onAudioEffects?.let { open -> ActionRow(MeloIcons.Tune, stringResource(R.string.song_menu_audio_effects)) { onDismiss(); open() } }
            lyricsOffsetPage?.let { ActionRow(MeloIcons.Lyrics, stringResource(R.string.song_menu_lyrics_offset)) { page = PAGE_LYRICS } }
            if (preferredCanvas != null || onResetLyrics != null) {
                ActionRow(MeloIcons.Settings, stringResource(R.string.song_menu_fixes)) { page = PAGE_FIXES }
            }
            if (!menu) Spacer(Modifier.height(24.dp))
    }
    val body: @Composable ColumnScope.() -> Unit = {
        androidx.compose.animation.AnimatedContent(
            targetState = page,
            transitionSpec = {
                val slide = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                val size = androidx.compose.animation.SizeTransform(clip = true) { _, _ ->
                    spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                }
                // A page slides up from the menu's bottom edge while the rows sink back; Back runs it in reverse.
                if (targetState != PAGE_ROWS) {
                    (androidx.compose.animation.slideInVertically(slide) { it } + androidx.compose.animation.fadeIn(tween(180)))
                        .togetherWith(androidx.compose.animation.fadeOut(tween(220)) + androidx.compose.animation.scaleOut(tween(260), targetScale = 0.94f))
                        .using(size)
                } else {
                    (androidx.compose.animation.fadeIn(tween(240, delayMillis = 60)) + androidx.compose.animation.scaleIn(tween(280, delayMillis = 60), initialScale = 0.94f))
                        .togetherWith(androidx.compose.animation.slideOutVertically(slide) { it } + androidx.compose.animation.fadeOut(tween(220, delayMillis = 80)))
                        .using(size)
                        .apply { targetContentZIndex = -1f }
                }
            },
            contentAlignment = Alignment.TopStart,
            label = "songMenuPage",
        ) { shown ->
            Column(Modifier.fillMaxWidth()) {
                when (shown) {
                    PAGE_INFO -> MenuSubPage(stringResource(R.string.song_menu_info), song.title, { page = PAGE_ROWS }) { SongInfoPanel(song) }
                    PAGE_FIXES -> MenuSubPage(stringResource(R.string.song_menu_fixes), null, { page = PAGE_ROWS }) {
                        preferredCanvas?.let { current ->
                            val spotify = current == `in`.melo.data.preferences.AppSettings.CANVAS_SPOTIFY
                            ActionRow(
                                icon = MeloIcons.MusicNote,
                                label = stringResource(
                                    R.string.player_canvas_source,
                                    stringResource(if (spotify) R.string.canvas_source_spotify else R.string.canvas_source_apple),
                                ),
                            ) {
                                onPreferredCanvasChange(
                                    if (spotify) `in`.melo.data.preferences.AppSettings.CANVAS_APPLE else `in`.melo.data.preferences.AppSettings.CANVAS_SPOTIFY,
                                )
                            }
                        }
                        onResetLyrics?.let { reset ->
                            ActionRow(MeloIcons.Restore, stringResource(R.string.song_menu_fixes_reset_lyrics)) { reset(); page = PAGE_ROWS }
                        }
                    }
                    PAGE_TIMER -> MenuSubPage(stringResource(R.string.sleep_timer_title), null, { page = PAGE_ROWS }) {
                        IntrinsicFree { sleepTimerPage?.invoke { page = PAGE_ROWS; onDismiss() } }
                    }
                    PAGE_LYRICS -> MenuSubPage(stringResource(R.string.song_menu_lyrics_offset), null, { page = PAGE_ROWS }) {
                        Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) { lyricsOffsetPage?.invoke() }
                    }
                    else -> menuRows()
                }
            }
        }
    }
    if (held != null) {
        CompositionLocalProvider(LocalMenuRows provides true) {
            // A tap on the lifted tile plays it, as a tap on the tile itself would have.
            `in`.melo.ui.glass.MeloHeldMenu(held, onDismiss = onDismiss, onPreviewClick = onPlaySong) { body() }
        }
    } else if (asMenu) {
        CompositionLocalProvider(LocalMenuRows provides true) {
            `in`.melo.ui.glass.MeloMenuPopover(expanded = true, onDismiss = onDismiss) { body() }
        }
    } else {
        `in`.melo.presentation.components.MeloBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()) { body() }
        }
    }
}

/** For the playing track while it is on YouTube Music's copy: look for a better one now. */
@Composable
private fun UpgradeQualityButton(songId: String, onDismiss: () -> Unit) {
    val offerable by `in`.melo.playback.LosslessUpgrade.offerable.collectAsStateWithLifecycle()
    val searching by `in`.melo.playback.LosslessUpgrade.searching.collectAsStateWithLifecycle()
    if (offerable != songId) return
    val looking = searching == songId
    MeloButton(
        text = stringResource(if (looking) R.string.upgrade_searching else R.string.upgrade_quality),
        onClick = { `in`.melo.playback.LosslessUpgrade.askByHand(songId); onDismiss() },
        modifier = Modifier.fillMaxWidth(),
        icon = MeloIcons.Quality,
        enabled = !looking,
        style = MeloButtonStyle.Tonal,
    )
}

@Composable
private fun OptionsSheetHeader(artwork: String?, title: String, subtitle: String, artShape: Shape = MeloLayout.ArtworkShape) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space4),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SmartImage(
            model = artwork,
            contentDescription = stringResource(R.string.common_album_art),
            shape = artShape,
            modifier = Modifier.size(72.dp).artworkOutline(artShape),
            contentScale = ContentScale.Crop
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = GoogleSansRounded,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) Text(
                text = subtitle,
                modifier = Modifier.padding(top = MeloLayout.Space1),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RadioAndPinRow(item: Music, playerViewModel: PlayerViewModel, onStartRadio: (() -> Unit)?) {
    val pins by playerViewModel.model.pins.collectAsStateWithLifecycle()
    val isPinned = pins.any { it.id == item.id }
    val downloads by playerViewModel.downloadCollections.collectAsStateWithLifecycle()
    val preparations by playerViewModel.downloadPreparations.collectAsStateWithLifecycle()
    val isLocal = `in`.melo.data.isLocalTrackId(item.id)
    if (!isLocal) {
        val entry = downloads[item.id]
        MeloButton(
            text = when {
                item.id in preparations -> stringResource(R.string.download_cancel)
                entry == null -> stringResource(R.string.download_action)
                entry.failed -> stringResource(R.string.download_cancel)
                entry.isComplete -> stringResource(R.string.download_remove)
                else -> stringResource(R.string.download_progress, entry.percent.toInt().coerceAtLeast(0))
            },
            onClick = { playerViewModel.toggleDownloadItem(item) },
            modifier = Modifier.fillMaxWidth(),
            icon = if (entry?.isComplete == true) MeloIcons.DownloadDone else MeloIcons.Download,
            style = MeloButtonStyle.Tonal,
        )
    }
    var addingToPlaylist by remember { mutableStateOf(false) }
    if (addingToPlaylist) AddToLocalPlaylistSheet(item, playerViewModel) { addingToPlaylist = false }
    MeloButton(
        text = stringResource(R.string.playlist_add_to),
        onClick = { addingToPlaylist = true },
        modifier = Modifier.fillMaxWidth(),
        icon = MeloIcons.PlaylistAdd,
        style = MeloButtonStyle.Tonal,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)) {
        if (onStartRadio != null) MeloButton(
            text = stringResource(R.string.radio),
            onClick = onStartRadio,
            modifier = Modifier.weight(1f),
            icon = MeloIcons.Radio,
            size = MeloButtonSize.Medium,
            style = MeloButtonStyle.Tonal,
        )
        MeloButton(
            text = if (isPinned) stringResource(R.string.pin_remove) else stringResource(R.string.pin_add),
            onClick = { playerViewModel.togglePin(item) },
            modifier = Modifier.weight(if (onStartRadio != null) 1.4f else 1f),
            icon = if (isPinned) MeloIcons.PushPinFill else MeloIcons.PushPin,
            size = MeloButtonSize.Medium,
            style = MeloButtonStyle.Tonal,
        )
    }
}

/** The same menu as a track, for an album, artist or playlist of the library. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EntityOptionsSheet(
    item: Music,
    playerViewModel: PlayerViewModel,
    onOpen: () -> Unit,
    onStartRadio: () -> Unit,
    onRemoveFromDial: (() -> Unit)? = null,
    /** The tile that was held, when the menu lifts it off the page and hangs under it. */
    held: `in`.melo.sharedui.components.HeldItem? = null,
    onDismiss: () -> Unit,
) {
    if (held != null) {
        CompositionLocalProvider(LocalMenuRows provides true) {
            `in`.melo.ui.glass.MeloHeldMenu(held, onDismiss = onDismiss, onPreviewClick = onOpen) {
                EntityMenuRows(item, playerViewModel, onOpen, onStartRadio, onRemoveFromDial, onDismiss)
            }
        }
        return
    }
    val context = LocalContext.current
    val saved by playerViewModel.model.favorites.collectAsStateWithLifecycle()
    val isLiked = item.id == playerViewModel.likedSongs.id
    val canSave = item.kind == MusicKind.Album || item.kind == MusicKind.Artist
    `in`.melo.presentation.components.MeloBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(MeloLayout.Space3)
        ) {
            OptionsSheetHeader(
                artwork = item.imageUrl,
                title = item.title,
                subtitle = item.subtitle.ifBlank { item.kind.label },
                artShape = if (item.kind == MusicKind.Artist) CircleShape else MeloLayout.ArtworkShape,
            )
            Row1Actions(
                isFavorite = item.id in saved,
                onPlaySong = { playerViewModel.playItem(item); onDismiss() },
                onToggleFavorite = if (canSave) ({ playerViewModel.model.toggleFavorite(item) }) else null,
                onShareClick = if (item.spotifyShareUrl() != null) ({ context.shareMusic(item) }) else null,
                playButtonShape = MeloLayout.PillShape,
                evenCornerRadiusElems = 26.dp
            )
            Row2Actions(
                onAddToQueue = { playerViewModel.addItemToQueue(item); onDismiss() },
                onAddNextToQueue = { playerViewModel.addItemNext(item); onDismiss() },
            )
            MeloButton(
                text = stringResource(R.string.common_shuffle),
                onClick = { playerViewModel.shuffleItem(item); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
                icon = MeloIcons.Shuffle,
                style = MeloButtonStyle.Tonal,
            )
            RadioAndPinRow(item, playerViewModel, if (isLiked || item.id.startsWith("local:")) null else onStartRadio)
            MeloButton(
                text = when (item.kind) {
                    MusicKind.Artist -> stringResource(R.string.open_artist)
                    MusicKind.Album -> stringResource(R.string.open_album)
                    else -> stringResource(R.string.open_playlist)
                },
                onClick = { onDismiss(); onOpen() },
                modifier = Modifier.fillMaxWidth(),
                icon = when (item.kind) {
                    MusicKind.Artist -> MeloIcons.Person
                    MusicKind.Album -> MeloIcons.Album
                    else -> MeloIcons.QueueMusic
                },
                style = MeloButtonStyle.Tonal,
            )
            if (item.kind == MusicKind.Playlist) {
                val library by playerViewModel.model.library.collectAsStateWithLifecycle()
                val discovery by playerViewModel.model.discovery.collectAsStateWithLifecycle()
                val export = rememberPlaylistCsvExport(playerViewModel.model)
                var deleting by remember { mutableStateOf(false) }
                val youTubePlaylists by playerViewModel.model.youTubePlaylists.collectAsStateWithLifecycle()
                val inLibrary = item.isLocalPlaylist || (discovery.spotifyEnabled && item.id.startsWith("spotify:playlist:") &&
                    library.content?.playlists?.any { it.id == item.id } == true) || youTubePlaylists.any { it.id == item.id }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)) {
                    MeloButton(
                        text = stringResource(R.string.playlist_export_csv_short),
                        onClick = { export(item) },
                        modifier = Modifier.weight(1f),
                        icon = MeloIcons.TableChart,
                        size = MeloButtonSize.Medium,
                        style = MeloButtonStyle.Tonal,
                    )
                    if (inLibrary) MeloButton(
                        text = stringResource(R.string.action_delete),
                        onClick = { deleting = true },
                        modifier = Modifier.weight(1f),
                        icon = MeloIcons.Delete,
                        size = MeloButtonSize.Medium,
                        style = MeloButtonStyle.Tonal,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                if (deleting) DeletePlaylistDialog(playerViewModel.model, item, onDismiss = { deleting = false; onDismiss() })
            }
            onRemoveFromDial?.let { remove ->
                MeloButton(
                    text = stringResource(R.string.home_dial_remove),
                    onClick = { remove(); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                    size = MeloButtonSize.Medium,
                    style = MeloButtonStyle.Text,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SongInfoSegmentedListItem(
    headline: String,
    supporting: String,
    icon: ImageVector,
    iconDescription: String,
    shape: Shape,
    onClick: (() -> Unit)? = null,
) {
    val modifier = Modifier
        .fillMaxWidth()
        .let { baseModifier ->
            if (onClick != null) {
                baseModifier.clickable(onClick = onClick)
            } else {
                baseModifier
            }
        }

    Surface(
        modifier = modifier,
        shape = shape,
        color = Color.Transparent,
    ) {
        MeloListItem(
            headlineContent = { Text(headline) },
            supportingContent = { Text(supporting) },
            leadingContent = {
                Icon(
                    imageVector = icon,
                    contentDescription = iconDescription,
                )
            }
        )
    }
}

@Composable
private fun Row1Actions(
    isFavorite: Boolean,
    onPlaySong: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onShareClick: (() -> Unit)?,
    playButtonShape: Shape,
    evenCornerRadiusElems: androidx.compose.ui.unit.Dp
) {
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var clickPending by remember { mutableStateOf(false) }

    val playInteractionSource = remember { MutableInteractionSource() }
    val isPlayPressed by playInteractionSource.collectIsPressedAsState()
    var playVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isPlayPressed) {
        if (isPlayPressed) {
            playVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            playVisualPressed = false
        }
    }

    val favoriteInteractionSource = remember { MutableInteractionSource() }
    val isFavoritePressed by favoriteInteractionSource.collectIsPressedAsState()
    var favoriteVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isFavoritePressed) {
        if (isFavoritePressed) {
            favoriteVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            favoriteVisualPressed = false
        }
    }

    val shareInteractionSource = remember { MutableInteractionSource() }
    val isSharePressed by shareInteractionSource.collectIsPressedAsState()
    var shareVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isSharePressed) {
        if (isSharePressed) {
            shareVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            shareVisualPressed = false
        }
    }

    val pressSpec = spring<Float>(
        dampingRatio = 0.8f,
        stiffness = 300f
    )

    val pressFractionPlay by animateFloatAsState(
        targetValue = if (playVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "PlayPressFraction"
    )
    val pressFractionFavorite by animateFloatAsState(
        targetValue = if (favoriteVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "FavoritePressFraction"
    )
    val pressFractionShare by animateFloatAsState(
        targetValue = if (shareVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "SharePressFraction"
    )

    val weightPlay = (0.5f + 0.08f * pressFractionPlay - 0.05f * pressFractionFavorite - 0.05f * pressFractionShare).coerceAtLeast(0.1f)
    val weightFavorite = (0.25f + 0.08f * pressFractionFavorite - 0.04f * pressFractionPlay - 0.03f * pressFractionShare).coerceAtLeast(0.05f)
    val weightShare = (0.25f + 0.08f * pressFractionShare - 0.04f * pressFractionPlay - 0.03f * pressFractionFavorite).coerceAtLeast(0.05f)

    // Local favorite button animations
    val favoriteButtonCornerRadius by animateDpAsState(
        targetValue = if (isFavorite) evenCornerRadiusElems else 60.dp,
        animationSpec = tween(durationMillis = 300), label = "FavoriteCornerAnimation"
    )
    val favoriteButtonContainerColor by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.controlFill,
        animationSpec = tween(durationMillis = 300), label = "FavoriteContainerColorAnimation"
    )
    val favoriteButtonContentColor by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(durationMillis = 300), label = "FavoriteContentColorAnimation"
    )

    val favoriteButtonShape = remember(favoriteButtonCornerRadius) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTR = favoriteButtonCornerRadius, smoothnessAsPercentBR = 60, cornerRadiusBR = favoriteButtonCornerRadius,
            smoothnessAsPercentTL = 60, cornerRadiusTL = favoriteButtonCornerRadius, smoothnessAsPercentBL = 60,
            cornerRadiusBL = favoriteButtonCornerRadius, smoothnessAsPercentTR = 60
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)
    ) {
        MeloFilledButton(
            modifier = Modifier
                .weight(weightPlay)
                .heightIn(min = 80.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(horizontal = MeloLayout.Space3),
            shape = playButtonShape,
            interactionSource = playInteractionSource,
            onClick = {
                if (clickPending) return@MeloFilledButton
                clickPending = true
                playVisualPressed = true
                coroutineScope.launch {
                    kotlinx.coroutines.delay(180)
                    playVisualPressed = false
                    clickPending = false
                    onPlaySong()
                }
            }
        ) {
            Icon(
                MeloIcons.PlayArrow,
                contentDescription = stringResource(R.string.song_info_cd_play),
            )
            Spacer(Modifier.width(MeloLayout.Space2))
            TightWrapText(
                text = stringResource(R.string.song_info_action_play),
                modifier = Modifier.padding(end = 4.dp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                lineHeight = 22.sp,
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (onToggleFavorite != null) MeloFilledIconButton(
            modifier = Modifier
                .weight(weightFavorite)
                .fillMaxHeight(),
            onClick = {
                if (clickPending) return@MeloFilledIconButton
                clickPending = true
                favoriteVisualPressed = true
                coroutineScope.launch {
                    kotlinx.coroutines.delay(180)
                    favoriteVisualPressed = false
                    clickPending = false
                    onToggleFavorite()
                }
            },
            shape = favoriteButtonShape,
            interactionSource = favoriteInteractionSource,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = favoriteButtonContainerColor,
                contentColor = favoriteButtonContentColor
            )
        ) {
            Icon(
                modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                imageVector = if (isFavorite) MeloIcons.Favorite else MeloIcons.FavoriteBorder,
                contentDescription = stringResource(
                    if (isFavorite) R.string.song_info_cd_remove_from_favorites else R.string.song_info_cd_add_to_favorites
                )
            )
        }

        if (onShareClick != null) MeloTonalIconButton(
            modifier = Modifier
                .weight(weightShare)
                .fillMaxHeight(),
            onClick = {
                if (clickPending) return@MeloTonalIconButton
                clickPending = true
                shareVisualPressed = true
                coroutineScope.launch {
                    kotlinx.coroutines.delay(180)
                    shareVisualPressed = false
                    clickPending = false
                    onShareClick()
                }
            },
            shape = CircleShape,
            colors = meloTonalIconColors(),
            interactionSource = shareInteractionSource
        ) {
            Icon(
                modifier = Modifier.size(FloatingActionButtonDefaults.LargeIconSize),
                imageVector = MeloIcons.Share,
                contentDescription = stringResource(R.string.song_info_cd_share_song_file)
            )
        }
    }
}

@Composable
private fun Row2Actions(
    onAddToQueue: () -> Unit,
    onAddNextToQueue: () -> Unit
) {
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var clickPending by remember { mutableStateOf(false) }

    val queueInteractionSource = remember { MutableInteractionSource() }
    val isQueuePressed by queueInteractionSource.collectIsPressedAsState()
    var queueVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isQueuePressed) {
        if (isQueuePressed) {
            queueVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            queueVisualPressed = false
        }
    }

    val nextInteractionSource = remember { MutableInteractionSource() }
    val isNextPressed by nextInteractionSource.collectIsPressedAsState()
    var nextVisualPressed by remember { mutableStateOf(false) }
    LaunchedEffect(isNextPressed) {
        if (isNextPressed) {
            nextVisualPressed = true
        } else {
            kotlinx.coroutines.delay(180)
            nextVisualPressed = false
        }
    }

    val pressSpec = spring<Float>(
        dampingRatio = 0.8f,
        stiffness = 300f
    )

    val pressFractionQueue by animateFloatAsState(
        targetValue = if (queueVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "QueuePressFraction"
    )
    val pressFractionNext by animateFloatAsState(
        targetValue = if (nextVisualPressed) 1f else 0f,
        animationSpec = pressSpec,
        label = "NextPressFraction"
    )

    val weightQueue = (0.6f + 0.08f * pressFractionQueue - 0.08f * pressFractionNext).coerceAtLeast(0.1f)
    val weightNext = (0.4f + 0.08f * pressFractionNext - 0.08f * pressFractionQueue).coerceAtLeast(0.1f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)
    ) {
        MeloFilledButton(
            modifier = Modifier
                .weight(weightQueue)
                .heightIn(min = 66.dp),
            colors = meloTonalButtonColors(),
            contentPadding = PaddingValues(horizontal = MeloLayout.Space3),
            shape = CircleShape,
            interactionSource = queueInteractionSource,
            onClick = {
                if (clickPending) return@MeloFilledButton
                clickPending = true
                queueVisualPressed = true
                coroutineScope.launch {
                    kotlinx.coroutines.delay(180)
                    queueVisualPressed = false
                    clickPending = false
                    onAddToQueue()
                }
            }
        ) {
            Icon(
                MeloIcons.QueueMusic,
                contentDescription = stringResource(R.string.song_info_cd_add_to_queue),
            )
            Spacer(Modifier.width(MeloLayout.Space2))
            TightWrapText(
                text = stringResource(R.string.song_info_action_add_to_queue),
                modifier = Modifier.padding(end = 4.dp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                lineHeight = 20.sp
            )
        }

        MeloFilledButton(
            modifier = Modifier
                .weight(weightNext)
                .heightIn(min = 66.dp),
            colors = meloTonalButtonColors(),
            contentPadding = PaddingValues(horizontal = MeloLayout.Space3),
            shape = CircleShape,
            interactionSource = nextInteractionSource,
            onClick = {
                if (clickPending) return@MeloFilledButton
                clickPending = true
                nextVisualPressed = true
                coroutineScope.launch {
                    kotlinx.coroutines.delay(180)
                    nextVisualPressed = false
                    clickPending = false
                    onAddNextToQueue()
                }
            }
        ) {
            Icon(
                MeloIcons.QueueMusic,
                contentDescription = stringResource(R.string.song_info_cd_queue_next)
            )
            Spacer(Modifier.width(MeloLayout.Space2))
            TightWrapText(
                text = stringResource(R.string.song_info_action_queue_next),
                modifier = Modifier.padding(end = 4.dp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                lineHeight = 20.sp
            )
        }
    }
}

private const val PAGE_ROWS = 0
private const val PAGE_INFO = 1
private const val PAGE_FIXES = 2
private const val PAGE_LYRICS = 3
private const val PAGE_TIMER = 4

/** A page that takes the place of the rows: a back arrow and title over a hairline, Back returns to the rows. */
@Composable
private fun MenuSubPage(title: String, subtitle: String?, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val colors = `in`.melo.ui.glass.meloMenuColors()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MeloIcons.ArrowBack, contentDescription = stringResource(R.string.common_back), tint = colors.label, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                androidx.compose.material3.Text(title, color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let {
                    androidx.compose.material3.Text(it, color = colors.secondaryLabel, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
        Spacer(Modifier.height(4.dp))
        content()
        Spacer(Modifier.height(6.dp))
    }
}

/** What the track's upload says about it: album, release date, views, likes and comments, a spinner while they load. */
@Composable
private fun SongInfoPanel(song: Song) {
    val colors = `in`.melo.ui.glass.meloMenuColors()
    var retry by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val info by androidx.compose.runtime.produceState<`in`.melo.data.youtube.SongInfo?>(null, song.id, retry) {
        value = null
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { `in`.melo.data.youtube.SongInfoRepository.load(song) }
    }
    val unavailable = stringResource(R.string.song_info_unavailable)
    val loaded = info
    @Composable
    fun row(label: Int, value: String?, waiting: Boolean = loaded == null) = SongInfoRow(stringResource(label), value ?: unavailable.takeIf { !waiting }, colors)
    row(R.string.song_info_album_label, loaded?.album ?: song.album.takeIf(String::isNotBlank))
    row(R.string.song_info_release_date, loaded?.releaseDate ?: loaded?.releaseYear ?: song.year.takeIf { it > 0 }?.toString())
    row(R.string.song_info_views, loaded?.views)
    row(R.string.song_info_likes, loaded?.likes)
    row(R.string.song_info_comments, loaded?.comments)
    if (loaded?.failed == true) {
        androidx.compose.material3.Text(
            stringResource(R.string.song_info_error),
            color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        ActionRow(MeloIcons.Refresh, stringResource(R.string.song_info_retry)) { retry++ }
    }
}

/** Label on the left, value on the right; a small spinner stands in for the value while it loads. */
@Composable
private fun SongInfoRow(label: String, value: String?, colors: `in`.melo.ui.glass.MeloMenuColors) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text(label, color = colors.secondaryLabel, fontSize = 15.sp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (value == null) {
                CircularProgressIndicator(Modifier.size(14.dp), color = colors.secondaryLabel, strokeWidth = 1.75.dp)
            } else {
                androidx.compose.material3.Text(value, color = colors.label, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 2)
            }
        }
    }
}

/**
 * Hosts [content] without answering the popover's width-to-fit-content query: pages built on lazy or
 * sub-composed layouts cannot be measured that way, so they take the width the rows already set.
 */
@Composable
private fun IntrinsicFree(content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(
        content = content,
        measurePolicy = object : androidx.compose.ui.layout.MeasurePolicy {
            override fun androidx.compose.ui.layout.MeasureScope.measure(
                measurables: List<androidx.compose.ui.layout.Measurable>,
                constraints: androidx.compose.ui.unit.Constraints,
            ): androidx.compose.ui.layout.MeasureResult {
                val placeables = measurables.map { it.measure(constraints) }
                return layout(placeables.maxOfOrNull { it.width } ?: 0, placeables.sumOf { it.height }) {
                    var y = 0
                    placeables.forEach { it.placeRelative(0, y); y += it.height }
                }
            }
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicWidth(m: List<androidx.compose.ui.layout.IntrinsicMeasurable>, h: Int) = 0
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicWidth(m: List<androidx.compose.ui.layout.IntrinsicMeasurable>, h: Int) = 0
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.minIntrinsicHeight(m: List<androidx.compose.ui.layout.IntrinsicMeasurable>, w: Int) = 0
            override fun androidx.compose.ui.layout.IntrinsicMeasureScope.maxIntrinsicHeight(m: List<androidx.compose.ui.layout.IntrinsicMeasurable>, w: Int) = 0
        },
    )
}

/** An album, artist or playlist's actions as menu rows, under the tile they were held from. */
@Composable
private fun ColumnScope.EntityMenuRows(
    item: Music,
    playerViewModel: PlayerViewModel,
    onOpen: () -> Unit,
    onStartRadio: () -> Unit,
    onRemoveFromDial: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val saved by playerViewModel.model.favorites.collectAsStateWithLifecycle()
    val isSaved = item.id in saved
    val canSave = item.kind == MusicKind.Album || item.kind == MusicKind.Artist
    val canShare = item.spotifyShareUrl() != null
    val isLocal = `in`.melo.data.isLocalTrackId(item.id)
    val hasRadio = !(item.id == playerViewModel.likedSongs.id || item.id.startsWith("local:"))
    val open: @Composable () -> Unit = {
        ActionRow(
            icon = MeloIcons.KeyboardArrowRight,
            label = when (item.kind) {
                MusicKind.Artist -> stringResource(R.string.open_artist)
                MusicKind.Album -> stringResource(R.string.open_album)
                else -> stringResource(R.string.open_playlist)
            },
        ) { onDismiss(); onOpen() }
    }
    ActionRow(MeloIcons.PlayArrow, stringResource(R.string.song_info_action_play)) { playerViewModel.playItem(item); onDismiss() }
    ActionRow(MeloIcons.Shuffle, stringResource(R.string.common_shuffle)) { playerViewModel.shuffleItem(item); onDismiss() }
    if (hasRadio) ActionRow(MeloIcons.Radio, stringResource(R.string.menu_start_radio), onClick = onStartRadio)
    ActionRow(MeloIcons.PlaylistPlay, stringResource(R.string.swipe_action_next)) { playerViewModel.addItemNext(item); onDismiss() }
    ActionRow(MeloIcons.QueueMusic, stringResource(R.string.song_info_cd_add_to_queue)) { playerViewModel.addItemToQueue(item); onDismiss() }
    if (!isLocal) {
        val downloads by playerViewModel.downloadCollections.collectAsStateWithLifecycle()
        val preparations by playerViewModel.downloadPreparations.collectAsStateWithLifecycle()
        val entry = downloads[item.id]
        ActionRow(
            icon = if (entry?.isComplete == true) MeloIcons.DownloadDone else MeloIcons.Download,
            label = when {
                item.id in preparations -> stringResource(R.string.download_cancel)
                entry == null -> stringResource(R.string.download_action)
                entry.failed -> stringResource(R.string.download_cancel)
                entry.isComplete -> stringResource(R.string.download_remove)
                else -> stringResource(R.string.download_progress, entry.percent.toInt().coerceAtLeast(0))
            },
        ) { playerViewModel.toggleDownloadItem(item) }
    }
    open()
    if (canShare) ActionRow(MeloIcons.Share, stringResource(R.string.detail_share)) { context.shareMusic(item) }
    val pins by playerViewModel.model.pins.collectAsStateWithLifecycle()
    val isPinned = pins.any { it.id == item.id }
    ActionRow(
        icon = if (isPinned) MeloIcons.PushPinFill else MeloIcons.PushPin,
        label = stringResource(if (isPinned) R.string.menu_remove_speed_dial else R.string.menu_add_speed_dial),
    ) { playerViewModel.togglePin(item) }
    onRemoveFromDial?.let { remove -> ActionRow(MeloIcons.Delete, stringResource(R.string.home_dial_remove)) { remove(); onDismiss() } }
    ActionGroupSeparator()
    if (canSave) {
        ActionRow(
            icon = if (isSaved) MeloIcons.Favorite else MeloIcons.FavoriteBorder,
            label = stringResource(if (isSaved) R.string.song_menu_tile_unlike else R.string.song_menu_tile_like),
            tint = if (isSaved) MaterialTheme.colorScheme.primary else null,
        ) { playerViewModel.model.toggleFavorite(item) }
    }
    var addingToPlaylist by remember { mutableStateOf(false) }
    if (addingToPlaylist) AddToLocalPlaylistSheet(item, playerViewModel) { addingToPlaylist = false }
    ActionRow(MeloIcons.PlaylistAdd, stringResource(R.string.menu_add_to_playlist)) { addingToPlaylist = true }
    if (item.kind == MusicKind.Playlist) {
        val library by playerViewModel.model.library.collectAsStateWithLifecycle()
        val discovery by playerViewModel.model.discovery.collectAsStateWithLifecycle()
        val export = rememberPlaylistCsvExport(playerViewModel.model)
        var deleting by remember { mutableStateOf(false) }
        val youTubePlaylists by playerViewModel.model.youTubePlaylists.collectAsStateWithLifecycle()
        val inLibrary = item.isLocalPlaylist || (discovery.spotifyEnabled && item.id.startsWith("spotify:playlist:") &&
            library.content?.playlists?.any { it.id == item.id } == true) || youTubePlaylists.any { it.id == item.id }
        ActionRow(MeloIcons.TableChart, stringResource(R.string.playlist_export_csv_short)) { export(item) }
        if (inLibrary) ActionRow(MeloIcons.Delete, stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.error) { deleting = true }
        if (deleting) DeletePlaylistDialog(playerViewModel.model, item, onDismiss = { deleting = false; onDismiss() })
    }
}
