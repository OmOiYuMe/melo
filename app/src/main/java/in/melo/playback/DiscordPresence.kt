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
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import `in`.melo.data.NetworkMonitor
import `in`.melo.data.discord.DiscordAccountStore
import `in`.melo.data.discord.DiscordRPC
import `in`.melo.data.discord.DiscordTrack
import `in`.melo.data.settings.MixSettings
import `in`.melo.data.isLocalTrackId
import `in`.melo.data.preferences.AppSettings
import `in`.melo.data.preferences.SettingsStore
import `in`.melo.data.youtube.TrackMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the Discord presence in step with playback.
 *
 * Only a track change, a seek, a speed change or a pause needs a new presence:
 * between them Discord counts the bar down on its own clock from the timestamps
 * it was given. A pause clears the card, or it would carry on through a song
 * that has stopped.
 */
internal class DiscordPresence(
    private val context: Context,
    private val player: Player,
    private val scope: CoroutineScope,
) : AutoCloseable {
    private val settings = SettingsStore.get(context)
    private val accounts = DiscordAccountStore.get(context)
    private var rpc: DiscordRPC? = null
    private var updateJob: Job? = null
    /** Whether a presence is up, so a pause with none to clear opens no connection. */
    private var presenceUp = false
    private var pushedSpeed = 1.0f
    private var networkListener: AutoCloseable? = null
    /** Whether the player is playing now, readable from the IO threads that publish the card. */
    @Volatile private var playingNow = false

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playingNow = isPlaying
            if (isPlaying) push() else clear()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && player.isPlaying) push()
        }

        // The stream's format is known a moment after the track starts.
        override fun onTracksChanged(tracks: Tracks) {
            if (player.isPlaying && settings.settings.value.discordShowAudioQuality) push()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (player.isPlaying) push()
        }

        // The timestamps have the rate divided out, so a new rate invalidates them. AutoMix retunes
        // the player through a blend, which is not a speed the listener chose: only the set speed counts.
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            val set = MixSettings.playbackSpeed.value
            if (set != pushedSpeed && player.isPlaying) push()
        }
    }

    fun start() {
        playingNow = player.isPlaying
        player.addListener(listener)

        // The account, the switch and offline mode decide whether there is a
        // connection at all; everything else is a field of a payload that can be
        // re-sent over the connection already open.
        scope.launch {
            combine(accounts.account, settings.settings) { account, s ->
                account?.token?.takeIf { s.discordRpcEnabled && !s.offlineMode && it.isNotBlank() }
            }.distinctUntilChanged().collect { token ->
                // Torn down first, so switching accounts cannot leave the old
                // one's socket publishing under a profile that was disconnected.
                updateJob?.cancel()
                rpc?.let { old ->
                    val wasUp = presenceUp
                    presenceUp = false
                    rpc = null
                    // Bounded: closing waits for the clear frame to leave, and a
                    // hung teardown would read as a switch that stopped working.
                    withContext(Dispatchers.IO + NonCancellable) {
                        withTimeoutOrNull(TEARDOWN_TIMEOUT_MS) { if (wasUp) runCatching { old.close() } }
                        runCatching { old.closeRPC() }
                    }
                }
                if (token == null) return@collect
                rpc = DiscordRPC(context, token)
                // Otherwise turning the switch on would look like it did nothing for a whole song.
                if (player.isPlaying) push()
            }
        }

        scope.launch {
            settings.settings.map { it.cardFields() }.distinctUntilChanged()
                // The first value arrives at start, before anything changed.
                .drop(1)
                .collect { if (player.isPlaying) push() }
        }

        // With no card up (paused, stopped) a new status still goes out at once.
        scope.launch {
            settings.settings.map { it.discordStatus }.distinctUntilChanged().drop(1).collect { status ->
                val current = rpc ?: return@collect
                if (player.isPlaying) return@collect
                launch(Dispatchers.IO) { runCatching { current.setStatus(status) } }
            }
        }

        // A network coming back: the gateway heals itself, but its backoff climbs
        // to a minute. A socket may also not have noticed a network handover,
        // and the push is what makes it find out.
        networkListener = NetworkMonitor.onConnectionsInvalidated {
            scope.launch {
                val current = rpc ?: return@launch
                if (!NetworkMonitor.online.value) return@launch
                withContext(Dispatchers.IO) { runCatching { current.wakeUp() } }
                if (presenceUp && player.isPlaying) push()
            }
        }
    }

    private fun AppSettings.cardFields(): List<Any> = listOf(
        discordUseDetails, discordStatus, discordActivityType, discordActivityName,
        discordButton1Text, discordButton1Visible, discordButton2Text, discordButton2Visible,
        discordShowAudioQuality,
    )

    /** Publishes the current track. A no-op with no account connected, the usual case. */
    private fun push() {
        val current = rpc ?: return
        val item = player.currentMediaItem ?: return
        val track = item.toDiscordTrack() ?: return
        // Read here, on the player's thread: by the time the IO job runs the queue may have moved on.
        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
            ?: item.mediaMetadata.extras?.getInt("duration")?.toLong()?.takeIf { it > 0 } ?: 0L
        val speed = MixSettings.playbackSpeed.value
        pushedSpeed = speed
        val s = settings.settings.value
        val audioQuality = discordAudioQualityLine().takeIf { s.discordShowAudioQuality }

        val previous = updateJob
        previous?.cancel()
        presenceUp = true
        updateJob = scope.launch(Dispatchers.IO) {
            // After the one before it has stopped, or a late card could land over a newer one.
            previous?.join()
            // Paused while this waited: a card for a stopped track must not go up.
            if (!playingNow) return@launch
            current.updateSong(
                track = track,
                currentPlaybackTimeMillis = positionMs,
                durationMillis = durationMs,
                playbackSpeed = speed,
                useDetails = s.discordUseDetails,
                status = s.discordStatus,
                button1Text = s.discordButton1Text,
                button1Visible = s.discordButton1Visible,
                button2Text = s.discordButton2Text,
                button2Visible = s.discordButton2Visible,
                activityType = s.discordActivityType,
                activityName = s.discordActivityName,
                audioQuality = audioQuality,
            ).onFailure { Log.w(TAG, "Discord presence failed: ${it.message}") }
            // Paused while it was being sent: take it down again.
            if (!playingNow) runCatching { current.close() }
        }
    }

    /** Takes the card down but keeps the socket, so resuming needs no reconnect. */
    private fun clear() {
        val current = rpc ?: return
        if (!presenceUp) return
        presenceUp = false
        val previous = updateJob
        previous?.cancel()
        updateJob = scope.launch(Dispatchers.IO) {
            // Behind any card still being sent, so the clear is what Discord ends up with.
            previous?.join()
            runCatching { current.close() }
        }
    }

    /** The playing stream's format: "Lossless · FLAC · 44.1 kHz", or "OPUS · 48.0 kHz" for a lossy one. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun discordAudioQualityLine(): String? {
        val group = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return null
        val format = (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat) ?: return null
        val mime = format.sampleMimeType
        val lossless = mime == MimeTypes.AUDIO_FLAC || mime == MimeTypes.AUDIO_ALAC ||
            mime == MimeTypes.AUDIO_RAW || mime == MimeTypes.AUDIO_WAV
        val bitrate = listOf(format.bitrate, format.averageBitrate, format.peakBitrate).firstOrNull { it > 0 }
        val specs = `in`.melo.data.audioQualityLabel(mime, format.sampleRate.takeIf { it > 0 }, bitrate).ifEmpty { return null }
        val hiRes = lossless && (format.sampleRate > 48_000)
        return listOfNotNull(if (hiRes) "Hi-Res Lossless" else if (lossless) "Lossless" else null, specs).joinToString(" · ")
    }

    private fun MediaItem.toDiscordTrack(): DiscordTrack? {
        val meta = mediaMetadata
        val title = meta.title?.toString()?.takeIf { it.isNotBlank() } ?: return null
        val videoId = discordVideoId(mediaId, localConfiguration?.uri)
        return DiscordTrack(
            title = title,
            artist = meta.artist?.toString().orEmpty(),
            album = meta.extras?.getString("album").orEmpty(),
            artworkUrl = CarArtworkProvider.sourceOf(meta.artworkUri),
            videoId = videoId,
        )
    }

    override fun close() {
        player.removeListener(listener)
        networkListener?.close(); networkListener = null
        updateJob?.cancel()
        val old = rpc ?: return
        rpc = null
        val wasUp = presenceUp
        presenceUp = false
        // The service scope is about to be cancelled, so this outlives it on its own.
        CoroutineScope(Dispatchers.IO + NonCancellable).launch {
            withTimeoutOrNull(TEARDOWN_TIMEOUT_MS) { if (wasUp) runCatching { old.close() } }
            runCatching { old.closeRPC() }
        }
    }

    private companion object {
        const val TAG = "MeloDiscord"
        const val TEARDOWN_TIMEOUT_MS = 2_000L
    }
}

/** The YouTube Music video a track plays from, or null for a device file or an unmatched track. */
internal fun discordVideoId(mediaId: String, uri: android.net.Uri?): String? = when {
    isLocalTrackId(mediaId) -> null
    uri == null || !YouTubeUris.isYouTube(uri) -> null
    uri.authority == "track" -> uri.lastPathSegment
    uri.authority == "match" -> uri.lastPathSegment?.let(TrackMatcher::known)
    else -> null
}
