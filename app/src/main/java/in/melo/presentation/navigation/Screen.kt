/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.navigation

import androidx.compose.runtime.Immutable
import java.net.URLEncoder

@Immutable
sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Explore : Screen("explore")
    object Search : Screen("search")
    object Library : Screen("library")
    object Podcasts : Screen("podcasts")
    object PodcastDetail : Screen("podcast_detail/{browseId}") {
        fun createRoute(browseId: String) = "podcast_detail/${URLEncoder.encode(browseId, "UTF-8")}"
    }
    object Audiobooks : Screen("audiobooks")
    object AudiobookDetail : Screen("audiobook/{bookId}") {
        fun createRoute(bookId: String) = "audiobook/${URLEncoder.encode(bookId, "UTF-8")}"
    }
    object Settings : Screen("settings")
    object Equalizer : Screen("equalizer")
    object History : Screen("history")
    object GoogleSignIn : Screen("google_sign_in")
    object DiscordLogin : Screen("discord_login")
    object Convert : Screen("convert/{playlistId}/{target}") {
        fun createRoute(playlistId: String, target: String) = "convert/${URLEncoder.encode(playlistId, "UTF-8")}/$target"
    }
    object AudioCache : Screen("settings_audio_cache")
    object DownloadedSongs : Screen("settings_downloaded_songs")
    object SettingsCategory : Screen("settings_category/{categoryId}") {
        fun createRoute(categoryId: String) = "settings_category/$categoryId"
    }
    object PlaylistDetail : Screen("playlist_detail/{playlistId}") {
        fun createRoute(playlistId: String) = "playlist_detail/${URLEncoder.encode(playlistId, "UTF-8")}"
    }
    object AlbumDetail : Screen("album_detail/{albumId}") {
        fun createRoute(albumId: Long) = "album_detail/$albumId"
    }
    object ArtistDetail : Screen("artist_detail/{artistId}") {
        fun createRoute(artistId: Long) = "artist_detail/$artistId"
    }
}
