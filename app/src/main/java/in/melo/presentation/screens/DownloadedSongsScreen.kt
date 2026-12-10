/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import `in`.melo.MeloModel
import `in`.melo.R
import `in`.melo.data.audioQualityLabel
import `in`.melo.data.model.Song
import `in`.melo.data.model.SortOption
import `in`.melo.data.model.toSong
import `in`.melo.playback.DownloadCenter
import `in`.melo.presentation.components.LibrarySortBottomSheet
import `in`.melo.presentation.components.MeloIconButton
import `in`.melo.presentation.components.MeloTopBar
import `in`.melo.presentation.components.SongOptionsHost
import `in`.melo.presentation.components.subcomps.EnhancedSongListItem
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.ui.theme.GoogleSansRounded
import `in`.melo.ui.theme.MeloLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A finished download with what the list shows of its file. */
private class DownloadedRow(
    val song: Song,
    val sizeBytes: Long,
    val downloadedAtMs: Long,
    val bitrateBps: Int,
    val detail: String,
)

/** The songs kept on this device, with each file's size and quality, in the order the user picks. */
@OptIn(UnstableApi::class)
@Composable
internal fun DownloadedSongsScreen(model: MeloModel, navController: NavHostController) {
    val ui = model.ui
    val context = androidx.compose.ui.platform.LocalContext.current
    val downloads by ui.downloads.collectAsStateWithLifecycle()
    val stable by ui.stablePlayerState.collectAsStateWithLifecycle()
    val finished = remember(downloads) {
        downloads.values.filter { it.isComplete && it.track.kind == `in`.melo.data.MusicKind.Track }
    }
    var rows by remember { mutableStateOf<List<DownloadedRow>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf<SortOption>(SortOption.DownloadedNewest) }
    var sortSheet by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Song?>(null) }
    val finishedKey = finished.map { it.track.id to it.bytes }
    LaunchedEffect(finishedKey) {
        rows = withContext(Dispatchers.IO) {
            finished.map { entry ->
                val info = DownloadCenter.fileInfo(context, entry.track, entry.bytes)
                DownloadedRow(
                    song = entry.track.toSong(),
                    sizeBytes = entry.bytes,
                    downloadedAtMs = entry.completedAtMs,
                    bitrateBps = info.bitrateBps ?: 0,
                    detail = listOf(
                        formatSizeMb(entry.bytes),
                        audioQualityLabel(info.mimeType, null, info.bitrateBps),
                    ).filter(String::isNotEmpty).joinToString(" · "),
                )
            }
        }
        loaded = true
    }
    val sorted = remember(rows, sort) {
        when (sort) {
            SortOption.DownloadedNewest -> rows.sortedByDescending { it.downloadedAtMs }
            SortOption.DownloadedOldest -> rows.sortedBy { it.downloadedAtMs }
            SortOption.SongTitleAZ -> rows.sortedBy { it.song.title.lowercase() }
            SortOption.SongTitleZA -> rows.sortedByDescending { it.song.title.lowercase() }
            SortOption.DownloadedLargest -> rows.sortedByDescending { it.sizeBytes }
            SortOption.DownloadedSmallest -> rows.sortedBy { it.sizeBytes }
            SortOption.DownloadedBestQuality -> rows.sortedByDescending { it.bitrateBps }
            else -> rows.sortedBy { it.bitrateBps }
        }
    }
    // A list follows its first visible row by key, so a re-sort would carry the view to wherever that
    // row landed. A fresh state per order starts at the top in the same frame, with no jump to undo.
    val listState = remember(sort) { androidx.compose.foundation.lazy.LazyListState() }
    val songs = remember(sorted) { sorted.map { it.song } }
    val title = stringResource(R.string.downloaded_songs_title)
    `in`.melo.presentation.components.MeloPageScaffold(
        topBar = {
            MeloTopBar(
                title = { Text(title, fontFamily = GoogleSansRounded, modifier = Modifier.padding(start = 8.dp)) },
                navigationIcon = {
                    MeloIconButton(
                        icon = MeloIcons.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        onClick = { navController.popBackStack() },
                        modifier = Modifier.padding(start = MeloLayout.Space2),
                    )
                },
                actions = {
                    MeloIconButton(
                        icon = MeloIcons.Sort,
                        contentDescription = stringResource(R.string.downloaded_songs_sort),
                        onClick = { sortSheet = true },
                        enabled = rows.size > 1,
                        modifier = Modifier.padding(end = MeloLayout.Space2),
                    )
                },
            )
        },
    ) { inner ->
        when {
            !loaded && finished.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            finished.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.downloads_empty),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = inner.calculateTopPadding() + 8.dp,
                    bottom = 48.dp + inner.calculateBottomPadding() + `in`.melo.presentation.components.MiniPlayerHeight,
                ),
                verticalArrangement = Arrangement.spacedBy(`in`.melo.presentation.components.listSpacing()),
            ) {
                items(sorted, key = { it.song.id }) { row ->
                    val current = stable.currentSong?.id == row.song.id
                    EnhancedSongListItem(
                        song = row.song,
                        isPlaying = current && stable.isPlaying,
                        isCurrentSong = current,
                        supportingText = listOf(row.detail, row.song.displayArtist).filter(String::isNotEmpty).joinToString(" · "),
                        onMoreOptionsClick = { selected = it },
                        onClick = { ui.playSongs(songs, row.song, title) },
                    )
                }
            }
        }
    }
    if (sortSheet) LibrarySortBottomSheet(
        title = stringResource(R.string.downloaded_songs_sort),
        options = SortOption.DOWNLOADED,
        selectedOption = sort,
        onDismiss = { sortSheet = false },
        onOptionSelected = { sort = it; sortSheet = false },
        onDirectionToggle = { sort = it },
    )
    SongOptionsHost(ui, navController, selected, songs, title) { selected = null }
}

private fun formatSizeMb(bytes: Long): String =
    String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
