/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import `in`.melo.presentation.components.meloPageGlass
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.melo.R
import `in`.melo.presentation.components.MeloBottomSheet
import `in`.melo.presentation.components.SmartImage
import `in`.melo.presentation.components.pageCardColor
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.ui.theme.MeloAlpha
import `in`.melo.ui.theme.MeloLayout
import sh.calvin.reorderable.ReorderableColumn
import `in`.melo.ui.glass.backdrop.backdrops.layerBackdrop
import `in`.melo.ui.glass.backdrop.backdrops.rememberLayerBackdrop
import `in`.melo.ui.glass.meloGlass
import `in`.melo.ui.glass.pressShade
import `in`.melo.ui.glass.pressSink
import `in`.melo.ui.glass.rememberPressDent

/** One For You section as the customize sheet lists it. */
internal data class ForYouSectionEntry(
    val key: String,
    val title: String,
    val source: String,
    val imageUrl: String?,
    val icon: ImageVector,
    val shown: Boolean,
)

private val GroupShape = RoundedCornerShape(MeloLayout.CornerGroup)
private val ThumbShape = RoundedCornerShape(MeloLayout.CornerControl)
private val RemoveRed = Color(0xFFFF3B30)
private val AddGreen = Color(0xFF34C759)

/**
 * Lists the For You sections the way an inset grouped list does: the shown ones
 * first, dragged by their handles into order and taken off with the red button;
 * the hidden ones under them, put back with the green button. Each change is
 * kept at once, so the page behind the sheet follows along.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ForYouCustomizeSheet(
    sections: List<ForYouSectionEntry>,
    onChange: (shown: List<String>, hidden: List<String>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shown = sections.filter { it.shown }
    val hidden = sections.filterNot { it.shown }
    val haptics = LocalHapticFeedback.current
    fun keys(list: List<ForYouSectionEntry>) = list.map(ForYouSectionEntry::key)

    MeloBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        // The title and Done stay put under the status bar while the sections scroll.
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = MeloLayout.PageGutter, end = MeloLayout.Space2, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.for_you_customize),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_done), fontWeight = FontWeight.SemiBold)
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MeloLayout.PageGutter)
                .padding(bottom = 32.dp),
        ) {
            Text(
                stringResource(R.string.for_you_customize_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 20.dp),
            )

            GroupCaption(stringResource(R.string.for_you_shown))
            SectionGroup {
                if (shown.isEmpty()) {
                    EmptyRow(stringResource(R.string.for_you_shown_empty))
                } else {
                    ReorderableColumn(
                        list = shown,
                        onSettle = { from, to ->
                            val order = shown.toMutableList().apply { add(to, removeAt(from)) }
                            onChange(keys(order), keys(hidden))
                        },
                        onMove = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                    ) { index, entry, dragging ->
                        key(entry.key) {
                            ReorderableItem {
                                SectionRow(
                                    entry = entry,
                                    divider = index > 0,
                                    lifted = dragging,
                                    toggle = {
                                        ToggleButton(
                                            color = RemoveRed,
                                            label = stringResource(R.string.for_you_hide_section, entry.title),
                                            plus = false,
                                        ) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onChange(keys(shown - entry), keys(listOf(entry) + hidden))
                                        }
                                    },
                                    trailing = {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(44.dp).draggableHandle(
                                                onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                            ),
                                        ) {
                                            Icon(
                                                MeloIcons.DragHandle,
                                                stringResource(R.string.reorder),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            GroupCaption(stringResource(R.string.for_you_hidden))
            SectionGroup {
                if (hidden.isEmpty()) {
                    EmptyRow(stringResource(R.string.for_you_hidden_empty))
                } else {
                    hidden.forEachIndexed { index, entry ->
                        key(entry.key) {
                            SectionRow(
                                entry = entry,
                                divider = index > 0,
                                lifted = false,
                                toggle = {
                                    ToggleButton(
                                        color = AddGreen,
                                        label = stringResource(R.string.for_you_show_section, entry.title),
                                        plus = true,
                                    ) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onChange(keys(shown + entry), keys(hidden - entry))
                                    }
                                },
                                trailing = { Spacer(Modifier.width(12.dp)) },
                            )
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.for_you_hidden_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )

            Spacer(Modifier.height(28.dp))
            SectionGroup {
                Text(
                    stringResource(R.string.for_you_reset),
                    color = RemoveRed,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onReset)
                        .padding(vertical = 15.dp),
                )
            }
        }
    }
}

@Composable
private fun GroupCaption(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, bottom = 7.dp),
    )
}

@Composable
private fun SectionGroup(content: @Composable () -> Unit) {
    Surface(
        color = pageCardColor(MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = GroupShape,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column { content() }
    }
}

@Composable
private fun EmptyRow(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
    )
}

@Composable
private fun SectionRow(
    entry: ForYouSectionEntry,
    divider: Boolean,
    lifted: Boolean,
    toggle: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (lifted) Modifier.background(colors.surfaceContainerHighest, GroupShape) else Modifier),
    ) {
        if (divider && !lifted) {
            HorizontalDivider(
                Modifier.padding(start = 16.dp + 24.dp + 12.dp + 40.dp + 12.dp),
                color = colors.onSurface.copy(alpha = MeloAlpha.Divider),
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            toggle()
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(40.dp).clip(ThumbShape).background(colors.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.imageUrl != null) {
                    SmartImage(
                        model = entry.imageUrl,
                        contentDescription = null,
                        shape = ThumbShape,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp),
                    )
                } else {
                    Icon(entry.icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    entry.source,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            trailing()
        }
    }
}

/** The round red "remove" or green "add" control at the start of a row. */
@Composable
private fun ToggleButton(color: Color, label: String, plus: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(Modifier.width(11.dp).height(2.dp).background(Color.White, CircleShape))
        if (plus) Box(Modifier.width(2.dp).height(11.dp).background(Color.White, CircleShape))
    }
}

/**
 * The capsule at the end of the For You feed that opens the sheet, in the same glass as the tab
 * bar. The pages are not recorded for glass inside them, so the capsule records the strip it
 * sits in as its own ground.
 */
@Composable
internal fun ForYouCustomizePill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val dent = rememberPressDent()
    val label = stringResource(R.string.for_you_edit_button)
    val description = stringResource(R.string.for_you_customize)
    Box(modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        // The same chrome as the actions capsule in the top bar, so the two read as one family.
        `in`.melo.sharedui.theme.PageChromeTheme {
            val ink = MaterialTheme.colorScheme.onSurface
            Row(
                Modifier
                    .height(48.dp)
                    .pressSink(dent)
                    .meloPageGlass(CircleShape)
                    .pressShade(dent)
                    .clickable(interactionSource = dent.interactions, indication = null, role = Role.Button, onClick = onClick)
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MeloIcons.Tune, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
            }
        }
    }
}
