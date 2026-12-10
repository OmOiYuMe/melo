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
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the last rescan the user asked for found, shown once in the Library. */
data class LocalRescanResult(val report: ScanReport, val at: Long)

/**
 * Keeps the device's music, the excluded folders and the folder playlists in step: one scan at a
 * time, off the main thread, again whenever MediaStore says the files changed. Files are only read.
 */
class LocalLibrarySync(
    context: Context,
    private val scope: CoroutineScope,
    private val library: LocalLibrary,
    private val playlists: LocalPlaylistStore,
    private val prefs: LibraryPrefsStore,
    private val tracks: MutableStateFlow<List<Music>>,
) {
    private val app = context.applicationContext
    private val mutex = Mutex()
    private val mutableScanning = MutableStateFlow(false)
    /** A rescan is running. */
    val scanning: StateFlow<Boolean> = mutableScanning.asStateFlow()
    private val mutableResult = MutableStateFlow<LocalRescanResult?>(null)
    /** What the last rescan the user asked for found. */
    val result: StateFlow<LocalRescanResult?> = mutableResult.asStateFlow()
    private val mutableScan = MutableStateFlow<LocalScan?>(null)
    /** The last complete scan, with what each excluded folder hides. */
    val lastScan: StateFlow<LocalScan?> = mutableScan.asStateFlow()
    private var observerJob: Job? = null

    init {
        // A folder added to or taken off the exclusions applies on the next scan, which starts now.
        scope.launch { prefs.prefs.distinctUntilChangedBy { it.excludedFolders }.drop(1).collect { rescan(report = false) } }
    }

    /** Reads the device's music again; with [report], the Library says afterwards what changed. */
    fun rescan(report: Boolean = false): Job = scope.launch {
        mutex.withLock {
            if (report) mutableScanning.value = true
            try {
                val before = tracks.value.mapTo(HashSet(), Music::id)
                val scan = library.scan(prefs.prefs.value.excludedFolders) ?: return@withLock
                tracks.value = scan.tracks
                mutableScan.value = scan
                syncFolderPlaylists(scan)
                if (report) {
                    val inPlaylists = playlists.playlists.value.flatMap { it.tracks }.map(Music::id)
                    mutableResult.value = LocalRescanResult(scanReport(before, scan, inPlaylists), System.currentTimeMillis())
                }
            } finally {
                if (report) mutableScanning.value = false
            }
        }
    }

    fun clearResult() { mutableResult.value = null }

    /** Each folder playlist takes its folder's files as they are now, less what the exclusions hide. */
    private suspend fun syncFolderPlaylists(scan: LocalScan) {
        val links = prefs.prefs.value.folderLinks
        if (links.isEmpty()) return
        val shown = scan.tracks.mapTo(HashSet(), Music::id)
        links.forEach { (id, link) ->
            val playlist = playlists.get(id)
            if (playlist == null) { prefs.unlink(id); return@forEach }
            // A card taken out or a drive unplugged is not an empty folder: leave the playlist as it is.
            if (!library.volumeMounted(link.volume)) return@forEach
            val files = library.loadFolder(link.folder).filter { it.id in shown || it.id !in scan.allIds }
            val next = syncedFolderTracks(playlist.tracks, link.lastIds, files)
            if (next != null) playlists.replaceTracks(id, next)
            val ids = files.mapTo(HashSet(), Music::id)
            if (ids != link.lastIds) prefs.link(id, link.copy(lastIds = ids))
        }
    }

    /** Links a new folder playlist to its folder, so it follows it from now on. */
    fun linkFolder(playlistId: String, folder: MediaStoreFolder, tracks: List<Music>) {
        prefs.link(playlistId, FolderLink(folder.volume, folder.relativePath, tracks.mapTo(HashSet(), Music::id)))
    }

    /** The folder playlist already made from [folder], if there is one. */
    fun playlistFor(folder: MediaStoreFolder): String? = prefs.prefs.value.folderLinks.entries.firstOrNull { (id, link) ->
        playlists.get(id) != null && link.volume.equals(folder.volume, ignoreCase = true) &&
            normalizedFolderPath(link.relativePath) == normalizedFolderPath(folder.relativePath)
    }?.key

    /**
     * Rescans a few seconds after MediaStore reports a change (a download finished, a file deleted
     * in a file manager), once the burst of notifications is over.
     */
    fun watch() {
        if (observerJob != null) return
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                observerJob?.cancel()
                observerJob = scope.launch { delay(OBSERVER_SETTLE_MS); rescan(report = false) }
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
        observerJob = Job()
    }

    private companion object { const val OBSERVER_SETTLE_MS = 3_000L }
}
