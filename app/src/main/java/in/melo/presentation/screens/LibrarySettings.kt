/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import `in`.melo.MeloModel
import `in`.melo.R
import `in`.melo.data.ExclusionChange
import `in`.melo.data.MediaStoreFolder
import `in`.melo.data.addExclusion
import `in`.melo.data.key
import `in`.melo.data.mediaStoreFolder
import `in`.melo.presentation.components.MeloButton
import `in`.melo.presentation.components.MeloButtonSize
import `in`.melo.presentation.components.MeloButtonStyle
import `in`.melo.presentation.components.MeloSpinner
import `in`.melo.presentation.icons.MeloIcons

/** "Music/Rock" on the phone, "Music/Rock · 1234-ABCD" on a card; the volume's root reads as the volume. */
private fun MediaStoreFolder.label(): String {
    val path = relativePath.trimEnd('/').ifEmpty { "/" }
    return if (volume.equals("external_primary", ignoreCase = true)) path else "$path · ${volume.uppercase()}"
}

/** Library settings: folders the Library leaves out, songs hidden from it, and a full rescan. */
@Composable
internal fun LibrarySettings(model: MeloModel, navController: NavHostController) {
    val context = LocalContext.current
    val prefs by model.libraryPrefs.prefs.collectAsStateWithLifecycle()
    val scan by model.localSync.lastScan.collectAsStateWithLifecycle()
    val scanning by model.localSync.scanning.collectAsStateWithLifecycle()
    val unsupported = stringResource(R.string.library_excluded_unsupported)
    val merged = stringResource(R.string.library_excluded_merged)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val folder = mediaStoreFolder(uri)
        if (folder == null) { model.ui.sendToast(unsupported); return@rememberLauncherForActivityResult }
        when (val change = addExclusion(model.libraryPrefs.prefs.value.excludedFolders, folder)) {
            is ExclusionChange.AlreadyCovered ->
                model.ui.sendToast(context.getString(R.string.library_excluded_covered, change.by.label()))
            is ExclusionChange.Added -> {
                // Saving starts a rescan, which leaves the folder's music out.
                model.libraryPrefs.setExcluded(change.folders)
                if (change.absorbed.isNotEmpty()) model.ui.sendToast(merged)
            }
        }
    }

    SettingsScaffold(stringResource(R.string.settings_library_title), navController) {
        SettingsSection(
            title = stringResource(R.string.library_excluded_title),
            footer = stringResource(R.string.library_excluded_footer),
        ) {
            prefs.excludedFolders.forEach { folder ->
                // Unplugged storage is not the same as a folder that is simply empty now.
                val status = when {
                    !model.localLibrary.volumeMounted(folder.volume) -> stringResource(R.string.library_excluded_unavailable)
                    else -> scan?.excludedCounts?.get(folder.key())?.takeIf { it > 0 }
                        ?.let { pluralStringResource(R.plurals.library_excluded_count, it, it) }
                        ?: stringResource(R.string.library_excluded_empty)
                }
                ActionSettingsItem(
                    title = folder.label(),
                    subtitle = status,
                    icon = { Icon(MeloIcons.Folder, null, tint = MaterialTheme.colorScheme.secondary) },
                    primaryActionLabel = stringResource(R.string.library_excluded_include),
                    onPrimaryAction = { model.libraryPrefs.setExcluded(prefs.excludedFolders - folder) },
                )
            }
            SettingsItem(
                title = stringResource(R.string.library_excluded_add),
                subtitle = if (prefs.excludedFolders.isEmpty()) stringResource(R.string.library_excluded_none) else "",
                leadingIcon = { Icon(MeloIcons.Add, null, tint = MaterialTheme.colorScheme.primary) },
                onClick = { picker.launch(null) },
            )
        }

        SettingsSection(
            title = stringResource(R.string.library_hidden_title),
            footer = stringResource(R.string.library_hidden_footer),
        ) {
            if (prefs.hiddenTracks.isEmpty()) {
                SettingsItem(
                    title = stringResource(R.string.library_hidden_none),
                    subtitle = "",
                    leadingIcon = { Icon(MeloIcons.Visibility, null, tint = MaterialTheme.colorScheme.secondary) },
                    onClick = {},
                )
            }
            prefs.hiddenTracks.entries.sortedBy { it.value.lowercase() }.forEach { (id, label) ->
                ActionSettingsItem(
                    title = label.substringBefore(" · ").ifBlank { id },
                    subtitle = label.substringAfter(" · ", ""),
                    icon = { Icon(MeloIcons.VisibilityOff, null, tint = MaterialTheme.colorScheme.secondary) },
                    primaryActionLabel = stringResource(R.string.library_hidden_show),
                    onPrimaryAction = { model.libraryPrefs.unhide(listOf(id)) },
                )
            }
            if (prefs.hiddenTracks.size > 1) SettingsItem(
                title = stringResource(R.string.library_hidden_show_all),
                subtitle = "",
                leadingIcon = { Icon(MeloIcons.Visibility, null, tint = MaterialTheme.colorScheme.primary) },
                onClick = { model.libraryPrefs.unhide(prefs.hiddenTracks.keys) },
            )
        }

        SettingsSection(
            title = stringResource(R.string.library_rescan_title),
            footer = stringResource(R.string.library_rescan_footer),
        ) {
            SettingsItem(
                title = stringResource(R.string.library_rescan),
                subtitle = if (scanning) stringResource(R.string.library_status_scanning)
                    else scan?.tracks?.size?.let { `in`.melo.utils.localizeTrackCount(`in`.melo.utils.formatSongCount(it)) }.orEmpty(),
                leadingIcon = { Icon(MeloIcons.Refresh, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { if (scanning) MeloSpinner() },
                onClick = { if (!scanning) model.refreshLocalTracks(report = true) },
            )
        }
    }
}
