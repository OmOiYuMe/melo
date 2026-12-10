/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import `in`.melo.data.model.SortOption

/** Where a library row comes from, as the Library's source filter names it. */
enum class LibrarySource(val key: String) {
    Spotify("spotify"), YouTubeMusic("youtube"), Local("local"), MultiService("multi");

    companion object {
        fun of(key: String): LibrarySource? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The source of a library row. A playlist made from a device folder is Local; any other playlist
 * kept on this device is Multi-Service. Add-on tracks, which no single service owns, count as
 * Multi-Service too.
 */
fun librarySourceOf(item: Music, folderPlaylists: Set<String>): LibrarySource = when {
    item.isLocalPlaylist -> if (item.id in folderPlaylists) LibrarySource.Local else LibrarySource.MultiService
    item.kind == MusicKind.Track -> when (item.source) {
        MusicSource.Local -> LibrarySource.Local
        MusicSource.YouTubeMusic -> LibrarySource.YouTubeMusic
        MusicSource.Addon -> LibrarySource.MultiService
        MusicSource.Spotify -> LibrarySource.Spotify
    }
    item.id.startsWith("ytm:") -> LibrarySource.YouTubeMusic
    else -> LibrarySource.Spotify
}

/** Only rows of [sources]; every row when none is chosen. */
fun List<Music>.filteredBySources(sources: Set<LibrarySource>, folderPlaylists: Set<String>): List<Music> =
    if (sources.isEmpty()) this else filter { librarySourceOf(it, folderPlaylists) in sources }

/** How many rows of each source there are, for the filter sheet. */
fun List<Music>.sourceCounts(folderPlaylists: Set<String>): Map<LibrarySource, Int> =
    groupingBy { librarySourceOf(it, folderPlaylists) }.eachCount()

private val YEAR_PATTERN = Regex("(1[89]|20)\\d{2}")

/** The release year a row carries (an album's or a file's), or null. */
fun releaseYearOf(item: Music): Int? = YEAR_PATTERN.find(item.note)?.value?.toIntOrNull()

/** When a row arrived: a file's own date, else when the Library first saw it. */
fun addedAtOf(item: Music, firstSeen: Map<String, Long>): Long = item.addedAt.takeIf { it > 0 } ?: firstSeen[item.id] ?: 0L

/**
 * [items] in the user's own order: rows the order does not know yet (a playlist just created or
 * followed) lead, in their usual order, then the known ones as arranged.
 */
fun List<Music>.inCustomOrder(order: List<String>): List<Music> {
    if (order.isEmpty()) return this
    val position = order.withIndex().associate { (index, id) -> id to index }
    val (known, fresh) = partition { it.id in position }
    return fresh + known.sortedBy { position.getValue(it.id) }
}

/**
 * The whole order after the row at [from] of [visible] (a filtered or searched part of [full])
 * is dropped where the row at [to] was: before it when moving up, after it when moving down.
 * Rows hidden by the filter keep their places.
 */
fun movedInOrder(full: List<String>, visible: List<String>, from: Int, to: Int): List<String> {
    if (from == to || from !in visible.indices || to !in visible.indices) return full
    val moved = visible[from]
    val target = visible[to]
    val rest = full.filterNot { it == moved }.toMutableList()
    val at = rest.indexOf(target)
    if (at < 0) return full
    rest.add(if (to > from) at + 1 else at, moved)
    return rest
}

/** Any library rows sorted by [option]. Ties keep their usual order. */
fun List<Music>.sortedForLibrary(
    option: SortOption,
    listening: Map<String, Listening>,
    firstSeen: Map<String, Long> = emptyMap(),
    customOrder: List<String> = emptyList(),
): List<Music> {
    fun text(value: String) = value.lowercase()
    return when (option) {
        SortOption.PlaylistCustom -> inCustomOrder(customOrder)
        SortOption.MostPlayed -> sortedWith(
            compareByDescending<Music> { listening[it.id]?.plays ?: 0 }.thenByDescending { listening[it.id]?.lastPlayed ?: 0L },
        )
        SortOption.RecentlyPlayed -> sortedByDescending { listening[it.id]?.lastPlayed ?: 0L }
        SortOption.SongDateAdded -> sortedByDescending { addedAtOf(it, firstSeen) }
        SortOption.SongDateAddedAsc -> sortedBy { addedAtOf(it, firstSeen).takeIf { at -> at > 0 } ?: Long.MAX_VALUE }
        SortOption.PlaylistNameAZ, SortOption.AlbumTitleAZ, SortOption.ArtistNameAZ, SortOption.SongTitleAZ -> sortedBy { text(it.title) }
        SortOption.PlaylistNameZA, SortOption.AlbumTitleZA, SortOption.ArtistNameZA, SortOption.SongTitleZA -> sortedByDescending { text(it.title) }
        SortOption.AlbumArtist, SortOption.SongArtist -> sortedBy { text(it.subtitle) }
        SortOption.AlbumArtistDesc, SortOption.SongArtistDesc -> sortedByDescending { text(it.subtitle) }
        // Rows without a year go last either way.
        SortOption.AlbumReleaseYear -> sortedByDescending { releaseYearOf(it) ?: 0 }
        SortOption.AlbumReleaseYearAsc -> sortedBy { releaseYearOf(it) ?: Int.MAX_VALUE }
        SortOption.SongAlbum -> sortedBy { text(it.album) }
        SortOption.SongAlbumDesc -> sortedByDescending { text(it.album) }
        SortOption.SongDuration -> sortedByDescending { it.durationMs }
        SortOption.SongDurationAsc -> sortedBy { it.durationMs.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE }
        else -> this
    }
}

// Excluded folders -------------------------------------------------------------------------------

/** `Music/Rock` and `/music/rock/` are one folder: lower case, no leading slash, one trailing slash. */
internal fun normalizedFolderPath(path: String): String =
    path.replace('\\', '/').trim('/').lowercase(java.util.Locale.ROOT).let { if (it.isEmpty()) "" else "$it/" }

/** Whether a file at [relativePath] on [volume] lies in this folder or any folder under it. */
internal fun MediaStoreFolder.holds(volume: String, relativePath: String): Boolean =
    this.volume.equals(volume, ignoreCase = true) &&
        normalizedFolderPath(relativePath).startsWith(normalizedFolderPath(this.relativePath))

/** Whether [other] is this folder or one inside it. */
internal fun MediaStoreFolder.covers(other: MediaStoreFolder): Boolean = holds(other.volume, other.relativePath)

/** The excluded folder that hides a file, or null when none does. */
internal fun excludingFolder(excluded: List<MediaStoreFolder>, volume: String, relativePath: String): MediaStoreFolder? =
    excluded.firstOrNull { it.holds(volume, relativePath) }

/** What adding a folder to the exclusions did. */
internal sealed interface ExclusionChange {
    /** Added; [absorbed] are the folders inside it, now covered by it and dropped from the list. */
    data class Added(val folders: List<MediaStoreFolder>, val absorbed: List<MediaStoreFolder>) : ExclusionChange
    /** Already hidden by [by], which is the folder itself or one around it. */
    data class AlreadyCovered(val by: MediaStoreFolder) : ExclusionChange
}

internal fun addExclusion(current: List<MediaStoreFolder>, folder: MediaStoreFolder): ExclusionChange {
    // The folder keeps its own spelling for display, with one trailing slash.
    val clean = folder.copy(relativePath = folder.relativePath.replace('\\', '/').trim('/').let { if (it.isEmpty()) "" else "$it/" })
    current.firstOrNull { it.covers(clean) }?.let { return ExclusionChange.AlreadyCovered(it) }
    val (absorbed, kept) = current.partition { clean.covers(it) }
    return ExclusionChange.Added(kept + clean, absorbed)
}

/** The volume and folder of a file path as older Android versions give it (`/storage/emulated/0/Music/a.mp3`). */
internal fun folderOfFilePath(path: String): MediaStoreFolder? {
    val clean = path.replace('\\', '/')
    val parent = clean.substringBeforeLast('/', "")
    val primary = "/storage/emulated/0"
    return when {
        parent == primary || parent.startsWith("$primary/") ->
            MediaStoreFolder("external_primary", parent.removePrefix(primary).trim('/').let { if (it.isEmpty()) "" else "$it/" })
        parent.startsWith("/storage/") -> {
            val rest = parent.removePrefix("/storage/")
            val volume = rest.substringBefore('/').lowercase(java.util.Locale.ROOT).takeIf(String::isNotEmpty) ?: return null
            MediaStoreFolder(volume, rest.substringAfter('/', "").trim('/').let { if (it.isEmpty()) "" else "$it/" })
        }
        else -> null
    }
}

// Folder playlists --------------------------------------------------------------------------------

/** A playlist made from a device folder: the folder, and the files it held when last read. */
data class FolderLink(val volume: String, val relativePath: String, val lastIds: Set<String>) {
    internal val folder: MediaStoreFolder get() = MediaStoreFolder(volume, relativePath)
}

/**
 * A folder playlist after its folder was read again, or null when nothing changed. Files gone from
 * the folder leave the playlist, new files join its end in folder order, and files still there take
 * their fresh title, artist and artwork. What the user added from elsewhere, and their order, stay;
 * a folder file the user took out of the playlist does not come back.
 */
internal fun syncedFolderTracks(current: List<Music>, lastIds: Set<String>, folderTracks: List<Music>): List<Music>? {
    val fresh = folderTracks.associateBy(Music::id)
    val kept = current.filterNot { it.id in lastIds && it.id !in fresh }.map { fresh[it.id] ?: it }
    val present = kept.mapTo(HashSet(), Music::id)
    val added = folderTracks.filter { it.id !in present && it.id !in lastIds }
    val next = kept + added
    return next.takeIf { it != current }
}

// What a rescan found ------------------------------------------------------------------------------

/** One read of the device's music. [tracks] leaves out what the excluded folders hide. */
data class LocalScan(
    val tracks: List<Music>,
    /** Every file found, excluded or not, so a playlist entry can tell "excluded" from "gone". */
    val allIds: Set<String>,
    /** How many files each excluded folder hides, by its normalized `volume:path`. */
    val excludedCounts: Map<String, Int>,
)

internal fun MediaStoreFolder.key(): String = "${volume.lowercase(java.util.Locale.ROOT)}:${normalizedFolderPath(relativePath)}"

/** What changed between two scans. */
data class ScanReport(val added: Int, val removed: Int, val unavailableInPlaylists: Int)

internal fun scanReport(before: Set<String>, after: LocalScan, playlistTrackIds: Collection<String>): ScanReport {
    val now = after.tracks.mapTo(HashSet(), Music::id)
    return ScanReport(
        added = now.count { it !in before },
        // Files now hidden by an exclusion are still on the device: they are not "removed".
        removed = before.count { it !in after.allIds },
        unavailableInPlaylists = playlistTrackIds.toSet().count { it.startsWith(LOCAL_TRACK_PREFIX) && it !in after.allIds },
    )
}
