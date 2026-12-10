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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCurationTest {
    private fun playlist(id: String, title: String = id) = Music(id, title, "", MusicKind.Playlist)
    private fun track(id: String, title: String = id, artist: String = "", album: String = "", ms: Int = 0, year: String = "", addedAt: Long = 0) =
        Music(id, title, artist, MusicKind.Track, durationMs = ms, album = album, note = year, addedAt = addedAt)

    private val spotify = playlist("spotify:playlist:a", "Gamma")
    private val youTube = playlist("ytm:playlist:b", "alpha")
    private val mixed = playlist("${LOCAL_PLAYLIST_PREFIX}c", "Beta")
    private val folder = playlist("${LOCAL_PLAYLIST_PREFIX}d", "Delta")
    private val folders = setOf(folder.id)
    private val all = listOf(spotify, youTube, mixed, folder)

    @Test fun eachRowHasItsSource() {
        assertEquals(LibrarySource.Spotify, librarySourceOf(spotify, folders))
        assertEquals(LibrarySource.YouTubeMusic, librarySourceOf(youTube, folders))
        assertEquals(LibrarySource.MultiService, librarySourceOf(mixed, folders))
        assertEquals(LibrarySource.Local, librarySourceOf(folder, folders))
        assertEquals(LibrarySource.Local, librarySourceOf(track("${LOCAL_TRACK_PREFIX}1"), folders))
        assertEquals(LibrarySource.Spotify, librarySourceOf(track("spotify:track:1"), folders))
        assertEquals(LibrarySource.YouTubeMusic, librarySourceOf(track("${`in`.melo.data.youtube.YTM_TRACK_PREFIX}1"), folders))
    }

    @Test fun sourcesCombineAndNoneMeansAll() {
        assertEquals(all, all.filteredBySources(emptySet(), folders))
        assertEquals(listOf(spotify, folder), all.filteredBySources(setOf(LibrarySource.Spotify, LibrarySource.Local), folders))
        assertEquals(mapOf(LibrarySource.Spotify to 1, LibrarySource.YouTubeMusic to 1, LibrarySource.MultiService to 1, LibrarySource.Local to 1),
            all.sourceCounts(folders))
    }

    @Test fun filterThenSortKeepsBoth() {
        val shown = all.filteredBySources(setOf(LibrarySource.MultiService, LibrarySource.Local, LibrarySource.YouTubeMusic), folders)
            .sortedForLibrary(SortOption.PlaylistNameAZ, emptyMap())
        assertEquals(listOf("alpha", "Beta", "Delta"), shown.map { it.title })
    }

    @Test fun customOrderPutsUnknownRowsFirst() {
        val order = listOf(folder.id, spotify.id, youTube.id)
        assertEquals(listOf(mixed, folder, spotify, youTube), all.inCustomOrder(order))
        assertEquals(all, all.inCustomOrder(emptyList()))
        assertEquals(listOf(mixed, folder, spotify, youTube), all.sortedForLibrary(SortOption.PlaylistCustom, emptyMap(), customOrder = order))
    }

    @Test fun movingInsideAFilterKeepsHiddenRowsInPlace() {
        val full = listOf("a", "b", "c", "d", "e")
        // Only a, c, e show; c goes above a.
        assertEquals(listOf("c", "a", "b", "d", "e"), movedInOrder(full, listOf("a", "c", "e"), 1, 0))
        // a goes below e.
        assertEquals(listOf("b", "c", "d", "e", "a"), movedInOrder(full, listOf("a", "c", "e"), 0, 2))
        // Unfiltered moves are plain moves.
        assertEquals(listOf("b", "a", "c", "d", "e"), movedInOrder(full, full, 0, 1))
        assertEquals(full, movedInOrder(full, full, 2, 2))
        assertEquals(full, movedInOrder(full, full, 9, 1))
    }

    @Test fun songSortsCoverEveryField() {
        val a = track("1", "b", "Zed", "Mid", 200_000, "1999", addedAt = 30)
        val b = track("2", "A", "amy", "zoo", 100_000, "", addedAt = 10)
        val c = track("3", "c", "Bob", "alpha", 0, "2020", addedAt = 20)
        val tracks = listOf(a, b, c)
        assertEquals(listOf(b, a, c), tracks.sortedForLibrary(SortOption.SongTitleAZ, emptyMap()))
        assertEquals(listOf(b, c, a), tracks.sortedForLibrary(SortOption.SongArtist, emptyMap()))
        assertEquals(listOf(c, a, b), tracks.sortedForLibrary(SortOption.SongAlbum, emptyMap()))
        assertEquals(listOf(a, b, c), tracks.sortedForLibrary(SortOption.SongDuration, emptyMap()))
        // An unknown length goes last when shortest come first.
        assertEquals(listOf(b, a, c), tracks.sortedForLibrary(SortOption.SongDurationAsc, emptyMap()))
        assertEquals(listOf(c, a, b), tracks.sortedForLibrary(SortOption.AlbumReleaseYear, emptyMap()))
        assertEquals(listOf(a, c, b), tracks.sortedForLibrary(SortOption.AlbumReleaseYearAsc, emptyMap()))
        assertEquals(listOf(a, c, b), tracks.sortedForLibrary(SortOption.SongDateAdded, emptyMap()))
        val played = mapOf("2" to Listening(plays = 5, lastPlayed = 1), "3" to Listening(plays = 1, lastPlayed = 9))
        assertEquals(listOf(b, c, a), tracks.sortedForLibrary(SortOption.MostPlayed, played))
        assertEquals(listOf(c, b, a), tracks.sortedForLibrary(SortOption.RecentlyPlayed, played))
    }

    @Test fun collectionsAreAddedWhenFirstSeen() {
        val seen = withFirstSeen(emptyMap(), listOf("x", "y"), now = 10_000)
        assertEquals(mapOf("x" to 10_000L, "y" to 9_000L), seen)
        val later = withFirstSeen(seen, listOf("x", "y", "z"), now = 50_000)
        assertEquals(50_000L, later["z"])
        assertEquals(listOf("z", "x", "y"), listOf(playlist("x"), playlist("y"), playlist("z"))
            .sortedForLibrary(SortOption.SongDateAdded, emptyMap(), later).map { it.id })
    }

    @Test fun releaseYearIsReadFromTheNote() {
        assertEquals(1999, releaseYearOf(track("1", year = "1999")))
        assertEquals(2021, releaseYearOf(track("1", year = "Album · 2021")))
        assertNull(releaseYearOf(track("1", year = "")))
    }

    @Test fun excludedFoldersHideTheirSubfoldersOnly() {
        val rock = MediaStoreFolder("external_primary", "Music/Rock/")
        assertTrue(rock.holds("external_primary", "Music/Rock/"))
        assertTrue(rock.holds("EXTERNAL_PRIMARY", "music/rock/live/"))
        assertTrue(!rock.holds("external_primary", "Music/Rockabilly/"))
        assertTrue(!rock.holds("1234-abcd", "Music/Rock/"))
        assertEquals(rock, excludingFolder(listOf(rock), "external_primary", "Music/Rock/1999"))
        assertNull(excludingFolder(listOf(rock), "external_primary", "Music/"))
    }

    @Test fun nestedAndOverlappingExclusionsMerge() {
        val music = MediaStoreFolder("external_primary", "Music")
        val rock = MediaStoreFolder("external_primary", "Music/Rock/")
        val podcasts = MediaStoreFolder("external_primary", "Podcasts/")
        val first = addExclusion(listOf(rock, podcasts), music) as ExclusionChange.Added
        assertEquals(listOf(podcasts, MediaStoreFolder("external_primary", "Music/")), first.folders)
        assertEquals(listOf(rock), first.absorbed)
        val again = addExclusion(first.folders, MediaStoreFolder("external_primary", "music/rock/live"))
        assertEquals(ExclusionChange.AlreadyCovered(MediaStoreFolder("external_primary", "Music/")), again)
    }

    @Test fun oldFilePathsGiveTheirFolder() {
        assertEquals(MediaStoreFolder("external_primary", "Music/Rock/"), folderOfFilePath("/storage/emulated/0/Music/Rock/a.mp3"))
        assertEquals(MediaStoreFolder("external_primary", ""), folderOfFilePath("/storage/emulated/0/a.mp3"))
        assertEquals(MediaStoreFolder("1234-abcd", "Songs/"), folderOfFilePath("/storage/1234-ABCD/Songs/b.flac"))
        assertNull(folderOfFilePath("/data/a.mp3"))
    }

    @Test fun folderPlaylistFollowsItsFolder() {
        val a = track("${LOCAL_TRACK_PREFIX}1", "A")
        val b = track("${LOCAL_TRACK_PREFIX}2", "B")
        val c = track("${LOCAL_TRACK_PREFIX}3", "C")
        val added = track("spotify:track:x", "Added by hand")
        val current = listOf(b, added, a)
        val last = setOf(a.id, b.id)
        // b deleted, c new, a renamed: order and the hand-added track stay.
        val renamed = a.copy(title = "A (remaster)")
        assertEquals(listOf(added, renamed, c), syncedFolderTracks(current, last, listOf(renamed, c)))
        // Nothing changed.
        assertNull(syncedFolderTracks(current, last, listOf(a, b)))
        // A folder file the user took out stays out.
        assertNull(syncedFolderTracks(listOf(a), last, listOf(a, b)))
    }

    @Test fun rescanTellsRemovedFromExcluded() {
        val scan = LocalScan(
            tracks = listOf(track("${LOCAL_TRACK_PREFIX}1"), track("${LOCAL_TRACK_PREFIX}4")),
            allIds = setOf("${LOCAL_TRACK_PREFIX}1", "${LOCAL_TRACK_PREFIX}2", "${LOCAL_TRACK_PREFIX}4"),
            excludedCounts = emptyMap(),
        )
        val before = setOf("${LOCAL_TRACK_PREFIX}1", "${LOCAL_TRACK_PREFIX}2", "${LOCAL_TRACK_PREFIX}3")
        val report = scanReport(before, scan, listOf("${LOCAL_TRACK_PREFIX}3", "${LOCAL_TRACK_PREFIX}2", "spotify:track:z"))
        // 2 is now excluded, not removed; 3 is gone; 4 is new.
        assertEquals(ScanReport(added = 1, removed = 1, unavailableInPlaylists = 1), report)
    }

    @Test fun prefsSurviveARoundTrip() {
        val prefs = LibraryPrefs(
            playlistOrder = listOf("a", "b"),
            firstSeen = mapOf("a" to 5L),
            sourceFilters = mapOf("PLAYLISTS" to setOf(LibrarySource.Spotify, LibrarySource.Local)),
            excludedFolders = listOf(MediaStoreFolder("external_primary", "Music/")),
            hiddenTracks = mapOf("spotify:track:1" to "Song · Artist"),
            folderLinks = mapOf("${LOCAL_PLAYLIST_PREFIX}d" to FolderLink("external_primary", "Music/", setOf("${LOCAL_TRACK_PREFIX}1"))),
        )
        assertEquals(prefs, decodeLibraryPrefs(encodeLibraryPrefs(prefs)))
    }

    @Test fun damagedPrefsKeepWhatCanBeRead() {
        assertEquals(LibraryPrefs(), decodeLibraryPrefs(null))
        assertEquals(LibraryPrefs(), decodeLibraryPrefs("not json"))
        val partial = decodeLibraryPrefs("""{"order":["a"],"seen":{"a":"oops"},"filters":{"LIKED":["youtube","nonsense"]}}""")
        assertEquals(listOf("a"), partial.playlistOrder)
        assertEquals(emptyMap<String, Long>(), partial.firstSeen)
        assertEquals(mapOf("LIKED" to setOf(LibrarySource.YouTubeMusic)), partial.sourceFilters)
    }
}
