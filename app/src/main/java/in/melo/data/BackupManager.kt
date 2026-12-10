/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import android.util.Base64
import `in`.melo.data.addons.AddonStore
import `in`.melo.data.librivox.AudiobookProgress
import `in`.melo.data.preferences.AppSettings
import `in`.melo.data.preferences.SettingsStore
import `in`.melo.playback.equalizerDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a backup holds: settings, pins, local playlists with their cover pictures, search history,
 * equalizer, the Library's arrangement, liked YouTube Music tracks and followed artists, add-ons,
 * listening history and the places kept in audiobooks. Sections a backup lacks leave this phone's
 * as they are. It never holds an account's session (Spotify, YouTube, Discord, scrobbling), nor
 * any audio.
 */
class BackupManager(
    context: Context,
    private val pins: PinnedStore,
    private val playlists: LocalPlaylistStore,
    /** Playlist order, source filters, excluded folders, hidden songs and folder playlists. */
    private val library: LibraryPrefsStore? = null,
    /** The YouTube Music tracks liked and artists followed on this device, and a way to put them back. */
    private val deviceLikes: DeviceLikes? = null,
    private val history: ListeningHistoryStore? = null,
) {
    /** Liked tracks and followed artists kept on the device alone. */
    class DeviceLikes(
        val read: () -> Pair<List<Music>, List<Music>>,
        val write: (likes: List<Music>, artists: List<Music>) -> Unit,
    )

    private val app = context.applicationContext
    private val settings = SettingsStore.get(app)

    private val coverDirectory get() = File(app.filesDir, "playlist-covers")

    suspend fun export(searchHistory: List<Music>): String = withContext(Dispatchers.IO) {
        val equalizer = JSONObject()
        app.equalizerDataStore.data.first().asMap().forEach { (key, value) ->
            equalizer.put(key.name, JSONObject().put("type", value::class.java.simpleName).put("value", value.toString()))
        }
        val exportSettings = settings.settings.value.toJson().apply { remove("analyticsEnabled"); remove("crashReportsEnabled") }
        val localPlaylists = playlists.playlists.value
        val covers = JSONObject().apply {
            readOwnCovers(localPlaylists, coverDirectory).forEach { (id, bytes) -> put(id, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
        }
        JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("settings", exportSettings)
            .put("pins", JSONArray(encodePins(pins.pins.value)))
            .put("localPlaylists", JSONArray(encodeLocalPlaylists(localPlaylists)))
            .put("playlistCovers", covers)
            .put("searchHistory", JSONArray(encodePins(searchHistory)))
            .put("equalizer", equalizer)
            .apply { library?.let { put("library", JSONObject(encodeLibraryPrefs(it.prefs.value))) } }
            .apply {
                deviceLikes?.read?.invoke()?.let { (likes, artists) ->
                    put("youTubeLikes", JSONArray(encodePins(likes))).put("youTubeArtists", JSONArray(encodePins(artists)))
                }
                put("addons", JSONArray(AddonStore.get(app).exportJson()))
                put("audiobooks", JSONArray(AudiobookProgress.exportJson(app)))
                history?.let { put("listeningHistory", it.exportJson()) }
            }
            .toString(2)
    }

    /** Validates the whole file before changing anything. Returns the search history to restore. */
    suspend fun restore(content: String): List<Music> = withContext(Dispatchers.IO) {
        val root = JSONObject(content)
        require(root.optString("format") == FORMAT) { "Not a Melo backup" }
        // A backup must not silently change this installation's privacy choices.
        val restoredSettings = AppSettings.fromJson(root.getJSONObject("settings"))
            .copy(
                analyticsEnabled = settings.settings.value.analyticsEnabled,
                crashReportsEnabled = settings.settings.value.crashReportsEnabled,
            )
        val restoredPins = decodePins(root.getJSONArray("pins").toString())
        val pictures = root.optJSONObject("playlistCovers")?.let { saved ->
            saved.keys().asSequence().mapNotNull { id ->
                runCatching { id to Base64.decode(saved.getString(id), Base64.DEFAULT) }.getOrNull()
            }.toMap()
        }.orEmpty()
        val restoredPlaylists = relocateCovers(
            decodeLocalPlaylists(root.getJSONArray("localPlaylists").toString()), pictures, coverDirectory,
        ) { UUID.randomUUID().toString() + ".jpg" }
        val restoredLikes = root.optJSONArray("youTubeLikes")?.let { decodePins(it.toString()) }
        val restoredArtists = root.optJSONArray("youTubeArtists")?.let { decodePins(it.toString()) }
        val restoredAddons = root.optJSONArray("addons")?.let { AddonStore.get(app).decodeExport(it.toString()) }
        val restoredBooks = root.optJSONArray("audiobooks")?.let { runCatching { AudiobookProgress.decode(it.toString()) }.getOrNull() }
        val restoredHistory = root.optJSONArray("listeningHistory")?.let { list -> history?.decodeExport(list) }
        // Older backups hold typed queries (strings): only result entries are kept.
        val searches = root.optJSONArray("searchHistory")?.let { list ->
            decodePins(JSONArray((0 until list.length()).mapNotNull { list.optJSONObject(it) }).toString())
        }.orEmpty()
        settings.update { restoredSettings }
        pins.replaceAll(restoredPins)
        playlists.replaceAll(restoredPlaylists)
        deleteUnusedCovers(restoredPlaylists, coverDirectory)
        if (restoredLikes != null || restoredArtists != null) deviceLikes?.let { target ->
            val (likes, artists) = target.read()
            target.write(restoredLikes ?: likes, restoredArtists ?: artists)
        }
        restoredAddons?.let { AddonStore.get(app).replaceAll(it) }
        restoredBooks?.let { AudiobookProgress.restore(app, it) }
        restoredHistory?.let { history?.replaceAll(it) }
        // Backups from before the Library kept its arrangement leave the current one alone.
        root.optJSONObject("library")?.let { saved -> library?.update { decodeLibraryPrefs(saved.toString()) } }
        root.optJSONObject("equalizer")?.let { equalizer ->
            app.equalizerDataStore.edit { store ->
                store.clear()
                equalizer.keys().forEach { name ->
                    val entry = equalizer.getJSONObject(name)
                    val value = entry.getString("value")
                    when (entry.getString("type")) {
                        "Boolean" -> store[booleanPreferencesKey(name)] = value.toBoolean()
                        "Integer" -> store[intPreferencesKey(name)] = value.toInt()
                        "Long" -> store[longPreferencesKey(name)] = value.toLong()
                        "Float" -> store[floatPreferencesKey(name)] = value.toFloat()
                        "String" -> store[stringPreferencesKey(name)] = value
                    }
                }
            }
        }
        searches
    }

    private companion object {
        val FORMAT = MeloStorageIds.backupFormat
        const val VERSION = 2
    }
}
