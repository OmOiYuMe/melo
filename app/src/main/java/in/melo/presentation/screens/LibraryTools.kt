/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.melo.R
import `in`.melo.data.LibrarySource
import `in`.melo.data.LocalRescanResult
import `in`.melo.presentation.components.MeloCheckmark
import `in`.melo.presentation.components.MeloMenu
import `in`.melo.presentation.components.MeloMenuDivider
import `in`.melo.presentation.components.MeloMenuItem
import `in`.melo.presentation.components.MeloSpinner
import `in`.melo.presentation.components.MeloTopActionsCapsule
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.ui.theme.controlFill
import `in`.melo.ui.theme.selectedFill
import kotlinx.coroutines.delay

@Composable
internal fun LibrarySource.label(): String = stringResource(
    when (this) {
        LibrarySource.Spotify -> R.string.library_source_spotify
        LibrarySource.YouTubeMusic -> R.string.library_source_youtube
        LibrarySource.Local -> R.string.library_source_local
        LibrarySource.MultiService -> R.string.library_source_multi
    },
)

/**
 * The sources part of the sort and filter sheet: one row per source the section holds, with its
 * count, ticked when shown. Several can be ticked; none ticked shows every source.
 */
@Composable
internal fun SourceFilterRows(
    counts: Map<LibrarySource, Int>,
    selected: Set<LibrarySource>,
    onChange: (Set<LibrarySource>) -> Unit,
) {
    Column(Modifier.clip(RoundedCornerShape(20.dp)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterRow(stringResource(R.string.library_filter_all), null, selected.isEmpty()) { onChange(emptySet()) }
        LibrarySource.entries.filter { (counts[it] ?: 0) > 0 || it in selected }.forEach { source ->
            FilterRow(source.label(), counts[source] ?: 0, source in selected) {
                onChange(if (source in selected) selected - source else selected + source)
            }
        }
    }
}

@Composable
private fun FilterRow(label: String, count: Int?, checked: Boolean, onToggle: () -> Unit) {
    Surface(
        color = if (checked) MaterialTheme.colorScheme.selectedFill else MaterialTheme.colorScheme.controlFill,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() }),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = MeloLayout.Space4, top = MeloLayout.Space4, bottom = MeloLayout.Space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                color = if (checked) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
            if (count != null) Text(
                count.toString(), Modifier.padding(end = MeloLayout.Space3),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MeloCheckmark(selected = checked, onClick = null)
        }
    }
}

/** A flat capsule under the section's actions while a source filter is on: what shows, and a way back to all. */
@Composable
internal fun ActiveFilterCapsule(
    sources: Set<LibrarySource>,
    onOpen: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = sources.isNotEmpty(),
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        val names = LibrarySource.entries.filter { it in sources }.map { it.label() }.joinToString(", ")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            MeloTopActionsCapsule {
                Row(
                    Modifier.clip(CircleShape).clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp).heightIn(min = 36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(MeloIcons.Tune, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.library_filter_active, names),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 240.dp),
                    )
                }
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MeloIcons.Close, stringResource(R.string.library_filter_clear), Modifier.size(16.dp))
                }
            }
        }
    }
}

/** What the "more" button of a section offers. Null actions are left out. */
internal class LibraryMoreActions(
    val onSelect: (() -> Unit)?,
    val onNewFolderPlaylist: (() -> Unit)?,
    val onImport: (() -> Unit)?,
    val onRefreshSpotify: (() -> Unit)?,
    val onRefreshYouTube: (() -> Unit)?,
    val onRescan: (() -> Unit)?,
    val onRefreshAll: () -> Unit,
    val onSettings: () -> Unit,
)

@Composable
internal fun LibraryMoreMenu(expanded: Boolean, actions: LibraryMoreActions, onDismiss: () -> Unit) {
    MeloMenu(expanded = expanded, onDismiss = onDismiss) {
        fun run(action: () -> Unit): () -> Unit = { onDismiss(); action() }
        @Composable
        fun item(label: Int, icon: ImageVector, action: (() -> Unit)?) {
            if (action != null) MeloMenuItem(stringResource(label), { Icon(icon, null) }, onClick = run(action))
        }
        item(R.string.library_select, MeloIcons.DoneAll, actions.onSelect)
        item(R.string.library_new_folder_playlist, MeloIcons.Folder, actions.onNewFolderPlaylist)
        item(R.string.playlist_import, MeloIcons.Link, actions.onImport)
        if (actions.onSelect != null || actions.onNewFolderPlaylist != null || actions.onImport != null) MeloMenuDivider()
        item(R.string.library_refresh_spotify, MeloIcons.Refresh, actions.onRefreshSpotify)
        item(R.string.library_refresh_youtube, MeloIcons.Refresh, actions.onRefreshYouTube)
        item(R.string.library_rescan, MeloIcons.Folder, actions.onRescan)
        item(R.string.library_refresh_all, MeloIcons.Refresh, actions.onRefreshAll)
        MeloMenuDivider()
        item(R.string.library_settings_entry, MeloIcons.Settings, actions.onSettings)
    }
}

/**
 * A line under the actions while a source refreshes, then what the rescan found, for a few seconds.
 * [refreshing] names the sources at work.
 */
@Composable
internal fun LibraryStatusLine(
    refreshing: List<String>,
    scanning: Boolean,
    result: LocalRescanResult?,
    onResultShown: () -> Unit,
) {
    LaunchedEffect(result) { if (result != null) { delay(5_000); onResultShown() } }
    val busy = scanning || refreshing.isNotEmpty()
    val visible = busy || result != null
    AnimatedVisibility(visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) MeloSpinner(Modifier.size(16.dp))
            else Icon(MeloIcons.CheckCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            val text = when {
                scanning -> stringResource(R.string.library_status_scanning)
                refreshing.isNotEmpty() -> stringResource(R.string.library_status_refreshing, refreshing.joinToString(", "))
                result != null -> buildList {
                    val report = result.report
                    add(
                        if (report.added == 0 && report.removed == 0) stringResource(R.string.library_status_done)
                        else stringResource(R.string.library_scan_changes, report.added, report.removed),
                    )
                    if (report.unavailableInPlaylists > 0) add(
                        pluralStringResource(R.plurals.library_scan_unavailable, report.unavailableInPlaylists, report.unavailableInPlaylists),
                    )
                }.joinToString(" · ")
                else -> ""
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The bar that takes the actions' place while songs are being picked. */
@Composable
internal fun SelectionHeader(count: Int, total: Int, onSelectAll: () -> Unit, onClearAll: () -> Unit, onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(R.plurals.library_selected_count, count, count),
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
        MeloTopActionsCapsule {
            CapsuleText(
                stringResource(if (count < total) R.string.library_select_all else R.string.library_select_none),
                if (count < total) onSelectAll else onClearAll,
            )
            CapsuleText(stringResource(R.string.library_select_done), onDone, emphasised = true)
        }
    }
}

@Composable
private fun CapsuleText(text: String, onClick: () -> Unit, emphasised: Boolean = false) {
    Box(
        Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = if (emphasised) FontWeight.SemiBold else FontWeight.Medium,
            color = if (emphasised) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

/** One action of the selection capsule. */
internal class BulkAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val onClick: () -> Unit)

/** The floating capsule of what can be done with the picked songs, above the mini player. */
@Composable
internal fun SelectionActionCapsule(visible: Boolean, enabled: Boolean, actions: List<BulkAction>, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier,
    ) {
        // Solid under the glass: it floats over song rows, whose text must not show through.
        MeloTopActionsCapsule(
            Modifier.padding(horizontal = 12.dp)
                .background(`in`.melo.presentation.components.sheetColor(), CircleShape),
        ) {
            actions.forEach { action ->
                val tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    action.destructive -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Column(
                    Modifier.clip(RoundedCornerShape(22.dp)).clickable(enabled = enabled, role = Role.Button, onClick = action.onClick)
                        .padding(horizontal = 10.dp, vertical = 8.dp).widthIn(min = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(action.icon, null, Modifier.size(22.dp), tint = tint)
                    Spacer(Modifier.height(2.dp))
                    Text(action.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                }
            }
        }
    }
}
