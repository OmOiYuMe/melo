/*
 * Copyright (C) 2026 BitChord Project
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package `in`.melo.playback

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ForwardingTimeline
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import `in`.melo.playback.audio.bitperfect.DacVolume
import kotlin.math.roundToInt

/**
 * The one Player MediaSession sees for the life of the service. Crossfade and
 * version swaps replace [delegate] rather than `mediaSession.player`, so a
 * controller that resolves its player at a handoff boundary can never keep a
 * reference to the demoted deck.
 *
 * State is projected from the current delegate into SimpleBasePlayer's state
 * snapshot; every delegate event invalidates that snapshot so timeline,
 * metadata, commands and position remain those of the active deck.
 */
@OptIn(UnstableApi::class)
internal class StableSessionPlayer(
    initial: Player,
    looper: Looper = Looper.getMainLooper(),
) : SimpleBasePlayer(looper) {

    @Volatile private var delegate: Player = initial
    @Volatile private var released = false

    /**
     * Set by a handoff, read once by the next [getState]. The two decks have
     * different period uids, so without it the move would be reported as a
     * playlist change. [HandoffKind.AUTO] is the queue moving on by itself;
     * [HandoffKind.SKIP] is a manual Next that must look like a seek.
     */
    private var pendingHandoff: HandoffKind? = null

    /**
     * Why playWhenReady last changed on the delegate. Controllers act on it
     * (audio focus loss, becoming noisy, end of item), so it is relayed rather
     * than every change being reported as a user request.
     */
    private var playWhenReadyReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST

    private val relay = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            playWhenReadyReason = reason
        }

        override fun onEvents(player: Player, events: Player.Events) {
            invalidateState()
        }
    }

    init {
        delegate.addListener(relay)
    }

    fun switchTo(next: Player, handoff: HandoffKind? = null) {
        if (released || next === delegate) return
        delegate.removeListener(relay)
        delegate = next
        next.addListener(relay)
        pendingHandoff = handoff
        invalidateState()
    }

    /**
     * Asked before a controller's command reaches the deck; false refuses it. A room's listener
     * follows its host, so their own seeks and queue changes are refused here. Writes made to
     * [current] directly are not asked: that is how the room's state reaches the deck.
     */
    fun interface CommandGate {
        fun allows(command: Int, playWhenReady: Boolean): Boolean
    }

    @Volatile var gate: CommandGate? = null

    private fun allowed(command: Int, playWhenReady: Boolean = false) = gate?.allows(command, playWhenReady) != false

    /** The deck the session is on right now. */
    val current: Player get() = delegate

    /** The DAC's own volume stands in for the device's while direct USB output is open. */
    private val dac: Boolean get() = DacVolume.level.value != null

    private fun dacVolume(): Int = ((DacVolume.level.value ?: 0f) * 100).roundToInt()

    /** The DAC volume came, went or moved. Main thread only. */
    fun onDacVolumeChanged() {
        if (!released) invalidateState()
    }

    /**
     * Two lines shown in place of the playing track's title and artist: the lyric being sung, and
     * its translation or the next line. Only the session's metadata changes; queue items, and what
     * reads them (scrobbling, Discord, widgets), keep the track's own.
     */
    data class LyricOverlay(val mediaId: String, val line: String, val second: String)

    /** Set by [CarLyrics] while a car shows Melo; null shows the track's own title. Main thread only. */
    var lyricOverlay: LyricOverlay? = null
        set(value) {
            if (field == value) return
            field = value
            if (!released) invalidateState()
        }

    /** The playing track's metadata, with [lyricOverlay] on top while it belongs to that track. */
    private fun shownMetadata(p: Player): MediaMetadata {
        val overlay = lyricOverlay ?: return p.mediaMetadata
        if (p.currentMediaItem?.mediaId != overlay.mediaId) return p.mediaMetadata
        return p.mediaMetadata.buildUpon()
            .setTitle(overlay.line).setDisplayTitle(overlay.line)
            .setArtist(overlay.second).setSubtitle(overlay.second)
            .build()
    }

    override fun getState(): State {
        if (released) return State.Builder().build()
        val p = delegate
        val timeline = p.currentTimeline
        // SimpleBasePlayer rejects a non-idle, non-ended state over an empty
        // playlist. The delegate reports a Cast/watch receiver's state while
        // the phone's queue can already be empty, so never build that pair.
        val playbackState = p.playbackState.let { state ->
            if (timeline.isEmpty && state != Player.STATE_IDLE && state != Player.STATE_ENDED) {
                Player.STATE_IDLE
            } else {
                state
            }
        }
        val handoff = pendingHandoff
        pendingHandoff = null
        return State.Builder()
            .apply {
                when (handoff) {
                    HandoffKind.AUTO -> setPositionDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION, 0L)
                    HandoffKind.SKIP -> setPositionDiscontinuity(Player.DISCONTINUITY_REASON_SEEK, 0L)
                    null -> Unit
                }
            }
            .setAvailableCommands(
                if (dac) p.availableCommands.buildUpon().addAll(*DEVICE_VOLUME_COMMANDS).build() else p.availableCommands
            )
            .setPlayWhenReady(p.playWhenReady, playWhenReadyReason)
            .setPlaybackState(playbackState)
            .setPlaybackSuppressionReason(p.playbackSuppressionReason)
            .setPlayerError(p.playerError)
            .setRepeatMode(p.repeatMode)
            .setShuffleModeEnabled(p.shuffleModeEnabled)
            .setIsLoading(p.isLoading)
            .setSeekBackIncrementMs(p.seekBackIncrement)
            .setSeekForwardIncrementMs(p.seekForwardIncrement)
            .setMaxSeekToPreviousPositionMs(p.maxSeekToPreviousPosition)
            .setPlaybackParameters(p.playbackParameters)
            .setTrackSelectionParameters(p.trackSelectionParameters)
            .setAudioAttributes(p.audioAttributes)
            .setAudioSessionId(p.audioSessionId)
            .setVolume(p.volume)
            .setDeviceInfo(if (dac) DAC_DEVICE else p.deviceInfo)
            .setDeviceVolume(if (dac) dacVolume() else p.deviceVolume)
            .setIsDeviceMuted(if (dac) false else p.isDeviceMuted)
            .setPlaylist(
                if (timeline.isEmpty) timeline else QueueOrderTimeline(timeline),
                p.currentTracks,
                shownMetadata(p),
            )
            .setPlaylistMetadata(p.playlistMetadata)
            .setCurrentMediaItemIndex(p.currentMediaItemIndex)
            // The deck this snapshot describes: once it is demoted, its clock no longer is the session's.
            .setContentPositionMs { if (p === delegate) p.currentPosition else p.duration.coerceAtLeast(0L) }
            .setContentBufferedPositionMs { delegate.bufferedPosition }
            .setTotalBufferedDurationMs { delegate.totalBufferedDuration }
            .build()
    }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_PLAY_PAUSE, playWhenReady)) return done()
        // play()/pause(), not the playWhenReady setter: SessionPlayer gives
        // play() a party-deferral and Cast path of its own.
        if (playWhenReady) delegate.play() else delegate.pause()
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        delegate.prepare()
        return done()
    }

    override fun handleStop(): ListenableFuture<*> {
        delegate.stop()
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        if (!released) {
            released = true
            delegate.removeListener(relay)
            delegate.release()
            invalidateState()
        }
        return done()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_SET_REPEAT_MODE)) return done()
        delegate.repeatMode = repeatMode
        return done()
    }

    override fun handleSetShuffleModeEnabled(enabled: Boolean): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_SET_SHUFFLE_MODE)) return done()
        delegate.shuffleModeEnabled = enabled
        return done()
    }

    override fun handleSetPlaybackParameters(parameters: PlaybackParameters): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_SET_SPEED_AND_PITCH)) return done()
        delegate.playbackParameters = parameters
        return done()
    }

    override fun handleSetTrackSelectionParameters(parameters: TrackSelectionParameters): ListenableFuture<*> {
        delegate.trackSelectionParameters = parameters
        return done()
    }

    override fun handleSetPlaylistMetadata(metadata: MediaMetadata): ListenableFuture<*> {
        delegate.playlistMetadata = metadata
        return done()
    }

    // The delegate advertises a video surface, so a controller may hand one over; without
    // these SimpleBasePlayer answers it by throwing.
    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        when (videoOutput) {
            is android.view.SurfaceView -> delegate.setVideoSurfaceView(videoOutput)
            is android.view.TextureView -> delegate.setVideoTextureView(videoOutput)
            is android.view.SurfaceHolder -> delegate.setVideoSurfaceHolder(videoOutput)
            is android.view.Surface -> delegate.setVideoSurface(videoOutput)
        }
        return done()
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        when (videoOutput) {
            null -> delegate.clearVideoSurface()
            is android.view.SurfaceView -> delegate.clearVideoSurfaceView(videoOutput)
            is android.view.TextureView -> delegate.clearVideoTextureView(videoOutput)
            is android.view.SurfaceHolder -> delegate.clearVideoSurfaceHolder(videoOutput)
            is android.view.Surface -> delegate.clearVideoSurface(videoOutput)
        }
        return done()
    }

    override fun handleSetVolume(volume: Float): ListenableFuture<*> {
        delegate.volume = volume
        return done()
    }

    override fun handleSetVolume(volume: Float, flags: Int): ListenableFuture<*> {
        delegate.volume = volume
        return done()
    }

    override fun handleSetDeviceVolume(volume: Int, flags: Int): ListenableFuture<*> {
        if (dac) DacVolume.set(volume / 100f) else delegate.setDeviceVolume(volume, flags)
        return done()
    }

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> {
        if (dac) DacVolume.step(+1) else delegate.increaseDeviceVolume(flags)
        return done()
    }

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> {
        if (dac) DacVolume.step(-1) else delegate.decreaseDeviceVolume(flags)
        return done()
    }

    override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> {
        if (!dac) delegate.setDeviceMuted(muted, flags)
        return done()
    }

    override fun handleSetAudioAttributes(
        audioAttributes: AudioAttributes,
        handleAudioFocus: Boolean,
    ): ListenableFuture<*> {
        delegate.setAudioAttributes(audioAttributes, handleAudioFocus)
        return done()
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_SET_MEDIA_ITEM)) return done()
        // SimpleBasePlayer passes C.INDEX_UNSET for setMediaItems(items,
        // resetPosition = true). Handed to ExoPlayer as an index, that means
        // "keep the current index and position" — the opposite — and throws
        // IllegalSeekPositionException when the new list is shorter.
        if (startIndex == C.INDEX_UNSET) {
            delegate.setMediaItems(mediaItems, /* resetPosition = */ true)
        } else {
            delegate.setMediaItems(mediaItems, startIndex, startPositionMs)
        }
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return done()
        delegate.addMediaItems(index, mediaItems)
        return done()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return done()
        delegate.moveMediaItems(fromIndex, toIndex, newIndex)
        return done()
    }

    override fun handleReplaceMediaItems(
        fromIndex: Int,
        toIndex: Int,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return done()
        delegate.replaceMediaItems(fromIndex, toIndex, mediaItems)
        return done()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        if (!allowed(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return done()
        delegate.removeMediaItems(fromIndex, toIndex)
        return done()
    }

    /**
     * SimpleBasePlayer reduces every seek-like command to an index and a
     * position. The delegate is a SessionPlayer that gives next, previous,
     * scrubbing, back/forward and default-position their own handling — the
     * party lock, Cast routing, crossfade cancel, and a "jump to a later row"
     * that is deliberately different from a plain Next — so each command is
     * handed back to the matching delegate method instead of a raw seekTo.
     */
    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        if (!allowed(seekCommand)) return done()
        val d = delegate
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT -> d.seekToNext()
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> d.seekToNextMediaItem()
            Player.COMMAND_SEEK_TO_PREVIOUS -> d.seekToPrevious()
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> d.seekToPreviousMediaItem()
            Player.COMMAND_SEEK_BACK -> d.seekBack()
            Player.COMMAND_SEEK_FORWARD -> d.seekForward()
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> d.seekTo(positionMs)
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION ->
                if (mediaItemIndex == C.INDEX_UNSET || mediaItemIndex == d.currentMediaItemIndex) {
                    d.seekToDefaultPosition()
                } else {
                    d.seekToDefaultPosition(mediaItemIndex)
                }
            else ->
                if (mediaItemIndex == C.INDEX_UNSET) d.seekTo(positionMs)
                else d.seekTo(mediaItemIndex, positionMs)
        }
        return done()
    }
}

/**
 * The delegate's timeline in queue order whatever the shuffle flag says.
 *
 * SessionPlayer reports the *app's* shuffle (which reorders the queue itself)
 * while ExoPlayer's own shuffle stays off, so play order is always queue
 * order. Left as-is, SimpleBasePlayer would resolve next/previous — and
 * BasePlayer's hasNextMediaItem() gate — through ExoPlayer's unused random
 * shuffle order whenever the app's shuffle is on, picking or refusing the
 * wrong track.
 */
@OptIn(UnstableApi::class)
/** A DAC under direct USB output: a volume of its own, which the volume keys move instead of the phone's. */
private val DAC_DEVICE = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build()

private val DEVICE_VOLUME_COMMANDS = intArrayOf(
    Player.COMMAND_GET_DEVICE_VOLUME,
    Player.COMMAND_SET_DEVICE_VOLUME,
    Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
    Player.COMMAND_ADJUST_DEVICE_VOLUME,
    Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
)

internal class QueueOrderTimeline(timeline: Timeline) : ForwardingTimeline(timeline) {
    override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int =
        timeline.getNextWindowIndex(windowIndex, repeatMode, false)

    override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int =
        timeline.getPreviousWindowIndex(windowIndex, repeatMode, false)

    override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int = timeline.getFirstWindowIndex(false)

    override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int = timeline.getLastWindowIndex(false)
}
