/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.okhttp.OkHttpDataSource
import `in`.melo.data.AudioFileRecord
import `in`.melo.data.AudioIndex
import `in`.melo.data.Music
import `in`.melo.data.YOUTUBE_FILE_PREFIX
import `in`.melo.data.isLocalTrack
import `in`.melo.data.youtube.MatchQuery
import `in`.melo.data.youtube.TrackMatcher
import `in`.melo.data.youtube.YouTubeFailure
import `in`.melo.data.youtube.YouTubeMusic
import `in`.melo.data.youtube.YouTubeStream
import `in`.melo.data.youtube.innertubex.InnerTubeXResolver
import `in`.melo.data.youtube.newpipe.NewPipeResolver
import `in`.melo.data.youtube.youTubeVideoId
import android.util.Log
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Addresses of tracks read from YouTube Music: `ytm://track/<videoId>` for a YouTube Music track,
 * `ytm://match/<id>?…` for a Spotify track, matched on YouTube Music by [TrackMatcher].
 */
internal object YouTubeUris {
    const val SCHEME = "ytm"

    fun isYouTube(uri: Uri?): Boolean = uri?.scheme == SCHEME

    /** The address that plays [track] from YouTube Music, or null when it plays another way. */
    fun of(track: Music): Uri? {
        track.youTubeVideoId?.let { return Uri.parse("$SCHEME://track/$it") }
        if (track.isLocalTrack || !track.id.startsWith("spotify:track:")) return null
        return Uri.Builder().scheme(SCHEME).authority("match").appendPath(track.id)
            .appendQueryParameter("title", track.title).appendQueryParameter("artists", track.subtitle)
            .appendQueryParameter("duration", track.durationMs.toString()).appendQueryParameter("album", track.album)
            .build()
    }

    /** The file name the caches know this track's audio by. */
    fun fileHex(trackId: String): String =
        YOUTUBE_FILE_PREFIX + (trackId.substringAfter("ytm:track:", "").ifEmpty { "sp-" + trackId.substringAfterLast(':') })

    @androidx.annotation.OptIn(UnstableApi::class)
    fun cacheKey(trackId: String): String = AudioCache.key(fileHex(trackId))

    /**
     * A capped stream is a different file from the full one, so it is cached under a name of its
     * own and never stands in for the full copy.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun cacheKey(trackId: String, ceiling: Long?): String =
        if (ceiling == null) cacheKey(trackId) else AudioCache.key(fileHex(trackId) + "-" + ceiling / 1000 + "k")

    private const val CEILING = "cap"

    /** [uri] asking for a stream of at most [ceiling] bit/s, or for the best one when null. */
    fun withCeiling(uri: Uri, ceiling: Long?): Uri {
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.filter { it != CEILING }.forEach { name ->
            uri.getQueryParameters(name).forEach { builder.appendQueryParameter(name, it) }
        }
        if (ceiling != null) builder.appendQueryParameter(CEILING, ceiling.toString())
        return builder.build()
    }

    /** The highest bitrate [uri] may be read at, or null for the best stream. */
    fun ceiling(uri: Uri): Long? = uri.getQueryParameter(CEILING)?.toLongOrNull()

    /** The track id an address plays, as the queue and the indexes know it. */
    fun trackId(uri: Uri): String? = when (uri.authority) {
        "track" -> uri.lastPathSegment?.let { "ytm:track:$it" }
        "match" -> uri.lastPathSegment
        else -> null
    }

    fun matchQuery(uri: Uri): MatchQuery? {
        if (uri.authority != "match") return null
        val id = uri.lastPathSegment ?: return null
        return MatchQuery(
            key = id, title = uri.getQueryParameter("title").orEmpty(), artists = uri.getQueryParameter("artists").orEmpty(),
            durationMs = uri.getQueryParameter("duration")?.toIntOrNull() ?: 0, album = uri.getQueryParameter("album").orEmpty(),
        )
    }
}

/**
 * Reads a YouTube Music audio stream: resolves its address through InnerTubeX, and through NewPipe
 * when InnerTubeX finds none that opens, then reads it in bounded ranges, since the CDN throttles
 * or refuses open-ended requests. A refused address is resolved again through another client.
 */
/** The bitrate of the YouTube stream each track last opened, for the audio pipeline: WebM carries none. */
internal object YouTubeServed {
    /** The bitrate YouTube states for the stream: its peak, well above what most of the track uses. */
    val kbps = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** The stream's size in bytes, when YouTube gave it. */
    val bytes = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * What the stream just opened states of itself. Both are replaced together: a size left over from an
     * earlier stream of the same track (another format, or a capped copy) would be divided by this
     * one's length and read as a bitrate it never had.
     */
    fun record(id: String, kbps: Long, bytes: Long) {
        if (kbps > 0) this.kbps[id] = kbps.toInt() else this.kbps.remove(id)
        if (bytes > 0) this.bytes[id] = bytes else this.bytes.remove(id)
    }

    /**
     * The stream's average bitrate, its size over [durationMs]; the stated peak when the size is unknown.
     * An average cannot exceed the peak the stream states, so one that does comes from a size or a
     * length that is not this stream's, and the stated peak stands in.
     */
    fun averageKbps(id: String, durationMs: Long): Int? {
        val peak = kbps[id]
        val average = bytes[id]?.takeIf { it > 0 && durationMs > 0 }?.let { (it * 8 / durationMs).toInt() }
        return when {
            average == null -> peak
            peak != null && average > peak * 5 / 4 -> peak
            else -> average
        }
    }
}

@UnstableApi
internal class YouTubeDataSource private constructor(private val context: Context) : BaseDataSource(true) {
    class Factory(context: Context) : DataSource.Factory {
        private val app = context.applicationContext
        init { YouTubeMusic.init(app); TrackMatcher.init(app); InnerTubeXResolver.init(app) }
        override fun createDataSource(): DataSource = YouTubeDataSource(app)
    }

    private var delegate: HttpDataSource? = null
    private var stream: YouTubeStream? = null
    private var spec: DataSpec? = null
    private var position = 0L
    private var requestEnd = UNSET
    private var resourceEnd = UNSET
    private var bytesLeftInRange = 0L
    private var rangeYielded = false
    private var opened = false
    private var rangeBytes = 1024L * 1024

    /** The cache entry this open fills, and the length of the file already in it; see [cachedFileLength]. */
    private var cacheKey = ""
    private var pinnedLength = 0L

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        transferInitializing(dataSpec)
        val uri = dataSpec.uri
        val trackId = YouTubeUris.trackId(uri) ?: throw IOException("Unknown YouTube Music address.")
        val videoId = when (uri.authority) {
            "track" -> checkNotNull(uri.lastPathSegment)
            else -> YouTubeUris.matchQuery(uri)?.let(TrackMatcher::resolve)
                ?: throw YouTubeFailure("This track was not found on YouTube Music.", "NO_MATCH")
        }
        val ceiling = YouTubeUris.ceiling(uri)
        cacheKey = AudioCache.keys.buildCacheKey(dataSpec)
        pinnedLength = cachedFileLength(cacheKey)
        position = dataSpec.position
        requestEnd = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.position + dataSpec.length else UNSET
        val length = openThroughInnerTubeX(dataSpec, trackId, videoId, ceiling) ?: openThroughNewPipe(dataSpec, trackId, videoId, ceiling)
        `in`.melo.data.youtube.YouTubeBlock.cleared()
        return length
    }

    /**
     * The fallback: NewPipe reads the watch page and solves the address itself. A refused address is
     * resolved afresh; a track that cannot be played at all (age, region, private) fails at once.
     */
    private fun openThroughNewPipe(dataSpec: DataSpec, trackId: String, videoId: String, ceiling: Long?): Long {
        val maxKbps = ceiling?.let { (it / 1000).toInt() } ?: Int.MAX_VALUE
        var failure: IOException? = null
        for (attempt in 0 until MAX_ATTEMPTS) {
            val found = try {
                runBlocking { NewPipeResolver.resolve(videoId, maxKbps) }
            } catch (unplayable: NewPipeResolver.PermanentlyUnplayableException) {
                throw YouTubeFailure(unplayable.message ?: "This track cannot be played.", "UNPLAYABLE")
            }
            val current = YouTubeStream(
                videoId = videoId, url = found.url, userAgent = found.headers["User-Agent"] ?: USER_AGENT, client = "NEWPIPE",
                contentLength = found.contentLength ?: 0L, mimeType = found.mimeType, bitrate = found.kbps * 1000L,
                sampleRate = 0, expiresAtMs = 0L, headers = found.headers,
            )
            stream = current
            rangeBytes = rangeBytesFor(found.url)
            resourceEnd = if (current.contentLength > 0) current.contentLength else UNSET
            if (resourceEnd != UNSET && position > resourceEnd) {
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }
            startOverIfDifferentFile(current.contentLength)
            try {
                openDelegate(current)
                // Only the full stream is the track's file; a capped one stays out of the index.
                if (resourceEnd != UNSET && ceiling == null) AudioIndex.get(context).attachDirectFile(trackId, AudioFileRecord(YouTubeUris.fileHex(trackId), resourceEnd, ""))
                YouTubeServed.record(trackId, current.bitrate / 1000, current.contentLength)
                opened = true
                transferStarted(dataSpec)
                val end = knownEnd()
                return if (end == UNSET) C.LENGTH_UNSET.toLong() else end - dataSpec.position
            } catch (refused: HttpDataSource.InvalidResponseCodeException) {
                if (refused.responseCode !in REFUSED) throw refused
                delegate?.close(); delegate = null
                NewPipeResolver.onRefused(videoId)
                Log.w(LOG_TAG, "NewPipe stream refused (${refused.responseCode}), attempt ${attempt + 1} of $MAX_ATTEMPTS")
                failure = refused
            }
        }
        throw failure ?: YouTubeFailure("The audio of this track could not be opened.")
    }

    /**
     * The length of the file already cached under [key], or 0 when nothing is cached there yet.
     *
     * Googlevideo serves several files for one track (Premium's ~256 kbps Opus, the ordinary Opus,
     * AAC), and a resolve is free to land on any of them. Bytes of two of them under one key make
     * an entry that looks complete and stops decoding where one file gives way to the other, so
     * every open is held to the file already there. Its length is what tells two files apart.
     */
    private fun cachedFileLength(key: String): Long =
        listOf(AudioCache.cache(context), DownloadCenter.cache(context)).firstNotNullOfOrNull { cache ->
            runCatching {
                if (cache.getCachedSpans(key).isEmpty()) null
                else ContentMetadata.getContentLength(cache.getContentMetadata(key)).takeIf { it > 0 }
            }.getOrNull()
        } ?: 0L

    private fun isDifferentFile(length: Long?): Boolean =
        pinnedLength > 0 && length != null && length > 0 && length != pinnedLength

    /**
     * Clears the recent-audio entry when the stream about to be written is not the file it holds,
     * so the new one is cached whole rather than spliced onto the old. A download is the
     * listener's own copy and is left as it is.
     */
    private fun startOverIfDifferentFile(length: Long) {
        if (!isDifferentFile(length)) return
        val cache = AudioCache.cache(context)
        if (cache.getCachedSpans(cacheKey).isEmpty()) return
        Log.w(LOG_TAG, "Cached copy of $cacheKey is another file ($pinnedLength bytes, now $length); starting it over")
        runCatching {
            cache.removeResource(cacheKey)
            cache.applyContentMetadataMutations(cacheKey, ContentMetadataMutations().also { ContentMetadataMutations.setContentLength(it, length) })
        }
        pinnedLength = length
    }

    /** Opens the first range with the minting client's headers; anything but audio is the CDN refusing. */
    private fun openDelegate(current: YouTubeStream) {
        delegate = OkHttpDataSource.Factory(YouTubeMusic.http).setUserAgent(current.userAgent)
            .setDefaultRequestProperties(current.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) })
            .createDataSource()
        openNextRange()
        val type = delegate?.responseHeaders?.entries?.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull()
        if (type != null && !type.startsWith("audio/") && !type.startsWith("application/octet-stream")) {
            throw HttpDataSource.InvalidResponseCodeException(403, null, null, emptyMap(), spec ?: DataSpec(Uri.EMPTY), ByteArray(0))
        }
    }

    /**
     * Asks InnerTubeX, which scores its clients for this track and their current health. A client
     * the CDN refuses is skipped for the track, and a first refusal while signed in asks again with
     * the account only. Null when InnerTubeX found nothing that opens, for NewPipe to try.
     */
    private fun openThroughInnerTubeX(dataSpec: DataSpec, trackId: String, videoId: String, ceiling: Long?): Long? {
        if (!InnerTubeXResolver.ready) return null
        val maxKbps = ceiling?.let { (it / 1000).toInt() } ?: Int.MAX_VALUE
        val known = YouTubeMusic.needsAccount(videoId) && YouTubeMusic.signedIn
        var asAccount = known
        val skipped = HashSet<String>()
        for (attempt in 0 until MAX_ATTEMPTS) {
            var found = try {
                runBlocking { InnerTubeXResolver.extract(videoId, maxKbps, skipped, asAccount, YouTubeMusic.premiumAudioOn) }
            } catch (interrupted: InterruptedException) {
                throw interrupted
            } catch (failure: Exception) {
                Log.w(LOG_TAG, "InnerTubeX found no stream: ${failure.javaClass.simpleName}")
                null
            }
            if (found == null) {
                // The account could not open it: the ordinary ask, once.
                if (asAccount) { asAccount = false; continue }
                Log.w(LOG_TAG, "InnerTubeX found nothing that opens; trying NewPipe")
                return null
            }
            if (isDifferentFile(found.contentLength)) {
                // Premium's Opus and the ordinary one are the usual pair a resolve flips between;
                // the other rung is very likely the file already cached.
                val other = try {
                    runBlocking { InnerTubeXResolver.extract(videoId, maxKbps, skipped, asAccount, !YouTubeMusic.premiumAudioOn) }
                } catch (interrupted: InterruptedException) {
                    throw interrupted
                } catch (failure: Exception) {
                    null
                }
                if (other != null && !isDifferentFile(other.contentLength)) found = other
            }
            val current = YouTubeStream(
                videoId = videoId, url = found.url, userAgent = found.userAgent ?: USER_AGENT, client = found.profileId,
                contentLength = found.contentLength ?: 0L, mimeType = found.mimeType, bitrate = found.kbps * 1000L,
                sampleRate = 0, expiresAtMs = 0L, headers = found.headers,
            )
            stream = current
            rangeBytes = rangeBytesFor(found.url)
            resourceEnd = if (current.contentLength > 0) current.contentLength else UNSET
            if (resourceEnd != UNSET && position > resourceEnd) {
                throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            }
            startOverIfDifferentFile(current.contentLength)
            try {
                openDelegate(current)
                found.loudnessDb?.let { TrackLoudness.rememberYouTube(videoId, it.toFloat()) }
                if (resourceEnd != UNSET && ceiling == null) AudioIndex.get(context).attachDirectFile(trackId, AudioFileRecord(YouTubeUris.fileHex(trackId), resourceEnd, ""))
                if (asAccount && !known) YouTubeMusic.rememberNeedsAccount(videoId)
                YouTubeServed.record(trackId, current.bitrate / 1000, current.contentLength)
                opened = true
                transferStarted(dataSpec)
                val end = knownEnd()
                return if (end == UNSET) C.LENGTH_UNSET.toLong() else end - dataSpec.position
            } catch (refused: HttpDataSource.InvalidResponseCodeException) {
                if (refused.responseCode !in REFUSED) throw refused
                delegate?.close(); delegate = null
                InnerTubeXResolver.onRefused(found.url) ?: InnerTubeXResolver.exclude(videoId, found.profileId)
                skipped += found.profileId
                // Refused on the first try while signed in: ask again with the account only.
                if (attempt == 0 && !asAccount && YouTubeMusic.signedIn) asAccount = true
            }
        }
        Log.w(LOG_TAG, "InnerTubeX streams were refused; trying NewPipe")
        return null
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val source = delegate ?: return C.RESULT_END_OF_INPUT
        if (bytesLeftInRange <= 0L) {
            val end = knownEnd()
            if (end != UNSET && position >= end) return C.RESULT_END_OF_INPUT
            source.close()
            openNextRange()
            if (bytesLeftInRange <= 0L) return C.RESULT_END_OF_INPUT
        }
        val read = source.read(buffer, offset, minOf(length.toLong(), bytesLeftInRange).toInt())
        if (read == C.RESULT_END_OF_INPUT) {
            // The range ended early: open the next one from where reading stopped.
            if (!rangeYielded) return C.RESULT_END_OF_INPUT
            bytesLeftInRange = 0L
            return read(buffer, offset, length)
        }
        rangeYielded = true
        position += read
        bytesLeftInRange -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = spec?.uri

    override fun close() {
        bytesLeftInRange = 0L
        try { delegate?.close() } finally {
            delegate = null
            if (opened) { opened = false; transferEnded() }
        }
    }

    private fun knownEnd(): Long = when {
        requestEnd != UNSET && resourceEnd != UNSET -> minOf(requestEnd, resourceEnd)
        requestEnd != UNSET -> requestEnd
        else -> resourceEnd
    }

    private fun openNextRange() {
        val source = checkNotNull(delegate)
        val address = checkNotNull(stream).url
        val end = knownEnd()
        val length = minOf(rangeBytes, if (end != UNSET) end - position else Long.MAX_VALUE)
        rangeYielded = false
        if (length <= 0L) { bytesLeftInRange = 0L; return }
        try {
            source.open(DataSpec.Builder().setUri(address).setPosition(position).setLength(length).build())
        } catch (failure: HttpDataSource.InvalidResponseCodeException) {
            if (failure.responseCode == 416) { bytesLeftInRange = 0L; return }
            throw failure
        }
        val served = source.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()
            ?.let { CONTENT_RANGE.find(it) }
        if (served != null) {
            val (_, last, total) = served.destructured
            bytesLeftInRange = last.toLong() - position + 1
            total.toLongOrNull()?.let { resourceEnd = it }
        } else bytesLeftInRange = length
    }

    private companion object {
        const val LOG_TAG = "MeloYouTube"
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** The VR and simple TV clients' addresses are throttled past half a megabyte a range; the others serve a full one. */
        fun rangeBytesFor(url: String): Long {
            val client = Uri.parse(url).getQueryParameter("c")?.uppercase(java.util.Locale.ROOT)
            return if (client == "ANDROID_VR" || client?.startsWith("TVHTML5_SIMPLY") == true) 512L * 1024 else 1024L * 1024
        }
        const val MAX_ATTEMPTS = 3
        val UNSET = C.LENGTH_UNSET.toLong()
        val REFUSED = setOf(401, 403, 404, 410)
        val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+|\*)""")
    }
}
