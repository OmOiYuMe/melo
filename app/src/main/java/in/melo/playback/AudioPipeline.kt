/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import android.media.AudioFormat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import `in`.melo.data.AudioIndex
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import `in`.melo.data.addons.ResolvedStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the playing track goes through on its way out, stage by stage, as the
 * player itself reports it: the stream that was read, the decoder that read it,
 * the PCM it produced, and the AudioTrack it was written to.
 *
 * The output device and Android's mixer are not here: they belong to the route,
 * not the track, and are read where they are shown.
 */
internal object AudioPipeline {
    enum class SourceKind { None, YouTube, Addon, Device, Downloaded }

    data class Snapshot(
        val sourceKind: SourceKind = SourceKind.None,
        /** The add-on's name when an add-on serves the track. */
        val addonName: String? = null,
        /** What the add-on said about its stream, for what the container does not state. */
        val claimedBitDepth: Int? = null,
        val claimedLossless: Boolean? = null,
        val mimeType: String? = null,
        val containerMimeType: String? = null,
        val sampleRateHz: Int? = null,
        val channels: Int? = null,
        val bitrateKbps: Int? = null,
        /** The source's own PCM depth, when the container states it (FLAC, WAV). */
        val sourcePcmEncoding: Int? = null,
        val decoderName: String? = null,
        val decodedEncoding: Int? = null,
        val decodedRateHz: Int? = null,
        val decodedChannels: Int? = null,
        val trackEncoding: Int? = null,
        val trackRateHz: Int? = null,
        val trackBufferBytes: Int? = null,
        val offload: Boolean = false,
        val tunneling: Boolean = false,
        /** Gain normalization applies to this track, in dB; null when off or unknown. */
        val normalizationGainDb: Float? = null,
        val speed: Float = 1f,
        val pitch: Float = 1f,
        val volume: Float = 1f,
        val isPlaying: Boolean = false,
    ) {
        val isLossless: Boolean?
            get() = losslessMime(mimeType) ?: claimedLossless

        /** Bits per sample the source carries: only lossless sources have a depth of their own. */
        val sourceBitDepth: Int?
            get() = if (isLossless != true) null else bitsOf(sourcePcmEncoding) ?: claimedBitDepth
    }

    private val state = MutableStateFlow(Snapshot())
    val current: StateFlow<Snapshot> = state.asStateFlow()

    internal fun update(change: (Snapshot) -> Snapshot) = state.update(change)

    internal fun reset() { state.value = Snapshot() }

    /** True for lossless codecs, false for lossy ones, null for the unknown. */
    fun losslessMime(mime: String?): Boolean? = when (mime?.lowercase()) {
        null, "" -> null
        "audio/flac", "audio/x-flac", "audio/alac", "audio/raw", "audio/wav", "audio/x-wav" -> true
        else -> if (mime.startsWith("audio/")) false else null
    }

    fun bitsOf(encoding: Int?): Int? = when (encoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
        else -> null
    }

    /** "PCM16", "PCM24", "Float32": the names an AudioTrack encoding goes by. */
    fun encodingName(encoding: Int?): String? = when (encoding) {
        C.ENCODING_PCM_8BIT -> "PCM8"
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> "PCM16"
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "PCM24"
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "PCM32"
        C.ENCODING_PCM_FLOAT -> "Float32"
        AudioFormat.ENCODING_AC3 -> "AC-3"
        AudioFormat.ENCODING_E_AC3 -> "E-AC-3"
        null, C.ENCODING_INVALID, Format.NO_VALUE -> null
        else -> "Encoded ($encoding)"
    }

    /** Why the samples leaving Melo differ from the decoder's, first cause in the chain first. */
    enum class Alteration { None, Speed, Normalization, Volume, Effects, DepthReduced, Resampled, Unknown }

    /**
     * The first stage that changes the decoded samples before they leave Melo,
     * or [Alteration.None] when none does. [effectsOn] is the equalizer and the
     * other session effects, which the caller reads from their own state.
     */
    fun alteration(s: Snapshot, effectsOn: Boolean): Alteration = when {
        s.decodedEncoding == null || s.trackEncoding == null -> Alteration.Unknown
        s.speed != 1f || s.pitch != 1f -> Alteration.Speed
        (s.normalizationGainDb ?: 0f) < 0f -> Alteration.Normalization
        s.volume < 1f -> Alteration.Volume
        effectsOn -> Alteration.Effects
        (bitsOf(s.trackEncoding) ?: 0) < (bitsOf(s.decodedEncoding) ?: 0) -> Alteration.DepthReduced
        s.trackRateHz != null && s.decodedRateHz != null && s.trackRateHz != s.decodedRateHz -> Alteration.Resampled
        else -> Alteration.None
    }
}

/** Keeps [AudioPipeline] in step with the player, from its own analytics events. */
@UnstableApi
internal class AudioPipelineTracker(private val context: android.content.Context, private val player: Player) : AnalyticsListener {
    fun start() {
        AudioPipeline.reset()
        source(player.currentMediaItem)
    }

    /** Reports the item now playing, for a deck the session has just moved onto. */
    fun follow() = source(player.currentMediaItem)

    private fun source(item: MediaItem?) {
        val id = item?.mediaId
        val uri = item?.localConfiguration?.uri
        val addon: ResolvedStream? = id?.let { AddonPlayback.served[it] }
            ?: if (id != null && LosslessUpgrade.isMarked(uri)) LosslessUpgrade.streamFor(id) else null
        // A download plays from the file it was kept as, whatever served the track while it streamed.
        val downloaded = id != null && runCatching {
            DownloadCenter.manager(context).downloadIndex.getDownload(id)?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
        }.getOrDefault(false)
        val kind = when {
            item == null -> AudioPipeline.SourceKind.None
            downloaded -> AudioPipeline.SourceKind.Downloaded
            addon != null -> AudioPipeline.SourceKind.Addon
            uri?.scheme == "content" || uri?.scheme == "file" -> AudioPipeline.SourceKind.Device
            else -> AudioPipeline.SourceKind.YouTube
        }
        val format = addon?.format
        AudioPipeline.update {
            it.copy(
                sourceKind = kind, addonName = addon?.addonName.takeIf { !downloaded },
                claimedBitDepth = format?.bitDepth, claimedLossless = format?.isLossless,
            )
        }
    }

    override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) {
        lastFormat = null
        source(mediaItem)
    }

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        // The source can change under the same item: an upgrade swaps the stream in place.
        source(player.currentMediaItem)
        lastFormat = format
        val kbps = kbpsOf(format)?.let { `in`.melo.data.plausibleBitrate(format.sampleMimeType, it * 1000) }?.div(1000)
        AudioPipeline.update {
            it.copy(
                mimeType = format.sampleMimeType, containerMimeType = format.containerMimeType,
                sampleRateHz = format.sampleRate.takeIf { r -> r > 0 },
                channels = format.channelCount.takeIf { c -> c > 0 },
                bitrateKbps = kbps,
                sourcePcmEncoding = format.pcmEncoding.takeIf { e -> e != Format.NO_VALUE },
            )
        }
    }

    private var lastFormat: Format? = null

    /**
     * The stream's bitrate: the one the format states, else what the source says. FLAC and Opus state
     * none, so a YouTube stream's is its size over the track's length (known once the duration is),
     * and an add-on copy's is the one the add-on gave.
     */
    private fun kbpsOf(format: Format): Int? {
        listOf(format.bitrate, format.averageBitrate, format.peakBitrate).firstOrNull { it > 0 }?.let { return it / 1000 }
        val id = player.currentMediaItem?.mediaId ?: return null
        // A download is a file on the device: its size over the track's length.
        if (AudioPipeline.current.value.sourceKind == AudioPipeline.SourceKind.Downloaded) {
            val bytes = runCatching { DownloadCenter.manager(context).downloadIndex.getDownload(id)?.bytesDownloaded }.getOrNull()
            val durationMs = player.duration.takeIf { it > 0 } ?: return null
            return bytes?.takeIf { it > 0 }?.let { `in`.melo.data.fileBitrate(0, it, durationMs) }?.let { it / 1000 }
        }
        AddonPlayback.served[id]?.let { addon ->
            addon.format.kbps?.takeIf { it > 0 }?.let { return it }
            // The copy's size in the add-on cache over the track's length.
            val length = runCatching {
                androidx.media3.datasource.cache.ContentMetadata.getContentLength(
                    AddonAudioCache.cache(context).getContentMetadata(addon.stream.url),
                )
            }.getOrNull() ?: return null
            val durationMs = player.duration.takeIf { it > 0 } ?: ((addon.durationSec ?: 0) * 1000L)
            return `in`.melo.data.fileBitrate(0, length, durationMs)?.let { it / 1000 }
        }
        return if (AudioPipeline.current.value.sourceKind == AudioPipeline.SourceKind.YouTube) {
            // A track played from the cache never opens the stream, so its size is the indexed file's.
            YouTubeServed.averageKbps(id, player.duration)?.takeIf { YouTubeServed.bytes[id] != null || it > 0 && YouTubeServed.kbps[id] == it }
                ?: AudioIndex.get(context).record(id)?.file?.expectedBytes?.takeIf { it > 0 }
                    ?.let { `in`.melo.data.fileBitrate(0, it, player.duration.takeIf { d -> d > 0 } ?: return null) }?.let { it / 1000 }
        } else null
    }

    /** The size and duration a bitrate is worked out from arrive after the format does. */
    private fun refreshBitrate() {
        val format = lastFormat ?: return
        val kbps = kbpsOf(format)?.let { `in`.melo.data.plausibleBitrate(format.sampleMimeType, it * 1000) }?.div(1000) ?: return
        if (AudioPipeline.current.value.bitrateKbps != kbps) AudioPipeline.update { it.copy(bitrateKbps = kbps) }
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state == Player.STATE_READY) refreshBitrate()
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
    ) = AudioPipeline.update { it.copy(decoderName = decoderName) }

    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) =
        AudioPipeline.update {
            it.copy(
                trackEncoding = audioTrackConfig.encoding, trackRateHz = audioTrackConfig.sampleRate,
                trackBufferBytes = audioTrackConfig.bufferSize, offload = audioTrackConfig.offload,
                tunneling = audioTrackConfig.tunneling,
            )
        }

    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
        AudioPipeline.update { it.copy(isPlaying = isPlaying) }
        if (isPlaying) refreshBitrate()
    }

    override fun onPlaybackParametersChanged(eventTime: AnalyticsListener.EventTime, playbackParameters: PlaybackParameters) =
        AudioPipeline.update { it.copy(speed = playbackParameters.speed, pitch = playbackParameters.pitch) }

    override fun onVolumeChanged(eventTime: AnalyticsListener.EventTime, volume: Float) =
        AudioPipeline.update { it.copy(volume = volume) }
}
