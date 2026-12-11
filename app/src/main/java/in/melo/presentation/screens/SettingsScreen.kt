/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import `in`.melo.sharedui.adaptive.readableWidth
import `in`.melo.presentation.components.MeloTopBar
import `in`.melo.ui.glass.MeloSwitch
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.presentation.icons.meloPainter
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import `in`.melo.presentation.components.TrackSwipeAction

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import kotlin.math.roundToInt
import `in`.melo.data.settings.BitPerfectMode
import `in`.melo.playback.audio.bitperfect.BitPerfectOutput
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil.imageLoader
import `in`.melo.presentation.components.PrivacyPolicyLink
import `in`.melo.presentation.components.meloPanel
import `in`.melo.presentation.components.MeloButton
import `in`.melo.presentation.components.MeloButtonSize
import `in`.melo.presentation.components.MeloButtonStyle
import `in`.melo.presentation.components.MeloCard
import `in`.melo.presentation.components.MeloIconButton
import `in`.melo.R
import `in`.melo.MeloModel
import `in`.melo.data.UsageAnalytics
import `in`.melo.data.preferences.AlbumArtPaletteStyle
import `in`.melo.data.preferences.AppSettings
import `in`.melo.data.preferences.lyricsProviderList
import `in`.melo.data.preferences.withLyricsProvider
import `in`.melo.data.preferences.navBarTabs
import `in`.melo.data.preferences.navTabAvailable
import `in`.melo.data.preferences.navTabOrderList
import `in`.melo.data.preferences.navTabShown
import `in`.melo.data.preferences.startTab
import `in`.melo.data.preferences.withNavTabMoved
import `in`.melo.data.preferences.withNavTabShown
import `in`.melo.data.preferences.CarouselStyle
import `in`.melo.data.preferences.CollagePattern
import `in`.melo.data.preferences.NavBarStyle
import `in`.melo.data.preferences.ThemePreference
import `in`.melo.presentation.navigation.Screen
import `in`.melo.presentation.navigation.navigateSafely
import `in`.melo.ui.theme.GoogleSansRounded
import `in`.melo.utils.AppLocales
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.melo.ui.theme.MeloLayout

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsScaffold(title: String, navController: NavHostController, content: @Composable ColumnScope.() -> Unit) {
    // In a search every page lays out on the settings page itself, under its title, with only what matched.
    if (LocalSettingsFilter.current != null) {
        SettingsMatchScope(title) {
            SettingsHeaded(header = {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = MeloLayout.Space1, bottom = MeloLayout.Space3))
            }) {
                Column { val scope = this; SettingsStack(MeloLayout.Space6) { scope.content() } }
            }
        }
        return
    }
    `in`.melo.presentation.components.MeloPageScaffold(
        topBar = {
            MeloTopBar(
                title = { Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp)) },
                navigationIcon = {
                    MeloIconButton(
                        icon = MeloIcons.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        onClick = { navController.popBackStack() },
                        modifier = Modifier.padding(start = MeloLayout.Space2),
                    )
                },
            )
        }
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // Room for the mini player and the navigation bar under the last item.
                .padding(PaddingValues(start = MeloLayout.PageGutter, end = MeloLayout.PageGutter, top = inner.calculateTopPadding() + MeloLayout.Space2,
                    bottom = MeloLayout.Space8 + `in`.melo.presentation.components.MiniPlayerHeight +
                        androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Across a phone; on a tablet or a turned screen the rows stop at a readable width,
            // centred, while the whole page still scrolls.
            Column(
                Modifier.readableWidth(MeloLayout.SettingsPageMaxWidth),
                verticalArrangement = Arrangement.spacedBy(MeloLayout.Space6),
                content = content,
            )
        }
    }
}

@Composable
private fun CategoryRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    if (!settingsShown(title, subtitle)) return
    MeloCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        SettingsRow(
            title = title,
            subtitle = subtitle,
            leadingIcon = { Icon(icon, null, Modifier.size(MeloLayout.IconDefault), tint = MaterialTheme.colorScheme.onSurface) },
        ) { SettingsChevron() }
    }
}


@Composable
fun SettingsScreen(model: MeloModel, navController: NavHostController) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    SettingsScaffold(stringResource(R.string.common_settings), navController) {
        `in`.melo.sharedui.components.SearchField(
            query = query,
            onQueryChange = { query = it },
            onSubmit = { focus.clearFocus() },
            placeholder = stringResource(R.string.settings_search_hint),
            modifier = Modifier.fillMaxWidth(),
            shape = `in`.melo.ui.theme.MeloLayout.PillShape,
            height = `in`.melo.presentation.components.SearchFieldHeight,
            surface = `in`.melo.presentation.components.searchFieldSurface(),
        )
        if (query.isBlank()) SettingsOverview(model, navController)
        else SettingsSearchResults(model, navController, query)
    }
}

/**
 * Who is signed in, the switch used most, the services Melo connects to and how good the stream
 * is, then the pages grouped by what they are about, from the everyday ones to the rarely visited.
 */
@Composable
private fun SettingsOverview(model: MeloModel, navController: NavHostController) {
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val google by model.youTubeAccount.collectAsStateWithLifecycle()
    val spotifyProfile by model.spotifyAccountProfile.collectAsStateWithLifecycle()
    fun open(id: String) = navController.navigateSafely(Screen.SettingsCategory.createRoute(id))
    `in`.melo.presentation.components.MeloGroupedList {
        val services = listOfNotNull(
            stringResource(R.string.search_source_spotify).takeIf { discovery.spotifyEnabled },
            stringResource(R.string.search_source_youtube).takeIf { google != null },
        ).joinToString(" · ")
        val spotify = spotifyProfile.takeIf { discovery.spotifyEnabled }
        SettingsAccountRow(
            title = spotify?.displayName ?: google?.name ?: stringResource(R.string.settings_accounts_title),
            subtitle = services.ifEmpty { stringResource(R.string.settings_account_guest_subtitle) },
            picture = { AccountPicture(spotify?.imageUrl ?: google?.photoUrl) },
            onClick = { open("account") },
        )
    }
    OfflineModeGroup(model)
    SettingsSection(title = stringResource(R.string.settings_group_connections)) {
        CategoryRow(stringResource(R.string.settings_addons_title), stringResource(R.string.settings_addons_subtitle), MeloIcons.Link) { open("addons") }
        CategoryRow(stringResource(R.string.scrobbling_title), stringResource(R.string.scrobbling_subtitle), MeloIcons.ShowChart) { open("scrobbling") }
        CategoryRow(stringResource(R.string.discord), stringResource(R.string.discord_settings_subtitle),
            androidx.compose.ui.graphics.vector.ImageVector.vectorResource(R.drawable.ic_discord)) { open("discord") }
    }
    StreamingQualitySection(model)
    SettingsSection(title = stringResource(R.string.settings_group_listening)) {
        CategoryRow(stringResource(R.string.settings_category_playback_title), stringResource(R.string.settings_category_playback_subtitle), MeloIcons.MusicNote) { open("playback") }
        CategoryRow(stringResource(R.string.settings_storage_title), stringResource(R.string.settings_storage_subtitle), MeloIcons.Storage) { open("storage") }
        CategoryRow(stringResource(R.string.settings_library_title), stringResource(R.string.settings_library_subtitle), MeloIcons.LibraryMusic) { open("library") }
    }
    SettingsSection(title = stringResource(R.string.settings_group_look)) {
        CategoryRow(stringResource(R.string.settings_category_appearance_title), stringResource(R.string.settings_category_appearance_subtitle), MeloIcons.Palette) { open("appearance") }
        CategoryRow(stringResource(R.string.settings_home_title), stringResource(R.string.settings_home_subtitle), MeloIcons.Home) { open("home") }
        CategoryRow(stringResource(R.string.settings_pages_title), stringResource(R.string.settings_pages_subtitle), MeloIcons.Tune) { open("pages") }
    }
    SettingsSection(title = stringResource(R.string.settings_group_app)) {
        CategoryRow(stringResource(R.string.settings_category_behavior_title), stringResource(R.string.settings_category_behavior_subtitle), MeloIcons.Settings) { open("behavior") }
        LanguageItem(model)
        CategoryRow(stringResource(R.string.settings_data_title), stringResource(R.string.settings_data_subtitle), MeloIcons.Backup) { open("data") }
    }
    AboutSection(navController, withDiagnostics = true)
}

/** Every page laid out at once with only what matches the search, page titles over them. */
@Composable
private fun SettingsSearchResults(model: MeloModel, navController: NavHostController, query: String) {
    val filter = remember(query) { SettingsFilter(query) }
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsFilter provides filter) {
        SettingsStack(MeloLayout.Space8, empty = {
            `in`.melo.presentation.components.MeloMessageState(
                title = stringResource(R.string.settings_search_empty, query.trim()),
                icon = MeloIcons.Search,
            )
        }) {
            OfflineModeGroup(model)
            StreamingQualitySection(model)
            AccountSettings(model, navController)
            AddonsSettings(model, navController)
            ScrobblingSettings(model, navController)
            DiscordSettings(model, navController)
            PlaybackSettings(model, navController)
            LibrarySettings(model, navController)
            StorageSettings(model, navController)
            AppearanceSettings(model, navController)
            HomeSettings(model, navController)
            PageActionsSettings(model, navController)
            BehaviorSettings(model, navController)
            SettingsSection(title = null) { LanguageItem(model) }
            DataSettings(model, navController)
            DiagnosticsSettings(model, navController)
            AboutSection(navController, withDiagnostics = false)
        }
    }
}

@Composable
private fun OfflineModeGroup(model: MeloModel) {
    val settings by model.ui.settings.collectAsStateWithLifecycle()
    `in`.melo.presentation.components.MeloGroupedList {
        SwitchSettingItem(stringResource(R.string.offline_mode_title), stringResource(R.string.offline_mode_description), settings.offlineMode,
            { enabled -> model.ui.updateSettings { it.copy(offlineMode = enabled) } },
            leadingIcon = { Icon(MeloIcons.Download, null, tint = MaterialTheme.colorScheme.onSurface) })
    }
}

/** The app's language, a choice on the settings page itself rather than a page of its own. */
@Composable
private fun LanguageItem(model: MeloModel) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ThemeSelectorItem(
        label = stringResource(R.string.settings_app_language_title),
        description = stringResource(R.string.settings_app_language_subtitle),
        options = mapOf(
            AppSettings.LANGUAGE_SYSTEM to stringResource(R.string.settings_language_system),
            "de" to "Deutsch",
            "en" to "English",
            "es" to "Español",
            "fr" to "Français",
            "it" to "Italiano",
            "pt-BR" to "Português (Brasil)",
        ),
        selectedKey = s.language,
        onSelectionChanged = { key -> model.ui.updateSettings { it.copy(language = key) }; AppLocales.apply(context, key) },
        leadingIcon = { Icon(MeloIcons.Language, null, Modifier.size(MeloLayout.IconDefault), tint = MaterialTheme.colorScheme.onSurface) },
    )
}

/** Updates, the community server and diagnostics, last on the page. */
@Composable
private fun AboutSection(navController: NavHostController, withDiagnostics: Boolean) {
    val context = LocalContext.current
    SettingsSection(title = stringResource(R.string.settings_group_about)) {
        CategoryRow(stringResource(R.string.update_settings_title),
            stringResource(R.string.update_installed, `in`.melo.BuildConfig.VERSION_NAME),
            MeloIcons.Download) { `in`.melo.update.AppUpdater.get(context).check(manual = true) }
        CategoryRow(stringResource(R.string.settings_discord_title), stringResource(R.string.settings_discord_subtitle),
            MeloIcons.Forum) {
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://discord.gg/h3Hzk4seXj")))
            }
        }
        if (withDiagnostics) CategoryRow(stringResource(R.string.diagnostics_title), stringResource(R.string.diagnostics_subtitle),
            MeloIcons.BugReport) { navController.navigateSafely(Screen.SettingsCategory.createRoute("diagnostics")) }
    }
}

/** A signed-in account's picture filling its circle, or a person glyph when there is none. */
@Composable
private fun AccountPicture(url: String?) {
    if (url != null) coil.compose.AsyncImage(url, null, Modifier.fillMaxSize().clip(CircleShape),
        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    else Icon(MeloIcons.Person, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SettingsCategoryScreen(model: MeloModel, navController: NavHostController, category: String) {
    when (category) {
        "appearance" -> AppearanceSettings(model, navController)
        "playback" -> PlaybackSettings(model, navController)
        "behavior" -> BehaviorSettings(model, navController)
        "storage" -> StorageSettings(model, navController)
        "library" -> LibrarySettings(model, navController)
        "data", "backup", "privacy" -> DataSettings(model, navController)
        "account" -> AccountSettings(model, navController)
        "home" -> HomeSettings(model, navController)
        "pages" -> PageActionsSettings(model, navController)
        "diagnostics" -> DiagnosticsSettings(model, navController)
        "discord" -> DiscordSettings(model, navController)
        "scrobbling" -> ScrobblingSettings(model, navController)
        "addons" -> AddonsSettings(model, navController)
    }
}

/** How Melo looks: the theme, the player, lists, the navigation bar and the lyrics screen. */
@Composable
private fun AppearanceSettings(model: MeloModel, navController: NavHostController) {
    val ui = model.ui
    val s by ui.settings.collectAsStateWithLifecycle()
    val update = ui::updateSettings
    SettingsScaffold(stringResource(R.string.settings_category_appearance_title), navController) {
        SettingsSection(
            title = stringResource(R.string.settings_app_icon_title),
            footer = stringResource(R.string.settings_app_icon_footer),
        ) { SettingsSearchable { AppIconPicker() } }
        SettingsSection(title = stringResource(R.string.settings_section_theme)) {
            ThemeSelectorItem(
                label = stringResource(R.string.settings_app_theme_title),
                description = stringResource(R.string.settings_app_theme_subtitle),
                options = mapOf(
                    AppSettings.THEME_SYSTEM to stringResource(R.string.settings_language_system),
                    AppSettings.THEME_LIGHT to stringResource(R.string.settings_theme_light),
                    AppSettings.THEME_DARK to stringResource(R.string.settings_theme_dark),
                ),
                selectedKey = s.themeMode,
                onSelectionChanged = { key -> update { it.copy(themeMode = key) } },
                leadingIcon = { Icon(MeloIcons.LightMode, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            ThemeSelectorItem(
                label = stringResource(R.string.settings_app_style_title),
                description = stringResource(R.string.settings_app_style_subtitle),
                options = mapOf(
                    `in`.melo.ui.glass.MeloSurfaceStyle.GLASS.key to stringResource(R.string.settings_app_style_glass),
                    `in`.melo.ui.glass.MeloSurfaceStyle.FROST.key to stringResource(R.string.settings_app_style_frost),
                    `in`.melo.ui.glass.MeloSurfaceStyle.SOLID.key to stringResource(R.string.settings_app_style_solid),
                ),
                selectedKey = s.surfaceStyle,
                onSelectionChanged = { key -> update { it.copy(surfaceStyle = key) } },
                leadingIcon = { Icon(MeloIcons.Tab, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            if (s.surfaceStyle == `in`.melo.ui.glass.MeloSurfaceStyle.GLASS.key) GlassOptionSliders(s, update)
            SwitchSettingItem(stringResource(R.string.settings_ambient_background_title), stringResource(R.string.settings_ambient_background_subtitle), s.ambientBackground, { v -> update { it.copy(ambientBackground = v) } }, leadingIcon = { Icon(MeloIcons.ColorPalette, null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_disable_blur_all_over_title), stringResource(R.string.settings_disable_blur_all_over_subtitle), s.disableBlur, { v -> update { it.copy(disableBlur = v) } }, leadingIcon = { Icon(MeloIcons.BlurOff, null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_now_playing_section)) {
            ThemeSelectorItem(
                label = stringResource(R.string.settings_player_theme_title),
                description = stringResource(R.string.settings_player_theme_subtitle),
                options = mapOf(
                    ThemePreference.ALBUM_ART to stringResource(R.string.settings_player_theme_album),
                    ThemePreference.GLOBAL to stringResource(R.string.settings_player_theme_app),
                ),
                selectedKey = s.playerTheme,
                onSelectionChanged = { key -> update { it.copy(playerTheme = key) } },
                leadingIcon = { Icon(MeloIcons.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            ThemeSelectorItem(
                label = stringResource(R.string.settings_album_art_palette_title),
                description = stringResource(R.string.settings_album_art_palette_subtitle),
                options = AlbumArtPaletteStyle.entries.associate { it.storageKey to it.label },
                selectedKey = s.palette,
                onSelectionChanged = { key -> update { it.copy(palette = key) } },
                leadingIcon = { Icon(MeloIcons.Artwork, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(
                stringResource(R.string.settings_player_artwork_gradient_title),
                stringResource(R.string.settings_player_artwork_gradient_subtitle),
                s.playerArtworkGradient,
                { value -> update { it.copy(playerArtworkGradient = value) } },
                leadingIcon = { Icon(MeloIcons.Gradient, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(
                stringResource(R.string.settings_full_screen_cover_art_title),
                stringResource(R.string.settings_full_screen_cover_art_subtitle),
                s.fullScreenCoverArt,
                { value -> update { it.copy(fullScreenCoverArt = value) } },
                leadingIcon = { Icon(meloPainter(R.drawable.rounded_fullscreen_24), null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(
                stringResource(R.string.settings_animated_canvas_title),
                stringResource(R.string.settings_animated_canvas_subtitle),
                s.animatedCanvas,
                { value -> update { it.copy(animatedCanvas = value) } },
                leadingIcon = { Icon(MeloIcons.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            if (s.animatedCanvas) {
                SwitchSettingItem(
                    stringResource(R.string.settings_canvas_over_cellular_title),
                    stringResource(R.string.settings_canvas_over_cellular_subtitle),
                    s.canvasOverCellular,
                    { value -> update { it.copy(canvasOverCellular = value) } },
                    leadingIcon = { Icon(MeloIcons.SignalCellularAlt, null, tint = MaterialTheme.colorScheme.secondary) },
                )
                ThemeSelectorItem(
                    label = stringResource(R.string.settings_preferred_canvas_title),
                    description = stringResource(R.string.settings_preferred_canvas_subtitle),
                    options = mapOf(
                        AppSettings.CANVAS_APPLE to stringResource(R.string.canvas_source_apple),
                        AppSettings.CANVAS_SPOTIFY to stringResource(R.string.canvas_source_spotify),
                    ),
                    selectedKey = s.preferredCanvas,
                    onSelectionChanged = { key -> update { it.copy(preferredCanvas = key) } },
                    leadingIcon = { Icon(MeloIcons.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
                )
            }
            SwitchSettingItem(
                stringResource(R.string.settings_album_cover_mix_title),
                stringResource(R.string.settings_album_cover_mix_subtitle),
                s.albumCoverMix,
                { value -> update { it.copy(albumCoverMix = value) } },
                leadingIcon = { Icon(MeloIcons.Album, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            if (s.playerArtworkGradient) {
                ThemeSelectorItem(
                    label = stringResource(R.string.settings_player_backdrop_title),
                    description = stringResource(R.string.settings_player_backdrop_subtitle),
                    options = mapOf(
                        AppSettings.BACKDROP_BLEND to stringResource(R.string.settings_player_backdrop_blend),
                        AppSettings.BACKDROP_MESH to stringResource(R.string.settings_player_backdrop_mesh),
                    ),
                    selectedKey = s.playerBackdropStyle,
                    onSelectionChanged = { key -> update { it.copy(playerBackdropStyle = key) } },
                    leadingIcon = { Icon(MeloIcons.Backdrop, null, tint = MaterialTheme.colorScheme.secondary) },
                )
            }
            ThemeSelectorItem(
                label = stringResource(R.string.settings_player_progress_title),
                description = stringResource(R.string.settings_player_progress_subtitle),
                options = mapOf(
                    AppSettings.PROGRESS_PLAIN to stringResource(R.string.settings_player_progress_plain),
                    AppSettings.PROGRESS_GLOW to stringResource(R.string.settings_player_progress_glow),
                    AppSettings.PROGRESS_WAVE to stringResource(R.string.settings_player_progress_wave),
                ),
                selectedKey = s.playerProgressStyle,
                onSelectionChanged = { key -> update { it.copy(playerProgressStyle = key, progressStyleChosen = true) } },
                leadingIcon = { Icon(MeloIcons.PlayCircle, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            ThemeSelectorItem(
                label = stringResource(R.string.settings_carousel_style_title),
                description = stringResource(R.string.settings_carousel_style_subtitle),
                options = mapOf(
                    CarouselStyle.NO_PEEK to stringResource(R.string.settings_carousel_none),
                    CarouselStyle.ONE_PEEK to stringResource(R.string.settings_carousel_one),
                    CarouselStyle.TWO_PEEK to stringResource(R.string.settings_carousel_two),
                ),
                selectedKey = s.carouselStyle,
                onSelectionChanged = { key -> update { it.copy(carouselStyle = key) } },
                leadingIcon = { Icon(meloPainter(R.drawable.rounded_view_carousel_24), null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(stringResource(R.string.settings_show_player_file_info_title), stringResource(R.string.settings_show_player_file_info_subtitle), s.showPlayerFileInfo, { v -> update { it.copy(showPlayerFileInfo = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_attach_file_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_player_menu_title), stringResource(R.string.settings_player_menu_subtitle), s.showPlayerMenuButton, { v -> update { it.copy(showPlayerMenuButton = v) } }, leadingIcon = { Icon(MeloIcons.MoreVert, null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_lists_section)) {
            SwitchSettingItem(stringResource(R.string.settings_compact_lists_title), stringResource(R.string.settings_compact_lists_subtitle), s.compactLists, { v -> update { it.copy(compactLists = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_view_week_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_source_badges_title), stringResource(R.string.settings_source_badges_subtitle), s.showSourceBadges, { v -> update { it.copy(showSourceBadges = v) } }, leadingIcon = { Icon(MeloIcons.Tag, null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_quality_lists_title), stringResource(R.string.settings_quality_lists_subtitle), s.showQualityInLists, { v -> update { it.copy(showQualityInLists = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.outline_high_quality_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_show_scrollbar_title), stringResource(R.string.settings_show_scrollbar_subtitle), s.showScrollbar, { v -> update { it.copy(showScrollbar = v) } }, leadingIcon = { Icon(MeloIcons.UnfoldMore, null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_navigation_bar_section)) {
            ThemeSelectorItem(
                label = stringResource(R.string.settings_navbar_style_title),
                description = stringResource(R.string.settings_navbar_style_subtitle),
                options = mapOf(
                    NavBarStyle.DEFAULT to stringResource(R.string.settings_navbar_floating),
                    NavBarStyle.FULL_WIDTH to stringResource(R.string.settings_navbar_full),
                ),
                selectedKey = s.navBarStyle,
                onSelectionChanged = { key -> update { it.copy(navBarStyle = key) } },
                leadingIcon = { Icon(MeloIcons.Columns, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(stringResource(R.string.settings_compact_mode_title), stringResource(R.string.settings_compact_mode_subtitle), s.navBarCompact, { v -> update { it.copy(navBarCompact = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_view_week_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_fold_mini_player_title), stringResource(R.string.settings_fold_mini_player_subtitle), s.foldMiniPlayer, { v -> update { it.copy(foldMiniPlayer = v) } }, leadingIcon = { Icon(MeloIcons.UnfoldMore, null, tint = MaterialTheme.colorScheme.secondary) })
            // Only a tablet-sized screen ever gets a window wide enough for the side player.
            if (androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600) {
                SwitchSettingItem(stringResource(R.string.settings_side_player_title), stringResource(R.string.settings_side_player_subtitle), s.sidePlayer, { v -> update { it.copy(sidePlayer = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_fullscreen_24), null, tint = MaterialTheme.colorScheme.secondary) })
            }
        }
        SettingsSection(title = stringResource(R.string.settings_lyrics_screen_section)) {
            SwitchSettingItem(stringResource(R.string.settings_immersive_lyrics_title), stringResource(R.string.settings_immersive_lyrics_subtitle), s.immersiveLyrics, { v -> update { it.copy(immersiveLyrics = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) })
            var pickTranslation by remember { mutableStateOf(false) }
            SettingsItem(
                title = stringResource(R.string.settings_lyrics_translation_title),
                subtitle = translationSettingLabel(s.lyricsTranslationLanguage),
                leadingIcon = { Icon(MeloIcons.Translate, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { SettingsChevron() },
                onClick = { pickTranslation = true },
            )
            if (pickTranslation) {
                TranslationLanguageDialog(
                    selected = s.lyricsTranslationLanguage,
                    onSelect = { code -> update { it.copy(lyricsTranslationLanguage = code) }; pickTranslation = false },
                    onDismiss = { pickTranslation = false },
                )
            }
            SwitchSettingItem(stringResource(R.string.settings_auto_translate_lyrics_title), stringResource(R.string.settings_auto_translate_lyrics_subtitle), s.autoTranslateLyrics, { v -> update { it.copy(autoTranslateLyrics = v) } }, leadingIcon = { Icon(MeloIcons.Translate, null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_car_lyrics_title), stringResource(R.string.settings_car_lyrics_subtitle), s.carLyrics, { v -> update { it.copy(carLyrics = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) })
        }
    }
}

/** Streaming quality on Wi-Fi and on mobile data, with the YouTube Premium stream when signed in. */
@Composable
private fun StreamingQualitySection(model: MeloModel) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    val update = model.ui::updateSettings
    val google by model.youTubeAccount.collectAsStateWithLifecycle()
    SettingsSection(
        title = stringResource(R.string.settings_section_quality),
        footer = stringResource(R.string.settings_quality_footer),
    ) {
        val rungs = `in`.melo.data.AudioQuality.entries.associate { rung ->
            rung.key to stringResource(
                when (rung) {
                    `in`.melo.data.AudioQuality.LOW -> R.string.audio_quality_low
                    `in`.melo.data.AudioQuality.NORMAL -> R.string.audio_quality_normal
                    `in`.melo.data.AudioQuality.HIGH -> R.string.audio_quality_high
                    `in`.melo.data.AudioQuality.LOSSLESS -> R.string.audio_quality_lossless
                }
            )
        }
        ThemeSelectorItem(
            label = stringResource(R.string.settings_quality_wifi_title),
            description = stringResource(R.string.settings_quality_description),
            options = rungs,
            selectedKey = `in`.melo.data.AudioQuality.of(s.streamingQualityWifi, `in`.melo.data.AudioQuality.WifiDefault).key,
            onSelectionChanged = { key -> update { it.copy(streamingQualityWifi = key) } },
            leadingIcon = { Icon(MeloIcons.Wifi, null, tint = MaterialTheme.colorScheme.secondary) },
        )
        ThemeSelectorItem(
            label = stringResource(R.string.settings_quality_mobile_title),
            description = stringResource(R.string.settings_quality_description),
            options = rungs,
            selectedKey = `in`.melo.data.AudioQuality.of(s.streamingQualityMobile, `in`.melo.data.AudioQuality.MobileDefault).key,
            onSelectionChanged = { key -> update { it.copy(streamingQualityMobile = key) } },
            leadingIcon = { Icon(MeloIcons.SignalCellularAlt, null, tint = MaterialTheme.colorScheme.secondary) },
        )
        if (google != null) {
            SwitchSettingItem(
                stringResource(R.string.settings_youtube_premium_title),
                stringResource(R.string.settings_youtube_premium_subtitle),
                s.youtubePremiumAudio,
                { v -> update { it.copy(youtubePremiumAudio = v) } },
                leadingIcon = { Icon(MeloIcons.Quality, null, tint = MaterialTheme.colorScheme.secondary) },
            )
        }
    }
}

/** What Melo plays and how: sound, the queue, background playback and lyrics sources. */
@Composable
private fun PlaybackSettings(model: MeloModel, navController: NavHostController) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    val update = model.ui::updateSettings
    SettingsScaffold(stringResource(R.string.settings_category_playback_title), navController) {
        SettingsSection(title = stringResource(R.string.settings_section_audio)) {
            SettingsItem(
                title = stringResource(R.string.settings_category_equalizer_title),
                subtitle = stringResource(R.string.settings_category_equalizer_subtitle),
                leadingIcon = { Icon(MeloIcons.GraphicEq, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { navController.navigateSafely(Screen.Equalizer.route) },
                trailingIcon = { SettingsChevron() },
            )
            SwitchSettingItem(stringResource(R.string.settings_normalization_title), stringResource(R.string.settings_normalization_subtitle), s.audioNormalization, { v -> update { it.copy(audioNormalization = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) })
            ThemeSelectorItem(
                label = stringResource(R.string.settings_output_precision_title),
                description = stringResource(R.string.settings_output_precision_subtitle),
                options = mapOf(
                    `in`.melo.data.settings.OutputPcmMode.PCM_16.name to stringResource(R.string.output_precision_16),
                    `in`.melo.data.settings.OutputPcmMode.FLOAT_32.name to stringResource(R.string.output_precision_float),
                ),
                selectedKey = `in`.melo.data.settings.OutputPcmMode.of(s.outputPcmMode).name,
                onSelectionChanged = { key -> update { it.copy(outputPcmMode = key) } },
                leadingIcon = { Icon(MeloIcons.Cpu, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(stringResource(R.string.settings_prefer_usb_dac_title), stringResource(R.string.settings_prefer_usb_dac_subtitle), s.preferUsbDac, { v -> update { it.copy(preferUsbDac = v) } }, leadingIcon = { Icon(MeloIcons.Headphones, null, tint = MaterialTheme.colorScheme.secondary) })
            BitPerfectSettingItems(s, update)
        }
        TransitionSettings(model)
        SettingsSection(title = stringResource(R.string.settings_section_queue)) {
            SwitchSettingItem(stringResource(R.string.settings_persistent_shuffle_title), stringResource(R.string.settings_persistent_shuffle_subtitle), s.persistentShuffle, { v -> update { it.copy(persistentShuffle = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_shuffle_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_show_queue_history_title), stringResource(R.string.settings_show_queue_history_subtitle), s.showQueueHistory, { v -> update { it.copy(showQueueHistory = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_queue_music_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_autoplay_similar_title), stringResource(R.string.settings_autoplay_similar_subtitle), s.autoplaySimilarSongs, { v -> update { it.copy(autoplaySimilarSongs = v) } }, leadingIcon = { Icon(MeloIcons.Radio, null, tint = MaterialTheme.colorScheme.secondary) })
            if (model.discovery.collectAsStateWithLifecycle().value.spotifyEnabled) {
                SwitchSettingItem(stringResource(R.string.settings_spotify_algorithm_title), stringResource(R.string.settings_spotify_algorithm_subtitle), s.spotifyAlgorithm, { v -> update { it.copy(spotifyAlgorithm = v) } }, leadingIcon = { Icon(MeloIcons.Radio, null, tint = MaterialTheme.colorScheme.secondary) })
            }
            SwitchSettingItem(stringResource(R.string.settings_dont_repeat_title), stringResource(R.string.settings_dont_repeat_subtitle), s.dontRepeatSuggestions, { v -> update { it.copy(dontRepeatSuggestions = v) } }, leadingIcon = { Icon(MeloIcons.Radio, null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_section_background)) {
            SwitchSettingItem(stringResource(R.string.settings_keep_playing_title), stringResource(R.string.settings_keep_playing_subtitle), s.keepPlayingInBackground, { v -> update { it.copy(keepPlayingInBackground = v) } }, leadingIcon = { Icon(MeloIcons.MusicNote, null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_pause_on_volume_zero), stringResource(R.string.settings_pause_on_volume_zero_desc), s.pauseOnVolumeZero, { v -> update { it.copy(pauseOnVolumeZero = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_volume_down_24), null, tint = MaterialTheme.colorScheme.secondary) })
            if (s.pauseOnVolumeZero) SwitchSettingItem(stringResource(R.string.settings_resume_on_volume_up), stringResource(R.string.settings_resume_on_volume_up_desc), s.resumeOnVolumeUp, { v -> update { it.copy(resumeOnVolumeUp = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_volume_up_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.settings_headphones_resume_title), stringResource(R.string.settings_headphones_resume_subtitle), s.resumeOnHeadphones, { v -> update { it.copy(resumeOnHeadphones = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_headphones_24), null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_lyrics_sources_section)) {
            val enabled = s.lyricsProviderList()
            `in`.melo.data.repository.LyricsProvider.entries.forEach { provider ->
                val detail = stringResource(provider.detail) + if (provider.wordTimed) " · " + stringResource(R.string.lyrics_provider_word_timed) else ""
                SwitchSettingItem(provider.label, detail, provider in enabled, { v -> update { it.withLyricsProvider(provider, v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) })
            }
        }
    }
}

/** The icon a tab wears on the navigation bar. */
private fun navTabIcon(tab: String): Int = when (tab) {
    AppSettings.TAB_EXPLORE -> R.drawable.ic_explore_24
    AppSettings.TAB_SEARCH -> R.drawable.rounded_search_24
    AppSettings.TAB_LIBRARY -> R.drawable.rounded_library_music_24
    AppSettings.TAB_PODCASTS -> R.drawable.rounded_headphones_24
    else -> R.drawable.rounded_home_24
}

/** General: language, the start tab and the bar's tabs, podcasts and audiobooks, then how touches behave. */
@Composable
private fun BehaviorSettings(model: MeloModel, navController: NavHostController) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    val update = model.ui::updateSettings
    val tabNames = mapOf(
        AppSettings.TAB_HOME to stringResource(R.string.nav_bar_home),
        AppSettings.TAB_EXPLORE to stringResource(R.string.nav_bar_explore),
        AppSettings.TAB_SEARCH to stringResource(R.string.nav_bar_search),
        AppSettings.TAB_LIBRARY to stringResource(R.string.nav_bar_library),
        AppSettings.TAB_PODCASTS to stringResource(if (s.podcastsEnabled) R.string.nav_bar_podcasts else R.string.audiobooks_title),
    )
    SettingsScaffold(stringResource(R.string.settings_category_behavior_title), navController) {
        SettingsSection(title = null) {
            ThemeSelectorItem(
                label = stringResource(R.string.settings_default_tab_title),
                description = stringResource(R.string.settings_default_tab_subtitle),
                options = s.navBarTabs().associateWith { tabNames.getValue(it) },
                selectedKey = s.startTab(),
                onSelectionChanged = { key -> update { it.copy(defaultTab = key) } },
                leadingIcon = { Icon(meloPainter(R.drawable.tab_24), null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(stringResource(R.string.settings_haptic_feedback_title), stringResource(R.string.settings_haptic_feedback_subtitle), s.hapticsEnabled, { v -> update { it.copy(hapticsEnabled = v) } }, leadingIcon = { Icon(MeloIcons.Vibration, null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_section_nav_bar)) {
            val order = s.navTabOrderList()
            order.forEachIndexed { index, tab ->
                val fixed = tab in AppSettings.FIXED_NAV_TABS
                val available = s.navTabAvailable(tab)
                val shown = s.navTabShown(tab) && available
                val name = tabNames.getValue(tab)
                ReorderSwitchSettingItem(
                    title = name,
                    subtitle = stringResource(
                        when {
                            fixed -> R.string.settings_nav_tab_fixed
                            !available -> R.string.settings_nav_tab_unavailable
                            shown -> R.string.settings_nav_tab_shown
                            tab == AppSettings.TAB_EXPLORE -> R.string.settings_nav_tab_explore_hidden
                            else -> R.string.settings_nav_tab_hidden
                        },
                    ),
                    checked = shown,
                    onCheckedChange = { v -> update { it.withNavTabShown(tab, v) } },
                    canMoveUp = index > 0,
                    canMoveDown = index < order.lastIndex,
                    onMove = { by -> update { it.withNavTabMoved(tab, by) } },
                    moveUpDescription = stringResource(R.string.settings_nav_move_up, name),
                    moveDownDescription = stringResource(R.string.settings_nav_move_down, name),
                    leadingIcon = { Icon(meloPainter(navTabIcon(tab)), null, tint = MaterialTheme.colorScheme.secondary) },
                    enabled = available,
                    switchEnabled = !fixed,
                )
            }
        }
        SettingsSection(title = stringResource(R.string.settings_section_spoken_word)) {
            SwitchSettingItem(stringResource(R.string.nav_bar_podcasts), stringResource(R.string.settings_podcasts_subtitle), s.podcastsEnabled, { v -> update { it.copy(podcastsEnabled = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_headphones_24), null, tint = MaterialTheme.colorScheme.secondary) })
            SwitchSettingItem(stringResource(R.string.audiobooks_title), stringResource(R.string.settings_audiobooks_subtitle), s.audiobooksEnabled, { v -> update { it.copy(audiobooksEnabled = v) } }, leadingIcon = { Icon(MeloIcons.LibraryMusic, null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_section_track_swipes)) {
            val swipeOptions = mapOf(
                TrackSwipeAction.NONE.key to stringResource(R.string.swipe_action_none),
                TrackSwipeAction.ADD_TO_QUEUE.key to stringResource(R.string.swipe_action_queue),
                TrackSwipeAction.PLAY_NEXT.key to stringResource(R.string.swipe_action_next),
                TrackSwipeAction.LIKE.key to stringResource(R.string.swipe_action_like),
                TrackSwipeAction.REMOVE.key to stringResource(R.string.swipe_action_remove),
            )
            ThemeSelectorItem(
                label = stringResource(R.string.settings_swipe_right_title), description = stringResource(R.string.settings_swipe_right_subtitle),
                options = swipeOptions, selectedKey = TrackSwipeAction.of(s.swipeRight).key,
                onSelectionChanged = { key -> update { it.copy(swipeRight = key) } },
                leadingIcon = { Icon(MeloIcons.ArrowForward, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            ThemeSelectorItem(
                label = stringResource(R.string.settings_swipe_left_title), description = stringResource(R.string.settings_swipe_left_subtitle),
                options = swipeOptions, selectedKey = TrackSwipeAction.of(s.swipeLeft).key,
                onSelectionChanged = { key -> update { it.copy(swipeLeft = key) } },
                leadingIcon = { Icon(MeloIcons.ArrowBackward, null, tint = MaterialTheme.colorScheme.secondary) },
            )
        }
        SettingsSection(title = stringResource(R.string.settings_section_player)) {
            ThemeSelectorItem(
                label = stringResource(R.string.settings_mini_swipe_title), description = stringResource(R.string.settings_mini_swipe_subtitle),
                options = mapOf(
                    AppSettings.MINI_SWIPE_TRACKS to stringResource(R.string.settings_mini_swipe_tracks),
                    AppSettings.MINI_SWIPE_DISMISS to stringResource(R.string.settings_mini_swipe_dismiss),
                    AppSettings.MINI_SWIPE_OFF to stringResource(R.string.settings_mini_swipe_off),
                ),
                selectedKey = s.miniPlayerSwipe,
                onSelectionChanged = { key -> update { it.copy(miniPlayerSwipe = key) } },
                leadingIcon = { Icon(MeloIcons.SwipeLeft, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(stringResource(R.string.settings_tap_bg_closes_title), stringResource(R.string.settings_tap_bg_closes_subtitle), s.tapBackgroundClosesPlayer, { v -> update { it.copy(tapBackgroundClosesPlayer = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_touch_app_24), null, tint = MaterialTheme.colorScheme.secondary) })
        }
        SettingsSection(title = stringResource(R.string.settings_section_search)) {
            SwitchSettingItem(stringResource(R.string.settings_search_sources_title), stringResource(R.string.settings_search_sources_subtitle), s.showSearchSources, { v -> update { it.copy(showSearchSources = v) } }, leadingIcon = { Icon(MeloIcons.Search, null, tint = MaterialTheme.colorScheme.secondary) })
        }
    }
}

internal fun formatSize(bytes: Long): String = `in`.melo.utils.formatByteSize(bytes)

@Composable
private fun StorageSettings(model: MeloModel, navController: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imageBytes by remember { mutableLongStateOf(0L) }
    var downloadBytes by remember { mutableLongStateOf(0L) }
    var revision by remember { mutableStateOf(0) }
    val downloads by model.ui.downloads.collectAsStateWithLifecycle()
    val settings by model.ui.settings.collectAsStateWithLifecycle()
    var audioBytes by remember { mutableLongStateOf(0L) }
    var catalogBytes by remember { mutableLongStateOf(0L) }
    val storedDownloadBytes by model.ui.downloadsStoredBytes.collectAsStateWithLifecycle()
    LaunchedEffect(revision, downloads.size, storedDownloadBytes) {
        audioBytes = withContext(Dispatchers.IO) { model.ui.audioCacheBytes() }
        catalogBytes = withContext(Dispatchers.IO) { model.ui.catalogBytes() }
        imageBytes = withContext(Dispatchers.IO) { context.imageLoader.diskCache?.size ?: 0L }
        downloadBytes = withContext(Dispatchers.IO) { model.ui.downloadsSizeBytes() }
    }
    var confirmClearDownloads by remember { mutableStateOf(false) }
    SettingsScaffold(stringResource(R.string.settings_storage_title), navController) {
        SettingsSection(title = stringResource(R.string.settings_section_downloads)) {
            ActionSettingsItem(
                title = stringResource(R.string.library_tab_downloads),
                subtitle = stringResource(R.string.downloads_storage, downloads.size, formatSize(downloadBytes)),
                icon = { Icon(MeloIcons.Download, null, tint = MaterialTheme.colorScheme.secondary) },
                primaryActionLabel = stringResource(R.string.common_clear),
                onPrimaryAction = { confirmClearDownloads = true },
                enabled = downloads.isNotEmpty(),
                onClick = { navController.navigateSafely(Screen.DownloadedSongs.route) },
            )
            val rungs = `in`.melo.data.AudioQuality.DownloadRungs.associate { rung ->
                rung.key to stringResource(
                    when (rung) {
                        `in`.melo.data.AudioQuality.LOW -> R.string.audio_quality_low
                        `in`.melo.data.AudioQuality.NORMAL -> R.string.audio_quality_normal
                        `in`.melo.data.AudioQuality.LOSSLESS -> R.string.audio_quality_lossless
                        else -> R.string.audio_quality_high
                    }
                )
            }
            ThemeSelectorItem(
                label = stringResource(R.string.settings_download_quality_wifi_title),
                description = stringResource(R.string.settings_download_quality_description),
                options = rungs,
                selectedKey = `in`.melo.data.AudioQuality.ofDownload(settings.downloadQualityWifi).key,
                onSelectionChanged = { key -> model.ui.updateSettings { it.copy(downloadQualityWifi = key) } },
                leadingIcon = { Icon(MeloIcons.Wifi, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            ThemeSelectorItem(
                label = stringResource(R.string.settings_download_quality_mobile_title),
                description = stringResource(R.string.settings_download_quality_description),
                options = rungs,
                selectedKey = `in`.melo.data.AudioQuality.ofDownload(settings.downloadQualityMobile).key,
                onSelectionChanged = { key -> model.ui.updateSettings { it.copy(downloadQualityMobile = key) } },
                leadingIcon = { Icon(MeloIcons.SignalCellularAlt, null, tint = MaterialTheme.colorScheme.secondary) },
            )
        }
        SettingsSection(title = stringResource(R.string.settings_section_cache)) {
            SettingsItem(
                title = stringResource(R.string.audio_cache_title),
                subtitle = stringResource(R.string.audio_cache_usage, formatSize(audioBytes), formatSize(settings.audioCacheLimitMb * 1024L * 1024L)),
                leadingIcon = { Icon(MeloIcons.LibraryMusic, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { navController.navigateSafely(Screen.AudioCache.route) },
                trailingIcon = { SettingsChevron() },
            )
            ActionSettingsItem(
                title = stringResource(R.string.catalog_cache_title),
                subtitle = stringResource(R.string.catalog_cache_subtitle, formatSize(catalogBytes)),
                icon = { Icon(MeloIcons.CloudOff, null, tint = MaterialTheme.colorScheme.secondary) },
                primaryActionLabel = stringResource(R.string.common_clear),
                onPrimaryAction = {
                    scope.launch {
                        withContext(Dispatchers.IO) { model.ui.clearCatalog() }
                        revision++
                    }
                },
            )
            ActionSettingsItem(
                title = stringResource(R.string.settings_cache_images_title),
                subtitle = formatSize(imageBytes),
                icon = { Icon(MeloIcons.Image, null, tint = MaterialTheme.colorScheme.secondary) },
                primaryActionLabel = stringResource(R.string.common_clear),
                onPrimaryAction = {
                    scope.launch {
                        withContext(Dispatchers.IO) { context.imageLoader.diskCache?.clear() }
                        context.imageLoader.memoryCache?.clear()
                        revision++
                    }
                },
            )
            ActionSettingsItem(
                title = stringResource(R.string.settings_cache_lyrics_title),
                subtitle = stringResource(R.string.settings_cache_lyrics_subtitle),
                icon = { Icon(meloPainter(R.drawable.rounded_lyrics_24), null, tint = MaterialTheme.colorScheme.secondary) },
                primaryActionLabel = stringResource(R.string.common_clear),
                onPrimaryAction = { model.ui.clearSavedLyrics() },
            )
        }
    }
    if (confirmClearDownloads) SettingsConfirmDialog(
        title = stringResource(R.string.settings_downloads_clear_title),
        text = stringResource(R.string.settings_downloads_clear_text, downloads.size, formatSize(downloadBytes)),
        confirm = stringResource(R.string.settings_downloads_clear_action),
        onConfirm = { model.ui.removeAllDownloads() },
        onDismiss = { confirmClearDownloads = false },
    )
}

@Composable
private fun DiagnosticsSettings(model: MeloModel, navController: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableLongStateOf(0L) }
    LaunchedEffect(revision) { report = null; report = model.diagnosticReport() }
    val copied = stringResource(R.string.diagnostics_copied)
    val chooser = stringResource(R.string.diagnostics_share_action)
    SettingsScaffold(stringResource(R.string.diagnostics_title), navController) {
        SettingsSearchable {
            Text(stringResource(R.string.diagnostics_description), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = MeloLayout.PageGutter))
        }
        `in`.melo.presentation.components.MeloGroupedList {
        ActionSettingsItem(
            title = stringResource(R.string.diagnostics_send_title),
            subtitle = stringResource(R.string.diagnostics_send_subtitle),
            icon = { Icon(MeloIcons.BugReport, null, tint = MaterialTheme.colorScheme.secondary) },
            primaryActionLabel = stringResource(R.string.diagnostics_share_action),
            onPrimaryAction = {
                val text = report ?: return@ActionSettingsItem
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "Melo diagnostic report")
                    .putExtra(android.content.Intent.EXTRA_TEXT, text)
                context.startActivity(android.content.Intent.createChooser(send, chooser))
            },
            secondaryActionLabel = stringResource(R.string.diagnostics_copy_action),
            onSecondaryAction = {
                val text = report ?: return@ActionSettingsItem
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("Melo diagnostic report", text))
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            },
            enabled = report != null,
        )
        ActionSettingsItem(
            title = stringResource(R.string.diagnostics_clear_title),
            subtitle = stringResource(R.string.diagnostics_clear_subtitle),
            icon = { Icon(MeloIcons.Restore, null, tint = MaterialTheme.colorScheme.secondary) },
            primaryActionLabel = stringResource(R.string.diagnostics_clear_action),
            onPrimaryAction = { scope.launch { model.clearDiagnostics(); revision++ } },
        )
        }
        if (settingsShown()) MeloCard(color = `in`.melo.presentation.components.pageCardColor(MaterialTheme.colorScheme.surfaceContainer), shape = MeloLayout.CardShape, modifier = Modifier.fillMaxWidth()) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(report ?: stringResource(R.string.diagnostics_loading), modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }
}

/** Your data: backing it up and bringing it back, then what Melo may share about how it is used. */
@Composable
private fun DataSettings(model: MeloModel, navController: NavHostController) {
    val context = LocalContext.current
    val settings by model.ui.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val exported = stringResource(R.string.backup_exported)
    val restored = stringResource(R.string.backup_restored)
    val failed = stringResource(R.string.backup_failed)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                val content = model.ui.exportBackup()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) } }
            }.isSuccess
            Toast.makeText(context, if (ok) exported else failed, Toast.LENGTH_SHORT).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                val content = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }
                model.ui.restoreBackup(checkNotNull(content))
            }.isSuccess
            Toast.makeText(context, if (ok) restored else failed, Toast.LENGTH_SHORT).show()
        }
    }
    SettingsScaffold(stringResource(R.string.settings_data_title), navController) {
        SettingsSection(title = stringResource(R.string.settings_category_backup_title)) {
        ActionSettingsItem(
            title = stringResource(R.string.settings_export_backup_title),
            subtitle = stringResource(R.string.backup_export_subtitle),
            icon = { Icon(meloPainter(R.drawable.outline_save_24), null, tint = MaterialTheme.colorScheme.secondary) },
            primaryActionLabel = stringResource(R.string.backup_export_action),
            onPrimaryAction = { exportLauncher.launch("melo-backup.json") },
        )
        ActionSettingsItem(
            title = stringResource(R.string.settings_import_backup_title),
            subtitle = stringResource(R.string.backup_import_subtitle),
            icon = { Icon(MeloIcons.Restore, null, tint = MaterialTheme.colorScheme.secondary) },
            primaryActionLabel = stringResource(R.string.backup_import_action),
            onPrimaryAction = { importLauncher.launch(arrayOf("application/json")) },
        )
        }
        SettingsSection(title = stringResource(R.string.settings_privacy_title)) {
            SwitchSettingItem(
                title = stringResource(R.string.settings_analytics_title),
                subtitle = stringResource(R.string.settings_analytics_subtitle),
                checked = settings.analyticsEnabled,
                onCheckedChange = { enabled ->
                    model.ui.updateSettings { it.copy(analyticsEnabled = enabled) }
                    UsageAnalytics.setEnabled(context, enabled)
                },
                leadingIcon = { Icon(MeloIcons.Lock, null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(
                title = stringResource(R.string.settings_crash_reports_title),
                subtitle = stringResource(R.string.settings_crash_reports_subtitle),
                checked = settings.crashReportsEnabled,
                onCheckedChange = { enabled ->
                    model.ui.updateSettings { it.copy(crashReportsEnabled = enabled) }
                    `in`.melo.data.CrashReporting.setEnabled(enabled)
                },
                leadingIcon = { Icon(MeloIcons.Lock, null, tint = MaterialTheme.colorScheme.secondary) },
            )
        }
        SettingsSearchable(stringResource(R.string.settings_privacy_title), stringResource(R.string.privacy_policy_link)) { PrivacyPolicyLink() }
    }
}

/**
 * Both accounts first, each with its picture, then how links open, then the ways out at the end,
 * in red and each confirmed, as a phone's account page does.
 */
@Composable
private fun AccountSettings(model: MeloModel, navController: NavHostController) {
    val context = LocalContext.current
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val google by model.youTubeAccount.collectAsStateWithLifecycle()
    val googleAccounts by model.youTubeAccounts.collectAsStateWithLifecycle()
    val activeGoogle by model.youTubeActiveAccount.collectAsStateWithLifecycle()
    val spotifyProfile by model.spotifyAccountProfile.collectAsStateWithLifecycle()
    var confirmSpotify by remember { mutableStateOf(false) }
    var confirmGoogle by remember { mutableStateOf(false) }
    var forgetGoogle by remember { mutableStateOf<`in`.melo.data.youtube.YouTubeSavedAccount?>(null) }
    SettingsScaffold(stringResource(R.string.settings_accounts_title), navController) {
        `in`.melo.presentation.components.MeloGroupedList {
            if (discovery.spotifyEnabled) SettingsAccountRow(
                title = spotifyProfile?.displayName ?: stringResource(R.string.search_source_spotify),
                subtitle = stringResource(R.string.search_source_spotify),
                picture = { AccountPicture(spotifyProfile?.imageUrl) },
                onClick = null,
                trailing = { Icon(meloPainter(R.drawable.ic_source_spotify), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            ) else SettingsItem(
                title = stringResource(R.string.settings_account_signin_title),
                subtitle = stringResource(R.string.settings_account_signin_subtitle),
                leadingIcon = { Icon(meloPainter(R.drawable.ic_source_spotify), null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { model.showSignIn() },
                trailingIcon = { SettingsChevron() },
            )
            val account = google
            if (account != null && googleAccounts.isEmpty()) SettingsAccountRow(
                title = account.name,
                subtitle = account.handle.ifBlank { stringResource(R.string.search_source_youtube) },
                picture = { AccountPicture(account.photoUrl) },
                onClick = { model.refreshYouTubeLibrary() },
                trailing = { Icon(meloPainter(R.drawable.ic_source_youtube_music), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            ) else if (googleAccounts.isEmpty()) SettingsItem(
                title = stringResource(R.string.google_connect_title),
                subtitle = stringResource(R.string.google_connect_subtitle),
                leadingIcon = { Icon(meloPainter(R.drawable.ic_source_youtube_music), null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { navController.navigateSafely(Screen.GoogleSignIn.route) },
                trailingIcon = { SettingsChevron() },
            )
        }
        // Every Google account kept on this device: a tap puts one in use, the cross forgets it.
        if (googleAccounts.isNotEmpty()) SettingsSection(title = stringResource(R.string.google_accounts_section), footer = stringResource(R.string.google_accounts_footer)) {
            googleAccounts.forEach { saved ->
                val inUse = saved.id == activeGoogle
                SettingsAccountRow(
                    title = saved.info.name,
                    subtitle = if (inUse) stringResource(R.string.google_account_in_use) else saved.info.handle.ifBlank { stringResource(R.string.search_source_youtube) },
                    picture = { AccountPicture(saved.info.photoUrl) },
                    onClick = { model.switchGoogle(saved.id) },
                    trailing = {
                        if (inUse) Icon(MeloIcons.Check, stringResource(R.string.google_account_in_use), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        else androidx.compose.material3.IconButton(onClick = { forgetGoogle = saved }) {
                            Icon(MeloIcons.Close, stringResource(R.string.google_forget_action), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
            SettingsItem(
                title = stringResource(R.string.google_add_account),
                subtitle = stringResource(R.string.google_add_account_subtitle),
                leadingIcon = { Icon(MeloIcons.Add, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { navController.navigateSafely(Screen.GoogleSignIn.route) },
                trailingIcon = { SettingsChevron() },
            )
        }
        SettingsSection(title = stringResource(R.string.settings_section_links), footer = stringResource(R.string.settings_spotify_links_subtitle)) {
            SettingsItem(
                title = stringResource(R.string.settings_spotify_links_title),
                subtitle = "",
                leadingIcon = { Icon(MeloIcons.Link, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = {
                    val packageUri = Uri.fromParts("package", context.packageName, null)
                    val preferredLinks = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, packageUri)
                    } else {
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                    }
                    try {
                        context.startActivity(preferredLinks)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
                    }
                },
                trailingIcon = { SettingsChevron() },
            )
        }
        if (discovery.spotifyEnabled || google != null) `in`.melo.presentation.components.MeloGroupedList {
            if (discovery.spotifyEnabled) SettingsDestructiveRow(stringResource(R.string.settings_logout_spotify)) { confirmSpotify = true }
            if (google != null) SettingsDestructiveRow(stringResource(R.string.google_disconnect_title)) { confirmGoogle = true }
        }
    }
    if (confirmSpotify) SettingsConfirmDialog(
        title = stringResource(R.string.settings_logout_confirm),
        text = stringResource(R.string.settings_logout_subtitle),
        confirm = stringResource(R.string.settings_logout_title),
        onConfirm = { model.disconnectSpotify() },
        onDismiss = { confirmSpotify = false },
    )
    if (confirmGoogle) SettingsConfirmDialog(
        title = stringResource(R.string.google_disconnect_confirm),
        text = stringResource(R.string.google_disconnect_subtitle),
        confirm = stringResource(R.string.google_disconnect_action),
        onConfirm = { model.disconnectGoogle() },
        onDismiss = { confirmGoogle = false },
    )
    forgetGoogle?.let { saved ->
        SettingsConfirmDialog(
            title = stringResource(R.string.google_forget_confirm, saved.info.name),
            text = stringResource(R.string.google_disconnect_subtitle),
            confirm = stringResource(R.string.google_disconnect_action),
            onConfirm = { model.forgetGoogle(saved.id) },
            onDismiss = { forgetGoogle = null },
        )
    }
}

/** The home screen's look. Its shelves are ordered, shown and laid out from Customize For You. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun HomeSettings(model: MeloModel, navController: NavHostController) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    SettingsScaffold(stringResource(R.string.settings_home_title), navController) {
        SettingsSection(title = stringResource(R.string.settings_section_home_style)) {
            SwitchSettingItem(stringResource(R.string.home_gradients_setting), stringResource(R.string.home_gradients_setting_subtitle), s.homeGradients, { v -> model.ui.updateSettings { it.copy(homeGradients = v) } }, leadingIcon = { Icon(MeloIcons.Style, null, tint = MaterialTheme.colorScheme.secondary) })
            ThemeSelectorItem(
                label = stringResource(R.string.settings_collage_pattern_title),
                description = stringResource(R.string.settings_collage_pattern_subtitle),
                options = CollagePattern.entries.associate { it.storageKey to it.label },
                selectedKey = s.collagePattern,
                onSelectionChanged = { key -> model.ui.updateSettings { it.copy(collagePattern = key) } },
                leadingIcon = { Icon(meloPainter(R.drawable.rounded_view_column_24), null, tint = MaterialTheme.colorScheme.secondary) },
            )
            SwitchSettingItem(stringResource(R.string.settings_auto_rotate_patterns_title), stringResource(R.string.settings_auto_rotate_patterns_subtitle), s.collageAutoRotate, { v -> model.ui.updateSettings { it.copy(collageAutoRotate = v) } }, leadingIcon = { Icon(meloPainter(R.drawable.rounded_shuffle_24), null, tint = MaterialTheme.colorScheme.secondary) })
        }
        if (settingsShown(stringResource(R.string.shelf_reset))) MeloButton(
            text = stringResource(R.string.shelf_reset),
            onClick = { model.ui.updateSettings { it.copy(homeShelves = "") } },
            modifier = Modifier.fillMaxWidth(),
            size = MeloButtonSize.Medium,
            style = MeloButtonStyle.Text,
        )
    }
}

/** Which buttons album and playlist pages show in their bar, in which order; the others go to the ⋮ menu. */
@Composable
private fun PageActionsSettings(model: MeloModel, navController: NavHostController) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    SettingsScaffold(stringResource(R.string.settings_pages_title), navController) {
        SwitchSettingItem(
            title = stringResource(R.string.settings_pages_tint_title),
            subtitle = stringResource(R.string.settings_pages_tint_subtitle),
            checked = s.detailPageTint,
            onCheckedChange = { value -> model.ui.updateSettings { it.copy(detailPageTint = value) } },
            leadingIcon = { Icon(MeloIcons.Palette, null, tint = MaterialTheme.colorScheme.secondary) },
        )
        SwitchSettingItem(
            title = stringResource(R.string.settings_full_screen_detail_cover_title),
            subtitle = stringResource(R.string.settings_full_screen_detail_cover_subtitle),
            checked = s.fullScreenDetailCover,
            onCheckedChange = { value -> model.ui.updateSettings { it.copy(fullScreenDetailCover = value) } },
            leadingIcon = { Icon(meloPainter(R.drawable.rounded_fullscreen_24), null, tint = MaterialTheme.colorScheme.secondary) },
        )
        if (settingsShown()) Text(stringResource(R.string.settings_pages_description), Modifier.padding(horizontal = MeloLayout.PageGutter),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(`in`.melo.data.preferences.DetailPage.ALBUM to R.string.settings_pages_album,
            `in`.melo.data.preferences.DetailPage.PLAYLIST to R.string.settings_pages_playlist).forEach { (page, title) ->
            val slots = s.actions(page)
            fun save(list: List<`in`.melo.data.preferences.ActionSlot>) = model.ui.updateSettings {
                val encoded = `in`.melo.data.preferences.DetailActions.encode(list)
                if (page == `in`.melo.data.preferences.DetailPage.ALBUM) it.copy(albumActions = encoded) else it.copy(playlistActions = encoded)
            }
            fun move(from: Int, to: Int) { if (to in slots.indices) save(slots.toMutableList().apply { add(to, removeAt(from)) }) }
            SettingsSection(title = stringResource(title), icon = {}) {
            slots.forEachIndexed { index, slot ->
                if (settingsShown(actionName(slot.action))) MeloCard(color = `in`.melo.presentation.components.pageCardColor(MaterialTheme.colorScheme.surfaceContainer), shape = MeloLayout.PanelShape, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(actionName(slot.action), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(if (slot.shown) R.string.settings_pages_in_bar else R.string.settings_pages_in_menu),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        MeloIconButton(MeloIcons.KeyboardArrowUp, stringResource(R.string.shelf_move_up),
                            onClick = { move(index, index - 1) }, enabled = index > 0)
                        MeloIconButton(MeloIcons.KeyboardArrowDown, stringResource(R.string.shelf_move_down),
                            onClick = { move(index, index + 1) }, enabled = index < slots.lastIndex)
                        MeloSwitch(slot.shown, { shown -> save(slots.mapIndexed { i, it -> if (i == index) it.copy(shown = shown) else it }) })
                    }
                }
            }
            }
        }
        if (settingsShown(stringResource(R.string.settings_pages_reset))) MeloButton(
            text = stringResource(R.string.settings_pages_reset),
            onClick = { model.ui.updateSettings { it.copy(albumActions = "", playlistActions = "") } },
            modifier = Modifier.fillMaxWidth(),
            size = MeloButtonSize.Medium,
            style = MeloButtonStyle.Text,
        )
    }
}

/** The Glass style's options. Each slider is saved when the finger lifts, so a drag is one write. */
@Composable
private fun GlassOptionSliders(s: AppSettings, change: (AppSettings.() -> AppSettings) -> Unit) {
    var transparency by remember(s.glassTransparency) { mutableFloatStateOf(s.glassTransparency) }
    var blur by remember(s.glassBlur) { mutableFloatStateOf(s.glassBlur) }
    var saturation by remember(s.glassSaturation) { mutableFloatStateOf(s.glassSaturation) }
    SliderSettingsItem(
        label = stringResource(R.string.settings_glass_transparency),
        value = transparency, valueRange = 0f..1f, steps = 0,
        onValueChange = { transparency = it },
        onValueChangeFinished = { change { copy(glassTransparency = transparency) } },
        valueText = { "${(it * 100).roundToInt()}%" },
    )
    SliderSettingsItem(
        label = stringResource(R.string.settings_glass_blur),
        value = blur, valueRange = 0f..`in`.melo.ui.glass.MeloSurfaceOptions.MAX_BLUR, steps = 0,
        onValueChange = { blur = it },
        onValueChangeFinished = { change { copy(glassBlur = blur) } },
        valueText = { "${it.roundToInt()} dp" },
    )
    SliderSettingsItem(
        label = stringResource(R.string.settings_glass_saturation),
        value = saturation, valueRange = 0f..`in`.melo.ui.glass.MeloSurfaceOptions.MAX_SATURATION, steps = 0,
        onValueChange = { saturation = it },
        onValueChangeFinished = { change { copy(glassSaturation = saturation) } },
        valueText = { "${(it * 100).roundToInt()}%" },
    )
    // The glass tint and tint darkness.
    ThemeSelectorItem(
        label = stringResource(R.string.settings_glass_tint),
        description = stringResource(R.string.settings_glass_tint_subtitle),
        options = mapOf(
            `in`.melo.ui.glass.MeloGlassTint.SONG.key to stringResource(R.string.settings_glass_tint_song),
            `in`.melo.ui.glass.MeloGlassTint.WHITE.key to stringResource(R.string.settings_glass_tint_white),
            `in`.melo.ui.glass.MeloGlassTint.BLACK.key to stringResource(R.string.settings_glass_tint_black),
            `in`.melo.ui.glass.MeloGlassTint.BLUE.key to stringResource(R.string.settings_glass_tint_blue),
            `in`.melo.ui.glass.MeloGlassTint.PURPLE.key to stringResource(R.string.settings_glass_tint_purple),
            `in`.melo.ui.glass.MeloGlassTint.PINK.key to stringResource(R.string.settings_glass_tint_pink),
            `in`.melo.ui.glass.MeloGlassTint.ORANGE.key to stringResource(R.string.settings_glass_tint_orange),
            `in`.melo.ui.glass.MeloGlassTint.GREEN.key to stringResource(R.string.settings_glass_tint_green),
        ),
        selectedKey = s.glassTint,
        onSelectionChanged = { key -> change { copy(glassTint = key) } },
        leadingIcon = { Icon(MeloIcons.Palette, null, tint = MaterialTheme.colorScheme.secondary) },
    )
    var darkness by remember(s.glassTintDarkness) { mutableFloatStateOf(s.glassTintDarkness) }
    SliderSettingsItem(
        label = stringResource(R.string.settings_glass_tint_darkness),
        value = darkness, valueRange = 0f..1f, steps = 0,
        onValueChange = { darkness = it },
        onValueChangeFinished = { change { copy(glassTintDarkness = darkness) } },
        valueText = { "${(it * 100).roundToInt()}%" },
    )
}


/**
 * Bit-perfect output: the mode and what it is doing now, then the DAC's own volume and what to do
 * with a DAC that cannot take a track as it is. Turning a mode on asks first, since the DAC then
 * gets the music at full scale.
 */
@Composable
private fun BitPerfectSettingItems(s: AppSettings, update: (AppSettings.() -> AppSettings) -> Unit) {
    val mode = BitPerfectMode.of(s.bitPerfectMode)
    val status by BitPerfectOutput.status.collectAsStateWithLifecycle()
    val ready by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val dacVolume by BitPerfectOutput.hardwareVolume.collectAsStateWithLifecycle()
    var showModes by remember { mutableStateOf(false) }
    var confirmMode by remember { mutableStateOf<BitPerfectMode?>(null) }
    var confirmFixedVolume by remember { mutableStateOf(false) }

    SettingsItem(
        title = stringResource(R.string.bit_perfect_output),
        subtitle = bitPerfectSubtitle(mode, status),
        leadingIcon = { Icon(MeloIcons.Speaker, null, tint = MaterialTheme.colorScheme.secondary) },
        onClick = { showModes = true },
        trailingIcon = {
            Text(
                text = mode.label(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
            SettingsChevron()
        },
    )
    // The DAC's own attenuator: the only volume direct USB has, since nothing upstream may scale a sample.
    dacVolume?.takeIf { it.available }?.let { volume ->
        var db by remember(volume.currentDb) { mutableFloatStateOf(volume.currentDb.toFloat()) }
        SliderSettingsItem(
            label = stringResource(R.string.dac_volume),
            value = db, valueRange = volume.minDb.toFloat()..volume.maxDb.toFloat(), steps = 0,
            onValueChange = {
                db = it
                BitPerfectOutput.setHardwareVolume(it.toDouble())
            },
            valueText = { "%.1f dB".format(it) },
        )
    }
    if (mode == BitPerfectMode.USB_DIRECT) {
        SwitchSettingItem(
            stringResource(R.string.usb_allow_fixed_volume), stringResource(R.string.usb_allow_fixed_volume_subtitle),
            s.usbAllowFixedVolume,
            { on -> if (on) confirmFixedVolume = true else update { copy(usbAllowFixedVolume = false) } },
            leadingIcon = { Icon(MeloIcons.VolumeUp, null, tint = MaterialTheme.colorScheme.secondary) },
        )
    }
    if (mode != BitPerfectMode.OFF && mode.isSupported) {
        SwitchSettingItem(
            stringResource(R.string.convert_for_limited_dac), stringResource(R.string.convert_for_limited_dac_subtitle),
            s.convertForLimitedDac,
            { on -> update { copy(convertForLimitedDac = on) } },
            leadingIcon = { Icon(MeloIcons.Tune, null, tint = MaterialTheme.colorScheme.secondary) },
        )
    }
    if (ready && settingsShown(stringResource(R.string.bit_perfect_output))) {
        Text(
            stringResource(R.string.bit_perfect_bypassed_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = MeloLayout.PageGutter, vertical = MeloLayout.Space2),
        )
    }

    if (showModes) {
        SettingsOptionsSheet(
            title = stringResource(R.string.bit_perfect_output),
            note = stringResource(R.string.bit_perfect_sheet_warning),
            options = BitPerfectMode.entries.associate { it.name to it.label() },
            details = BitPerfectMode.entries.associate { it.name to it.description() },
            selectedKey = mode.name,
            onSelect = { key ->
                val chosen = BitPerfectMode.of(key)
                if (chosen.isSupported) {
                    showModes = false
                    // Leaving the mode needs no warning; entering it hands volume to the DAC, at full scale.
                    when {
                        chosen == mode -> Unit
                        chosen == BitPerfectMode.OFF -> update { copy(bitPerfectMode = chosen.name) }
                        else -> confirmMode = chosen
                    }
                }
            },
            onDismiss = { showModes = false },
        )
    }
    confirmMode?.let { chosen ->
        BitPerfectConfirm(
            title = stringResource(R.string.bit_perfect_confirm_title),
            message = stringResource(R.string.bit_perfect_confirm_message),
            onConfirm = {
                update { copy(bitPerfectMode = chosen.name) }
                confirmMode = null
            },
            onDismiss = { confirmMode = null },
        )
    }
    if (confirmFixedVolume) {
        BitPerfectConfirm(
            title = stringResource(R.string.usb_allow_fixed_volume_confirm_title),
            message = stringResource(R.string.usb_allow_fixed_volume_confirm_message),
            onConfirm = {
                update { copy(usbAllowFixedVolume = true) }
                confirmFixedVolume = false
            },
            onDismiss = { confirmFixedVolume = false },
        )
    }
}

@Composable
private fun BitPerfectConfirm(title: String, message: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    `in`.melo.ui.glass.MeloAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            MeloButton(
                text = stringResource(R.string.bit_perfect_enable), onClick = onConfirm,
                size = MeloButtonSize.Medium, style = MeloButtonStyle.Text,
            )
        },
        dismissButton = {
            MeloButton(
                text = stringResource(R.string.common_cancel), onClick = onDismiss,
                size = MeloButtonSize.Medium, style = MeloButtonStyle.Text,
            )
        },
    )
}

@Composable
private fun BitPerfectMode.label(): String = stringResource(
    when (this) {
        BitPerfectMode.OFF -> R.string.bit_perfect_mode_off
        BitPerfectMode.USB_ANDROID -> R.string.bit_perfect_mode_usb_android
        BitPerfectMode.DAP_EXCLUSIVE -> R.string.bit_perfect_mode_dap_exclusive
        BitPerfectMode.USB_DIRECT -> R.string.bit_perfect_mode_usb_direct
    },
)

@Composable
private fun BitPerfectMode.description(): String = stringResource(
    when {
        this == BitPerfectMode.USB_ANDROID && !isSupported -> R.string.bit_perfect_requires_android_14
        this == BitPerfectMode.DAP_EXCLUSIVE && !isSupported -> R.string.bit_perfect_requires_android_8_1
        this == BitPerfectMode.OFF -> R.string.bit_perfect_mode_off_subtitle
        this == BitPerfectMode.USB_ANDROID -> R.string.bit_perfect_mode_usb_android_subtitle
        this == BitPerfectMode.USB_DIRECT -> R.string.bit_perfect_mode_usb_direct_subtitle
        else -> R.string.bit_perfect_mode_dap_exclusive_subtitle
    },
)

/** What the output is doing now, rather than what was asked of it: a mode can be on while the track still goes through the mixer. */
@Composable
private fun bitPerfectSubtitle(mode: BitPerfectMode, status: BitPerfectOutput.Status): String = when {
    mode == BitPerfectMode.OFF || !mode.isSupported -> mode.description()
    status.active && status.dacLimited -> stringResource(
        R.string.bit_perfect_status_dac_limited,
        status.deviceName.orEmpty(), "%.1f".format(status.sampleRateHz / 1000.0), status.outputBits,
    )
    status.active && !status.exact -> stringResource(R.string.bit_perfect_status_inexact, status.deviceName.orEmpty())
    status.active -> stringResource(
        R.string.bit_perfect_status_active,
        status.deviceName.orEmpty(), "%.1f".format(status.sampleRateHz / 1000.0), status.outputBits,
    )
    status.fallbackReason != null -> stringResource(R.string.bit_perfect_status_unavailable, status.fallbackReason)
    else -> stringResource(R.string.bit_perfect_status_waiting)
}

/**
 * How one track hands over to the next: a plain crossfade of a chosen length, or AutoMix,
 * which times and blends each transition from the tracks and replaces the slider while on.
 * AutoMix's models live outside the APK; their row fetches, retries or deletes them.
 */
@Composable
private fun TransitionSettings(model: MeloModel) {
    val s by model.ui.settings.collectAsStateWithLifecycle()
    val save = model.ui::updateSettings
    val models by `in`.melo.playback.smart.AutomixModels.state.collectAsStateWithLifecycle()
    var confirmDeleteModel by remember { mutableStateOf(false) }
    val modelMb = (`in`.melo.playback.smart.AutomixModels.totalBytes / 1_000_000).toInt()
    SettingsSection(title = stringResource(R.string.settings_section_transitions)) {
        if (!s.automixEnabled) {
            var seconds by remember(s.crossfadeSeconds) { mutableFloatStateOf(s.crossfadeSeconds.toFloat()) }
            val off = stringResource(R.string.settings_crossfade_off)
            SliderSettingsItem(
                label = stringResource(R.string.settings_crossfade_title),
                value = seconds,
                valueRange = 0f..`in`.melo.data.settings.MixSettings.MAX_CROSSFADE_SECONDS.toFloat(),
                steps = `in`.melo.data.settings.MixSettings.MAX_CROSSFADE_SECONDS - 1,
                onValueChange = { seconds = it },
                onValueChangeFinished = { save { it.copy(crossfadeSeconds = seconds.roundToInt()) } },
                valueText = { v -> if (v.roundToInt() == 0) off else "${v.roundToInt()} s" },
            )
        }
        SwitchSettingItem(
            stringResource(R.string.settings_automix_title),
            stringResource(if (s.automixEnabled) R.string.settings_automix_on_subtitle else R.string.settings_automix_off_subtitle),
            s.automixEnabled,
            { v -> save { it.copy(automixEnabled = v) } },
            leadingIcon = { Icon(MeloIcons.Shuffle, null, tint = MaterialTheme.colorScheme.secondary) },
        )
        val modelTitle = stringResource(R.string.settings_automix_model_title)
        when (val state = models) {
            is `in`.melo.playback.smart.AutomixModels.State.Downloading -> SettingsItem(
                title = modelTitle,
                subtitle = stringResource(R.string.settings_automix_model_downloading, modelMb, (state.fraction * 100).toInt()),
                leadingIcon = { Icon(MeloIcons.Download, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = {},
            )
            `in`.melo.playback.smart.AutomixModels.State.Failed -> SettingsItem(
                title = modelTitle,
                subtitle = stringResource(R.string.settings_automix_model_failed),
                leadingIcon = { Icon(MeloIcons.Download, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { Text(stringResource(R.string.settings_automix_model_retry), color = MaterialTheme.colorScheme.primary) },
                onClick = { `in`.melo.playback.smart.AutomixModels.download() },
            )
            `in`.melo.playback.smart.AutomixModels.State.Ready -> SettingsItem(
                title = modelTitle,
                subtitle = stringResource(R.string.settings_automix_model_ready, modelMb),
                leadingIcon = { Icon(MeloIcons.Downloaded, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { Text(stringResource(R.string.settings_automix_model_delete), color = SettingsDestructiveRed) },
                onClick = { confirmDeleteModel = true },
            )
            `in`.melo.playback.smart.AutomixModels.State.Missing -> SettingsItem(
                title = modelTitle,
                subtitle = stringResource(R.string.settings_automix_model_missing),
                leadingIcon = { Icon(MeloIcons.Download, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { Text(stringResource(R.string.settings_automix_model_download, modelMb), color = MaterialTheme.colorScheme.primary) },
                onClick = { `in`.melo.playback.smart.AutomixModels.download() },
            )
        }
        ThemeSelectorItem(
            label = stringResource(R.string.settings_automix_performance_title),
            description = stringResource(R.string.settings_automix_performance_description),
            options = mapOf(
                "EFFICIENT" to stringResource(R.string.settings_automix_mode_efficient),
                "BALANCED" to stringResource(R.string.settings_automix_mode_balanced),
                "PERFORMANCE" to stringResource(R.string.settings_automix_mode_performance),
            ),
            selectedKey = s.automixPerformance,
            onSelectionChanged = { key -> save { it.copy(automixPerformance = key) } },
            leadingIcon = { Icon(MeloIcons.Tune, null, tint = MaterialTheme.colorScheme.secondary) },
        )
    }
    if (confirmDeleteModel) SettingsConfirmDialog(
        title = stringResource(R.string.settings_automix_model_delete_title),
        text = stringResource(R.string.settings_automix_model_delete_text, modelMb),
        confirm = stringResource(R.string.settings_automix_model_delete),
        onConfirm = {
            // The models are AutoMix's: without them it is off, and turning it on fetches them again.
            save { it.copy(automixEnabled = false) }
            `in`.melo.playback.smart.AutomixModels.delete()
        },
        onDismiss = { confirmDeleteModel = false },
    )
}
