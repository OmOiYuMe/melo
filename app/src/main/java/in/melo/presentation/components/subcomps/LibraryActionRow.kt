/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.components.subcomps

import `in`.melo.ui.glass.pressSink
import `in`.melo.ui.glass.rememberPressDent
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.presentation.icons.meloPainter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.melo.R
import `in`.melo.ui.theme.GoogleSansRounded
import java.io.File
import androidx.compose.ui.res.stringResource
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.presentation.components.MeloTonalIconButton
import `in`.melo.presentation.components.MeloFilledButton

val defaultShape = MeloLayout.PanelShape // Fallback shape
val genHeight = 42.dp

@Composable
fun LibraryActionRow(
    onMainActionClick: () -> Unit,
    iconRotation: Float,
    onSortClick: () -> Unit,
    onSearchClick: () -> Unit = {},
    showSearchButton: Boolean = false,
    isSearchOpen: Boolean = false,
    onLocateClick: () -> Unit = {},
    showSortButton: Boolean,
    showLocateButton: Boolean = false,
    showImportButton: Boolean = true,
    isPlaylistTab: Boolean,
    onImportM3uClick: () -> Unit = {},
    isFoldersTab: Boolean = false,
    modifier: Modifier = Modifier,
    isShuffleEnabled: Boolean = false,
    /** A dot on the sort button: a filter is narrowing what shows. */
    sortBadge: Boolean = false,
    /** The "more" button's menu, drawn beside it; null leaves the button out. */
    onMoreClick: () -> Unit = {},
    moreMenu: (@Composable () -> Unit)? = null,
) {
    val shouldShowImport = isPlaylistTab && showImportButton

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp),
        horizontalArrangement = Arrangement.Absolute.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedContent(
            targetState = isFoldersTab,
            label = "ActionRowContent",
            transitionSpec = {
                if (targetState) { // Transition to Folders (Breadcrumbs)
                    slideInVertically { height -> height } + fadeIn() togetherWith
                            slideOutVertically { height -> -height } + fadeOut()
                } else { // Transition to other tabs (Buttons)
                    slideInVertically { height -> -height } + fadeIn() togetherWith
                            slideOutVertically { height -> height } + fadeOut()
                }
            },
            modifier = Modifier.weight(1f)
        ) { isFolders ->
            if (isFolders) {
                Spacer(Modifier.width(0.dp))
            } else {
                val outerCorner = 26.dp
                val innerCorner = 8.dp

                val newButtonEndCorner by animateDpAsState(
                    targetValue = if (shouldShowImport) innerCorner else outerCorner,
                    label = "NewButtonEndCorner"
                )

                val importButtonStartCorner by animateDpAsState(
                    targetValue = innerCorner,
                    label = "ImportButtonStartCorner"
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Determine button colors based on shuffle state (not for playlist tab)
                    val buttonContainerColor = MaterialTheme.colorScheme.primary
                    val buttonContentColor = MaterialTheme.colorScheme.onPrimary
                    
                    val dent = rememberPressDent()
                    MeloFilledButton(
                        onClick = onMainActionClick,
                        interactionSource = dent.interactions,
                        shape = RoundedCornerShape(
                            topStart = 26.dp, bottomStart = 26.dp,
                            topEnd =  newButtonEndCorner, bottomEnd = newButtonEndCorner
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = buttonContainerColor,
                            contentColor = buttonContentColor
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = MeloLayout.Space3),
                        modifier = Modifier.height(genHeight).pressSink(dent)
                    ) {
                        val icon = if (isPlaylistTab) MeloIcons.PlaylistAdd else MeloIcons.Shuffle
                        val text = if (isPlaylistTab) {
                            stringResource(R.string.library_action_new)
                        } else {
                            stringResource(R.string.common_shuffle)
                        }
                        val contentDesc = if (isPlaylistTab) {
                            stringResource(R.string.library_cd_create_new_playlist)
                        } else {
                            stringResource(R.string.common_shuffle_play)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = contentDesc,
                                modifier = Modifier.size(20.dp).rotate(iconRotation)
                            )
                            Text(
                                modifier = Modifier.animateContentSize(),
                                text = text,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = shouldShowImport,
                        enter = fadeIn() + expandHorizontally(
                            expandFrom = Alignment.Start,
                            clip = false, // <— evita el 「corte」 durante la expansión
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessLow
                            )
                        ),
                        exit = fadeOut() + shrinkHorizontally(
                            shrinkTowards = Alignment.Start,
                            clip = false, // <— evita el 「corte」 durante la expansión
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    ) {
                        Row(modifier = Modifier.height(genHeight), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(modifier = Modifier.width(8.dp))

                            MeloFilledButton(
                                onClick = onImportM3uClick,
                                shape = RoundedCornerShape(
                                    topStart = importButtonStartCorner,
                                    bottomStart = importButtonStartCorner,
                                    topEnd = 26.dp,
                                    bottomEnd = 26.dp
                                ),
                                colors = `in`.melo.presentation.components.meloTonalButtonColors(),
                                contentPadding = PaddingValues(
                                    horizontal = MeloLayout.Space4,
                                    vertical = MeloLayout.Space3
                                ),
                                modifier = Modifier.height(genHeight)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        painter = meloPainter(R.drawable.rounded_upload_file_24),
                                        contentDescription = stringResource(R.string.library_cd_import_m3u_playlist),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.common_import),
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }


        Spacer(modifier = Modifier.width(8.dp))

        if (showSearchButton || showSortButton) {
            val outerCorner = 26.dp
            
            // Logic for Sort Button (Rightmost)
            val sortStartCorner by animateDpAsState(
                targetValue = if (showLocateButton || false) 8.dp else outerCorner,
                label = "SortStartCorner"
            )

            // Logic for Filter Button (Middle or Left if Locate hidden)
            // Filter is visible if false is true
            val filterEndCorner = 8.dp // Connected to Sort
            val filterStartCorner by animateDpAsState(
                targetValue = if (showLocateButton) 8.dp else outerCorner,
                label = "FilterStartCorner"
            )
            
            // Logic for Locate Button (Leftmost)
            val locateEndCorner = 8.dp // Connected to Filer or Sort

            // Gaps
            // If Filter is shown, gap is between Filter and Sort? OR if we use connected buttons, gap is 4dp between groups or 0dp between connected?
            // Existing code used 4dp gap and 8dp corner. 
            // "SortButtonsGap" was 4dp if showLocateButton else 0dp.
            // If we want "connected" look (segmented), gap should be small (1dp or 2dp) or 0.
            // But existing code uses `4.dp`.
            
            val gapBetweenLocateAndNext by animateDpAsState(
                targetValue = if (showLocateButton) 4.dp else 0.dp,
                label = "GapLocate"
            )
            val gapBetweenFilterAndSort by animateDpAsState(
                targetValue = if (false) 4.dp else 0.dp,
                label = "GapFilter"
            )


            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showSearchButton) {
                    MeloTonalIconButton(
                        onClick = onSearchClick,
                        colors = `in`.melo.presentation.components.meloTonalIconColors(),
                        shape = CircleShape,
                        modifier = Modifier.size(genHeight)
                    ) {
                        Icon(
                            imageVector = if (isSearchOpen) MeloIcons.Close else MeloIcons.Search,
                            contentDescription = stringResource(if (isSearchOpen) R.string.library_search_close else R.string.library_search_open),
                        )
                    }
                    if (showSortButton) Spacer(Modifier.width(8.dp))
                }
                // Locate Button
                AnimatedVisibility(
                    visible = showLocateButton,
                    enter = slideInHorizontally(initialOffsetX = { it / 2 }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it / 2 }) + fadeOut()
                ) {
                    MeloTonalIconButton(
                        onClick = onLocateClick,
                        colors = `in`.melo.presentation.components.meloTonalIconColors(),
                        shape = RoundedCornerShape(
                            topStart = outerCorner,
                            bottomStart = outerCorner,
                            topEnd = locateEndCorner,
                            bottomEnd = locateEndCorner
                        ),
                        modifier = Modifier.size(genHeight)
                    ) {
                        Icon(
                            imageVector = MeloIcons.MyLocation,
                            contentDescription = stringResource(R.string.library_cd_locate_current_song)
                        )
                    }
                }
                
                Spacer(modifier = Modifier.width(gapBetweenLocateAndNext))

                Spacer(modifier = Modifier.width(gapBetweenFilterAndSort))

                // Sort Button: only where the tab has something to sort by.
                if (showSortButton) MeloTonalIconButton(
                    onClick = onSortClick,
                    colors = `in`.melo.presentation.components.meloTonalIconColors(),
                    shape = RoundedCornerShape(
                        topStart = sortStartCorner,
                        bottomStart = sortStartCorner,
                        topEnd = outerCorner,
                        bottomEnd = outerCorner
                    ),
                    modifier = Modifier.size(genHeight)
                ) {
                    Box {
                        Icon(
                            imageVector = MeloIcons.Sort,
                            contentDescription = stringResource(R.string.library_cd_sort_options),
                        )
                        if (sortBadge) Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(8.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    }
                }
                if (moreMenu != null) {
                    Spacer(Modifier.width(8.dp))
                    Box {
                        MeloTonalIconButton(
                            onClick = onMoreClick,
                            colors = `in`.melo.presentation.components.meloTonalIconColors(),
                            shape = CircleShape,
                            modifier = Modifier.size(genHeight),
                        ) {
                            Icon(MeloIcons.MoreHoriz, contentDescription = stringResource(R.string.library_more))
                        }
                        moreMenu()
                    }
                }
            }
        }
    }
}
