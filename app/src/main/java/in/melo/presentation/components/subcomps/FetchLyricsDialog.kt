/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.components.subcomps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.melo.R
import `in`.melo.data.model.Song
import `in`.melo.data.repository.LyricsSearchResult
import `in`.melo.presentation.components.MeloButton
import `in`.melo.presentation.components.MeloButtonSize
import `in`.melo.presentation.components.MeloButtonStyle
import `in`.melo.presentation.components.MeloSpinner
import `in`.melo.presentation.components.MeloTextField
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.presentation.viewmodel.LyricsSearchUiState
import `in`.melo.ui.glass.MeloDialogFrame
import `in`.melo.ui.glass.MeloMenuColors
import `in`.melo.ui.glass.MeloSwitch
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.utils.ProviderText

/** The glass panel's colours, for the parts of the dialog drawn inside it. */
private val LocalPanel = staticCompositionLocalOf<MeloMenuColors> { error("FetchLyricsDialog panel colours") }

/** A soft wash on the glass, for rows and option cards: it lets the frost show through. */
@Composable
private fun wash(): Color = LocalPanel.current.label.copy(alpha = if (LocalPanel.current.dark) 0.08f else 0.06f)

/**
 * Searching online for the lyrics of [currentSong], in Melo's glass alert: ask first, search,
 * pick among matches, or search again by hand when nothing was found.
 */
@Composable
fun FetchLyricsDialog(
    uiState: LyricsSearchUiState,
    currentSong: Song?,
    onConfirm: (Boolean) -> Unit,
    onPickResult: (LyricsSearchResult) -> Unit,
    onManualSearch: (String, String?) -> Unit,
    onDismiss: () -> Unit,
    onImport: () -> Unit
) {
    if (uiState is LyricsSearchUiState.Success) return

    var forcePickResults by rememberSaveable { mutableStateOf(false) }

    MeloDialogFrame(onDismissRequest = onDismiss) { colors ->
        CompositionLocalProvider(LocalPanel provides colors, LocalContentColor provides colors.label) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (uiState) {
                    is LyricsSearchUiState.Success -> Unit
                    LyricsSearchUiState.Idle -> IdleContent(
                        currentSong = currentSong,
                        forcePickResults = forcePickResults,
                        onToggleForcePickResults = { forcePickResults = it },
                        onSearch = { onConfirm(forcePickResults) },
                        onImport = onImport,
                        onCancel = onDismiss
                    )
                    LyricsSearchUiState.Loading -> LoadingContent()
                    is LyricsSearchUiState.PickResult -> PickResultContent(
                        results = uiState.results,
                        onPickResult = onPickResult,
                        onCancel = onDismiss
                    )
                    is LyricsSearchUiState.NotFound -> NotFoundContent(
                        initialTitle = currentSong?.title.orEmpty(),
                        initialArtist = currentSong?.displayArtist,
                        onManualSearch = onManualSearch,
                        onCancel = onDismiss
                    )
                    is LyricsSearchUiState.Error -> ErrorContent(
                        message = uiState.message,
                        onDismiss = onDismiss
                    )
                }
            }
        }
    }
}

/** The round tinted badge that heads each state. */
@Composable
private fun Badge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(32.dp), tint = tint)
    }
}

@Composable
private fun Title(text: String, color: Color = LocalPanel.current.label) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        color = color,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun Body(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = LocalPanel.current.secondaryLabel
    )
}

@Composable
private fun CancelButton(onCancel: () -> Unit) {
    MeloButton(
        text = stringResource(R.string.common_cancel),
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth(),
        size = MeloButtonSize.Medium,
        style = MeloButtonStyle.Text,
        contentColor = LocalPanel.current.secondaryLabel,
    )
}

@Composable
private fun IdleContent(
    currentSong: Song?,
    forcePickResults: Boolean,
    onToggleForcePickResults: (Boolean) -> Unit,
    onSearch: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit
) {
    Badge(MeloIcons.MusicNote)
    Spacer(modifier = Modifier.height(16.dp))
    if (currentSong != null) {
        Title(currentSong.title)
        Text(
            text = currentSong.displayArtist,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    } else {
        Title(stringResource(R.string.lyrics_not_found))
    }
    Spacer(modifier = Modifier.height(8.dp))
    Body(stringResource(R.string.lyrics_search_online_prompt))
    Spacer(modifier = Modifier.height(20.dp))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MeloLayout.PanelShape)
            .background(wash())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = stringResource(R.string.lyrics_fetch_show_options_title),
                style = MaterialTheme.typography.titleSmall,
                color = LocalPanel.current.label
            )
            Text(
                text = stringResource(R.string.lyrics_fetch_show_options_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = LocalPanel.current.secondaryLabel
            )
        }
        MeloSwitch(checked = forcePickResults, onCheckedChange = onToggleForcePickResults)
    }

    Spacer(modifier = Modifier.height(20.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        MeloButton(
            text = stringResource(R.string.common_search),
            onClick = onSearch,
            modifier = Modifier.fillMaxWidth(),
            icon = MeloIcons.Search,
            size = MeloButtonSize.Large,
        )
        MeloButton(
            text = stringResource(R.string.common_import),
            onClick = onImport,
            modifier = Modifier.fillMaxWidth(),
            icon = MeloIcons.CloudUpload,
            size = MeloButtonSize.Large,
            style = MeloButtonStyle.Tonal,
        )
        CancelButton(onCancel)
    }
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MeloSpinner(modifier = Modifier.size(48.dp))
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.lyrics_searching),
            style = MaterialTheme.typography.titleMedium,
            color = LocalPanel.current.label
        )
    }
}

@Composable
private fun PickResultContent(
    results: List<LyricsSearchResult>,
    onPickResult: (LyricsSearchResult) -> Unit,
    onCancel: () -> Unit
) {
    Title(pluralStringResource(R.plurals.lyrics_found_matches, results.size, results.size))
    Spacer(modifier = Modifier.height(16.dp))
    LazyColumn(
        modifier = Modifier.heightIn(max = 350.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 8.dp)
    ) {
        items(results, key = { it.record.id }) { result ->
            ResultRow(result = result, onClick = { onPickResult(result) })
        }
        item {
            ProviderText(
                providerText = stringResource(R.string.lyrics_provided_by),
                uri = stringResource(R.string.lyrics_lrclib_uri),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    CancelButton(onCancel)
}

@Composable
private fun ResultRow(result: LyricsSearchResult, onClick: () -> Unit) {
    val synced = !result.record.syncedLyrics.isNullOrEmpty()
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MeloLayout.CardShape)
            .background(wash())
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (synced) accent.copy(alpha = 0.18f) else wash()),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = MeloIcons.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (synced) accent else LocalPanel.current.secondaryLabel
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = result.record.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = LocalPanel.current.label,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (synced) Text(
                    text = stringResource(R.string.lyrics_synced_badge),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    modifier = Modifier
                        .clip(MeloLayout.PillShape)
                        .background(accent.copy(alpha = 0.16f))
                        .padding(horizontal = MeloLayout.Space2, vertical = MeloLayout.Space1)
                )
            }
            Text(
                text = result.record.albumName.takeIf { it.isNotBlank() }
                    ?.let { stringResource(R.string.lyrics_artist_album_line, result.record.artistName, it) }
                    ?: result.record.artistName,
                style = MaterialTheme.typography.bodySmall,
                color = LocalPanel.current.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NotFoundContent(
    initialTitle: String,
    initialArtist: String?,
    onManualSearch: (String, String?) -> Unit,
    onCancel: () -> Unit
) {
    val normalizedArtist = rememberSaveable(initialArtist) {
        initialArtist
            ?.takeIf { it.isNotBlank() }
            ?.takeUnless { it.equals("<unknown>", ignoreCase = true) }
            .orEmpty()
    }
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var artist by rememberSaveable { mutableStateOf(normalizedArtist) }

    Badge(MeloIcons.SearchOff)
    Spacer(Modifier.height(16.dp))
    Title(stringResource(R.string.lyrics_not_found))
    Spacer(Modifier.height(8.dp))
    Body(stringResource(R.string.lyrics_custom_search_hint))
    Spacer(Modifier.height(20.dp))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        MeloTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text(stringResource(R.string.lyrics_custom_search_field_title)) },
            placeholder = { Text(stringResource(R.string.lyrics_custom_search_field_title)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        MeloTextField(
            value = artist,
            onValueChange = { artist = it },
            label = { Text(stringResource(R.string.lyrics_custom_search_field_artist)) },
            placeholder = { Text(stringResource(R.string.lyrics_custom_search_field_artist)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
    }

    Spacer(Modifier.height(20.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        MeloButton(
            text = stringResource(R.string.common_search),
            onClick = { onManualSearch(title, artist.takeIf { it.isNotBlank() }) },
            enabled = title.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            icon = MeloIcons.Search,
            size = MeloButtonSize.Large,
        )
        CancelButton(onCancel)
    }
}

@Composable
private fun ErrorContent(message: String, onDismiss: () -> Unit) {
    Badge(MeloIcons.ErrorOutline, MaterialTheme.colorScheme.error)
    Spacer(modifier = Modifier.height(16.dp))
    Title(stringResource(R.string.common_error), MaterialTheme.colorScheme.error)
    Spacer(modifier = Modifier.height(8.dp))
    Body(message)
    Spacer(modifier = Modifier.height(24.dp))
    MeloButton(
        text = stringResource(R.string.common_ok),
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth(),
        size = MeloButtonSize.Medium,
        style = MeloButtonStyle.Tonal,
    )
}
