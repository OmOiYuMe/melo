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
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** How the user arranged their Library: kept on this device only. */
data class LibraryPrefs(
    /** Playlist ids in the user's dragged order. */
    val playlistOrder: List<String> = emptyList(),
    /** When the Library first saw each playlist, for "Date added". */
    val firstSeen: Map<String, Long> = emptyMap(),
    /** The sources each section shows, by its storage key; a missing or empty set shows all. */
    val sourceFilters: Map<String, Set<LibrarySource>> = emptyMap(),
    /** Device folders whose music the Library leaves out. The files are never touched. */
    val excludedFolders: List<MediaStoreFolder> = emptyList(),
    /** Tracks the user hid from the Library, with the "Title · Artist" the settings list shows. */
    val hiddenTracks: Map<String, String> = emptyMap(),
    /** Playlists made from a device folder, kept in step with it, by playlist id. */
    val folderLinks: Map<String, FolderLink> = emptyMap(),
)

private const val PREFS_VERSION = 1

internal fun encodeLibraryPrefs(prefs: LibraryPrefs): String = JSONObject().apply {
    put("version", PREFS_VERSION)
    put("order", JSONArray(prefs.playlistOrder))
    put("seen", JSONObject().apply { prefs.firstSeen.forEach { (id, at) -> put(id, at) } })
    put("filters", JSONObject().apply { prefs.sourceFilters.forEach { (tab, set) -> put(tab, JSONArray(set.map { it.key })) } })
    put("excluded", JSONArray().apply {
        prefs.excludedFolders.forEach { put(JSONObject().put("volume", it.volume).put("path", it.relativePath)) }
    })
    put("hidden", JSONObject().apply { prefs.hiddenTracks.forEach { (id, label) -> put(id, label) } })
    put("folders", JSONObject().apply {
        prefs.folderLinks.forEach { (id, link) ->
            put(id, JSONObject().put("volume", link.volume).put("path", link.relativePath).put("ids", JSONArray(link.lastIds.toList())))
        }
    })
}.toString()

/** Reads what [encodeLibraryPrefs] wrote. A damaged part is dropped on its own, never the rest. */
internal fun decodeLibraryPrefs(encoded: String?): LibraryPrefs {
    if (encoded.isNullOrBlank()) return LibraryPrefs()
    val root = try { JSONObject(encoded) } catch (_: JSONException) { return LibraryPrefs() }
    fun <T> part(read: () -> T, fallback: T): T = try { read() } catch (_: JSONException) { fallback }
    fun strings(array: JSONArray?): List<String> = if (array == null) emptyList() else List(array.length()) { array.getString(it) }
    return LibraryPrefs(
        playlistOrder = part({ strings(root.optJSONArray("order")).distinct() }, emptyList()),
        firstSeen = part({
            val seen = root.optJSONObject("seen") ?: return@part emptyMap()
            seen.keys().asSequence().associateWith { seen.getLong(it) }
        }, emptyMap()),
        sourceFilters = part({
            val filters = root.optJSONObject("filters") ?: return@part emptyMap()
            filters.keys().asSequence().associateWith { tab ->
                strings(filters.getJSONArray(tab)).mapNotNull(LibrarySource::of).toSet()
            }
        }, emptyMap()),
        excludedFolders = part({
            val array = root.optJSONArray("excluded") ?: return@part emptyList()
            List(array.length()) { array.getJSONObject(it) }.map { MediaStoreFolder(it.getString("volume"), it.getString("path")) }
        }, emptyList()),
        hiddenTracks = part({
            val hidden = root.optJSONObject("hidden") ?: return@part emptyMap()
            hidden.keys().asSequence().associateWith { hidden.getString(it) }
        }, emptyMap()),
        folderLinks = part({
            val folders = root.optJSONObject("folders") ?: return@part emptyMap()
            folders.keys().asSequence().associateWith { id ->
                val link = folders.getJSONObject(id)
                FolderLink(link.getString("volume"), link.getString("path"), strings(link.optJSONArray("ids")).toSet())
            }
        }, emptyMap()),
    )
}

/**
 * The first sighting of each of [ids]. Before any was recorded, the ones already there get times a
 * second apart in their listed order, so "Date added" starts out as the order the user knew.
 */
internal fun withFirstSeen(seen: Map<String, Long>, ids: List<String>, now: Long): Map<String, Long> {
    val fresh = ids.filter { it !in seen }
    if (fresh.isEmpty()) return seen
    if (seen.isEmpty()) return ids.withIndex().associate { (index, id) -> id to now - index * 1000L }
    return seen + fresh.associateWith { now }
}

class LibraryPrefsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("library_prefs", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(decodeLibraryPrefs(preferences.getString(KEY, null)))
    val prefs: StateFlow<LibraryPrefs> = mutable.asStateFlow()

    fun update(change: (LibraryPrefs) -> LibraryPrefs) {
        var written: LibraryPrefs? = null
        mutable.update { current -> change(current).also { written = it } }
        written?.let { value -> preferences.edit { putString(KEY, encodeLibraryPrefs(value)) } }
    }

    fun setPlaylistOrder(order: List<String>) = update { it.copy(playlistOrder = order) }
    fun noteSeen(ids: List<String>) {
        val now = System.currentTimeMillis()
        if (ids.all { it in mutable.value.firstSeen }) return
        update { it.copy(firstSeen = withFirstSeen(it.firstSeen, ids, now)) }
    }
    fun setSources(tab: String, sources: Set<LibrarySource>) = update { it.copy(sourceFilters = it.sourceFilters + (tab to sources)) }
    fun hide(tracks: Collection<Music>) = update { prefs ->
        prefs.copy(hiddenTracks = prefs.hiddenTracks + tracks.associate { track ->
            track.id to listOf(track.title, track.subtitle).filter(String::isNotBlank).joinToString(" · ")
        })
    }
    fun unhide(ids: Collection<String>) = update { it.copy(hiddenTracks = it.hiddenTracks - ids.toSet()) }
    fun setExcluded(folders: List<MediaStoreFolder>) = update { it.copy(excludedFolders = folders) }
    fun link(playlistId: String, link: FolderLink) = update { it.copy(folderLinks = it.folderLinks + (playlistId to link)) }
    fun unlink(playlistId: String) = update { it.copy(folderLinks = it.folderLinks - playlistId, playlistOrder = it.playlistOrder - playlistId) }

    private companion object { const val KEY = "prefs" }
}
