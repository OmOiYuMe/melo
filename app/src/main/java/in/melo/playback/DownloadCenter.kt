/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.*
import `in`.melo.MainActivity
import `in`.melo.R
import `in`.melo.data.*
import `in`.melo.data.addons.AddonClient
import `in`.melo.data.addons.AddonMatcher
import `in`.melo.data.addons.AddonResolver
import `in`.melo.data.addons.AddonUris
import `in`.melo.data.addons.ResolvedStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.concurrent.Executors

data class DownloadedTrack(
    val track: Music, val isComplete: Boolean, val percent: Float,
    val bytes: Long = 0, val totalBytes: Long = 0, val failed: Boolean = false,
    val queued: Boolean = false, val paused: Boolean = false,
    /** When the file finished downloading, in milliseconds; 0 until it has. */
    val completedAtMs: Long = 0,
)

/** Persistent user requests share track files; a foreground service owns preparation and transfer. */
@UnstableApi
object DownloadCenter {
    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null
    private var app: Context? = null
    private var records = linkedMapOf<String, DownloadCollection>()
    private val failed = hashSetOf<String>()
    private val failures = hashMapOf<String, () -> Unit>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow<Map<String, DownloadedTrack>>(emptyMap())
    val downloads = mutable.asStateFlow()
    private val mutableCollections = MutableStateFlow<Map<String, CollectionProgress>>(emptyMap())
    val collections = mutableCollections.asStateFlow()
    private val samples = ArrayDeque<Pair<Long, Long>>()
    private var speed = 0.0
    private var loaded = false
    private var migrateLegacy = false
    private var preparation: Pair<String, Job>? = null
    private var sweep: Job? = null
    private val mutableBytes = MutableStateFlow(0L)
    /** Bytes actually held by explicit downloads, refreshed once removals have been swept. */
    val storedBytes = mutableBytes.asStateFlow()

    @Synchronized fun cache(context: Context): SimpleCache = cache ?: SimpleCache(
        File(context.applicationContext.noBackupFilesDir, "offline-audio"), NoOpCacheEvictor(), AudioCache.database(context),
    ).also { cache = it }

    @Synchronized fun manager(context: Context): DownloadManager = manager ?: run {
        val application = context.applicationContext
        app = application
        if (!loaded) {
            val file = AtomicFile(File(application.noBackupFilesDir, "download-collections.json"))
            val stored = runCatching { file.openRead().bufferedReader().use { it.readText() } }.getOrNull()
            migrateLegacy = stored == null
            records = runCatching { decodeDownloadCollections(stored.orEmpty()) }
                .getOrDefault(emptyList()).associateByTo(linkedMapOf()) { it.item.id }
            loaded = true
        }
        val executor = Executors.newFixedThreadPool(2)
        // Tracks are kept as their YouTube Music file, or as an add-on's file. YouTube Music files have no length before they are opened:
        // the chain writes them whole. Earlier Spotify HLS requests only ever need removing, which a
        // progressive downloader does by key; the sweep then releases their segments.
        val youtubeWriter = CacheDataSource.Factory().setCache(cache(application)).setCacheKeyFactory(AudioCache.keys)
            .setUpstreamDataSourceFactory(CacheDataSource.Factory().setCache(AudioCache.cache(application)).setCacheKeyFactory(AudioCache.keys)
                .setCacheWriteDataSinkFactory(null).setUpstreamDataSourceFactory(YouTubeDataSource.Factory(application)))
        // An add-on's file is fetched from its host as it is, under a key of its own.
        val addonWriter = CacheDataSource.Factory().setCache(cache(application))
            .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(AddonClient.client))
        val downloaders = DownloaderFactory { request ->
            val writer = if (isAddonFileKey(request.customCacheKey)) addonWriter else youtubeWriter
            ProgressiveDownloader(MediaItem.Builder().setUri(request.uri).setCustomCacheKey(request.customCacheKey).build(), writer, executor)
        }
        DownloadManager(application, DefaultDownloadIndex(AudioCache.database(application)), downloaders).also { created ->
            manager = created
            created.maxParallelDownloads = 2
            created.addListener(object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) {
                    // Existing 1.1.0 downloads have no collection metadata: preserve them as singles.
                    publish()
                    if (migrateLegacy) mutable.value.values.filter { entry -> records.values.none { record -> record.tracks.any { it.id == entry.track.id } } }
                        .forEach { records[it.track.id] = DownloadCollection(it.track, listOf(it.track)) }
                    migrateLegacy = false
                    val kept = records.values.flatMap { it.tracks }.mapTo(hashSetOf()) { it.id }
                    val orphaned = mutableListOf<String>()
                    downloadManager.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) {
                        val request = cursor.download.request
                        // Spotify HLS files from the native-engine builds can no longer play:
                        // drop them, and their collections queue them again from YouTube Music.
                        val known = request.uri.scheme == YouTubeUris.SCHEME || isAddonFileKey(request.customCacheKey)
                        if (request.id !in kept || !known) orphaned.add(request.id)
                    } }
                    orphaned.forEach(downloadManager::removeDownload)
                    save(); publish()
                    // Also reclaims audio left behind by removals made before this sweep existed.
                    scheduleSweep()
                }
                override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                    publish()
                    if (download.state == Download.STATE_COMPLETED) scope.launch(Dispatchers.IO) { AudioIndex.get(application).flush() }
                }
                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                    decodedTracks.remove(download.request.id); publish(); scheduleSweep()
                }
            })
            scope.launch { NetworkMonitor.online.collect { online ->
                if (online) created.resumeDownloads() else created.pauseDownloads()
                samples.clear(); speed = 0.0; publish()
            } }
        }
    }

    private fun scheduleSweep() {
        val context = app ?: return
        val current = manager ?: return
        sweep?.cancel()
        sweep = scope.launch(Dispatchers.IO) {
            delay(SWEEP_DELAY_MS)
            sweepOrphanedAudio(context, current)
        }
    }

    /** Removed downloads can leave audio behind (the segments of earlier Spotify HLS downloads,
     * which the progressive downloader cannot enumerate). Audio is keyed by file, so every audio
     * key no live download refers to is released. */
    private fun sweepOrphanedAudio(context: Context, current: DownloadManager) {
        val store = cache(context)
        val index = AudioIndex.get(context)
        val live = hashSetOf<String>()
        current.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) {
            val download = cursor.download
            if (download.state == Download.STATE_REMOVING) continue
            // The key it was written under (a capped file has its own) and the file the index knows.
            val written = download.request.customCacheKey
            val indexed = index.record(download.request.id)?.file?.hex?.let(AudioCache::key)
            // A live download whose file is unknown could share any key: keep everything.
            if (written == null && indexed == null) { mutableBytes.value = store.cacheSpace; return }
            written?.let(live::add)
            indexed?.let(live::add)
        } }
        store.keys.filter { (AudioCache.isAudioKey(it) || isAddonFileKey(it)) && it !in live }.forEach(store::removeResource)
        mutableBytes.value = store.cacheSpace
    }

    private fun save() {
        val context = app ?: return
        val file = AtomicFile(File(context.noBackupFilesDir, "download-collections.json"))
        val stream = file.startWrite()
        try { stream.write(encodeDownloadCollections(records.values).toByteArray()); file.finishWrite(stream) }
        catch (failure: Exception) { file.failWrite(stream); throw failure }
    }

    /**
     * Each download's track, decoded once. Publishing runs every second while anything
     * downloads, over every download there is, so decoding each one's JSON afresh every
     * time was thousands of throwaway objects a second for a large library.
     */
    private val decodedTracks = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Music>>()

    private fun trackOf(request: androidx.media3.exoplayer.offline.DownloadRequest): Music? {
        val fingerprint = request.data.contentHashCode()
        decodedTracks[request.id]?.let { (seen, track) -> if (seen == fingerprint) return track }
        val track = decodePins(request.data.decodeToString()).firstOrNull() ?: return null
        decodedTracks[request.id] = fingerprint to track
        return track
    }

    internal fun publish() {
        val current = manager ?: return
        val active = current.currentDownloads.associateBy { it.request.id }
        val found = linkedMapOf<String, DownloadedTrack>()
        val wanted = records.values.flatMap { it.tracks }.associateBy { it.id }
        // The index can change under the cursor while it is read (a removal, a finished
        // download), and the cursor then fails on a row that is no longer there. The next
        // publish, a second later, reads it whole; until then the last one stands.
        try { current.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) {
            val download = active[cursor.download.request.id] ?: cursor.download
            val track = trackOf(download.request) ?: continue
            if (!migrateLegacy && track.id !in wanted) continue
            if (download.state == Download.STATE_REMOVING) continue
            val complete = download.state == Download.STATE_COMPLETED
            val expected = download.contentLength.takeIf { it > 0 } ?: app?.let { AudioIndex.get(it).record(track.id)?.file?.expectedBytes } ?: 0
            val percent = if (complete) 100f else maxOf(download.percentDownloaded.coerceAtLeast(0f),
                if (expected > 0) (download.bytesDownloaded * 100f / expected).coerceAtMost(99.9f) else 0f)
            found[track.id] = DownloadedTrack(track, complete,
                percent, download.bytesDownloaded, expected,
                download.state == Download.STATE_FAILED, paused = !NetworkMonitor.online.value,
                completedAtMs = if (complete) download.updateTimeMs else 0)
        } } } catch (unreadable: IllegalStateException) {
            return
        } catch (unreadable: android.database.SQLException) {
            return
        }
        wanted.forEach { (id, track) -> if (id !in found) found[id] = DownloadedTrack(
            track, false, 0f, failed = id in failed, queued = true, paused = !NetworkMonitor.online.value,
        ) }
        mutable.value = found
        val now = SystemClock.elapsedRealtime()
        val bytes = found.values.sumOf { it.bytes }
        if (samples.lastOrNull()?.second?.let { bytes < it } == true) samples.clear()
        samples.addLast(now to bytes)
        while (samples.size > 2 && samples.first().first < now - 15_000) samples.removeFirst()
        val first = samples.first()
        speed = if (now - first.first >= 1_000) (bytes - first.second) * 1000.0 / (now - first.first) else 0.0
        mutableCollections.value = records.mapValues { (_, value) ->
            collectionProgress(value, found, failed, !NetworkMonitor.online.value, speed)
        }
    }

    fun start(context: Context) {
        manager(context); publish()
        if (context !is MeloDownloadService && hasWork()) ContextCompat.startForegroundService(context, Intent(context, MeloDownloadService::class.java))
    }

    fun enqueue(context: Context, item: Music, tracks: List<Music>, onFailure: () -> Unit = {}) {
        manager(context)
        val spotify = tracks.filterNot(Music::isLocalTrack)
        if (spotify.isEmpty()) return
        records[item.id] = DownloadCollection(item, spotify)
        spotify.forEach { track ->
            failed.remove(track.id); failures[track.id] = onFailure
            if (mutable.value[track.id]?.failed == true) manager?.removeDownload(track.id)
        }
        save(); publish()
        ContextCompat.startForegroundService(context.applicationContext, Intent(context, MeloDownloadService::class.java))
    }

    /** Compatibility for callers requesting an individual track. */
    fun add(context: Context, track: Music, onFailure: () -> Unit) = enqueue(context, track, listOf(track), onFailure)

    internal suspend fun prepareNext(): Boolean = coroutineScope {
        if (!NetworkMonitor.online.value) return@coroutineScope false
        val current = manager ?: return@coroutineScope false
        if (!current.isInitialized) return@coroutineScope false
        val track = records.values.flatMap { it.tracks }.firstOrNull { mutable.value[it.id]?.queued == true && it.id !in failed } ?: return@coroutineScope false
        val operation = async(start = CoroutineStart.LAZY) { prepareTrack(track, current) }
        preparation = track.id to operation
        try { operation.start(); operation.await() }
        catch (cancelled: CancellationException) { currentCoroutineContext().ensureActive() }
        finally { if (preparation?.second === operation) preparation = null }
        publish()
        true
    }

    private suspend fun prepareTrack(track: Music, current: DownloadManager) {
        val context = checkNotNull(app)
        try {
            withContext(Dispatchers.IO) { AudioIndex.get(context).describe(track, played = false) }
            // YouTube Music tracks and Spotify tracks are both kept as their YouTube Music file, at
            // the download quality of the connection it is fetched on. A capped file has a key of
            // its own, which playback reads back from the request. At Lossless, an add-on that
            // allows downloads and holds the recording supplies the file instead.
            val settings = `in`.melo.data.preferences.SettingsStore.get(context).settings.value
            val quality = `in`.melo.data.AudioQuality.currentDownload(context, settings)
            val addonFile = addonFileFor(context, track, quality == `in`.melo.data.AudioQuality.LOSSLESS)
            val request = if (addonFile != null) {
                DownloadRequest.Builder(track.id, android.net.Uri.parse(addonFile.stream.url))
                    .setCustomCacheKey(addonFileKey(addonFile.addonId, track.id))
                    .setData(encodePins(listOf(track)).toByteArray()).build()
            } else {
                val ceiling = quality.ceiling
                val uri = YouTubeUris.withCeiling(checkNotNull(YouTubeUris.of(track)), ceiling)
                DownloadRequest.Builder(track.id, uri).setCustomCacheKey(YouTubeUris.cacheKey(track.id, ceiling))
                    .setData(encodePins(listOf(track)).toByteArray()).build()
            }
            // A user can cancel a collection while it is being prepared.
            if (records.values.any { record -> record.tracks.any { it.id == track.id } }) {
                current.addDownload(request)
                // Wait for the persistent index before selecting the next missing track.
                withTimeout(5_000) { while (current.downloadIndex.getDownload(track.id) == null) delay(50) }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (NetworkMonitor.online.value) { failed.add(track.id); failures.remove(track.id)?.invoke() }
        }
    }

    /**
     * The add-on file a download keeps, or null for the YouTube Music file. A row picked from an
     * add-on has no other source, so it fails when its add-on keeps to playback.
     */
    private suspend fun addonFileFor(context: Context, track: Music, lossless: Boolean): ResolvedStream? {
        AddonResolver.init(context)
        AddonUris.split(track.id)?.let { (addonId, rowId) ->
            return checkNotNull(withContext(Dispatchers.IO) { AddonResolver.streamRow(addonId, rowId, forDownload = true) })
        }
        if (!lossless) return null
        val target = AddonMatcher.Target(
            title = track.title,
            artist = track.subtitle,
            durationSec = (track.durationMs / 1000).takeIf { it > 0 },
            album = track.album.ifBlank { null },
        )
        return runCatching { withContext(Dispatchers.IO) { AddonResolver.directStream(track.id, target, forDownload = true) } }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
    }

    internal fun hasWork(): Boolean = records.values.any { collection -> collection.tracks.any { track ->
        val state = mutable.value[track.id]
        track.id !in failed && state?.failed != true && state?.isComplete != true
    } } || manager?.currentDownloads?.any { it.state == Download.STATE_REMOVING } == true

    fun remove(context: Context, itemId: String) {
        manager(context)
        // Removing a group or an explicit single preserves files referenced by other requests.
        val removed = records.remove(itemId) ?: return
        removeUnreferenced(removed.tracks.map { it.id })
    }

    fun cancel(context: Context, itemId: String) {
        manager(context)
        val removed = records[itemId] ?: return
        val completed = mutable.value.filterValues { it.isComplete }.keys
        records = cancelDownloadCollection(records, itemId, completed).toMap(linkedMapOf())
        removeUnreferenced(removed.tracks.map { it.id })
    }

    private fun removeUnreferenced(candidates: List<String>) {
        save()
        val kept = records.values.flatMap { it.tracks }.mapTo(hashSetOf()) { it.id }
        preparation?.takeIf { it.first !in kept }?.second?.cancel()
        candidates.filterNot { it in kept }.forEach { manager?.removeDownload(it); failed.remove(it); failures.remove(it) }
        publish()
    }
    fun removeAll(context: Context) {
        manager(context); records.clear(); preparation?.second?.cancel(); failed.clear(); failures.clear(); save(); manager?.removeAllDownloads(); publish()
    }
    fun sizeBytes(context: Context): Long = cache(context).cacheSpace

    /** What a finished download's file is: its format as the file itself says, and its bitrate. */
    data class FileInfo(val mimeType: String?, val bitrateBps: Int?)

    fun fileInfo(context: Context, track: Music, bytes: Long): FileInfo {
        val mime = runCatching {
            val key = manager(context).downloadIndex.getDownload(track.id)?.request?.customCacheKey ?: track.id
            val file = cache(context).getCachedSpans(key).firstOrNull { it.isCached && it.file != null }?.file
            file?.inputStream()?.use { input -> ByteArray(12).also { input.read(it) } }?.let(::sniffMime)
        }.getOrNull()
        val bps = `in`.melo.data.fileBitrate(0, bytes, track.durationMs.toLong())
        return FileInfo(mime, `in`.melo.data.plausibleBitrate(mime, bps))
    }

    private fun sniffMime(head: ByteArray): String? {
        fun at(offset: Int, text: String) = text.indices.all { head[offset + it] == text[it].code.toByte() }
        return when {
            head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() -> "audio/opus"
            at(4, "ftyp") -> "audio/mp4a-latm"
            at(0, "OggS") -> "audio/ogg"
            at(0, "fLaC") -> "audio/flac"
            at(0, "RIFF") -> "audio/wav"
            at(0, "ID3") || (head[0] == 0xFF.toByte() && head[1].toInt() and 0xE0 == 0xE0) -> "audio/mpeg"
            else -> null
        }
    }
    private const val SWEEP_DELAY_MS = 500L

    /** Where an add-on's file is kept: by add-on and track, apart from every YouTube Music file. */
    private const val ADDON_FILE_KEY = "addonfile:"
    internal fun addonFileKey(addonId: String, trackId: String) = "$ADDON_FILE_KEY$addonId:$trackId"
    internal fun isAddonFileKey(key: String?) = key?.startsWith(ADDON_FILE_KEY) == true
}

/** Owns even the preparation phase, so leaving the activity never abandons a batch. */
@UnstableApi
class MeloDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null
    private val notificationItems = linkedSetOf<String>()
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // First, before anything that reads the download index: the system allows only
        // seconds between the start and this call.
        try {
            startForeground(NOTIFICATION, notification())
        } catch (refused: IllegalStateException) {
            // Android 12+ refuses a start from the background (ForegroundServiceStartNotAllowed
            // is one of these), and Android 15 once the day's data-sync time is used up. The
            // downloads wait for the next time Melo is opened, which starts this again.
            DownloadCenter.manager(this).pauseDownloads()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        lastStartId = startId
        DownloadCenter.start(this)
        if (worker?.isActive != true) worker = scope.launch {
            val updates = launch { while (isActive) {
                DownloadCenter.publish()
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
                delay(1_000)
            } }
            try {
                do {
                    if (!DownloadCenter.prepareNext()) delay(500)
                } while (DownloadCenter.hasWork())
            } finally {
                updates.cancel()
                withContext(NonCancellable + Dispatchers.IO) { AudioIndex.get(this@MeloDownloadService).flush() }
                stopForeground(STOP_FOREGROUND_REMOVE)
                // Not stopSelf(): a start that arrived meanwhile is owed its startForeground,
                // and stopping under it is a crash. That start's own command picks the work up.
                stopSelfResult(lastStartId)
            }
        }
        // Not sticky: a restart by the system comes from the background, where a data-sync
        // service may not start. Opening Melo resumes whatever is left.
        return START_NOT_STICKY
    }
    private var lastStartId = 0
    private fun notification(): Notification {
        val all = DownloadCenter.collections.value
        notificationItems.addAll(all.filterValues { !it.isComplete }.keys)
        val progress = all.filterKeys { it in notificationItems }.values.toList()
        val done = progress.sumOf { it.completed }
        val total = progress.sumOf { it.total }
        val percent = if (total == 0) 100 else progress.sumOf { it.percent * it.total } / total
        val eta = progress.mapNotNull { it.remainingSeconds }.maxOrNull()
        val text = when {
            progress.any { it.paused } -> getString(R.string.download_waiting_network)
            progress.any { it.failed } -> getString(R.string.download_retry_needed)
            else -> downloadProgressText(this, percent, done, total, eta)
        }
        val title = progress.singleOrNull()?.collection?.item?.title ?: getString(R.string.library_tab_downloads)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_melo)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, percent, total == 0).setCategory(NotificationCompat.CATEGORY_PROGRESS).build()
    }
    override fun onTimeout(startId: Int, fgsType: Int) { DownloadCenter.manager(this).pauseDownloads(); stopSelf() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    private companion object { val CHANNEL = `in`.melo.data.MeloStorageIds.downloadNotificationChannel; const val NOTIFICATION = 7301 }
}

fun downloadProgressText(context: Context, percent: Int, completed: Int, total: Int, seconds: Long?): String {
    val eta = seconds?.let { if (it < 60) context.getString(R.string.download_eta_seconds, it)
        else context.getString(R.string.download_eta_minutes, (it + 59) / 60) }
        ?: context.getString(R.string.download_eta_calculating)
    return context.getString(R.string.collection_download_progress, percent, completed, total, eta)
}
