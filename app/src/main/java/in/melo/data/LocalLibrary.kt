/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

const val LOCAL_TRACK_PREFIX = "local:track:"
const val LOCAL_PLAYLIST_PREFIX = "local:playlist:"
/** A local file a Spotify playlist refers to: `spotify:local:artist:album:title:seconds`. */
const val SPOTIFY_LOCAL_PREFIX = "spotify:local:"

/** A file on this device, or a Spotify playlist's reference to one. */
val Music.isLocalTrack: Boolean get() = isLocalTrackId(id)
fun isLocalTrackId(id: String): Boolean = id.startsWith(LOCAL_TRACK_PREFIX) || id.startsWith(SPOTIFY_LOCAL_PREFIX)
/** A multi-service playlist: stored on this device, it holds tracks of every source. */
val Music.isLocalPlaylist: Boolean get() = id.startsWith(LOCAL_PLAYLIST_PREFIX)

/**
 * [bitrateBps] when a [mimeType] stream could really run that fast, else null. A bitrate worked out
 * from a file's size can be another file's (a cached copy of a lossless cut under the same address),
 * and no lossy codec reaches 640 kbps: such a figure belongs to something else and is dropped.
 */
fun plausibleBitrate(mimeType: String?, bitrateBps: Int?): Int? {
    val bps = bitrateBps?.takeIf { it > 0 } ?: return null
    val lossy = mimeType?.lowercase()?.let { m -> listOf("opus", "vorbis", "aac", "mp4a", "mpeg", "mp3").any { it in m } } == true
    return if (lossy && bps > 640_000) null else bps
}

/** "FLAC · 44.1 kHz · 1012 kbps", leaving out whatever is unknown. */
fun audioQualityLabel(mimeType: String?, sampleRateHz: Int?, bitrateBps: Int?): String = listOfNotNull(
    mimeType?.substringAfter('/')?.substringBefore(';')?.takeIf { it.isNotBlank() }?.let(::audioFormatName),
    sampleRateHz?.takeIf { it > 0 }?.let { String.format(java.util.Locale.ROOT, "%.1f kHz", it / 1000.0) },
    bitrateBps?.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
).joinToString(" · ")

/**
 * A file's bitrate in bits per second: the one it states, or else its size over its length. Opus
 * and Ogg files state none, and bytes over seconds is a bitrate (slightly high, as the container
 * counts too). Null when neither is known.
 */
internal fun fileBitrate(statedBps: Int, sizeBytes: Long, durationMs: Long): Int? = when {
    statedBps > 0 -> statedBps
    sizeBytes > 0 && durationMs > 0 -> (sizeBytes * 8_000 / durationMs).toInt().takeIf { it > 0 }
    else -> null
}

internal fun audioFormatName(subtype: String): String = when (subtype.lowercase()) {
    "mpeg", "mp3" -> "MP3"
    "mp4a-latm", "aac", "mp4" -> "AAC"
    "x-flac", "flac" -> "FLAC"
    "ogg", "vorbis" -> "OGG"
    "opus" -> "OPUS"
    "x-wav", "wav", "raw" -> "WAV"
    else -> subtype.uppercase()
}

/**
 * The device file a reference points to (a Spotify playlist's local file, or a CSV line): same
 * title, and the same artist or duration.
 */
internal fun matchLocalFile(reference: Music, files: List<Music>): Music? = LocalFileIndex(files).match(reference)

/** The device's files by normalized title, built once per file list: matching a playlist then costs one lookup per entry. */
internal class LocalFileIndex(val files: List<Music>) {
    private class Entry(val file: Music, val artist: String)
    private val normalize = `in`.melo.data.youtube.TrackMatcher::normalize
    private val byTitle: Map<String, List<Entry>> = files.groupBy({ normalize(it.title) }) { Entry(it, normalize(it.subtitle)) }

    fun match(reference: Music): Music? {
        val title = normalize(reference.title)
        if (title.isEmpty()) return null
        val artist = normalize(reference.subtitle)
        fun sameArtist(entry: Entry) = entry.artist.isNotEmpty() && (entry.artist == artist || entry.artist.contains(artist) || artist.contains(entry.artist))
        fun closeDuration(file: Music) = reference.durationMs > 0 && file.durationMs > 0 && kotlin.math.abs(reference.durationMs - file.durationMs) <= 3_000
        return byTitle[title].orEmpty().maxByOrNull { entry ->
            (if (artist.isNotEmpty() && sameArtist(entry)) 2 else 0) + (if (closeDuration(entry.file)) 1 else 0) + (if (artist.isEmpty()) 1 else 0)
        }?.takeIf { entry -> artist.isEmpty() || sameArtist(entry) || closeDuration(entry.file) }?.file
    }
}

/** A reference with the device file it points to, so it plays; unchanged when there is none. */
internal fun withLocalFile(reference: Music, files: List<Music>): Music = withLocalFile(reference, LocalFileIndex(files))

internal fun withLocalFile(reference: Music, index: LocalFileIndex): Music {
    if (!reference.id.startsWith(SPOTIFY_LOCAL_PREFIX) || reference.mediaUri != null) return reference
    val file = index.match(reference) ?: return reference
    return reference.copy(mediaUri = file.mediaUri, imageUrl = reference.imageUrl ?: file.imageUrl,
        durationMs = file.durationMs.takeIf { it > 0 } ?: reference.durationMs, quality = file.quality)
}

/** A folder as MediaStore names it: its volume and its path inside that volume, ending with `/` (empty for the root). */
data class MediaStoreFolder(val volume: String, val relativePath: String) {
    /** The folder's own name, or null for a volume's root. */
    val name: String? get() = relativePath.trimEnd('/').substringAfterLast('/').takeIf(String::isNotEmpty)
}

private const val EXTERNAL_STORAGE_DOCUMENTS = "com.android.externalstorage.documents"
private const val DOWNLOADS_DOCUMENTS = "com.android.providers.downloads.documents"
private const val VOLUME_PRIMARY = "external_primary"
private const val VOLUME_EXTERNAL = "external"
private const val PRIMARY_STORAGE_ROOT = "/storage/emulated/0/"

/** The MediaStore folder behind a tree URI from the system folder picker, or null when it is not on device or SD storage. */
internal fun mediaStoreFolder(treeUri: Uri): MediaStoreFolder? {
    val documentId = try { DocumentsContract.getTreeDocumentId(treeUri) } catch (_: IllegalArgumentException) { return null }
    return mediaStoreFolder(treeUri.authority, documentId)
}

/**
 * `primary:Music/Rock` gives `external_primary` and `Music/Rock/`; `1234-ABCD:Music` gives the SD card's
 * volume `1234-abcd`. The Downloads provider's `raw:/storage/...` paths and its root are read too.
 */
internal fun mediaStoreFolder(authority: String?, documentId: String): MediaStoreFolder? {
    fun folder(volume: String, path: String) =
        MediaStoreFolder(volume, path.trim('/').let { if (it.isEmpty()) "" else "$it/" })
    return when (authority) {
        EXTERNAL_STORAGE_DOCUMENTS -> {
            val volume = documentId.substringBefore(':', "").takeIf(String::isNotEmpty) ?: return null
            val path = documentId.substringAfter(':', "")
            if (volume.equals("primary", ignoreCase = true)) folder(VOLUME_PRIMARY, path)
            else if (volume.equals("home", ignoreCase = true)) folder(VOLUME_PRIMARY, "Documents/$path")
            else folder(volume.lowercase(java.util.Locale.ROOT), path)
        }
        DOWNLOADS_DOCUMENTS -> when {
            documentId == "downloads" -> folder(VOLUME_PRIMARY, "Download")
            documentId.startsWith("raw:$PRIMARY_STORAGE_ROOT") -> folder(VOLUME_PRIMARY, documentId.removePrefix("raw:$PRIMARY_STORAGE_ROOT"))
            else -> null
        }
        else -> null
    }
}

/** Escapes `\`, `%` and `_` for a SQL `LIKE ... ESCAPE '\'`, so a folder named `50%_off` matches only itself. */
internal fun likeEscape(text: String): String = buildString {
    text.forEach { char -> if (char == '\\' || char == '%' || char == '_') append('\\'); append(char) }
}

/** A MediaStore audio query. [collection] is both what is queried and the base of every returned track's address. */
internal class AudioQuery(volume: String, val selection: String, val args: List<String>, val order: String?) {
    /** The address `MediaStore.Audio.Media.getContentUri(volume)` gives. */
    val collection: String = "content://media/$volume/audio/media"
    fun trackUri(id: Long): String = "$collection/$id"
}

/**
 * The query for a folder's music. From Android 10 it reads the folder's own volume. Before, MediaStore
 * has one `external` volume and no folder column: the file path selects the rows, and [inFolderOrder]
 * sorts them, so the query has no order.
 */
internal fun folderQuery(folder: MediaStoreFolder, sdk: Int): AudioQuery {
    val isMusic = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    if (sdk >= Build.VERSION_CODES.Q) return AudioQuery(
        folder.volume,
        "$isMusic AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? ESCAPE '\\'",
        listOf(likeEscape(folder.relativePath) + "%"),
        "${MediaStore.Audio.Media.RELATIVE_PATH} COLLATE NOCASE ASC, ${MediaStore.Audio.Media.TRACK} ASC, " +
            "${MediaStore.Audio.Media.DISPLAY_NAME} COLLATE NOCASE ASC",
    )
    @Suppress("DEPRECATION") val data = MediaStore.Audio.Media.DATA
    val root = if (folder.volume == VOLUME_PRIMARY) PRIMARY_STORAGE_ROOT
        else "/storage/${folder.volume.uppercase(java.util.Locale.ROOT)}/"
    return AudioQuery(
        VOLUME_EXTERNAL,
        "$isMusic AND $data LIKE ? ESCAPE '\\'",
        listOf(likeEscape(root + folder.relativePath) + "%"),
        order = null,
    )
}

/** A track with what sorts it inside a folder import. [path] is its full file path. */
internal data class FolderTrack(val music: Music, val path: String, val track: Int)

/** Parent folder, then track number, then file name: the order the Android 10+ query asks MediaStore for. */
internal fun inFolderOrder(tracks: List<FolderTrack>): List<Music> = tracks.sortedWith(
    compareBy<FolderTrack, String>(String.CASE_INSENSITIVE_ORDER) { it.path.substringBeforeLast('/', "") + "/" }
        .thenBy { it.track }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.path.substringAfterLast('/') },
).map(FolderTrack::music)

/** Reads the device's music from MediaStore. Nothing is copied. */
class LocalLibrary(context: Context) {
    private val app = context.applicationContext

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(app, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /**
     * Every track on the device, less what [excluded] folders hide, or null while MediaStore can't
     * read storage: just after boot, or while it restarts, it throws that the volume isn't found.
     * The caller keeps what it had. Nothing on disk is changed.
     */
    suspend fun scan(excluded: List<MediaStoreFolder> = emptyList()): LocalScan? = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext LocalScan(emptyList(), emptySet(), emptyMap())
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        @Suppress("DEPRECATION")
        val where = if (modern) listOf(MediaStore.Audio.Media.VOLUME_NAME, MediaStore.Audio.Media.RELATIVE_PATH)
            else listOf(MediaStore.Audio.Media.DATA)
        val rows = try {
            query(AudioQuery(
                VOLUME_EXTERNAL, "${MediaStore.Audio.Media.IS_MUSIC} != 0", emptyList(),
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            ), where) { music, cursor, first ->
                val folder = if (modern) MediaStoreFolder(cursor.getString(first).orEmpty(), cursor.getString(first + 1).orEmpty())
                    else folderOfFilePath(cursor.getString(first).orEmpty())
                music to folder
            }
        } catch (_: IllegalArgumentException) {
            return@withContext null
        }
        val counts = HashMap<String, Int>()
        val kept = ArrayList<Music>(rows.size)
        rows.forEach { (music, folder) ->
            val by = folder?.let { excludingFolder(excluded, it.volume, it.relativePath) }
            if (by == null) kept += music else counts.merge(by.key(), 1, Int::plus)
        }
        LocalScan(kept, rows.mapTo(HashSet()) { it.first.id }, counts)
    }

    /** Every track on the device, or null while MediaStore can't read storage. */
    suspend fun load(): List<Music>? = scan()?.tracks

    /** Whether a storage volume is there to read: an SD card taken out, or a USB drive unplugged, is not. */
    fun volumeMounted(volume: String): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { MediaStore.getExternalVolumeNames(app).any { it.equals(volume, ignoreCase = true) } }.getOrDefault(true)
    } else volume.equals(VOLUME_PRIMARY, ignoreCase = true) || java.io.File("/storage/${volume.uppercase(java.util.Locale.ROOT)}").exists()

    /**
     * The music inside a folder picked with the system folder picker, subfolders included, in folder
     * then track order. Only the folder's path is read from the tree URI: the rows have the
     * same ids as in [load], so they play, show their artwork and survive a backup the same way.
     */
    suspend fun loadFolder(treeUri: Uri): List<Music> = loadFolder(
        mediaStoreFolder(treeUri) ?: throw IllegalArgumentException(app.getString(`in`.melo.R.string.import_folder_unsupported)),
    )

    /** The music inside [folder] and the folders under it, or empty when its storage is not there. */
    suspend fun loadFolder(folder: MediaStoreFolder): List<Music> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        // MediaStore throws for a volume it does not know (a card just removed, a USB drive it never indexed).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !volumeMounted(folder.volume)) {
            return@withContext emptyList()
        }
        val query = folderQuery(folder, Build.VERSION.SDK_INT)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return@withContext query(query)
            @Suppress("DEPRECATION") val sortColumns = listOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TRACK)
            inFolderOrder(query(query, sortColumns) { music, cursor, first ->
                FolderTrack(music, cursor.getString(first).orEmpty(), cursor.getInt(first + 1))
            })
        } catch (_: IllegalArgumentException) { emptyList() }
    }

    private fun query(query: AudioQuery): List<Music> = query(query, emptyList()) { music, _, _ -> music }

    /** Runs [query]; [row] also gets the cursor and the index of the first of the [extra] columns. */
    private fun <T> query(query: AudioQuery, extra: List<String>, row: (Music, Cursor, Int) -> T): List<T> {
        val columns = buildList {
            add(MediaStore.Audio.Media._ID); add(MediaStore.Audio.Media.TITLE); add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM); add(MediaStore.Audio.Media.ALBUM_ID); add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE); add(MediaStore.Audio.Media.DATE_ADDED); add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.YEAR)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add(MediaStore.Audio.Media.BITRATE)
        }
        val out = ArrayList<T>()
        app.contentResolver.query(
            query.collection.toUri(), (columns + extra).toTypedArray(), query.selection,
            query.args.toTypedArray(), query.order,
        )?.use { cursor ->
            val bitrate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE) else -1
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val music = Music(
                    id = "$LOCAL_TRACK_PREFIX$id",
                    title = cursor.getString(1).orEmpty().ifBlank { "#$id" },
                    subtitle = cursor.getString(2).orEmpty().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty(),
                    kind = MusicKind.Track,
                    imageUrl = localTrackArt(id),
                    durationMs = cursor.getInt(5),
                    album = cursor.getString(3).orEmpty(),
                    mediaUri = query.trackUri(id),
                    quality = audioQualityLabel(
                        cursor.getString(6), null,
                        fileBitrate(if (bitrate >= 0) cursor.getInt(bitrate) else 0, cursor.getLong(8), cursor.getLong(5)),
                    ),
                    addedAt = cursor.getLong(7) * 1000L,
                    // The release year, for sorting by it: the same field an album keeps its year in.
                    note = cursor.getInt(9).takeIf { it > 0 }?.toString().orEmpty(),
                )
                out += row(music, cursor, columns.size)
            }
        }
        return out
    }

    companion object {
        val PERMISSION: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    }
}

/** A multi-service playlist: stored on this device, it can hold Spotify, YouTube Music and local tracks. */
data class LocalPlaylist(val id: String, val name: String, val tracks: List<Music>, val cover: String? = null) {
    fun asMusic(): Music = Music(
        id = id, title = name, kind = MusicKind.Playlist,
        subtitle = `in`.melo.utils.formatSongCount(tracks.size),
        imageUrl = cover ?: playlistMosaic(tracks) ?: tracks.firstNotNullOfOrNull(Music::imageUrl), tracks = tracks.map(Music::id),
    )
}

/** Multi-service playlists. They exist only on this device and mix every source. */
class LocalPlaylistStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("local_playlists", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(decodeLocalPlaylists(preferences.getString(KEY, null)))
    val playlists: StateFlow<List<LocalPlaylist>> = mutable.asStateFlow()

    fun get(id: String): LocalPlaylist? = mutable.value.firstOrNull { it.id == id }
    fun create(name: String, tracks: List<Music> = emptyList()): LocalPlaylist {
        val playlist = LocalPlaylist(LOCAL_PLAYLIST_PREFIX + UUID.randomUUID(), name.trim(), tracks)
        write(listOf(playlist) + mutable.value)
        return playlist
    }
    fun rename(id: String, name: String) = change(id) { it.copy(name = name.trim()) }
    /** A picture chosen by the user, copied into the app's files; null goes back to the track covers. */
    fun setCover(id: String, cover: String?) = change(id) { it.copy(cover = cover) }
    fun delete(id: String) = write(mutable.value.filterNot { it.id == id })
    fun add(id: String, tracks: List<Music>) = change(id) { it.copy(tracks = it.tracks + tracks) }
    fun removeAt(id: String, index: Int) = change(id) { playlist ->
        playlist.copy(tracks = playlist.tracks.filterIndexed { position, _ -> position != index })
    }
    fun move(id: String, from: Int, to: Int) = change(id) { playlist ->
        if (from !in playlist.tracks.indices || to !in playlist.tracks.indices) playlist
        else playlist.copy(tracks = playlist.tracks.toMutableList().apply { add(to, removeAt(from)) })
    }
    fun replaceAll(items: List<LocalPlaylist>) = write(items)
    fun replaceTracks(id: String, tracks: List<Music>) = change(id) { it.copy(tracks = tracks) }

    private fun change(id: String, update: (LocalPlaylist) -> LocalPlaylist) =
        write(mutable.value.map { if (it.id == id) update(it) else it })
    private fun write(items: List<LocalPlaylist>) {
        mutable.value = items
        preferences.edit { putString(KEY, encodeLocalPlaylists(items)) }
    }
    private companion object { const val KEY = "items" }
}

internal fun encodeLocalPlaylists(items: List<LocalPlaylist>): String = JSONArray().apply {
    items.forEach { playlist ->
        put(JSONObject().put("id", playlist.id).put("name", playlist.name).put("tracks", JSONArray(encodePins(playlist.tracks)))
            .apply { playlist.cover?.let { put("cover", it) } })
    }
}.toString()

internal fun decodeLocalPlaylists(encoded: String?): List<LocalPlaylist> {
    if (encoded.isNullOrBlank()) return emptyList()
    return try {
        val array = JSONArray(encoded)
        List(array.length()) { index ->
            val entry = array.getJSONObject(index)
            LocalPlaylist(entry.getString("id"), entry.getString("name"), decodePins(entry.getJSONArray("tracks").toString()),
                entry.optString("cover").takeIf(String::isNotBlank))
        }.filter { it.id.startsWith(LOCAL_PLAYLIST_PREFIX) }
    } catch (_: org.json.JSONException) { emptyList() }
}
